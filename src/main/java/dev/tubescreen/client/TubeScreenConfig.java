package dev.tubescreen.client;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Простой конфиг config/tubescreen.properties для путей к ffmpeg/yt-dlp и лимита FPS/разрешения.
 */
public final class TubeScreenConfig {
    public static String ffmpegPath = "ffmpeg";
    public static String ytDlpPath = "yt-dlp";
    public static int maxVideoWidth = 426;
    public static int maxVideoHeight = 240;
    public static int targetFps = 20;

    private TubeScreenConfig() {}

    public static void load() {
        Path cfg = FabricLoader.getInstance().getConfigDir().resolve("tubescreen.properties");
        Properties props = new Properties();
        if (Files.exists(cfg)) {
            try (InputStream in = Files.newInputStream(cfg)) {
                props.load(in);
                ffmpegPath = props.getProperty("ffmpegPath", ffmpegPath).trim();
                ytDlpPath = props.getProperty("ytDlpPath", ytDlpPath).trim();
                maxVideoWidth = clamp(parseInt(props.getProperty("maxVideoWidth"), maxVideoWidth), 128, 854);
                maxVideoHeight = clamp(parseInt(props.getProperty("maxVideoHeight"), maxVideoHeight), 72, 480);
                targetFps = clamp(parseInt(props.getProperty("targetFps"), targetFps), 5, 30);
            } catch (IOException ignored) {}
        } else {
            props.setProperty("ffmpegPath", ffmpegPath);
            props.setProperty("ytDlpPath", ytDlpPath);
            props.setProperty("maxVideoWidth", String.valueOf(maxVideoWidth));
            props.setProperty("maxVideoHeight", String.valueOf(maxVideoHeight));
            props.setProperty("targetFps", String.valueOf(targetFps));
            try (OutputStream out = Files.newOutputStream(cfg)) {
                props.store(out, "TubeScreen settings (for real video/YouTube playback install ffmpeg and yt-dlp)");
            } catch (IOException ignored) {}
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null) return def;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
