package com.example.blueprint.dimension;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 建筑维度的生成器：<b>每个区块一圈黑框、中间白色</b>，格线正好落在区块边界上。
 * <p>
 * <b>为什么用生成器而不是"进维度时填充"。</b> 运行时填充要额外记一份状态（填到哪个区块了、
 * 完成了没有）、要处理玩家中途退出再进来、还要考虑一次铺几十万方块卡不卡。而格线本来就
 * 只由坐标决定——区块内的局部坐标是不是 0 或 15——交给生成器在区块生成时算，
 * 状态为零、无限延伸、也天然"锁定"（坐标不变，图案就不变）。
 * <p>
 * 分层固定四格：y=0 基岩、y=1~2 石头、y=3 表层。与
 * {@code dimension_type/build_room.json} 里的 {@code min_y: 0, height: 256} 必须保持一致，
 * 否则地表高度会和 heightmap 对不上，玩家会被塞进地里或者悬空。
 * <p>
 * <b>结构必须另外关。</b> flat 生成器有 {@code structure_overrides} 这个字段，自定义生成器没有，
 * 所以村庄/要塞这类结构要靠两处一起挡：生物群系选 {@code minecraft:the_void}（它本身没有
 * 结构集与地物），以及把 {@link #createStructures} 覆盖成空。
 */
public class CheckerboardGenerator extends ChunkGenerator {

    public static final Codec<CheckerboardGenerator> CODEC = RecordCodecBuilder.create(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, CheckerboardGenerator::new));

    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState WHITE = Blocks.WHITE_CONCRETE.defaultBlockState();
    private static final BlockState BLACK = Blocks.BLACK_CONCRETE.defaultBlockState();

    /** 与 dimension_type 的 height 一致 */
    private static final int HEIGHT = 256;
    /** 表层 y，站上去是 y=4 */
    private static final int SURFACE_Y = 3;

    public CheckerboardGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * 区块内某一格是不是格线。
     * <p>
     * 用 == 0 / == 15 而不是 &lt; 1，是因为后者的可读性更差而结果一样；
     * 相邻两个区块各画各的边，交界处会连成一条两格宽的黑线，视觉上就是区块分隔带。
     */
    private static boolean isGridLine(int localX, int localZ) {
        return localX == 0 || localX == 15 || localZ == 0 || localZ == 15;
    }

    private static BlockState surfaceAt(int localX, int localZ) {
        return isGridLine(localX, localZ) ? BLACK : WHITE;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender,
                                                        RandomState randomState, StructureManager structureManager,
                                                        ChunkAccess chunk) {
        ChunkPos pos = chunk.getPos();
        int minY = getMinY();

        // 两张高度图都要手动更新，否则实体生成、光照和"站不站得住"的判断会失准
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                BlockState surface = surfaceAt(x, z);
                chunk.setBlockState(new BlockPos(x, minY, z), BEDROCK, false);
                chunk.setBlockState(new BlockPos(x, minY + 1, z), STONE, false);
                chunk.setBlockState(new BlockPos(x, minY + 2, z), STONE, false);
                chunk.setBlockState(new BlockPos(x, minY + SURFACE_Y, z), surface, false);
                oceanFloor.update(x, minY + SURFACE_Y, z, surface);
                worldSurface.update(x, minY + SURFACE_Y, z, surface);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structureManager,
                             RandomState randomState, ChunkAccess chunk) {
        // 地形已经在上一步铺完，这里不需要再做任何表面处理
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState,
                             BiomeManager biomeManager, StructureManager structureManager,
                             ChunkAccess chunk, GenerationStep.Carving step) {
        // 不挖洞穴
    }

    /**
     * 不生成任何结构。
     * <p>
     * 基类实现会按生物群系的结构集往区块里摆村庄、要塞、矿洞。这个维度是纯测试场，
     * 结构既会破坏棋盘，也会带来村民和村庄周边的刷怪，所以整个跳过。
     */
    @Override
    public void createStructures(RegistryAccess registryAccess, ChunkGeneratorStructureState state,
                                 StructureManager structureManager, ChunkAccess chunk,
                                 StructureTemplateManager templateManager) {
        // 故意留空
    }

    /**
     * 不生成任何地物（草、花、树，以及 {@code minecraft:void_start_platform}）。
     * <p>
     * 基类会按生物群系的 features 列表逐项生成。换 {@code the_void} 只能去掉大部分，
     * 只要有人（模组、数据包、或某个预设）往那个生物群系里加了 feature，照样会长出来——
     * 那个 33×33 的"虚空起点平台"就是这么凭空出现在棋盘正中的。
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {
        // 故意留空
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        // 建筑维度不生成生物
    }

    @Override
    public int getGenDepth() {
        return HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return 0;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type,
                             LevelHeightAccessor level, RandomState randomState) {
        return SURFACE_Y;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState randomState) {
        BlockState surface = surfaceAt(x & 15, z & 15);
        return new NoiseColumn(getMinY(), new BlockState[]{BEDROCK, STONE, STONE, surface});
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState randomState, BlockPos pos) {
        info.add("maidconstruction:checkerboard @ chunk " + (pos.getX() >> 4) + "," + (pos.getZ() >> 4)
                + " local " + (pos.getX() & 15) + "," + (pos.getZ() & 15));
    }
}
