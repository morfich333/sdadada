package dev.tubescreen.registry;

import dev.tubescreen.TubeScreenMod;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public final class ModItemGroups {
    public static final ItemGroup TUBESCREEN_GROUP = Registry.register(
            Registries.ITEM_GROUP,
            Identifier.of(TubeScreenMod.MOD_ID, "main"),
            FabricItemGroup.builder()
                    .displayName(Text.translatable("itemGroup.tubescreen.main"))
                    .icon(() -> new ItemStack(ModItems.SCREEN_BLOCK_ITEM))
                    .entries((context, entries) -> {
                        entries.add(ModItems.SCREEN_BLOCK_ITEM);
                        entries.add(ModItems.SCREEN_REMOTE);
                    })
                    .build()
    );

    private ModItemGroups() {}

    public static void register() {
        // Триггерит статическую инициализацию
    }
}
