package dev.tubescreen.block;

import com.mojang.serialization.MapCodec;
import dev.tubescreen.item.ScreenRemoteItem;
import dev.tubescreen.net.ScreenSyncPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

public class ScreenBlock extends BlockWithEntity {
    public static final MapCodec<ScreenBlock> CODEC = createCodec(ScreenBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty LIT = Properties.LIT;

    public ScreenBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(LIT, true));
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState()
                .with(FACING, ctx.getHorizontalPlayerFacing().getOpposite())
                .with(LIT, true);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.rotate(mirror.getRotation(state.get(FACING)));
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new ScreenBlockEntity(pos, state);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack itemStack) {
        super.onPlaced(world, pos, state, placer, itemStack);
        if (!world.isClient) {
            ScreenMultiblock.recalculateAround(world, pos, state.get(FACING));
        }
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        boolean removed = !state.isOf(newState.getBlock());
        super.onStateReplaced(state, world, pos, newState, moved);
        if (removed && !world.isClient) {
            ScreenMultiblock.recalculateAround(world, pos, state.get(FACING));
        }
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        // Если игрок держит пульт и зажимает Shift — обработку берёт на себя ScreenRemoteItem
        if (player.isSneaking() && player.getMainHandStack().getItem() instanceof ScreenRemoteItem) {
            return ActionResult.PASS;
        }
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }

        BlockEntity raw = world.getBlockEntity(pos);
        if (!(raw instanceof ScreenBlockEntity clicked)) {
            return ActionResult.PASS;
        }
        BlockPos controllerPos = clicked.getControllerPos();
        if (!(world.getBlockEntity(controllerPos) instanceof ScreenBlockEntity controller)) {
            return ActionResult.PASS;
        }

        // Shift + ПКМ пустой рукой — быстрая пауза/старт без открытия интерфейса
        if (player.isSneaking()) {
            controller.togglePaused();
            player.sendMessage(Text.literal(controller.isPaused() ? "⏸ Пауза" : "▶ Воспроизведение"), true);
            return ActionResult.SUCCESS;
        }

        if (player instanceof ServerPlayerEntity serverPlayer) {
            ServerPlayNetworking.send(serverPlayer, new ScreenSyncPayload(controllerPos));
        }
        return ActionResult.SUCCESS;
    }

    public static void syncLightLevel(World world, BlockPos controllerPos) {
        if (!(world.getBlockEntity(controllerPos) instanceof ScreenBlockEntity ctrl)) return;
        BlockState ctrlState = world.getBlockState(controllerPos);
        if (!(ctrlState.getBlock() instanceof ScreenBlock)) return;
        Direction facing = ctrlState.get(FACING);
        Direction right = ScreenMultiblock.getRightDirection(facing);
        boolean lit = ctrl.isEmissive();
        for (int dx = 0; dx < ctrl.getScreenWidth(); dx++) {
            for (int dy = 0; dy < ctrl.getScreenHeight(); dy++) {
                BlockPos p = controllerPos.offset(right, dx).up(dy);
                BlockState s = world.getBlockState(p);
                if (s.getBlock() instanceof ScreenBlock && s.get(LIT) != lit) {
                    world.setBlockState(p, s.with(LIT, lit), Block.NOTIFY_LISTENERS);
                }
            }
        }
    }
}
