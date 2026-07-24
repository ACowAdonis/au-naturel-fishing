package com.dafishingmod.event;

import com.dafishingmod.DaFishingMod;
import com.dafishingmod.fishing.DepletionTracker;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = DaFishingMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class DepletionCleanupHandler {

    private static final int CLEANUP_INTERVAL_TICKS = 20 * 60; // once per minute
    private static int tickCounter = 0;

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tickCounter++;
        if (tickCounter >= CLEANUP_INTERVAL_TICKS) {
            tickCounter = 0;
            if (event.getServer() != null) {
                DepletionTracker.get(event.getServer()).cleanup();
            }
        }
    }
}
