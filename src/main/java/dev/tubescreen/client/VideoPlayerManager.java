package dev.tubescreen.client;

import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.net.ScreenActionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Управляет всеми активными видеопотоками на клиенте, синхронизирует громкость по расстоянию
 * и автоматически освобождает ffmpeg/текстуры при выходе или закрытии экрана.
 */
public final class VideoPlayerManager {
    private static final Map<BlockPos, VideoStreamSession> SESSIONS = new HashMap<>();

    private VideoPlayerManager() {}

    public static VideoStreamSession getOrUpdate(ScreenBlockEntity be) {
        BlockPos pos = be.getPos();
        String url = be.getUrl();
        if (url == null || url.isBlank()) {
            stop(pos);
            return null;
        }

        VideoStreamSession existing = SESSIONS.get(pos);
        if (be.isPaused()) {
            if (existing != null) {
                existing.setEffectiveVolume(0f);
                existing.touch();
            }
            return existing;
        }

        if (existing == null || !existing.matchesUrl(url) || existing.getSeekVersion() != be.getSeekVersion()) {
            if (existing != null) existing.close();
            int[] dims = computeResolution(be.getScreenWidth(), be.getScreenHeight());
            String key = Integer.toHexString(pos.hashCode()) + "_" + System.nanoTime();
            existing = new VideoStreamSession(key, url, dims[0], dims[1], be.getCurrentPositionMs(), be.getSeekVersion());
            SESSIONS.put(pos.toImmutable(), existing);
        }

        // 3D затухание громкости по расстоянию от центра мультиблок-экрана
        MinecraftClient mc = MinecraftClient.getInstance();
        float effVol = 0f;
        if (!be.isMuted() && mc.player != null) {
            double cx = pos.getX() + be.getScreenWidth() * 0.5;
            double cy = pos.getY() + be.getScreenHeight() * 0.5;
            double cz = pos.getZ() + 0.5;
            double dist = Math.sqrt(mc.player.squaredDistanceTo(cx, cy, cz));
            float factor = (float) Math.max(0.0, 1.0 - (dist / Math.max(4.0, be.getAudioRadius())));
            effVol = be.getVolume() * factor * factor;
        }
        existing.setEffectiveVolume(effVol);
        existing.uploadPendingFrame();

        // Если yt-dlp узнал реальную длительность — один раз отправим её на сервер
        if (existing.getDurationMs() > 0L && be.getDurationMs() <= 0L) {
            ClientPlayNetworking.send(ScreenActionPayload.num(pos, ScreenActionPayload.Action.SYNC_DURATION, existing.getDurationMs()));
        }
        return existing;
    }

    public static VideoStreamSession peek(BlockPos pos) {
        return SESSIONS.get(pos);
    }

    public static void stop(BlockPos pos) {
        VideoStreamSession old = SESSIONS.remove(pos);
        if (old != null) old.close();
    }

    public static void tickCleanup() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<BlockPos, VideoStreamSession>> it = SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, VideoStreamSession> e = it.next();
            if (e.getValue().isStale(now)) {
                e.getValue().close();
                it.remove();
            }
        }
    }

    public static void shutdownAll() {
        for (VideoStreamSession s : SESSIONS.values()) {
            s.close();
        }
        SESSIONS.clear();
    }

    private static int[] computeResolution(int blocksW, int blocksH) {
        int maxW = TubeScreenConfig.maxVideoWidth;
        int maxH = TubeScreenConfig.maxVideoHeight;
        double aspect = Math.max(0.25, Math.min(4.0, (double) blocksW / Math.max(1, blocksH)));
        int w = maxW;
        int h = (int) Math.round(w / aspect);
        if (h > maxH) {
            h = maxH;
            w = (int) Math.round(h * aspect);
        }
        w = Math.max(64, (w / 2) * 2);
        h = Math.max(64, (h / 2) * 2);
        return new int[]{w, h};
    }
}
