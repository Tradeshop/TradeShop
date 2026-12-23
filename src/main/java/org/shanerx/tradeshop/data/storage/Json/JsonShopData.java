/*
 *
 *                         Copyright (c) 2016-2023
 *                SparklingComet @ http://shanerx.org
 *               KillerOfPie @ http://killerofpie.github.io
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *                http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 *  NOTICE: All modifications made by others to the source code belong
 *  to the respective contributor. No contributor should be held liable for
 *  any damages of any kind, whether be material or moral, which were
 *  caused by their contribution(s) to the project. See the full License for more information.
 *
 */

package org.shanerx.tradeshop.data.storage.Json;

import lombok.Getter;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.shanerx.tradeshop.TradeShop;
import org.shanerx.tradeshop.data.storage.ShopConfiguration;
import org.shanerx.tradeshop.shop.Shop;
import org.shanerx.tradeshop.shoplocation.ShopChunk;
import org.shanerx.tradeshop.shoplocation.ShopLocation;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import org.shanerx.tradeshop.data.config.Setting;

public class JsonShopData extends JsonConfiguration implements ShopConfiguration {

    private final ShopChunk chunk;
    private Map<String, Object> chunkMap;

    public JsonShopData(ShopChunk chunk) {
        super(chunk.getWorldName(), chunk.serialize());
        this.chunk = chunk;
    }


    @Override
    public void save(Shop shop) {
        set(shop.getShopLocationAsSL().toString(), shop.serialize());
        saveFile();
    }

    @Override
    public void remove(ShopLocation loc) {
        remove(loc.toString());
    }

    @Override
    public Shop load(ShopLocation loc) {
        Shop shop = loadASync(loc);

        if (shop == null)
            return null;

        shop.fixAfterLoad();
        return shop;
    }

    @Override
    public Shop loadASync(ShopLocation loc) {
        String locStr = loc.toString();
        if (!fileData.containsKey(locStr))
            return null;

        Shop shop = Shop.deserialize(getSection(locStr));

        shop.aSyncFix();
        return shop;
    }

    /**
     * The shops in this chunk file.
     *
     * <p>{@code singleLayerKeySet()} rather than {@code keySet()}. The storage
     * library's {@code keySet()} is the deep one - {@code FileData.keySet} walks into
     * every nested map and answers a dotted path per leaf - and a serialised shop is
     * a nested document, so it answered "l::world::0::1::0.status" alongside the
     * location itself. {@link ShopLocation#deserialize(String)} splits those on
     * {@code ::} into five parts whose last is "0.status",
     * {@code ObjectHolder.asInteger} cannot parse it and answers null, and
     * {@code ShopLocation.java:82} unboxed the null. Every caller of this method is
     * reached from {@code /tradeshop find}, so the command threw on any chunk that
     * held a shop.
     */
    @Override
    public List<ShopLocation> list() {
        List<ShopLocation> shopsInFile = new ArrayList<>();
        singleLayerKeySet().forEach(str -> {
            ShopLocation loc = ShopLocation.deserialize(str);
            if (loc != null) shopsInFile.add(loc);
        });
        return shopsInFile;
    }

    /**
     * How many shops are in this chunk file.
     *
     * <p>The same correction as {@link #list()}, and it was a wrong number rather
     * than an exception: the deep key set counted every field of every shop, so one
     * shop read as twenty-two. {@code Utils.java:532} refuses to build a shop once
     * {@code max-shops-per-chunk} is reached and compares the setting against this,
     * so the default of 128 was really a limit of about five shops in a chunk.
     */
    @Override
    public int size() {
        return singleLayerKeySet().size();
    }

    @Override
    protected void saveFile() {
        if (super.keySet().isEmpty()) {
            super.file.delete();
        } else {
            super.saveFile();
        }
        
        /*
        //SaveThreadMaster.getInstance().enqueue(this);
    
        File file = op.jsonConfig.getFile();
        if (op.jsonConfig.keySet().isEmpty()) {
            file.delete();
        } else {
            op.jsonConfig.saveFile();
        }
        */
        
    }

    @Override
    protected void loadFile() {

        if (!this.file.isFile()) {
            // If could not find file try with old separators
            String oldFile = file.getPath() + File.separator + chunk.serialize().replace(";;", "_") + ".json";
            if (new File(oldFile).isFile()) new File(oldFile).renameTo(file);
        }

        migrateLegacyKeys();
    }

    /**
     * Rewrites shop keys written by older builds into the form this build reads.
     *
     * <p>Every lookup goes by {@code ShopLocation.toString()}, which is
     * {@code l::world::100::64::200}. 2.6.1 wrote its keys from double coordinates,
     * {@code l::world::100.0::64.0::200.0}, and nothing converted them, so every shop
     * a 2.6.1 server had was missing after the upgrade: {@code loadASync} asked
     * {@code containsKey} for the integer key and was told no.
     *
     * <p>This works on the top-level map itself rather than through
     * {@code set}/{@code remove}. Those split their key on "." to walk nested
     * sections, so a 2.6.1 key - which always holds "." - could be neither found nor
     * removed through them.
     *
     * <p>It also replaces the loop that stood here, which matched any key containing
     * "l_" and then set and removed it. For a key already in the current form that is
     * the same key, so the set was undone by the remove: every shop in a world whose
     * name held "l_" ("small_world", "hell_nether") was deleted from memory on load
     * and from disk on the next save. A key is only moved now when its current form
     * differs from it.
     */
    private void migrateLegacyKeys() {
        Map<String, Object> stored = fileData.toMap();
        Map<String, Object> migrated = new LinkedHashMap<>();
        List<String> moved = new ArrayList<>();

        for (Map.Entry<String, Object> entry : stored.entrySet()) {
            String canonical = ShopLocation.canonicalKey(entry.getKey());
            if (canonical == null || canonical.equals(entry.getKey())) {
                migrated.put(entry.getKey(), entry.getValue());
            }
        }

        for (Map.Entry<String, Object> entry : stored.entrySet()) {
            String canonical = ShopLocation.canonicalKey(entry.getKey());
            if (canonical == null || canonical.equals(entry.getKey()))
                continue;

            if (migrated.containsKey(canonical)) {
                // A shop has been saved at this sign under the current key since. That
                // one is newer, so it is kept, and the old entry is left out with a note.
                PLUGIN.getLogger().warning("Shop data for " + canonical + " in " + file.getName()
                        + " exists in both the old and the current format; the old entry ("
                        + entry.getKey() + ") was dropped.");
                continue;
            }

            migrated.put(canonical, entry.getValue());
            moved.add(entry.getKey());
        }

        if (moved.isEmpty() && migrated.size() == stored.size())
            return;

        fileData.loadData(migrated);
        saveFile();
        PLUGIN.getLogger().info("Updated " + moved.size() + " shop key(s) in " + file.getName()
                + " to the current location format.");
    }

    /*
    public static class SaveOperation implements Comparable<SaveOperation> {
      
        @Getter
        private final JsonConfiguration jsonConfig;
        private final long time;

        SaveOperation(JsonConfiguration jsonConfig) {
            this.jsonConfig = jsonConfig;
            this.time = System.currentTimeMillis();
        }

        @Override
        public int compareTo(@NotNull SaveOperation so) {
            if (!this.jsonConfig.getFile().exists() || (this.jsonConfig.getFile().isFile() != so.jsonConfig.getFile().isFile())) {
                return -1;
            }

            try {
                if (Files.isSameFile(this.jsonConfig.getFile().toPath(), so.jsonConfig.getFile().toPath())) return 0;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

            if (this.time <= so.time) return -1;
            return 1;
        }

        @Override
        public int hashCode() {
            return jsonConfig.getFile().hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof SaveOperation)) return false;
            return hashCode() == obj.hashCode();
        }
    }

    public static class SaveThreadMaster {
        private static SaveThreadMaster singleton;

        private final ConcurrentSkipListSet<SaveOperation> saveQueue;
        private final Set<SaveTask> runningTasks;

        private final int maxThreads;

        private SaveThreadMaster() {
            if (singleton != null) {
                throw new UnsupportedOperationException("Attempting to create further instance of singleton class SaveThreadMaster!");
            }

            saveQueue = new ConcurrentSkipListSet<>();
            runningTasks = Collections.newSetFromMap(new ConcurrentHashMap<>());
            maxThreads = Math.max(0, Setting.MAX_SAVE_THREADS.getInt());

            singleton = this;
        }

        public static SaveThreadMaster getInstance() {
            if (singleton == null) {
                return new SaveThreadMaster();
            }
            return singleton;
        }

        private SaveTask makeRunnable() {
            return new SaveTask();
        }


        synchronized void enqueue(JsonConfiguration jsonConfig) {
            SaveOperation op = new SaveOperation(jsonConfig);
            saveQueue.remove(op); // removes ops with a similar file
            saveQueue.add(op);

            if (maxThreads == 0) {
                makeRunnable().run();
            } else if (runningTasks.size() < maxThreads) {
                makeRunnable().runTaskAsynchronously(TradeShop.getPlugin());
            }
        }

        private synchronized SaveOperation pollNext() {
            return saveQueue.pollFirst();
        }

        public void saveEverythingNow() {
            if (saveQueue.isEmpty()) return;
            for (int i = runningTasks.size(); i < maxThreads; ++i) {
                makeRunnable().runTaskAsynchronously(TradeShop.getPlugin());
            }
        }
    }

    static class SaveTask extends BukkitRunnable {
        private final SaveThreadMaster master;

        SaveTask() {
            master = SaveThreadMaster.getInstance();
        }

        @Override
        public void run() {
            master.runningTasks.add(this);
            SaveOperation op;

            while ((op = master.pollNext()) != null) {
                File file = op.jsonConfig.getFile();
                synchronized (file) {
                    if (op.jsonConfig.keySet().isEmpty()) {
                        file.delete();
                        continue;
                    }

                    op.jsonConfig.saveFile();
                }
            }

            // task dies now:
            master.runningTasks.remove(this);
        }

        @Override
        public int hashCode() {
            return master.maxThreads == 0 ? 0 : super.getTaskId();
        }
    }
*/
}
