package com.dafishingmod;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(DaFishingMod.MOD_ID)
public class DaFishingMod {
    public static final String MOD_ID = "dafishingmod";
    public static final Logger LOGGER = LogUtils.getLogger();

    public DaFishingMod() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, DaFishingModConfig.SPEC);
    }
}
