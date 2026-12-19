package dev.tubescreen.net;

import dev.tubescreen.TubeScreenMod;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Пакет для открытия GUI экрана на клиенте (например, с пульта ДУ или при ПКМ).
 */
public record ScreenSyncPayload(BlockPos controllerPos) implements CustomPayload {
    public static final Id<ScreenSyncPayload> ID = new Id<>(Identifier.of(TubeScreenMod.MOD_ID, "open_screen_gui"));
    public static final PacketCodec<RegistryByteBuf, ScreenSyncPayload> CODEC = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, ScreenSyncPayload::controllerPos,
            ScreenSyncPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
