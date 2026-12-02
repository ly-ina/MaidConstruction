package com.example.blueprint.registry;

import com.example.blueprint.BlueprintMod;
import com.example.blueprint.dimension.CheckerboardGenerator;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * 自定义区块生成器。
 * <p>
 * 注册的是 <b>Codec</b> 而不是生成器实例：1.20.1 的世界生成器由 datapack 按 id 反序列化出来，
 * 所以建筑维度的 {@code dimension/build_room.json} 里写 {@code "type": "maidconstruction:checkerboard"}
 * 就能拿到这里注册的那个。
 */
public final class ModChunkGenerators {

    public static final DeferredRegister<Codec<? extends ChunkGenerator>> GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, BlueprintMod.MOD_ID);

    public static final RegistryObject<Codec<? extends ChunkGenerator>> CHECKERBOARD =
            GENERATORS.register("checkerboard", () -> CheckerboardGenerator.CODEC);

    private ModChunkGenerators() {
    }
}
