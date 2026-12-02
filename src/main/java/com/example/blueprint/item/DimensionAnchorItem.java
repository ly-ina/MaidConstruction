package com.example.blueprint.item;

import com.example.blueprint.BlueprintMod;
import com.example.blueprint.dimension.BuildRoom;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;

/**
 * 维度之锚：右键进建筑维度，在里面再右键回原地。
 * <p>
 * 做成物品而不是方块：方块要考虑放置、破坏、被活塞推走、被当成建筑料搬进别的维度，
 * 而它本质是一次传送，物品形态最省事。
 * <p>
 * <b>记两组坐标，方向相反。</b>
 * <ul>
 *   <li>{@code RETURN_*} —— 进维度时记下主世界站的位置，出去时回这里；</li>
 *   <li>{@code ANCHOR_*} —— 出维度时记下在建筑维度里站的位置，下次进来回到这里，
 *       而不是每次都被扔回 (0,0)。</li>
 * </ul>
 * 两组都写在 {@code PlayerPersisted} 里，不写玩家数据根节点——Forge 死亡重生只复制这一层，
 * 写根节点的东西会随重生丢掉（2.1.1 那个"死一次又收到一本说明书"的 bug 就踩在这里）。
 */
public class DimensionAnchorItem extends Item {

    private static final String RETURN_DIM = "AnchorReturnDim";
    private static final String RETURN_X = "AnchorReturnX";
    private static final String RETURN_Y = "AnchorReturnY";
    private static final String RETURN_Z = "AnchorReturnZ";
    private static final String RETURN_YAW = "AnchorReturnYaw";
    private static final String RETURN_PITCH = "AnchorReturnPitch";

    private static final String ROOM_X = "AnchorRoomX";
    private static final String ROOM_Y = "AnchorRoomY";
    private static final String ROOM_Z = "AnchorRoomZ";
    private static final String ROOM_YAW = "AnchorRoomYaw";
    private static final String ROOM_PITCH = "AnchorRoomPitch";

    private static final int COOLDOWN_TICKS = 20;

    public DimensionAnchorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.pass(stack);
        }
        player.getCooldowns().addCooldown(this, COOLDOWN_TICKS);

        boolean handled = level.dimension().equals(BuildRoom.KEY)
                ? leave(serverPlayer)
                : enter(serverPlayer);
        return handled
                ? InteractionResultHolder.sidedSuccess(stack, false)
                : InteractionResultHolder.pass(stack);
    }

    /** 进维度：记下主世界位置，再回到上次在维度里退出的地方（没有就回默认点） */
    private static boolean enter(ServerPlayer player) {
        ServerLevel target = player.getServer() == null
                ? null
                : player.getServer().getLevel(BuildRoom.KEY);
        if (target == null) {
            // 维度没加载出来（datapack 没进包、或 JSON 有错），给一句人话而不是静默失败
            player.displayClientMessage(
                    Component.translatable("item.maidconstruction.dimension_anchor.missing")
                            .withStyle(ChatFormatting.RED), true);
            return false;
        }

        CompoundTag persisted = persisted(player);
        persisted.putString(RETURN_DIM, player.level().dimension().location().toString());
        persisted.putDouble(RETURN_X, player.getX());
        persisted.putDouble(RETURN_Y, player.getY());
        persisted.putDouble(RETURN_Z, player.getZ());
        persisted.putFloat(RETURN_YAW, player.getYRot());
        persisted.putFloat(RETURN_PITCH, player.getXRot());

        Vec3 entry = resolveEntry(target, persisted);
        player.teleportTo(target, entry.x, entry.y, entry.z, Set.<RelativeMovement>of(),
                persisted.contains(ROOM_YAW) ? persisted.getFloat(ROOM_YAW) : player.getYRot(),
                persisted.contains(ROOM_PITCH) ? persisted.getFloat(ROOM_PITCH) : player.getXRot());
        BlueprintMod.LOGGER.info("[建筑维度] {} 进入，落点 {} {} {}（返回点 {} {} {}）",
                player.getGameProfile().getName(), entry.x, entry.y, entry.z,
                persisted.getDouble(RETURN_X), persisted.getDouble(RETURN_Y), persisted.getDouble(RETURN_Z));
        return true;
    }

    /** 出维度：先记下在维度里的位置，再回主世界进来时站的地方 */
    private static boolean leave(ServerPlayer player) {
        if (player.getServer() == null) {
            return false;
        }
        CompoundTag persisted = persisted(player);

        // 这一组是"下次进来站哪儿"，必须在传送之前记——传送完 player 的坐标已经是主世界的了
        persisted.putDouble(ROOM_X, player.getX());
        persisted.putDouble(ROOM_Y, player.getY());
        persisted.putDouble(ROOM_Z, player.getZ());
        persisted.putFloat(ROOM_YAW, player.getYRot());
        persisted.putFloat(ROOM_PITCH, player.getXRot());

        if (persisted.contains(RETURN_DIM, Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(persisted.getString(RETURN_DIM));
            ServerLevel back = id == null ? null : player.getServer().getLevel(
                    ResourceKey.create(Registries.DIMENSION, id));
            if (back != null) {
                player.teleportTo(back,
                        persisted.getDouble(RETURN_X), persisted.getDouble(RETURN_Y), persisted.getDouble(RETURN_Z),
                        Set.<RelativeMovement>of(),
                        persisted.getFloat(RETURN_YAW), persisted.getFloat(RETURN_PITCH));
                return true;
            }
        }

        // 没有记录（比如用 /execute in 直接进来的）：退回主世界出生点，别把人困在这儿
        ServerLevel overworld = player.getServer().overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        player.teleportTo(overworld, spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D,
                Set.<RelativeMovement>of(), player.getYRot(), player.getXRot());
        return true;
    }

    /**
     * 决定进维度时站哪儿。
     * <p>
     * 优先用上次退出的点，但要先确认<b>脚下有东西</b>：万一下方被改成空气（有人挖过、
     * 或者锚点正落在棋盘边缘外），传送过去就是直接掉进虚空。判断不通过就退回默认落点。
     */
    private static Vec3 resolveEntry(ServerLevel target, CompoundTag persisted) {
        if (!persisted.contains(ROOM_X, Tag.TAG_DOUBLE)) {
            return defaultEntry();
        }
        double x = persisted.getDouble(ROOM_X);
        double y = persisted.getDouble(ROOM_Y);
        double z = persisted.getDouble(ROOM_Z);
        if (y < BuildRoom.SPAWN_Y || y > target.getMaxBuildHeight()) {
            return defaultEntry();
        }
        BlockPos feet = BlockPos.containing(x, y, z);
        if (target.getBlockState(feet.below()).isAir()) {
            return defaultEntry();
        }
        return new Vec3(x, y, z);
    }

    private static Vec3 defaultEntry() {
        return new Vec3(BuildRoom.SPAWN_X, BuildRoom.SPAWN_Y, BuildRoom.SPAWN_Z);
    }

    /**
     * 取 {@code PlayerPersisted} 这一层（没有就建一个并挂上去）。
     * <p>
     * 返回的是根标签里的**引用**，改它就是改玩家数据，不用再写回。
     */
    private static CompoundTag persisted(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) {
            return root.getCompound(Player.PERSISTED_NBT_TAG);
        }
        CompoundTag created = new CompoundTag();
        root.put(Player.PERSISTED_NBT_TAG, created);
        return created;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.maidconstruction.dimension_anchor.desc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.maidconstruction.dimension_anchor.desc_back")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
