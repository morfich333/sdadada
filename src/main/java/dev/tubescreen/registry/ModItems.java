package dev.tubescreen.registry;

import dev.tubescreen.TubeScreenMod;
import dev.tubescreen.item.ScreenRemoteItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModItems {
    public static final Item SCREEN_BLOCK_ITEM = Registry.register(
            Registries.ITEM,
            Identifier.of(TubeScreenMod.MOD_ID, "screen_block"),
            new BlockItem(ModBlocks.SCREEN_BLOCK, new Item.Settings())
    );

    public static final Item SCREEN_REMOTE = Registry.register(
            Registries.ITEM,
            Identifier.of(TubeScreenMod.MOD_ID, "screen_remote"),
            new ScreenRemoteItem(new Item.Settings().maxCount(1))
    );

    private ModItems() {}

    public static void register() {
        // Триггерит статическую инициализацию
    }
}
