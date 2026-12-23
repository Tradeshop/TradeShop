package org.shanerx.tradeshop.data.storage;

import be.seeseemelk.mockbukkit.WorldMock;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.junit.jupiter.api.Test;
import org.shanerx.tradeshop.data.storage.Json.JsonLinkageData;
import org.shanerx.tradeshop.data.storage.Json.JsonShopData;
import org.shanerx.tradeshop.harness.MockBukkitEnvironment;
import org.shanerx.tradeshop.harness.ShopScenario;
import org.shanerx.tradeshop.item.ShopItemSide;
import org.shanerx.tradeshop.item.ShopItemStack;
import org.shanerx.tradeshop.shop.Shop;
import org.shanerx.tradeshop.shoplocation.ShopLocation;
import org.shanerx.tradeshop.utils.objects.ObjectHolder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A server that ran 2.6.1 and is upgraded to this build keeps its shops.
 *
 * <h2>The defects</h2>
 * <ul>
 *   <li>2.6.1 kept a location's coordinates as doubles, so every key it wrote reads
 *       {@code l::world::0.0::65.0::0.0}. Lookups here go by
 *       {@code l::world::0::65::0}, nothing converted the old keys, and parsing one
 *       unboxed a null in {@code ShopLocation.deserialize}. Shops, chest links and
 *       player shop lists all used that form.</li>
 *   <li>2.6.1 wrote shops with Gson straight from their fields: the location's world
 *       is under {@code worldName}, each item is under {@code itemStack} as a
 *       {@code ==}-typed map, and every setting holder is under {@code value}. None
 *       of the three was read.</li>
 *   <li>The old migration loop moved any key containing "l_" and then removed it,
 *       which for a key already in the current form deleted the shop. Any world
 *       whose name holds "l_" lost all of its shops on load.</li>
 * </ul>
 *
 * <p>The 2.6.1 fixture is written in the form 2.6.1's Gson setup produces
 * ({@code serializeNulls}, the ConfigurationSerializableAdapter for items). Its
 * items carry no metadata: MockBukkit registers its item meta under its own class
 * name rather than Bukkit's {@code ItemMeta} alias, so a 2.6.1 meta map cannot be
 * revived here. On a server it is revived by the same adapter that wrote it.
 */
class LegacyDataUpgradeTest extends ShopScenario {

    private static final UUID OWNER = UUID.fromString("48cfef7e-2e91-4a74-9470-0e4a14feabd4");

    @Test
    void aShopSavedBy261StillLoadsAfterTheUpgrade() throws IOException {
        placeChestAndSignIn(addWorld("legacyshop"));
        Path chunkFile = chunkFile("legacyshop");
        copyFixture("/legacy/shop-2.6.1.json", chunkFile, "legacyshop");

        Shop stored = new DataStorage(DataType.FLATFILE)
                .loadShopFromSign(new ShopLocation(worldNamed("legacyshop"), 0, 65, 0));

        assertNotNull(stored, "a shop 2.6.1 saved must still be found after the upgrade. Its key is "
                + "l::legacyshop::0.0::65.0::0.0 on disk, and every lookup asks for l::legacyshop::0::65::0");
        assertEquals(OWNER, stored.getOwner().getUUID(), "the owner 2.6.1 saved should be read back");
        assertEquals("l::legacyshop::0::64::0", stored.getInventoryLocationAsSL().toString(),
                "the chest location is under worldName in a 2.6.1 file and must still be read");

        List<ShopItemStack> product = stored.getSideList(ShopItemSide.PRODUCT);
        assertEquals(1, product.size(), "the product 2.6.1 stored under itemStack must be read back");
        assertEquals(Material.DIAMOND, product.get(0).getItemStack().getType());

        List<ShopItemStack> cost = stored.getSideList(ShopItemSide.COST);
        assertEquals(1, cost.size(), "and the cost side the same way");
        assertEquals(Material.EMERALD, cost.get(0).getItemStack().getType());
        assertEquals(2, cost.get(0).getItemStack().getAmount(), "with its amount");

        String onDisk = Files.readString(chunkFile, StandardCharsets.UTF_8);
        assertTrue(onDisk.contains("\"l::legacyshop::0::65::0\""), "the file should now hold the current key");
        assertFalse(onDisk.contains("0.0::65.0::0.0"), "and no longer the 2.6.1 one");
    }

    @Test
    void aShopInAWorldWhoseNameHoldsLUnderscoreIsNotDeletedOnLoad() throws IOException {
        placeChestAndSignIn(addWorld("hell_world"));
        Path chunkFile = chunkFile("hell_world");
        // Today's on-disk form, the same fixture ShopUsersSurviveStorageTest loads, in a world named hell_world.
        copyFixture("/legacy/shop-with-shared-users.json", chunkFile, "hell_world");

        Shop stored = new DataStorage(DataType.FLATFILE)
                .loadShopFromSign(new ShopLocation(worldNamed("hell_world"), 0, 65, 0));

        assertNotNull(stored, "a shop in a world named hell_world must load. Its key holds \"l_\", and the "
                + "old migration loop set it and then removed it - the same key - on every load");
        assertTrue(Files.readString(chunkFile, StandardCharsets.UTF_8).contains("\"l::hell_world::0::65::0\""),
                "and its entry must still be in the file");
    }

    @Test
    void aChestLinked261StillLeadsToItsShop() throws IOException {
        WorldMock world = addWorld("legacylinks");
        Path linkFile = Path.of(JsonLinkageData.getPath("legacylinks"), "chest_linkage.json");
        Files.createDirectories(linkFile.getParent());
        Files.writeString(linkFile, "{\"linkage_data\": {\"l::legacylinks::0.0::64.0::0.0\": \"l::legacylinks::0.0::65.0::0.0\"}}",
                StandardCharsets.UTF_8);

        JsonLinkageData links = new JsonLinkageData(world);
        ShopLocation linked = links.getLinkedShop(new ShopLocation(world, 0, 64, 0));

        assertNotNull(linked, "a chest 2.6.1 linked must still be linked, or isShopChest answers false and "
                + "the chest is left unprotected");
        assertEquals("l::legacylinks::0::65::0", linked.toString(), "and linked to the shop it was linked to");
        assertFalse(Files.readString(linkFile, StandardCharsets.UTF_8).contains("0.0::64.0"),
                "the file should be rewritten in the current form");
    }

    @Test
    void locationKeysFromEveryBuildReadToTheCurrentForm() {
        assertEquals("l::world::100::64::200", ShopLocation.canonicalKey("l::world::100.0::64.0::200.0"), "2.6.1 form");
        assertEquals("l::world::-3::-60::12", ShopLocation.canonicalKey("l::world::-3.0::-60.0::12.0"), "negative coordinates");
        assertEquals("l::world::100::64::200", ShopLocation.canonicalKey("l::world::100::64::200"), "current form is unchanged");
        assertEquals("l::my_world::1::2::3", ShopLocation.canonicalKey("l_my_world_1_2_3"), "underscore form, world holding _");
        assertNull(ShopLocation.canonicalKey("l::world::0::1::0.status"), "a nested path is not a location");
        assertNull(ShopLocation.canonicalKey("linkage_data"), "nor is any other key");

        WorldMock world = addWorld("keyform");
        ShopLocation fromOldKey = ShopLocation.deserialize("l::keyform::-3.0::64.0::12.0");
        assertNotNull(fromOldKey, "a 2.6.1 key must parse rather than unbox a null");
        assertEquals(world, fromOldKey.getWorld());
        assertEquals("l::keyform::-3::64::12", fromOldKey.toString());
    }

    @Test
    void anUnderscoreKeyWhoseWorldWasWrittenWithADashReadsToTheLoadedWorld() {
        addWorld("old_nether");
        addWorld("real-dash");

        assertEquals("l::old_nether::1::2::3", ShopLocation.canonicalKey("l_old-nether_1_2_3"),
                "older builds wrote a world's _ as -; the key must name the loaded world old_nether, "
                        + "or no lookup finds the shop");
        assertEquals("l::real-dash::1::2::3", ShopLocation.canonicalKey("l_real-dash_1_2_3"),
                "a world that really is named with - keeps its name");
        assertEquals("l::not-loaded::1::2::3", ShopLocation.canonicalKey("l_not-loaded_1_2_3"),
                "and a name with no loaded world is kept as written");
    }

    @Test
    void aSettingSavedBy261KeepsItsValue() {
        assertEquals(Boolean.TRUE, ObjectHolder.deserialize(Collections.singletonMap("value", true)).getObject(),
                "2.6.1 wrote setting holders as {\"value\": ...}");
        assertEquals(Boolean.TRUE, ObjectHolder.deserialize(Collections.singletonMap("obj", true)).getObject(),
                "and this build writes {\"obj\": ...}");
    }

    private WorldMock addWorld(String name) {
        return MockBukkitEnvironment.server().addSimpleWorld(name);
    }

    private WorldMock worldNamed(String name) {
        return (WorldMock) MockBukkitEnvironment.server().getWorld(name);
    }

    private static void placeChestAndSignIn(WorldMock world) {
        Block chest = world.getBlockAt(0, 64, 0);
        chest.setType(Material.CHEST);
        Block sign = world.getBlockAt(0, 65, 0);
        sign.setType(Material.OAK_SIGN);
    }

    private static Path chunkFile(String world) {
        return Path.of(JsonShopData.getPath(world), "c;;" + world + ";;0;;0.json");
    }

    private void copyFixture(String resource, Path target, String world) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream fixture = getClass().getResourceAsStream(resource)) {
            assertNotNull(fixture, "the fixture " + resource + " should be on the test classpath");
            String content = new String(fixture.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("sharedshop", world);
            Files.writeString(target, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        }
    }
}
