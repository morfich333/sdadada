package dev.tubescreen.registry;

import dev.tubescreen.TubeScreenMod;
import dev.tubescreen.block.ScreenBlock;
import dev.tubescreen.block.ScreenBlockEntity;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;

public final class ModBlocks {
    public static final Block SCREEN_BLOCK = Registry.register(
            Registries.BLOCK,
            Identifier.of(TubeScreenMod.MOD_ID, "screen_block"),
            new ScreenBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.BLACK)
                    .strength(2.0f, 6.0f)
                    .sounds(BlockSoundGroup.GLASS)
                    .luminance(state -> state.get(ScreenBlock.LIT) ? 11 : 0))
    );

    public static final BlockEntityType<ScreenBlockEntity> SCREEN_BLOCK_ENTITY = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            Identifier.of(TubeScreenMod.MOD_ID, "screen_block_entity"),
            BlockEntityType.Builder.create(ScreenBlockEntity::new, SCREEN_BLOCK).build(null)
    );

    private ModBlocks() {}

    public static void register() {
        // Триггерит статическую инициализацию
    }
}
