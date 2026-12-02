package com.example.blueprint.dimension;

import com.example.blueprint.BlueprintMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * 建筑维度的坐标与落点。
 * <p>
 * 维度本身定义在 {@code data/maidconstruction/dimension[_type]/build_room.json}，
 * 这里是代码侧的入口。落点定在地表之上：那个超平坦只有基岩 + 两层石头 + 一层表层，
 * 地表在 y=3，所以站在 y=4。
 * <p>
 * 这个类**不引用任何第三方类型**，谁都能安全地调。
 */
public final class BuildRoom {

    public static final ResourceKey<Level> KEY = ResourceKey.create(
            Registries.DIMENSION,
            new ResourceLocation(BlueprintMod.MOD_ID, "build_room"));

    public static final double SPAWN_X = 0.5D;
    public static final double SPAWN_Y = 4.0D;
    public static final double SPAWN_Z = 0.5D;

    private BuildRoom() {
    }
}
