package dev.tubescreen.client;

import dev.tubescreen.block.ScreenBlock;
import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.block.ScreenMultiblock;
import dev.tubescreen.util.ScreenUrlParser;
import net.minecraft.block.BlockState;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;

/**
 * Рисует единый бесшовный экран поверх всех соединённых блоков (контроллер = нижний левый угол).
 * Поддерживает режимы масштабирования FIT / FILL / STRETCH и YouTube-оверлей в режиме ожидания или паузы.
 */
public class ScreenBlockEntityRenderer implements BlockEntityRenderer<ScreenBlockEntity> {
    private final TextRenderer textRenderer;

    public ScreenBlockEntityRenderer(BlockEntityRendererFactory.Context ctx) {
        this.textRenderer = ctx.getTextRenderer();
    }

    @Override
    public boolean rendersOutsideBoundingBox(ScreenBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getRenderDistance() {
        return 96;
    }

    @Override
    public void render(ScreenBlockEntity be, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
        if (!be.isController()) return;
        BlockState state = be.getCachedState();
        if (!(state.getBlock() instanceof ScreenBlock)) return;

        Direction facing = state.get(ScreenBlock.FACING);
        int w = be.getScreenWidth();
        int h = be.getScreenHeight();
        int renderLight = be.isEmissive() ? LightmapTextureManager.MAX_LIGHT_COORDINATE : light;

        VideoStreamSession session = VideoPlayerManager.getOrUpdate(be);

        matrices.push();
        // Переходим в локальную систему координат плоскости экрана:
        // origin = нижний левый угол лицевой стороны мультиблока, +X = вправо, +Y = вверх, +Z = к зрителю.
        Direction right = ScreenMultiblock.getRightDirection(facing);
        float cx = 0.5f + facing.getOffsetX() * 0.504f - right.getOffsetX() * 0.5f;
        float cy = 0.0f;
        float cz = 0.5f + facing.getOffsetZ() * 0.504f - right.getOffsetZ() * 0.5f;
        matrices.translate(cx, cy, cz);

        float yawDeg = switch (facing) {
            case SOUTH -> 0f;
            case WEST -> -90f;
            case NORTH -> 180f;
            case EAST -> 90f;
            default -> 0f;
        };
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));

        MatrixStack.Entry entry = matrices.peek();
        Matrix4f mat = entry.getPositionMatrix();

        // 1. Тёмная рамка/фон на весь мультиблок
        VertexConsumer bgVc = vertexConsumers.getBuffer(RenderLayer.getDebugQuads());
        drawColoredQuad(bgVc, mat, 0f, 0f, w, h, 0.000f, 15, 15, 15, 255);

        // Тонкий внутренний отступ-рамка, чтобы экран выглядел как современный монитор/ТВ
        float pad = Math.min(0.06f, Math.min(w, h) * 0.04f);
        float ix0 = pad;
        float iy0 = pad;
        float ix1 = w - pad;
        float iy1 = h - pad;
        float iw = Math.max(0.1f, ix1 - ix0);
        float ih = Math.max(0.1f, iy1 - iy0);

        boolean hasFrame = session != null && session.hasVideoFrame();

        if (hasFrame) {
            // 2. Живой кадр видео с учётом AspectMode
            float[] uv = computeUv(iw / ih, (float) session.getFrameWidth() / Math.max(1f, session.getFrameHeight()), be.getAspectMode());
            float[] dst = computeDstBounds(ix0, iy0, iw, ih, (float) session.getFrameWidth() / Math.max(1f, session.getFrameHeight()), be.getAspectMode());

            VertexConsumer texVc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(session.getTextureId()));
            drawTexturedQuad(texVc, entry, mat, dst[0], dst[1], dst[2], dst[3], 0.003f, uv[0], uv[1], uv[2], uv[3], renderLight);

            // Повторно берём буфер debugQuads после смены RenderLayer, чтобы не писать в сброшенный VertexConsumer
            VertexConsumer overlayVc = vertexConsumers.getBuffer(RenderLayer.getDebugQuads());
            drawProgressBar(overlayVc, mat, ix0, iy0, iw, ih, 0.006f, be);
            if (be.isPaused()) {
                drawColoredQuad(overlayVc, mat, ix0, iy0, iw, ih, 0.005f, 0, 0, 0, 120);
                drawCenteredPlayBadge(overlayVc, mat, w * 0.5f, h * 0.5f, Math.min(iw, ih) * 0.24f, 0.007f, true);
            }
        } else {
            // 3. Стильная YouTube-заставка / экран состояния (на всю стену)
            drawColoredQuad(bgVc, mat, ix0, iy0, iw, ih, 0.001f, 22, 22, 26, 255);

            // Анимированная красная волна/полоса внизу
            float barH = Math.max(0.03f, ih * 0.035f);
            drawColoredQuad(bgVc, mat, ix0, iy0, iw, barH, 0.003f, 55, 55, 62, 255);
            float pulse = (float) ((Math.sin(System.currentTimeMillis() / 420.0) + 1.0) * 0.5);
            float progress = computeProgress(be, pulse);
            drawColoredQuad(bgVc, mat, ix0, iy0, iw * progress, barH, 0.004f, 255, 0, 0, 255);

            // Центральный красный YouTube-бейдж + белый треугольник/пауза
            float badgeSize = Math.min(iw * 0.36f, ih * 0.42f);
            drawCenteredPlayBadge(bgVc, mat, w * 0.5f, h * 0.54f, badgeSize, 0.004f, be.isPaused());

            // Текст заголовка, размера экрана и статуса
            String headline = be.getUrl().isBlank() ? "TubeScreen" : (session != null ? session.getTitle() : ScreenUrlParser.shortLabel(be.getUrl()));
            String subtitle;
            if (be.getUrl().isBlank()) {
                subtitle = "ПКМ — вставить ссылку YouTube  (" + w + "×" + h + ")";
            } else if (session != null && session.getStatus() == VideoStreamSession.Status.TOOLS_MISSING) {
                subtitle = "Нет ffmpeg / yt-dlp — режим YouTube-заставки";
            } else if (session != null && session.getStatus() == VideoStreamSession.Status.ERROR) {
                subtitle = session.getStatusMessage();
            } else if (be.isPaused()) {
                subtitle = "⏸ Пауза • " + ScreenUrlParser.formatTime(be.getCurrentPositionMs());
            } else {
                subtitle = "Загрузка потока • " + ScreenUrlParser.formatTime(be.getCurrentPositionMs());
            }

            renderWorldLabel(matrices, vertexConsumers, headline, w * 0.5f, h * 0.27f, 0.009f, iw, 0.011f * Math.min(w, h), 0xFFFFFF, renderLight);
            renderWorldLabel(matrices, vertexConsumers, subtitle, w * 0.5f, h * 0.16f, 0.009f, iw, 0.007f * Math.min(w, h), 0xB8B8C2, renderLight);
        }

        matrices.pop();
    }

    private void drawProgressBar(VertexConsumer vc, Matrix4f mat, float ix0, float iy0, float iw, float ih, float z, ScreenBlockEntity be) {
        float barH = Math.max(0.025f, ih * 0.022f);
        drawColoredQuad(vc, mat, ix0, iy0, iw, barH, z, 40, 40, 40, 190);
        float p = computeProgress(be, 0.0f);
        drawColoredQuad(vc, mat, ix0, iy0, iw * p, barH, z + 0.0005f, 255, 0, 0, 255);
    }

    private float computeProgress(ScreenBlockEntity be, float fallback) {
        if (be.getDurationMs() > 0L) {
            return Math.max(0f, Math.min(1f, (float) be.getCurrentPositionMs() / (float) be.getDurationMs()));
        }
        return be.getUrl().isBlank() ? fallback * 0.28f : 0.18f + fallback * 0.55f;
    }

    private void drawCenteredPlayBadge(VertexConsumer vc, Matrix4f mat, float cx, float cy, float size, float z, boolean showPause) {
        float hw = size * 0.68f;
        float hh = size * 0.44f;
        drawColoredQuad(vc, mat, cx - hw, cy - hh, hw * 2f, hh * 2f, z, 230, 10, 10, 255);
        if (showPause) {
            float bw = hw * 0.22f;
            float bh = hh * 0.52f;
            drawColoredQuad(vc, mat, cx - bw * 1.4f, cy - bh, bw, bh * 2f, z + 0.001f, 255, 255, 255, 255);
            drawColoredQuad(vc, mat, cx + bw * 0.4f, cy - bh, bw, bh * 2f, z + 0.001f, 255, 255, 255, 255);
        } else {
            // Простой белый треугольник-значок play (2x треугольный квад вырожденной вершиной)
            float tx0 = cx - hw * 0.24f;
            float tx1 = cx + hw * 0.34f;
            float ty = hh * 0.50f;
            vc.vertex(mat, tx0, cy - ty, z + 0.001f).color(255, 255, 255, 255);
            vc.vertex(mat, tx1, cy, z + 0.001f).color(255, 255, 255, 255);
            vc.vertex(mat, tx1, cy, z + 0.001f).color(255, 255, 255, 255);
            vc.vertex(mat, tx0, cy + ty, z + 0.001f).color(255, 255, 255, 255);
        }
    }

    private void renderWorldLabel(MatrixStack matrices, VertexConsumerProvider vc, String text, float cx, float cy, float z, float maxWidth, float scale, int color, int light) {
        if (text == null || text.isBlank()) return;
        String shown = text.length() > 42 ? text.substring(0, 39) + "..." : text;
        int tw = textRenderer.getWidth(shown);
        float effScale = Math.min(scale, (maxWidth * 0.88f) / Math.max(1f, tw));
        matrices.push();
        matrices.translate(cx, cy, z);
        matrices.scale(effScale, -effScale, effScale);
        textRenderer.draw(
                shown,
                -tw * 0.5f,
                -4f,
                color,
                false,
                matrices.peek().getPositionMatrix(),
                vc,
                TextRenderer.TextLayerType.NORMAL,
                0,
                light
        );
        matrices.pop();
    }

    private static void drawColoredQuad(VertexConsumer vc, Matrix4f mat, float x, float y, float w, float h, float z, int r, int g, int b, int a) {
        vc.vertex(mat, x, y, z).color(r, g, b, a);
        vc.vertex(mat, x + w, y, z).color(r, g, b, a);
        vc.vertex(mat, x + w, y + h, z).color(r, g, b, a);
        vc.vertex(mat, x, y + h, z).color(r, g, b, a);
    }

    private static void drawTexturedQuad(VertexConsumer vc, MatrixStack.Entry entry, Matrix4f mat, float x0, float y0, float x1, float y1, float z, float u0, float v0, float u1, float v1, int light) {
        vc.vertex(mat, x0, y0, z).color(255, 255, 255, 255).texture(u0, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(mat, x1, y0, z).color(255, 255, 255, 255).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(mat, x1, y1, z).color(255, 255, 255, 255).texture(u1, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(mat, x0, y1, z).color(255, 255, 255, 255).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
    }

    private static float[] computeUv(float boxAspect, float vidAspect, ScreenBlockEntity.AspectMode mode) {
        if (mode == ScreenBlockEntity.AspectMode.FILL) {
            if (vidAspect > boxAspect) {
                float keep = boxAspect / vidAspect;
                float uPad = (1f - keep) * 0.5f;
                return new float[]{uPad, 0f, 1f - uPad, 1f};
            } else {
                float keep = vidAspect / boxAspect;
                float vPad = (1f - keep) * 0.5f;
                return new float[]{0f, vPad, 1f, 1f - vPad};
            }
        }
        return new float[]{0f, 0f, 1f, 1f};
    }

    private static float[] computeDstBounds(float x, float y, float w, float h, float vidAspect, ScreenBlockEntity.AspectMode mode) {
        if (mode == ScreenBlockEntity.AspectMode.FIT) {
            float boxAspect = w / h;
            if (vidAspect > boxAspect) {
                float nh = w / vidAspect;
                float dy = (h - nh) * 0.5f;
                return new float[]{x, y + dy, x + w, y + dy + nh};
            } else {
                float nw = h * vidAspect;
                float dx = (w - nw) * 0.5f;
                return new float[]{x + dx, y, x + dx + nw, y + h};
            }
        }
        return new float[]{x, y, x + w, y + h};
    }
}
