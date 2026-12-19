package dev.tubescreen.client;

import dev.tubescreen.TubeScreenMod;
import dev.tubescreen.util.ScreenUrlParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Сессия воспроизведения видео через локальный ffmpeg (+ yt-dlp для YouTube ссылок).
 * Потокобезопасно отдаёт кадры в NativeImageBackedTexture и звук в OpenAL/Java Sound с затуханием по дистанции.
 */
public class VideoStreamSession {
    public enum Status {
        IDLE,
        RESOLVING,
        PLAYING,
        PAUSED,
        TOOLS_MISSING,
        ERROR
    }

    private final String sourceUrl;
    private final int frameWidth;
    private final int frameHeight;
    private final Identifier textureId;
    private NativeImageBackedTexture texture;

    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicReference<int[]> pendingFrame = new AtomicReference<>(null);
    private volatile Status status = Status.RESOLVING;
    private volatile String title = "";
    private volatile String statusMessage = "Подготовка потока...";
    private volatile long durationMs = 0L;
    private volatile float effectiveVolume = 0.8f;
    private volatile long lastTouchedMs = System.currentTimeMillis();
    private final long startedAtPositionMs;
    private final int seekVersion;
    private volatile boolean paused = false;

    private Process videoProcess;
    private Process audioProcess;
    private Thread workerThread;
    private Thread videoReaderThread;
    private Thread audioReaderThread;
    private volatile boolean hasVideoFrame = false;

    public VideoStreamSession(String idKey, String sourceUrl, int width, int height, long startPosMs, int seekVersion) {
        this.sourceUrl = sourceUrl;
        this.frameWidth = width;
        this.frameHeight = height;
        this.startedAtPositionMs = startPosMs;
        this.seekVersion = seekVersion;
        this.textureId = Identifier.of(TubeScreenMod.MOD_ID, "video_tex_" + idKey);
        this.title = ScreenUrlParser.shortLabel(sourceUrl);

        NativeImage img = new NativeImage(width, height, false);
        img.fillRect(0, 0, width, height, 0xFF0F0F0F);
        this.texture = new NativeImageBackedTexture(img);
        MinecraftClient.getInstance().getTextureManager().registerTexture(this.textureId, this.texture);

        startAsync(startPosMs);
    }

    private void startAsync(long startPosMs) {
        workerThread = new Thread(() -> {
            try {
                if (!isToolAvailable(TubeScreenConfig.ffmpegPath, "-version")) {
                    status = Status.TOOLS_MISSING;
                    statusMessage = "Не найден ffmpeg (установите ffmpeg или укажите путь в config/tubescreen.properties)";
                    return;
                }

                String streamUrl = sourceUrl;
                if (ScreenUrlParser.isYouTubeUrl(sourceUrl)) {
                    if (!isToolAvailable(TubeScreenConfig.ytDlpPath, "--version")) {
                        status = Status.TOOLS_MISSING;
                        statusMessage = "Для YouTube нужен yt-dlp + ffmpeg";
                        return;
                    }
                    statusMessage = "Получение информации о видео...";
                    String fetchedTitle = runSingleLine(TubeScreenConfig.ytDlpPath, "--no-playlist", "--print", "title", sourceUrl);
                    if (fetchedTitle != null && !fetchedTitle.isBlank()) {
                        title = fetchedTitle.trim();
                    }
                    String durStr = runSingleLine(TubeScreenConfig.ytDlpPath, "--no-playlist", "--print", "duration", sourceUrl);
                    if (durStr != null && !durStr.isBlank()) {
                        try {
                            durationMs = (long) (Double.parseDouble(durStr.trim()) * 1000.0);
                        } catch (NumberFormatException ignored) {}
                    }
                    statusMessage = "Получение потока YouTube...";
                    String resolved = runSingleLine(
                            TubeScreenConfig.ytDlpPath,
                            "--no-playlist",
                            "-f", "best[height<=480][ext=mp4]/best[height<=480]/best",
                            "-g",
                            sourceUrl
                    );
                    if (resolved == null || resolved.isBlank()) {
                        status = Status.ERROR;
                        statusMessage = "yt-dlp не вернул поток (проверьте ссылку)";
                        return;
                    }
                    streamUrl = resolved.trim();
                }

                if (closed.get() || paused) return;
                launchDecoders(streamUrl, startPosMs);
            } catch (Exception e) {
                if (!closed.get()) {
                    status = Status.ERROR;
                    statusMessage = "Ошибка: " + e.getMessage();
                    TubeScreenMod.LOGGER.warn("VideoStreamSession failed for {}", sourceUrl, e);
                }
            }
        }, "TubeScreen-Resolver");
        workerThread.setDaemon(true);
        workerThread.start();
    }

    private void launchDecoders(String streamUrl, long startPosMs) throws IOException {
        String seekSec = String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.0, startPosMs / 1000.0));
        int fps = TubeScreenConfig.targetFps;

        List<String> vCmd = new ArrayList<>();
        vCmd.add(TubeScreenConfig.ffmpegPath);
        vCmd.add("-loglevel");
        vCmd.add("error");
        if (startPosMs > 500L) {
            vCmd.add("-ss");
            vCmd.add(seekSec);
        }
        vCmd.add("-re");
        vCmd.add("-i");
        vCmd.add(streamUrl);
        vCmd.add("-an");
        vCmd.add("-vf");
        vCmd.add("scale=" + frameWidth + ":" + frameHeight + ":force_original_aspect_ratio=decrease,pad=" + frameWidth + ":" + frameHeight + ":(ow-iw)/2:(oh-ih)/2:color=black");
        vCmd.add("-r");
        vCmd.add(String.valueOf(fps));
        vCmd.add("-f");
        vCmd.add("rawvideo");
        vCmd.add("-pix_fmt");
        vCmd.add("rgba");
        vCmd.add("pipe:1");

        videoProcess = new ProcessBuilder(vCmd).start();
        status = Status.PLAYING;
        statusMessage = "Воспроизведение";

        videoReaderThread = new Thread(() -> readVideoFrames(videoProcess.getInputStream()), "TubeScreen-Video");
        videoReaderThread.setDaemon(true);
        videoReaderThread.start();

        // Аудиопоток (44.1 кГц стерео PCM) с живым затуханием по расстоянию
        List<String> aCmd = new ArrayList<>();
        aCmd.add(TubeScreenConfig.ffmpegPath);
        aCmd.add("-loglevel");
        aCmd.add("error");
        if (startPosMs > 500L) {
            aCmd.add("-ss");
            aCmd.add(seekSec);
        }
        aCmd.add("-i");
        aCmd.add(streamUrl);
        aCmd.add("-vn");
        aCmd.add("-f");
        aCmd.add("s16le");
        aCmd.add("-ac");
        aCmd.add("2");
        aCmd.add("-ar");
        aCmd.add("44100");
        aCmd.add("pipe:1");

        audioProcess = new ProcessBuilder(aCmd).start();
        audioReaderThread = new Thread(() -> readAudioPcm(audioProcess.getInputStream()), "TubeScreen-Audio");
        audioReaderThread.setDaemon(true);
        audioReaderThread.start();
    }

    private void readVideoFrames(InputStream in) {
        int byteCount = frameWidth * frameHeight * 4;
        byte[] raw = new byte[byteCount];
        try {
            while (!closed.get()) {
                readFully(in, raw);
                int[] abgr = new int[frameWidth * frameHeight];
                for (int i = 0, p = 0; i < abgr.length; i++, p += 4) {
                    int r = raw[p] & 0xFF;
                    int g = raw[p + 1] & 0xFF;
                    int b = raw[p + 2] & 0xFF;
                    int a = raw[p + 3] & 0xFF;
                    // NativeImage использует порядок ABGR
                    abgr[i] = (a << 24) | (b << 16) | (g << 8) | r;
                }
                pendingFrame.set(abgr);
                hasVideoFrame = true;
            }
        } catch (EOFException ignored) {
            if (!closed.get()) {
                status = Status.IDLE;
                statusMessage = "Видео завершено";
            }
        } catch (IOException ignored) {
            // Нормальное закрытие при остановке/перемотке
        }
    }

    private void readAudioPcm(InputStream in) {
        AudioFormat fmt = new AudioFormat(44100f, 16, 2, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, fmt);
        SourceDataLine line = null;
        try {
            if (!AudioSystem.isLineSupported(info)) return;
            line = (SourceDataLine) AudioSystem.getLine(info);
            line.open(fmt, 16384);
            line.start();
            byte[] buf = new byte[4096];
            int n;
            while (!closed.get() && (n = in.read(buf)) != -1) {
                float vol = effectiveVolume;
                if (vol < 0.99f) {
                    for (int i = 0; i + 1 < n; i += 2) {
                        short sample = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                        int scaled = (int) (sample * vol);
                        scaled = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, scaled));
                        buf[i] = (byte) (scaled & 0xFF);
                        buf[i + 1] = (byte) ((scaled >> 8) & 0xFF);
                    }
                }
                line.write(buf, 0, n);
            }
        } catch (Exception ignored) {
        } finally {
            if (line != null) {
                try {
                    line.stop();
                    line.close();
                } catch (Exception ignored) {}
            }
        }
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException();
            off += n;
        }
    }

    private static boolean isToolAvailable(String exe, String flag) {
        try {
            Process p = new ProcessBuilder(exe, flag).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static String runSingleLine(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line = br.readLine();
                p.waitFor();
                return line;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Вызывается на render thread каждый кадр, загружает последний декодированный кадр в OpenGL-текстуру.
     */
    public void uploadPendingFrame() {
        lastTouchedMs = System.currentTimeMillis();
        int[] frame = pendingFrame.getAndSet(null);
        if (frame == null || texture == null || closed.get()) return;
        NativeImage img = texture.getImage();
        if (img == null) return;
        for (int y = 0; y < frameHeight; y++) {
            int row = y * frameWidth;
            for (int x = 0; x < frameWidth; x++) {
                img.setColor(x, y, frame[row + x]);
            }
        }
        texture.upload();
    }

    public void setEffectiveVolume(float vol) {
        this.effectiveVolume = Math.max(0f, Math.min(1f, vol));
    }

    public void touch() {
        this.lastTouchedMs = System.currentTimeMillis();
    }

    public boolean isStale(long nowMs) {
        return nowMs - lastTouchedMs > 3500L;
    }

    public boolean matchesUrl(String url) {
        return this.sourceUrl.equals(url);
    }

    public boolean hasVideoFrame() {
        return hasVideoFrame;
    }

    public Identifier getTextureId() {
        return textureId;
    }

    public int getFrameWidth() {
        return frameWidth;
    }

    public int getFrameHeight() {
        return frameHeight;
    }

    public Status getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public long getStartedAtPositionMs() {
        return startedAtPositionMs;
    }

    public int getSeekVersion() {
        return seekVersion;
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (videoProcess != null) videoProcess.destroyForcibly();
        if (audioProcess != null) audioProcess.destroyForcibly();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && texture != null) {
            Identifier id = textureId;
            NativeImageBackedTexture tex = texture;
            texture = null;
            mc.execute(() -> {
                mc.getTextureManager().destroyTexture(id);
                tex.close();
            });
        }
    }
}
