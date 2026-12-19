package dev.tubescreen.block;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Находит все соединённые блоки экрана в одной плоскости и строит оптимальный прямоугольный экран.
 * Даже если убрать один блок из середины или угла, оставшиеся большие прямоугольники остаются целыми!
 */
public final class ScreenMultiblock {
    public static final int MAX_DIMENSION = 24;
    public static final int MAX_SCAN_BLOCKS = 256;

    public record Rect(BlockPos controllerPos, int width, int height, Direction facing, Set<BlockPos> blocks) {}

    private ScreenMultiblock() {}

    /**
     * Направление "вправо" от экрана, если игрок смотрит на его лицевую сторону.
     */
    public static Direction getRightDirection(Direction facing) {
        return facing.rotateYCounterclockwise();
    }

    public static void recalculateAround(World world, BlockPos seed, Direction facing) {
        if (world.isClient) return;

        // 1. BFS по соседним блокам экрана с тем же facing в одной плоскости
        Direction right = getRightDirection(facing);
        Direction left = right.getOpposite();
        Set<BlockPos> component = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();

        if (isMatchingScreen(world, seed, facing)) {
            component.add(seed.toImmutable());
            queue.add(seed.toImmutable());
        } else {
            // Если seed сломан — проверяем всех 4 соседей в плоскости
            for (Direction dir : new Direction[]{right, left, Direction.UP, Direction.DOWN}) {
                BlockPos np = seed.offset(dir);
                if (isMatchingScreen(world, np, facing) && component.add(np.toImmutable())) {
                    queue.add(np.toImmutable());
                }
            }
        }

        while (!queue.isEmpty() && component.size() < MAX_SCAN_BLOCKS) {
            BlockPos cur = queue.poll();
            for (Direction dir : new Direction[]{right, left, Direction.UP, Direction.DOWN}) {
                BlockPos np = cur.offset(dir);
                if (!component.contains(np) && isMatchingScreen(world, np, facing)) {
                    BlockPos imm = np.toImmutable();
                    component.add(imm);
                    queue.add(imm);
                }
            }
        }

        if (component.isEmpty()) return;

        // Сохраняем состояние старого контроллера (чтобы расширение экрана НЕ сбрасывало текущее видео!)
        ScreenBlockEntity savedState = findBestExistingController(world, component);

        // 2. Разбиваем связную область на максимальные заполненные прямоугольники
        Set<BlockPos> remaining = new HashSet<>(component);
        List<Rect> rects = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Rect best = findLargestRectangle(remaining, facing, right);
            if (best == null) break;
            rects.add(best);
            remaining.removeAll(best.blocks());
        }

        // 3. Применяем геометрию ко всем блокам каждого прямоугольника
        for (int i = 0; i < rects.size(); i++) {
            Rect r = rects.get(i);
            BlockPos ctrlPos = r.controllerPos();
            if (world.getBlockEntity(ctrlPos) instanceof ScreenBlockEntity ctrl) {
                if (i == 0 && savedState != null && savedState != ctrl) {
                    ctrl.copyPlaybackFrom(savedState);
                }
                ctrl.applyMultiblock(ctrlPos, r.width(), r.height(), true);
            }
            for (BlockPos p : r.blocks()) {
                if (p.equals(ctrlPos)) continue;
                if (world.getBlockEntity(p) instanceof ScreenBlockEntity member) {
                    member.applyMultiblock(ctrlPos, r.width(), r.height(), false);
                }
            }
        }
    }

    private static ScreenBlockEntity findBestExistingController(World world, Set<BlockPos> component) {
        ScreenBlockEntity best = null;
        int bestArea = -1;
        for (BlockPos p : component) {
            if (world.getBlockEntity(p) instanceof ScreenBlockEntity be) {
                boolean hasVideo = !be.getUrl().isBlank() || !be.getQueue().isEmpty();
                int area = be.isController() ? be.getScreenWidth() * be.getScreenHeight() : 0;
                int score = (hasVideo ? 10000 : 0) + area;
                if (be.isController() && score > bestArea) {
                    bestArea = score;
                    best = be;
                }
            }
        }
        return best;
    }

    private static Rect findLargestRectangle(Set<BlockPos> blocks, Direction facing, Direction right) {
        // Проецируем координаты в плоскость (u по right, v по UP)
        BlockPos anchor = blocks.iterator().next();
        Map<Long, BlockPos> grid = new HashMap<>();
        int minU = Integer.MAX_VALUE, maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE, maxV = Integer.MIN_VALUE;

        for (BlockPos p : blocks) {
            int u = dot(p.subtract(anchor), right);
            int v = p.getY() - anchor.getY();
            grid.put(pack(u, v), p);
            if (u < minU) minU = u;
            if (u > maxU) maxU = u;
            if (v < minV) minV = v;
            if (v > maxV) maxV = v;
        }

        int cols = maxU - minU + 1;
        int rows = maxV - minV + 1;
        int[] heights = new int[cols];

        int bestArea = 0;
        int bestU0 = minU, bestV0 = minV, bestW = 1, bestH = 1;

        for (int rv = 0; rv < rows; rv++) {
            int v = minV + rv;
            for (int cu = 0; cu < cols; cu++) {
                int u = minU + cu;
                heights[cu] = grid.containsKey(pack(u, v)) ? heights[cu] + 1 : 0;
            }
            // Гистограмма: ищем максимальный прямоугольник, оканчивающийся на строке v
            for (int start = 0; start < cols; start++) {
                int h = heights[start];
                if (h == 0) continue;
                int minH = h;
                for (int end = start; end < cols; end++) {
                    if (heights[end] == 0) break;
                    minH = Math.min(minH, heights[end]);
                    int w = end - start + 1;
                    int clampedW = Math.min(w, MAX_DIMENSION);
                    int clampedH = Math.min(minH, MAX_DIMENSION);
                    int area = clampedW * clampedH;
                    if (area > bestArea) {
                        bestArea = area;
                        bestW = clampedW;
                        bestH = clampedH;
                        bestU0 = minU + start;
                        bestV0 = v - clampedH + 1;
                    }
                }
            }
        }

        BlockPos ctrlPos = anchor.offset(right, bestU0).up(bestV0).toImmutable();
        Set<BlockPos> chosen = new HashSet<>();
        for (int du = 0; du < bestW; du++) {
            for (int dv = 0; dv < bestH; dv++) {
                BlockPos bp = grid.get(pack(bestU0 + du, bestV0 + dv));
                if (bp != null) chosen.add(bp);
            }
        }
        if (chosen.isEmpty()) return null;
        return new Rect(ctrlPos, bestW, bestH, facing, chosen);
    }

    private static boolean isMatchingScreen(World world, BlockPos pos, Direction facing) {
        BlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof ScreenBlock && state.get(ScreenBlock.FACING) == facing;
    }

    private static int dot(BlockPos delta, Direction dir) {
        return delta.getX() * dir.getOffsetX() + delta.getY() * dir.getOffsetY() + delta.getZ() * dir.getOffsetZ();
    }

    private static long pack(int u, int v) {
        return (((long) u) << 32) ^ (v & 0xffffffffL);
    }
}
