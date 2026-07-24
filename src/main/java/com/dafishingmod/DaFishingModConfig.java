package com.dafishingmod;

import net.minecraftforge.common.ForgeConfigSpec;

public class DaFishingModConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue enableBiomeRestriction;
    public static final ForgeConfigSpec.BooleanValue allowBeach;
    public static final ForgeConfigSpec.BooleanValue allowSwamp;
    public static final ForgeConfigSpec.BooleanValue allowStonyShore;
    public static final ForgeConfigSpec.IntValue seaLevel;
    public static final ForgeConfigSpec.IntValue seaLevelTolerance;

    public static final ForgeConfigSpec.IntValue depletionWindowMinutes;
    public static final ForgeConfigSpec.IntValue depletionRadius;
    public static final ForgeConfigSpec.DoubleValue depletionMaxScore;
    public static final ForgeConfigSpec.DoubleValue depletionMinProbability;

    public static final ForgeConfigSpec.IntValue qualityRegionSize;
    public static final ForgeConfigSpec.DoubleValue qualityMinimum;

    public static final ForgeConfigSpec.BooleanValue showFeedbackMessages;
    public static final ForgeConfigSpec.BooleanValue debugMode;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.push("biome");
        enableBiomeRestriction = builder
                .comment("If true, fishing is restricted to allowed biome types (ocean, river, and optionally beach/swamp)")
                .define("enableRestriction", true);
        allowBeach = builder
                .comment("Allow fishing in beach biomes")
                .define("allowBeach", true);
        allowSwamp = builder
                .comment("Allow fishing in swamp biomes")
                .define("allowSwamp", true);
        allowStonyShore = builder
                .comment("Allow fishing in stony shore biomes")
                .define("allowStonyShore", true);
        seaLevel = builder
                .comment("Base sea level. Vanilla overworld sea level is 63.")
                .defineInRange("seaLevel", 63, 0, 320);
        seaLevelTolerance = builder
                .comment("Additional blocks above sea level where fishing is still allowed. Covers beachside pools and slight elevation.")
                .defineInRange("seaLevelTolerance", 10, 0, 50);
        builder.pop();

        builder.push("depletion");
        depletionWindowMinutes = builder
                .comment("Time window in minutes for tracking catches in an area. Catches older than this are forgotten. (120 min = 6 in-game days)")
                .defineInRange("windowMinutes", 120, 1, 1440);
        depletionRadius = builder
                .comment("Radius in blocks around a catch that contributes to area depletion")
                .defineInRange("radius", 48, 8, 256);
        depletionMaxScore = builder
                .comment("Effective weighted catch score at which an area is considered fully depleted. Higher values require more fishing to deplete an area.")
                .defineInRange("maxScore", 15.0, 1.0, 200.0);
        depletionMinProbability = builder
                .comment("Minimum catch probability when an area is fully depleted (0.0 to 1.0)")
                .defineInRange("minProbability", 0.05, 0.0, 1.0);
        builder.pop();

        builder.push("quality");
        qualityRegionSize = builder
                .comment("Grid spacing in blocks for fishing quality regions. Larger = broader quality zones.")
                .defineInRange("regionSize", 256, 64, 2048);
        qualityMinimum = builder
                .comment("Minimum fishing quality any area can have (0.0 to 1.0). Higher = less variation.")
                .defineInRange("minimum", 0.3, 0.0, 1.0);
        builder.pop();

        builder.push("feedback");
        showFeedbackMessages = builder
                .comment("Show action bar messages when a catch fails")
                .define("showMessages", true);
        debugMode = builder
                .comment("Enable debug logging and detailed action bar messages showing quality, depletion, and probability values")
                .define("debugMode", false);
        builder.pop();

        SPEC = builder.build();
    }
}
