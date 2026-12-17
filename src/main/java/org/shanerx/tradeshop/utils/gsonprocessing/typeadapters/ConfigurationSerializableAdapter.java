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

package org.shanerx.tradeshop.utils.gsonprocessing.typeadapters;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;
import org.shanerx.tradeshop.TradeShop;
import org.shanerx.tradeshop.utils.debug.Debug;
import org.shanerx.tradeshop.utils.debug.DebugLevels;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

//Based off of ConfigurationSerializableAdapter by Schottky <https://www.spigotmc.org/members/schottky.632864/> @ https://www.spigotmc.org/threads/configurationserializable-to-json-using-gson.467776/
public class ConfigurationSerializableAdapter implements JsonSerializer<ConfigurationSerializable>, JsonDeserializer<ConfigurationSerializable> {

    private static final String LINEFEED_ESCAPE = "##**M7a5b9c0fe874g398ff**##";

    final Type objectStringMapType = new TypeToken<Map<String, Object>>() {
    }.getType();

    /**
     * Reads an ItemStack that 2.6.1 stored, from the map its JSON parses to.
     *
     * <p>2.6.1 saved shops with Gson and wrote each ItemStack through this adapter:
     * a map typed by its {@code ==} key, nested metadata typed the same way, numbers
     * as JSON doubles and line breaks escaped. The map is turned back into JSON and
     * read through this adapter again, so each of those is undone exactly as it was
     * when 2.6.1 read its own files.
     */
    public static ItemStack readItemStack(Map<String, Object> stored) {
        Gson gson = new GsonBuilder()
                .registerTypeHierarchyAdapter(ConfigurationSerializable.class, new ConfigurationSerializableAdapter())
                .create();
        return gson.fromJson(gson.toJsonTree(stored), ItemStack.class);
    }

    @Override
    public ConfigurationSerializable deserialize(
            JsonElement json,
            Type typeOfT,
            JsonDeserializationContext context)
            throws JsonParseException {
        final Map<String, Object> map = new LinkedHashMap<>();

        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
            try {
                final JsonElement value = entry.getValue();
                final String name = entry.getKey();

                if (value.isJsonObject() && value.getAsJsonObject().has(ConfigurationSerialization.SERIALIZED_TYPE_KEY)) {
                    map.put(name, this.deserialize(value, value.getClass(), context));
                } else {
                    Object val = context.deserialize(value, Object.class);

                    if (val instanceof Map) {
                        ((Map) context.deserialize(value, Object.class)).forEach((k, v) -> ((Map<Object, Object>) val).replace(k, v, loadNumber(v)));
                    }

                    map.put(name, loadNumber(val));
                }
            } catch (NullPointerException | IllegalArgumentException ex) {
                if (entry != null) {
                    TradeShop.getPlugin().getLogger().log(Level.SEVERE, "Failed to serialize json element, turn on debug for more information");
                    Debug.findDebugger().log("DeSer ConfSer Failed Entry: \n  " + entry, DebugLevels.GSON);
                }
            }
        }

        for (Map.Entry<String, Object> entry: map.entrySet()) {
            if (entry.getValue() instanceof String) {
                map.put(entry.getKey(), ((String) entry.getValue()).replace(LINEFEED_ESCAPE, "\n"));
            }
        }

        return ConfigurationSerialization.deserializeObject(map);
    }

    @Override
    public JsonElement serialize(
            ConfigurationSerializable src,
            Type typeOfSrc,
            JsonSerializationContext context) {

            final Map<String, Object> map = new LinkedHashMap<>();
            map.put(ConfigurationSerialization.SERIALIZED_TYPE_KEY, ConfigurationSerialization.getAlias(src.getClass()));

            for (Map.Entry<String, Object> entry : src.serialize().entrySet()) {
                JsonElement value = context.serialize(entry.getValue());
                if (value instanceof JsonPrimitive && ((JsonPrimitive) value).isString()) {
                    String str = value.getAsString();
                    map.put(entry.getKey(), str.replace("\n", LINEFEED_ESCAPE));
                } else {
                    map.put(entry.getKey(), value);
                }
            }

            return context.serialize(map, objectStringMapType);
    }

    private Object loadNumber(Object val) {
        return val instanceof Double && ((Double) val) % 1 == 0 ? ((Double) val).intValue() : val;
    }
}
