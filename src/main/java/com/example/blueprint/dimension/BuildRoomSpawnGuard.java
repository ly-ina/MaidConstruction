package com.example.blueprint.dimension;

import com.example.blueprint.BlueprintMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 建筑维度不自然刷怪。
 * <p>
 * <b>为什么光靠 {@code monster_spawn_light_level: 0} 不够。</b> 那个字段只管"亮度要求"，
 * 而车万女仆的女仆妖精走的是它自己的生成配置：{@code MobSpawnInfoRegistry.addMobSpawnInfo}
 * 挂在 {@link LevelEvent.PotentialSpawns} 上，把妖精塞进该维度的自然生成列表。
 * 它只看 {@code MaidFairyBlacklistDimension}，而那个黑名单默认只有下界/末地/暮色森林，
 * 任何自定义维度都被当成野外。
 * <p>
 * <b>{@code getSpawnerDataList()} 是只读视图，不能 clear。</b> 直接对着它 clear 会抛
 * {@code UnsupportedOperationException}（2.2.0 第一次尝试就是这么把服务器 tick 崩掉的，
 * 表现是"进维度直接连接丢失"）。Forge 提供的是 {@link LevelEvent.PotentialSpawns#removeSpawnerData}
 * ——先拷一份快照，再逐个摘，才不碰那个只读视图。
 * <p>
 * 用 {@link EventPriority#LOWEST} 保证在 TLM（默认优先级）把数据加进来之后再清。
 * 保留 {@code FinalizeSpawn} 那层作为兜底。
 */
@Mod.EventBusSubscriber(modid = BlueprintMod.MOD_ID)
public final class BuildRoomSpawnGuard {

    /** 只在第一次清空时打一条日志，避免每次刷怪检查都刷屏 */
    private static boolean announced = false;

    private BuildRoomSpawnGuard() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPotentialSpawns(LevelEvent.PotentialSpawns event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(BuildRoom.KEY)) {
            return;
        }

        // 先拷快照：遍历过程中 removeSpawnerData 会改底层集合，不能边遍历边摘
        List<MobSpawnSettings.SpawnerData> snapshot = new ArrayList<>(event.getSpawnerDataList());
        if (snapshot.isEmpty()) {
            return;
        }
        for (MobSpawnSettings.SpawnerData data : snapshot) {
            event.removeSpawnerData(data);
        }
        if (!announced) {
            announced = true;
            BlueprintMod.LOGGER.info("[建筑维度] 已拦下 {} 条自然生成（{} 类）",
                    snapshot.size(), event.getMobCategory());
        }
    }

    @SubscribeEvent
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        ServerLevel level = event.getLevel().getLevel();
        if (!level.dimension().equals(BuildRoom.KEY)) {
            return;
        }
        if (isNatural(event.getSpawnType())) {
            event.setCanceled(true);
        }
    }

    private static boolean isNatural(MobSpawnType type) {
        return type == MobSpawnType.NATURAL
                || type == MobSpawnType.CHUNK_GENERATION
                || type == MobSpawnType.STRUCTURE
                || type == MobSpawnType.PATROL;
    }
}
