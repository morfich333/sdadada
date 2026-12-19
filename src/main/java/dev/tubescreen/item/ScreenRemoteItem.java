package dev.tubescreen.item;

import dev.tubescreen.block.ScreenBlock;
import dev.tubescreen.block.ScreenBlockEntity;
import dev.tubescreen.net.ScreenSyncPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.List;

/**
 * Пульт ДУ для управления экраном с дивана (до 96 блоков).
 * Shift + ПКМ по экрану — привязать; ПКМ в воздух — открыть YouTube-интерфейс этого экрана.
 */
public class ScreenRemoteItem extends Item {
    private static final String KEY_POS = "BoundScreenPos";

    public ScreenRemoteItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        World world = context.getWorld();
        PlayerEntity player = context.getPlayer();
        BlockPos pos = context.getBlockPos();
        if (player == null) return ActionResult.PASS;

        if (player.isSneaking() && world.getBlockState(pos).getBlock() instanceof ScreenBlock) {
            if (!world.isClient && world.getBlockEntity(pos) instanceof ScreenBlockEntity be) {
                BlockPos ctrlPos = be.getControllerPos();
                NbtCompound tag = new NbtCompound();
                tag.putLong(KEY_POS, ctrlPos.asLong());
                context.getStack().set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
                player.sendMessage(Text.literal("Пульт привязан к экрану: " + ctrlPos.getX() + ", " + ctrlPos.getY() + ", " + ctrlPos.getZ())
                        .formatted(Formatting.GREEN), true);
            }
            return ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (custom == null || !custom.copyNbt().contains(KEY_POS)) {
            if (!world.isClient) {
                user.sendMessage(Text.literal("Сначала привяжи пульт: Shift + ПКМ по экрану").formatted(Formatting.YELLOW), true);
            }
            return TypedActionResult.fail(stack);
        }
        BlockPos target = BlockPos.fromLong(custom.copyNbt().getLong(KEY_POS));
        if (!world.isClient && user instanceof ServerPlayerEntity serverPlayer) {
            if (!world.isChunkLoaded(target) || !(world.getBlockEntity(target) instanceof ScreenBlockEntity be)) {
                user.sendMessage(Text.literal("Экран вне зоны прогрузки или был сломан").formatted(Formatting.RED), true);
                return TypedActionResult.fail(stack);
            }
            if (user.squaredDistanceTo(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5) > 96.0 * 96.0) {
                user.sendMessage(Text.literal("Слишком далеко от экрана (макс. 96 блоков)").formatted(Formatting.RED), true);
                return TypedActionResult.fail(stack);
            }
            ServerPlayNetworking.send(serverPlayer, new ScreenSyncPayload(be.getControllerPos()));
        }
        return TypedActionResult.success(stack);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (custom != null && custom.copyNbt().contains(KEY_POS)) {
            BlockPos pos = BlockPos.fromLong(custom.copyNbt().getLong(KEY_POS));
            tooltip.add(Text.literal("Привязан: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()).formatted(Formatting.AQUA));
            tooltip.add(Text.literal("ПКМ — открыть управление экраном").formatted(Formatting.GRAY));
        } else {
            tooltip.add(Text.literal("Shift + ПКМ по экрану — привязать").formatted(Formatting.GRAY));
        }
    }
}
