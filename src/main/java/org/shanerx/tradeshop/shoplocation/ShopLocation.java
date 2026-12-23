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

package org.shanerx.tradeshop.shoplocation;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

public class ShopLocation {

    private static final String DIV = "::";
    final private String div = DIV;
    private final String worldName;
    private final int x, y, z;
    private transient World world;

    public ShopLocation(World w, double x, double y, double z) {
        this.world = w;
        this.worldName = w.getName();
        this.x = (int) x;
        this.y = (int) y;
        this.z = (int) z;
    }

    public ShopLocation(World w, int x, int y, int z) {
        this.world = w;
        this.worldName = w.getName();
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public ShopLocation(Location loc) {
        this.world = loc.getWorld();
        this.worldName = loc.getWorld().getName();
        this.x = loc.getBlockX();
        this.y = loc.getBlockY();
        this.z = loc.getBlockZ();
    }

    /**
     * Reads a location key such as {@code l::world::0::65::0} back into a location.
     *
     * <p>Coordinates are read as numbers and floored to the block, not as integers.
     * 2.6.1 kept its coordinates as doubles and wrote every key, chest link and
     * player shop list in that form - {@code l::world::100.0::64.0::200.0}. The old
     * body here read them with {@code ObjectHolder.asInteger}, which answers null for
     * the String "100.0" ({@code Integer.parseInt} rejects it and {@code isInteger}
     * only looks at Integer and Double objects), and the null was then unboxed into
     * the int constructor. Every location a 2.6.1 server had written threw a
     * NullPointerException here.
     *
     * @return the location, or null when the string is not a location key
     * @throws IllegalWorldException when the key names a world that is not loaded
     */
    public static ShopLocation deserialize(String loc) {
        String[] parts = parseKey(loc);
        if (parts == null)
            return null;

        int x = Integer.parseInt(parts[1]), y = Integer.parseInt(parts[2]), z = Integer.parseInt(parts[3]);

        World world = Bukkit.getWorld(parts[0]);
        if (world == null)
            world = Bukkit.getWorld(parts[0].replace("-", "_"));
        if (world == null) {
            throw new IllegalWorldException("Cannot find world " + parts[0], new WorldlessLocation(x, y, z));
            // Not to maintainer: do NOT remove this artificial error, it is supposed to be caught elsewhere
            // (Temporary fix for metadata world renaming bug until metadata is removed entirely)
        }

        return new ShopLocation(world, x, y, z);
    }

    /**
     * The key this build writes for a stored location key, whichever build wrote it.
     *
     * <p>Answers {@code l::world::100::64::200} for the 2.6.1 form
     * {@code l::world::100.0::64.0::200.0}, for the older underscore form
     * {@code l_world_100_64_200}, and for the current form itself. It needs no loaded
     * world, so stored data can be migrated before - or without - the world it
     * names being loaded.
     *
     * @return the current form of the key, or null when the string is not a location key
     */
    public static String canonicalKey(String key) {
        String[] parts = parseKey(key);
        return parts == null ? null : "l" + DIV + parts[0] + DIV + parts[1] + DIV + parts[2] + DIV + parts[3];
    }

    /**
     * Splits a location key into the world name and three block coordinates.
     *
     * <p>The coordinates are the last three fields and the world name is everything
     * between the leading "l" and them, so a world whose name holds the separator -
     * {@code my_world} in the underscore form - still splits correctly.
     *
     * @return {world, x, y, z} with the coordinates as whole block numbers, or null
     */
    private static String[] parseKey(String key) {
        if (key == null || !key.startsWith("l"))
            return null;

        String separator = key.contains(DIV) ? DIV : "_";
        String[] fields = key.split(Pattern.quote(separator), -1);
        if (fields.length < 5 || !fields[0].equals("l"))
            return null;

        String world = loadedWorldName(String.join(separator, Arrays.copyOfRange(fields, 1, fields.length - 3)));
        if (world.isEmpty())
            return null;

        try {
            return new String[]{world,
                    blockCoordinate(fields[fields.length - 3]),
                    blockCoordinate(fields[fields.length - 2]),
                    blockCoordinate(fields[fields.length - 1])};
        } catch (NumberFormatException notALocation) {
            return null;
        }
    }

    /**
     * The name of the loaded world a stored name stands for.
     *
     * <p>Older builds wrote a world's "_" as "-" (the underscore was their key
     * separator), which is why {@link #deserialize(String)} falls back to
     * {@code replace("-", "_")}. Keeping the stored spelling here would turn
     * {@code l_world-nether_1_2_3} into {@code l::world-nether::1::2::3}, which no
     * lookup asks for. So the "-" spelling is swapped for "_" when only the swapped
     * name is a loaded world, as the old migration did; a world that really is named
     * with "-", or a name with no loaded world at all, is kept as written.
     */
    private static String loadedWorldName(String stored) {
        if (Bukkit.getServer() == null || !stored.contains("-") || Bukkit.getWorld(stored) != null)
            return stored;
        String underscored = stored.replace("-", "_");
        return Bukkit.getWorld(underscored) != null ? underscored : stored;
    }

    private static String blockCoordinate(String stored) {
        double value = Double.parseDouble(stored.trim());
        if (Double.isNaN(value) || Double.isInfinite(value))
            throw new NumberFormatException(stored);
        return String.valueOf((int) Math.floor(value));
    }

    /**
     * Reads a location stored as an object.
     *
     * <p>2.6.1 wrote this object with Gson straight from its fields, so its world is
     * under {@code worldName}; this build writes {@code world}. Both are read, so a
     * shop saved by 2.6.1 still finds its sign and its chest.
     *
     * @return the location, or null when the map is null or is not a location
     */
    public static ShopLocation deserialize(Map<String, Object> loc) {
        if (loc != null && !loc.containsKey("world") && loc.containsKey("worldName")) {
            loc = new HashMap<>(loc);
            loc.put("world", loc.get("worldName"));
        }

        if (loc != null && loc.containsKey("world") && loc.get("world") != null && loc.containsKey("x") && loc.containsKey("y") && loc.containsKey("z")) {
            World world = Bukkit.getWorld(loc.get("world").toString());
            if (world == null)
                world = Bukkit.getWorld(loc.get("world").toString().replace("-", "_"));
            if (world == null) {
                throw new IllegalWorldException("Cannot find world " + loc.get("world"), new WorldlessLocation(Double.parseDouble(loc.get("x").toString()), Double.parseDouble(loc.get("y").toString()), Double.parseDouble(loc.get("z").toString())));
                // Not to maintainer: do NOT remove this artificial error, it is supposed to be caught elsewhere
                // (Temporary fix for metadata world renaming bug until metadata is removed entirely)
            }

            return new ShopLocation(world, Double.parseDouble(loc.get("x").toString()), Double.parseDouble(loc.get("y").toString()), Double.parseDouble(loc.get("z").toString()));
        }

        return null;
    }

    public Map<String, Object> serialize() {
        Map<String, Object> map = new HashMap<>();
        map.put("world", worldName);
        map.put("x", x);
        map.put("y", y);
        map.put("z", z);
        map.put("div", div);

        return map;
    }

    public World getWorld() {
        return world;
    }

    public String getWorldName() {
        return worldName;
    }

    public void stringToWorld() {
        if (worldName != null && world == null) {
            world = Bukkit.getWorld(worldName);
        }
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public Chunk getChunk() {
        return getLocation().getChunk();
    }

    public Location getLocation() {
        return new Location(world, x, y, z);
    }

    @Override
    public String toString() {
        return toString(true);
    }

    public String toString(boolean includeWorld) {
        return "l" + div + (includeWorld ? worldName + div : "") + x + div + y + div + z;
    }
}