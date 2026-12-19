package dev.tubescreen.client;

import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.net.ScreenSyncPayload;
import dev.tubescreen.registry.ModBlocks;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactories;

public class TubeScreenClient implements ClientModInitializer {
    private int cleanupTicks = 0;

    @Override
    public void onInitializeClient() {
        TubeScreenConfig.load();

        BlockEntityRendererFactories.register(ModBlocks.SCREEN_BLOCK_ENTITY, ScreenBlockEntityRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(ScreenSyncPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                if (context.client().world == null) return;
                if (context.client().world.getBlockEntity(payload.controllerPos()) instanceof ScreenBlockEntity ctrl) {
                    context.client().setScreen(new TubeScreenGui(ctrl.getPos()));
                }
            });
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (++cleanupTicks >= 40) {
                cleanupTicks = 0;
                VideoPlayerManager.tickCleanup();
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> VideoPlayerManager.shutdownAll());
    }
}
