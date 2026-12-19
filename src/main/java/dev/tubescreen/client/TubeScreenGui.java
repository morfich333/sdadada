package dev.tubescreen.client;

import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.net.ScreenActionPayload;
import dev.tubescreen.util.ScreenUrlParser;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * YouTube-интерфейс управления экраном: тёмная тема, красная шкала перемотки,
 * ввод ссылок YouTube/URL, очередь плейлиста, громкость, радиус 3D-звука и режимы экрана.
 */
public class TubeScreenGui extends Screen {
    private static final int CARD_W = 360;
    private static final int CARD_H = 248;

    private final BlockPos controllerPos;
    private TextFieldWidget urlField;
    private ButtonWidget playPauseBtn;
    private ButtonWidget loopBtn;
    private ButtonWidget muteBtn;
    private ButtonWidget aspectBtn;
    private ButtonWidget lightBtn;

    private int left;
    private int top;

    public TubeScreenGui(BlockPos controllerPos) {
        super(Text.literal("TubeScreen"));
        this.controllerPos = controllerPos;
    }

    private ScreenBlockEntity getEntity() {
        if (client == null || client.world == null) return null;
        if (client.world.getBlockEntity(controllerPos) instanceof ScreenBlockEntity be) {
            return be;
        }
        return null;
    }

    private void send(ScreenActionPayload payload) {
        ClientPlayNetworking.send(payload);
    }

    @Override
    protected void init() {
        left = (width - CARD_W) / 2;
        top = (height - CARD_H) / 2;

        // Поле ввода ссылки YouTube / прямого URL
        urlField = new TextFieldWidget(textRenderer, left + 12, top + 34, 212, 20, Text.literal("URL"));
        urlField.setMaxLength(1024);
        urlField.setPlaceholder(Text.literal("https://youtube.com/watch?v=..."));
        ScreenBlockEntity be = getEntity();
        if (be != null && !be.getUrl().isBlank()) {
            urlField.setText(be.getUrl());
        }
        addDrawableChild(urlField);

        addDrawableChild(ButtonWidget.builder(Text.literal("▶ Играть"), b -> {
            String raw = urlField.getText().trim();
            if (!raw.isEmpty()) {
                send(ScreenActionPayload.text(controllerPos, ScreenActionPayload.Action.SET_URL, raw));
            }
        }).dimensions(left + 228, top + 34, 62, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("+ Очередь"), b -> {
            String raw = urlField.getText().trim();
            if (!raw.isEmpty()) {
                send(ScreenActionPayload.text(controllerPos, ScreenActionPayload.Action.ADD_QUEUE, raw));
                urlField.setText("");
            }
        }).dimensions(left + 294, top + 34, 54, 20).build());

        // Кнопка закрытия
        addDrawableChild(ButtonWidget.builder(Text.literal("✕"), b -> close())
                .dimensions(left + CARD_W - 26, top + 6, 18, 18).build());

        // Ряд управления воспроизведением (под красной полосой прогресса)
        int cy = top + 122;
        addDrawableChild(ButtonWidget.builder(Text.literal("⏮"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.PREV_QUEUE)))
                .dimensions(left + 12, cy, 26, 20).build());

        playPauseBtn = addDrawableChild(ButtonWidget.builder(Text.literal("⏸"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.TOGGLE_PLAY)))
                .dimensions(left + 42, cy, 44, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("⏭"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.NEXT_QUEUE)))
                .dimensions(left + 90, cy, 26, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("↺"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.RESTART)))
                .dimensions(left + 120, cy, 24, 20).build());

        loopBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Повтор"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.TOGGLE_LOOP)))
                .dimensions(left + 148, cy, 52, 20).build());

        muteBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Звук"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.TOGGLE_MUTE)))
                .dimensions(left + 204, cy, 46, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Стоп"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.CLEAR_VIDEO)))
                .dimensions(left + 302, cy, 46, 20).build());

        // Настройки экрана и радиуса звука
        int sy = top + 148;
        aspectBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Формат"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.CYCLE_ASPECT)))
                .dimensions(left + 12, sy, 98, 20).build());

        lightBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Свет"), b ->
                send(ScreenActionPayload.of(controllerPos, ScreenActionPayload.Action.TOGGLE_EMISSIVE)))
                .dimensions(left + 114, sy, 74, 20).build());

        // Простые +/- для громкости и радиуса слышимости
        addDrawableChild(ButtonWidget.builder(Text.literal("-"), b -> adjustVolume(-0.1f))
                .dimensions(left + 254, cy, 20, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> adjustVolume(0.1f))
                .dimensions(left + 276, cy, 20, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Радиус -"), b -> adjustRadius(-4))
                .dimensions(left + 194, sy, 74, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Радиус +"), b -> adjustRadius(4))
                .dimensions(left + 274, sy, 74, 20).build());
    }

    private void adjustVolume(float delta) {
        ScreenBlockEntity be = getEntity();
        if (be == null) return;
        send(ScreenActionPayload.flt(controllerPos, ScreenActionPayload.Action.SET_VOLUME, Math.max(0f, Math.min(1f, be.getVolume() + delta))));
    }

    private void adjustRadius(int delta) {
        ScreenBlockEntity be = getEntity();
        if (be == null) return;
        send(ScreenActionPayload.flt(controllerPos, ScreenActionPayload.Action.SET_AUDIO_RADIUS, Math.max(4, Math.min(64, be.getAudioRadius() + delta))));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Клик по красной шкале перемотки
        int bx0 = left + 12;
        int bx1 = left + CARD_W - 12;
        int by0 = top + 104;
        int by1 = top + 116;
        if (button == 0 && mouseX >= bx0 && mouseX <= bx1 && mouseY >= by0 && mouseY <= by1) {
            ScreenBlockEntity be = getEntity();
            if (be != null && be.getDurationMs() > 0L) {
                double frac = (mouseX - bx0) / Math.max(1.0, bx1 - bx0);
                long targetMs = (long) (be.getDurationMs() * Math.max(0.0, Math.min(1.0, frac)));
                send(ScreenActionPayload.num(controllerPos, ScreenActionPayload.Action.SEEK, targetMs));
                return true;
            }
        }

        // Клик по удалению/запуску строки очереди
        ScreenBlockEntity be = getEntity();
        if (be != null && button == 0) {
            List<String> queue = be.getQueue();
            int qStart = top + 188;
            for (int i = 0; i < Math.min(4, queue.size()); i++) {
                int ry = qStart + i * 14;
                if (mouseY >= ry && mouseY <= ry + 12) {
                    if (mouseX >= left + CARD_W - 28 && mouseX <= left + CARD_W - 12) {
                        send(ScreenActionPayload.num(controllerPos, ScreenActionPayload.Action.REMOVE_QUEUE, i));
                        return true;
                    } else if (mouseX >= left + 14 && mouseX < left + CARD_W - 30) {
                        send(ScreenActionPayload.text(controllerPos, ScreenActionPayload.Action.SET_URL, queue.get(i)));
                        return true;
                    }
                }
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0xA0000000);

        // Главная тёмная карточка в стиле YouTube
        ctx.fill(left - 2, top - 2, left + CARD_W + 2, top + CARD_H + 2, 0xFF2B2B2B);
        ctx.fill(left, top, left + CARD_W, top + CARD_H, 0xFF0F0F0F);
        // Верхняя полоса заголовка
        ctx.fill(left, top, left + CARD_W, top + 28, 0xFF1A1A1A);
        ctx.fill(left + 12, top + 7, left + 30, top + 21, 0xFFFF0000);
        ctx.drawText(textRenderer, "▶", left + 18, top + 10, 0xFFFFFFFF, false);
        ctx.drawText(textRenderer, "TubeScreen", left + 36, top + 10, 0xFFFFFFFF, true);

        ScreenBlockEntity be = getEntity();
        if (be != null) {
            String sizeBadge = be.getScreenWidth() + "×" + be.getScreenHeight() + " • " + (be.getScreenWidth() * be.getScreenHeight()) + " бл.";
            ctx.drawText(textRenderer, sizeBadge, left + 112, top + 10, 0xFFAAAAAA, false);

            // Обновление подписей кнопок
            playPauseBtn.setMessage(Text.literal(be.isPaused() ? "▶" : "⏸"));
            loopBtn.setMessage(Text.literal(be.isLoop() ? "Повтор:✓" : "Повтор"));
            muteBtn.setMessage(Text.literal(be.isMuted() ? "Выкл" : Math.round(be.getVolume() * 100) + "%"));
            aspectBtn.setMessage(Text.literal("Формат: " + be.getAspectMode().displayName));
            lightBtn.setMessage(Text.literal(be.isEmissive() ? "Свет: ВКЛ" : "Свет: ВЫКЛ"));

            // Блок "Сейчас играет"
            ctx.fill(left + 12, top + 60, left + CARD_W - 12, top + 98, 0xFF181818);
            VideoStreamSession session = VideoPlayerManager.peek(controllerPos);
            String title = be.getUrl().isBlank()
                    ? "Вставь ссылку YouTube и нажми «Играть»"
                    : (session != null ? session.getTitle() : ScreenUrlParser.shortLabel(be.getUrl()));
            ctx.drawText(textRenderer, trim(title, 50), left + 18, top + 67, 0xFFFFFFFF, false);

            String statusLine;
            int statusColor = 0xFFAAAAAA;
            if (session != null && session.getStatus() == VideoStreamSession.Status.TOOLS_MISSING) {
                statusLine = "⚠ Нет ffmpeg/yt-dlp (работает YouTube-заставка)";
                statusColor = 0xFFFFB74D;
            } else if (session != null && session.getStatus() == VideoStreamSession.Status.ERROR) {
                statusLine = "Ошибка: " + trim(session.getStatusMessage(), 42);
                statusColor = 0xFFFF6B6B;
            } else {
                statusLine = (be.isPaused() ? "⏸ Пауза" : "▶ Эфир")
                        + "  •  " + ScreenUrlParser.formatTime(be.getCurrentPositionMs())
                        + " / " + (be.getDurationMs() > 0 ? ScreenUrlParser.formatTime(be.getDurationMs()) : "--:--")
                        + "  •  Радиус: " + be.getAudioRadius() + " бл.";
            }
            ctx.drawText(textRenderer, statusLine, left + 18, top + 82, statusColor, false);

            // Красная шкала прогресса YouTube
            int bx0 = left + 12;
            int bx1 = left + CARD_W - 12;
            int bw = bx1 - bx0;
            int by = top + 109;
            ctx.fill(bx0, by, bx1, by + 4, 0xFF3A3A3A);
            float frac = be.getDurationMs() > 0L
                    ? Math.max(0f, Math.min(1f, (float) be.getCurrentPositionMs() / (float) be.getDurationMs()))
                    : (be.getUrl().isBlank() ? 0f : 0.25f);
            int filled = (int) (bw * frac);
            ctx.fill(bx0, by, bx0 + filled, by + 4, 0xFFFF0000);
            ctx.fill(bx0 + filled - 3, by - 2, bx0 + filled + 3, by + 6, 0xFFFF2222);

            // Очередь плейлиста
            ctx.fill(left + 12, top + 174, left + CARD_W - 12, top + CARD_H - 8, 0xFF161616);
            ctx.drawText(textRenderer, "Очередь (" + be.getQueue().size() + ")", left + 18, top + 177, 0xFFFF4444, false);
            List<String> queue = be.getQueue();
            for (int i = 0; i < Math.min(4, queue.size()); i++) {
                int ry = top + 190 + i * 14;
                boolean active = i == be.getQueueIndex() && queue.get(i).equals(be.getUrl());
                if (active) {
                    ctx.fill(left + 14, ry - 1, left + CARD_W - 14, ry + 11, 0xFF282020);
                }
                String label = (i + 1) + ". " + trim(ScreenUrlParser.shortLabel(queue.get(i)), 42);
                ctx.drawText(textRenderer, label, left + 18, ry, active ? 0xFFFFFFFF : 0xFFBBBBBB, false);
                ctx.drawText(textRenderer, "×", left + CARD_W - 24, ry, 0xFFFF5555, false);
            }
        }

        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }
}
