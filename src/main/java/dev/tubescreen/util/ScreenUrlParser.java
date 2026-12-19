package dev.tubescreen.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Утилита для разбора ссылок YouTube (watch, youtu.be, shorts, embed, live) и прямых видеоссылок.
 */
public final class ScreenUrlParser {
    private static final Pattern YT_WATCH = Pattern.compile("(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\\.be/)([A-Za-z0-9_-]{11})");
    private static final Pattern YT_ID_ONLY = Pattern.compile("^[A-Za-z0-9_-]{11}$");

    private ScreenUrlParser() {}

    public static String extractYouTubeId(String input) {
        if (input == null) return null;
        String trimmed = input.trim();
        if (trimmed.isEmpty()) return null;
        if (YT_ID_ONLY.matcher(trimmed).matches()) {
            return trimmed;
        }
        Matcher m = YT_WATCH.matcher(trimmed);
        return m.find() ? m.group(1) : null;
    }

    public static boolean isYouTubeUrl(String input) {
        return extractYouTubeId(input) != null;
    }

    public static String normalizeUrl(String input) {
        if (input == null) return "";
        String trimmed = input.trim();
        if (trimmed.isEmpty()) return "";
        String ytId = extractYouTubeId(trimmed);
        if (ytId != null) {
            return "https://www.youtube.com/watch?v=" + ytId;
        }
        return trimmed;
    }

    public static String shortLabel(String input) {
        if (input == null || input.isBlank()) return "Нет видео";
        String ytId = extractYouTubeId(input);
        if (ytId != null) {
            return "YouTube • " + ytId;
        }
        String clean = input.replaceFirst("^https?://", "").replaceFirst("^file:///", "");
        if (clean.length() > 36) {
            return clean.substring(0, 33) + "...";
        }
        return clean;
    }

    public static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, mins, secs);
        }
        return String.format("%d:%02d", mins, secs);
    }
}
