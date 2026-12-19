package dev.tubescreen.net;

import dev.tubescreen.TubeScreenMod;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public record ScreenActionPayload(
        BlockPos pos,
        Action action,
        String text,
        long longValue,
        float floatValue
) implements CustomPayload {
    public enum Action {
        SET_URL,
        TOGGLE_PLAY,
        RESTART,
        SEEK,
        SET_VOLUME,
        SET_AUDIO_RADIUS,
        CYCLE_ASPECT,
        TOGGLE_LOOP,
        TOGGLE_EMISSIVE,
        TOGGLE_MUTE,
        ADD_QUEUE,
        REMOVE_QUEUE,
        NEXT_QUEUE,
        PREV_QUEUE,
        CLEAR_VIDEO,
        SYNC_DURATION
    }

    public static final Id<ScreenActionPayload> ID = new Id<>(Identifier.of(TubeScreenMod.MOD_ID, "screen_action"));

    public static final PacketCodec<RegistryByteBuf, ScreenActionPayload> CODEC = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, ScreenActionPayload::pos,
            PacketCodecs.VAR_INT.xmap(i -> Action.values()[Math.max(0, Math.min(Action.values().length - 1, i))], Enum::ordinal), ScreenActionPayload::action,
            PacketCodecs.string(1024), ScreenActionPayload::text,
            PacketCodecs.VAR_LONG, ScreenActionPayload::longValue,
            PacketCodecs.FLOAT, ScreenActionPayload::floatValue,
            ScreenActionPayload::new
    );

    public static ScreenActionPayload of(BlockPos pos, Action action) {
        return new ScreenActionPayload(pos, action, "", 0L, 0f);
    }

    public static ScreenActionPayload text(BlockPos pos, Action action, String text) {
        return new ScreenActionPayload(pos, action, text == null ? "" : text, 0L, 0f);
    }

    public static ScreenActionPayload num(BlockPos pos, Action action, long value) {
        return new ScreenActionPayload(pos, action, "", value, 0f);
    }

    public static ScreenActionPayload flt(BlockPos pos, Action action, float value) {
        return new ScreenActionPayload(pos, action, "", 0L, value);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
