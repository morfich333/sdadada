package dev.tubescreen;

import dev.tubescreen.block.ScreenBlock;
import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.net.ScreenActionPayload;
import dev.tubescreen.net.ScreenSyncPayload;
import dev.tubescreen.registry.ModBlocks;
import dev.tubescreen.registry.ModItemGroups;
import dev.tubescreen.registry.ModItems;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TubeScreenMod implements ModInitializer {
    public static final String MOD_ID = "tubescreen";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ModBlocks.register();
        ModItems.register();
        ModItemGroups.register();

        // Регистрация сетевых пакетов (Fabric 1.21.1 CustomPayload)
        PayloadTypeRegistry.playC2S().register(ScreenActionPayload.ID, ScreenActionPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ScreenSyncPayload.ID, ScreenSyncPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ScreenActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> handleScreenAction(player, payload));
        });

        LOGGER.info("TubeScreen initialized!");
    }

    private void handleScreenAction(ServerPlayerEntity player, ScreenActionPayload payload) {
        ServerWorld world = player.getServerWorld();
        BlockPos pos = payload.pos();
        if (!world.isChunkLoaded(pos)) return;
        // Разрешаем управлять пультом до 96 блоков, рукой — до 16
        if (player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 96.0 * 96.0) return;

        BlockEntity raw = world.getBlockEntity(pos);
        if (!(raw instanceof ScreenBlockEntity clicked)) return;

        BlockPos controllerPos = clicked.getControllerPos();
        BlockEntity ctrlRaw = world.getBlockEntity(controllerPos);
        if (!(ctrlRaw instanceof ScreenBlockEntity controller)) return;

        switch (payload.action()) {
            case SET_URL -> controller.setUrlAndPlay(payload.text());
            case TOGGLE_PLAY -> controller.togglePaused();
            case RESTART -> controller.seekTo(0L);
            case SEEK -> controller.seekTo(payload.longValue());
            case SET_VOLUME -> controller.setVolume(payload.floatValue());
            case SET_AUDIO_RADIUS -> controller.setAudioRadius((int) payload.floatValue());
            case CYCLE_ASPECT -> controller.cycleAspectMode();
            case TOGGLE_LOOP -> controller.toggleLoop();
            case TOGGLE_EMISSIVE -> controller.toggleEmissive();
            case TOGGLE_MUTE -> controller.toggleMuted();
            case ADD_QUEUE -> controller.addToQueue(payload.text());
            case REMOVE_QUEUE -> controller.removeFromQueue((int) payload.longValue());
            case NEXT_QUEUE -> controller.playNextInQueue();
            case PREV_QUEUE -> controller.playPrevInQueue();
            case CLEAR_VIDEO -> controller.clearVideo();
            case SYNC_DURATION -> {
                if (payload.longValue() > 0L) {
                    controller.setDurationMs(payload.longValue());
                }
            }
            default -> {}
        }

        // Обновляем свет вокруг экрана, если менялась яркость
        if (payload.action() == ScreenActionPayload.Action.TOGGLE_EMISSIVE && world.getBlockState(controllerPos).getBlock() instanceof ScreenBlock) {
            ScreenBlock.syncLightLevel(world, controllerPos);
        }
    }
}
