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

import org.bukkit.World;
import org.shanerx.tradeshop.data.storage.LinkageConfiguration;
import org.shanerx.tradeshop.shoplocation.ShopLocation;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class JsonLinkageData extends JsonConfiguration implements LinkageConfiguration {

    Map<String, Object> linkageData;

    public JsonLinkageData(World world) {
        super(world.getName(), "chest_linkage");
        load();
    }

    @Override
    public void load() {
        loadFile();
        linkageData = getMapParameterized("linkage_data");
        if (linkageData == null)
            linkageData = new HashMap<>();

        migrateLegacyKeys();
    }

    /**
     * Rewrites chest links written by older builds into the form this build looks up.
     *
     * <p>Links are looked up by {@code ShopLocation.toString()}, both the chest key
     * and the shop it points at. 2.6.1 wrote both from double coordinates
     * ({@code l::world::100.0::64.0::200.0}), so after the upgrade no chest was
     * linked to its shop: {@code ShopChest.isShopChest} answered false and the
     * chests were left unprotected.
     */
    private void migrateLegacyKeys() {
        Map<String, Object> migrated = new LinkedHashMap<>();
        boolean changed = false;

        for (Map.Entry<String, Object> link : linkageData.entrySet()) {
            String chest = ShopLocation.canonicalKey(link.getKey());
            String shop = link.getValue() == null ? null : ShopLocation.canonicalKey(link.getValue().toString());

            String chestKey = chest != null ? chest : link.getKey();
            Object shopValue = shop != null ? shop : link.getValue();

            if (!chestKey.equals(link.getKey()) || (shop != null && !shop.equals(String.valueOf(link.getValue()))))
                changed = true;

            // A link already in the current form wins over an old one for the same chest.
            if (chestKey.equals(link.getKey()) || !migrated.containsKey(chestKey))
                migrated.put(chestKey, shopValue);
        }

        if (!changed)
            return;

        linkageData = migrated;
        save();
    }

    @Override
    public Map<String, Object> getLinkageData() {
        return linkageData;
    }

    @Override
    public void save() {
        if (linkageData == null) load();
        set("linkage_data", linkageData);
        saveFile();
    }
}
