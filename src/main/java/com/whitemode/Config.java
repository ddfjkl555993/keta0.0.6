package com.whitemode;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class Config {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
    public static final ModConfigSpec.BooleanValue DESTROY_BLOCKS = B.define("destroyBlocks", true);
    public static final ModConfigSpec.BooleanValue LOAD_CHUNKS = B.comment("Generate/load far chunks so attacks reach their full range")
            .define("loadChunksForAttacks", true);
    public static final ModConfigSpec.BooleanValue DEBRIS = B.comment("Blocks get thrown around by attacks").define("flyingDebris", true);
    public static final ModConfigSpec.IntValue BLOCKS_PER_TICK = B.defineInRange("maxBlocksPerTick", 50000, 1000, 1000000);
    public static final ModConfigSpec SPEC = B.build();
}
