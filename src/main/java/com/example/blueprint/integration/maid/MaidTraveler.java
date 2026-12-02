package com.example.blueprint.integration.maid;

import com.example.blueprint.BlueprintMod;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.SchedulePos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 跨维度随行：玩家换维度时，把"正跟着他"的女仆一起带过去。
 * <p>
 * <b>为什么不让女仆自己跟。</b> 车万女仆确实有跨维度能力（{@code EntityMaid} 里有
 * {@code changeDimension} 与 {@code searchDimension}），但那套逻辑跑在她自己的 AI 里，
 * 必须她 tick 到才会执行。玩家一离开，她所在区块失去加载者就卸载了，实体不再 tick——
 * 跟随逻辑根本没机会被调用。所以"女仆不跟"不是她不想跟，是她没机会判断。
 * <p>
 * 这里改成<b>传送时主动带人</b>：玩家跨维度那一瞬间，原维度的实体通常还在内存里
 * （区块卸载是异步的，不会在当 tick 完成），此时把"归属于该玩家且处于跟随状态"的女仆
 * 逐个送过去。这条路不依赖区块强加载，也不依赖女仆的 AI。
 * <p>
 * <b>只带跟随中的。</b> 判据是 {@code isHomeModeEnable()} 为 false：待命（家居）模式下
 * 她的作息 AI 会把她钉在家里，那种女仆本来就"留在原地"，不该被拖走。施工中的女仆同理
 * （{@code BlueprintBuildController} 开工时会把待命打开）。
 * <p>
 * 这个类含 {@code EntityMaid}，只能由 {@link MaidExtension} 在确认装了女仆模组后注册。
 */
public final class MaidTraveler {

    private MaidTraveler() {
    }

    /**
     * 玩家换维度：顺手把随行的女仆带过去。
     * <p>
     * 这里拿到的 {@code event.getEntity()} 已经处在目标维度了，所以不能再用
     * {@code distanceToSqr} 判断远近——两边坐标系不同。归属 + 跟随状态两个条件足够：
     * 跟随中的女仆本来就被 AI 维持在主人数格内。
     */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() == null) {
            return;
        }
        ServerLevel from = player.getServer().getLevel(event.getFrom());
        if (from == null) {
            return;
        }
        int moved = bringAlong(player, from);
        if (moved > 0) {
            BlueprintMod.LOGGER.info("[女仆随行] {} 从 {} 带走 {} 只女仆",
                    player.getGameProfile().getName(), from.dimension().location(), moved);
        }
    }

    /**
     * 把 {@code from} 维度里跟随该玩家的女仆传送到玩家当前维度。
     *
     * @return 实际带过去的数量
     */
    public static int bringAlong(ServerPlayer player, ServerLevel from) {
        ServerLevel to = player.serverLevel();
        if (to == from) {
            return 0;
        }

        // 先收集再传送：传送会改动实体集合，边遍历边改会抛 ConcurrentModificationException
        List<EntityMaid> candidates = new ArrayList<>();
        for (Entity entity : from.getAllEntities()) {
            if (entity instanceof EntityMaid maid
                    && maid.isAlive()
                    && maid.getOwner() == player
                    && !maid.isHomeModeEnable()) {
                candidates.add(maid);
            }
        }

        int moved = 0;
        for (EntityMaid maid : candidates) {
            BlockPos anchor = player.blockPosition();
            // 1.20.1 只有带 Set<RelativeMovement> 的签名；空集合 = 坐标全部按绝对值处理
            maid.teleportTo(to, player.getX(), player.getY(), player.getZ(),
                    Set.<RelativeMovement>of(), maid.getYRot(), maid.getXRot());
            rebaseSchedule(maid, anchor);
            moved++;
        }
        return moved;
    }

    /**
     * 把她的"家"搬到新维度。
     * <p>
     * 车万女仆没有独立的家坐标，作息 AI 认的是 {@link SchedulePos} 的三个点加一个维度字段。
     * 只搬坐标不改维度，她会拿着新维度的坐标去旧世界找家；只改维度不搬坐标，她会跑回旧坐标
     * 那一片空地待着。两样必须一起改，见 {@code BlueprintBuildController} 里同一段处理。
     */
    private static void rebaseSchedule(EntityMaid maid, BlockPos anchor) {
        SchedulePos schedule = maid.getSchedulePos();
        if (schedule == null) {
            return;
        }
        schedule.setDimension(maid.level().dimension().location());
        schedule.setWorkPos(anchor);
        schedule.setIdlePos(anchor);
    }
}
