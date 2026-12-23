package org.shanerx.tradeshop;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.shanerx.tradeshop.data.storage.DataStorage;
import org.shanerx.tradeshop.data.storage.DataType;
import org.shanerx.tradeshop.harness.ShopScenario;
import org.shanerx.tradeshop.item.ShopItemSide;
import org.shanerx.tradeshop.shop.Shop;
import org.shanerx.tradeshop.shop.ShopType;
import org.shanerx.tradeshop.shoplocation.ShopLocation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Shops without a chest: every iTrade shop, and any shop whose chest is gone.
 *
 * <ul>
 *   <li>{@code Utils.createShop} called {@code ShopChest.isShopChest(chest)} before
 *       checking for iTrade, with {@code chest} null when nothing is next to the
 *       sign, so writing an iTrade sign threw.</li>
 *   <li>{@code Shop.serialize} called {@code chestLoc.serialize()}, and chestLoc is
 *       null for every iTrade shop, so none could be saved.</li>
 *   <li>{@code Shop.deserialize} built the shop through a constructor that ran
 *       {@code fixAfterLoad()} before the stored chest location was read. With no
 *       container next to the sign {@code findShopChest} answered null and the load
 *       threw.</li>
 * </ul>
 */
class ITradeAndReloadTest extends ShopScenario {

    @Test
    void anITradeShopWithNothingNextToItIsCreatedSavedAndReadBack() {
        chestBlock.setType(Material.AIR);

        createShop(ShopType.ITRADE, "1 DIAMOND", "1 EMERALD");

        ShopLocation where = new ShopLocation(signBlock.getLocation());
        Shop created = Shop.loadShop(where);
        assertNotNull(created, "writing an iTrade sign with no chest beside it should create a shop");
        assertEquals(ShopType.ITRADE, created.getShopType());
        assertNull(created.getInventoryLocation(), "an iTrade shop has no storage");
        assertNull(created.getChestAsSC(), "and asking for its chest answers null rather than throwing");

        Shop reloaded = new DataStorage(DataType.FLATFILE).loadShopFromSign(where);
        assertNotNull(reloaded, "and it should have been saved, which needs serialize() to cope with no chest");
        assertEquals(ShopType.ITRADE, reloaded.getShopType());
        assertFalse(reloaded.getSideList(ShopItemSide.PRODUCT).isEmpty(), "with its product");
    }

    @Test
    void aShopWhoseChestIsGoneStillLoads() {
        createShop("1 DIAMOND", "1 EMERALD");
        ShopLocation where = new ShopLocation(signBlock.getLocation());
        assertNotNull(Shop.loadShop(where), "precondition: the shop was created");

        // Gone without a break event, as when the world was edited while the server was down.
        chestBlock.setType(Material.AIR);

        Shop reloaded = new DataStorage(DataType.FLATFILE).loadShopFromSign(where);
        assertNotNull(reloaded, "a shop whose chest is missing must still load, so its owner can see and fix it");
        assertEquals(owner.getUniqueId(), reloaded.getOwner().getUUID());
    }
}
