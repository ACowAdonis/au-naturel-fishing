package com.dafishingmod.event;

import com.dafishingmod.DaFishingMod;
import com.dafishingmod.DaFishingModConfig;
import com.dafishingmod.fishing.DepletionTracker;
import com.dafishingmod.fishing.FishingQualityMap;
import com.dafishingmod.fishing.FishingValidator;
import com.dafishingmod.fishing.HookAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.ItemFishedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = DaFishingMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class FishingEventHandler {

    private static final int MESSAGE_DELAY_TICKS = 40;
    private static final int HARD_BLOCK_LURED_TIME = 1_000_000;
    // Threshold for soft restriction check. Must exceed the maximum per-tick
    // decrement of timeUntilLured (2 during rain) to avoid missed checks.
    private static final int APPROACH_CHECK_THRESHOLD = 3;
    // Minimum ticks between soft rejection messages per player (60 seconds)
    private static final int SOFT_MESSAGE_COOLDOWN_TICKS = 1200;

    /**
     * Tracks hooks in invalid locations, keyed by player UUID.
     * Naturally cleaned up when the player reels in or the hook leaves water.
     */
    private static final Map<UUID, BlockedHookState> blockedHooks = new HashMap<>();
    private static final Map<UUID, Long> lastSoftMessageTick = new HashMap<>();
    // Tracks previous nibble value per player for detecting bite transitions in debug mode
    private static final Map<UUID, Integer> prevNibble = new HashMap<>();

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!(event.level instanceof ServerLevel level)) return;

        boolean debug = DaFishingModConfig.debugMode.get();

        for (Player player : level.players()) {
            HookAdapter hook = HookAdapter.get(player);

            // No hook or not actively fishing in water -- clear any tracked state
            if (hook == null || !hook.isActiveInWater()) {
                UUID uid = player.getUUID();
                int oldNibble = prevNibble.getOrDefault(uid, 0);
                if (debug && oldNibble > 0) {
                    // Hook was removed while nibble was active -- player reeled in
                    if (hook == null) {
                        DaFishingMod.LOGGER.info("[dafishingmod] REEL-IN during bite | nibble was {} | player={}",
                                oldNibble, player.getName().getString());
                    } else {
                        DaFishingMod.LOGGER.info("[dafishingmod] Hook left water during bite | nibble was {} | player={}",
                                oldNibble, player.getName().getString());
                    }
                }
                blockedHooks.remove(uid);
                lastSoftMessageTick.remove(uid);
                prevNibble.remove(uid);
                continue;
            }

            BlockPos bobberPos = hook.blockPosition();
            int hookId = hook.getId();
            boolean validBiome = FishingValidator.isValidBiome(level, bobberPos);
            boolean belowSeaLevel = FishingValidator.isBelowSeaLevel(bobberPos);

            // --- Hard restrictions: biome + sea level ---
            if (!validBiome || !belowSeaLevel) {

                BlockedHookState state = blockedHooks.get(player.getUUID());

                if (state == null || state.hookId != hookId) {
                    // New hook in invalid water -- block the fish from approaching
                    hook.setTimeUntilLured(HARD_BLOCK_LURED_TIME);
                    blockedHooks.put(player.getUUID(), new BlockedHookState(hookId));

                    if (debug) {
                        String biome = level.getBiome(bobberPos).unwrapKey()
                                .map(k -> k.location().toString()).orElse("unknown");
                        DaFishingMod.LOGGER.info("[dafishingmod] Hook blocked at {} Y={} | biome={} valid={} | belowSeaLevel={} | tide={}",
                                bobberPos.toShortString(), bobberPos.getY(), biome, validBiome, belowSeaLevel, hook.isTideHook());
                    }
                } else if (!state.messageSent) {
                    state.ticksBlocked++;
                    if (state.ticksBlocked >= MESSAGE_DELAY_TICKS) {
                        state.messageSent = true;
                        if (!validBiome) {
                            sendFeedback(player, "No fish are biting here. Try casting into the middle of a river or the ocean.");
                        } else {
                            sendFeedback(player, "These waters are too high up for good fishing.");
                        }
                    }
                }
                continue;
            }

            // Valid biome + sea level -- clear any blocked state
            blockedHooks.remove(player.getUUID());

            // --- Soft restrictions: depletion + quality ---
            // Intervene just before the fish starts approaching. We check at
            // a small threshold rather than == 1 because rain can cause a
            // 2-tick decrement, and the approach starts within the same entity
            // tick that timeUntilLured reaches 0. Running at START phase
            // ensures we act before entity ticking.
            int luredTime = hook.getTimeUntilLured();
            if (luredTime > 0 && luredTime <= APPROACH_CHECK_THRESHOLD) {
                int bx = bobberPos.getX();
                int bz = bobberPos.getZ();

                double quality = FishingQualityMap.getQuality(level.getSeed(), bx, bz);
                double depletionFactor = DepletionTracker.get(level.getServer()).getSuccessProbability(
                        bx, bz, level.dimension());
                double combinedProbability = quality * depletionFactor;
                double roll = level.random.nextDouble();

                if (roll > combinedProbability) {
                    // Fish decided not to approach -- wait for another attempt
                    int newWait = 100 + level.random.nextInt(500);
                    hook.setTimeUntilLured(newWait);

                    if (debug) {
                        DaFishingMod.LOGGER.info("[dafishingmod] Approach REJECTED at {} | quality={} depletion={} combined={} roll={} | next attempt in {}t | tide={}",
                                bobberPos.toShortString(),
                                String.format("%.3f", quality), String.format("%.3f", depletionFactor),
                                String.format("%.3f", combinedProbability), String.format("%.3f", roll), newWait, hook.isTideHook());
                        player.displayClientMessage(Component.literal(
                                String.format("REJECTED | Q:%.2f D:%.2f P:%.2f R:%.2f | wait %ds",
                                        quality, depletionFactor, combinedProbability, roll, newWait / 20)
                        ), true);
                    } else {
                        sendSoftFeedback(player, level, quality, depletionFactor);
                    }
                } else {
                    // Roll passed -- trigger the fish approach
                    hook.triggerApproach(level.random);

                    if (debug) {
                        DaFishingMod.LOGGER.info("[dafishingmod] Approach ALLOWED at {} | quality={} depletion={} combined={} roll={} | tide={}",
                                bobberPos.toShortString(),
                                String.format("%.3f", quality), String.format("%.3f", depletionFactor),
                                String.format("%.3f", combinedProbability), String.format("%.3f", roll), hook.isTideHook());
                        player.displayClientMessage(Component.literal(
                                String.format("ALLOWED | Q:%.2f D:%.2f P:%.2f R:%.2f",
                                        quality, depletionFactor, combinedProbability, roll)
                        ), true);
                    }
                }
            }

            // --- Debug: bite phase tracking ---
            if (debug) {
                UUID uid = player.getUUID();
                int nibble = hook.getNibble();
                int oldNibble = prevNibble.getOrDefault(uid, 0);

                if (nibble > 0 && oldNibble == 0) {
                    // Fish just bit -- nibble window started
                    int hooked = hook.getTimeUntilHooked();
                    DaFishingMod.LOGGER.info("[dafishingmod] BITE START | nibble={} (~{}s window) | lured={} hooked={} | tide={} | player={}",
                            nibble, String.format("%.1f", nibble / 20.0),
                            hook.getTimeUntilLured(), hooked, hook.isTideHook(),
                            player.getName().getString());
                    player.displayClientMessage(Component.literal(
                            String.format("BITE! %d ticks (%.1fs) to reel in", nibble, nibble / 20.0)
                    ), true);
                } else if (nibble == 0 && oldNibble > 0) {
                    // Nibble expired or player caught fish -- if no ItemFished event
                    // follows, the player missed the window
                    DaFishingMod.LOGGER.info("[dafishingmod] BITE ENDED | was {} ticks remaining | player={}",
                            oldNibble, player.getName().getString());
                } else if (nibble > 0 && nibble % 10 == 0) {
                    // Log every 10 ticks during the bite window to reduce spam
                    DaFishingMod.LOGGER.info("[dafishingmod] BITE ACTIVE | nibble={} (~{}s left) | player={}",
                            nibble, String.format("%.1f", nibble / 20.0),
                            player.getName().getString());
                }

                prevNibble.put(uid, nibble);
            }
        }
    }

    /**
     * Records successful catches for depletion tracking.
     * Uses LOW priority so other mods can cancel the event first -- we only
     * record catches that actually went through.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemFished(ItemFishedEvent event) {
        if (event.isCanceled()) return;

        FishingHook hook = event.getHookEntity();
        if (!(hook.level() instanceof ServerLevel level)) return;

        // For Tide 2, the event's hook entity is the HookAccessor which
        // delegates blockPosition() to the real hook, so this works correctly.
        BlockPos bobberPos = hook.blockPosition();
        DepletionTracker tracker = DepletionTracker.get(level.getServer());
        tracker.recordCatch(bobberPos.getX(), bobberPos.getZ(), level.dimension());

        if (DaFishingModConfig.debugMode.get()) {
            double depletionAfter = tracker.getSuccessProbability(
                    bobberPos.getX(), bobberPos.getZ(), level.dimension());
            Player player = event.getEntity();
            StringBuilder dropInfo = new StringBuilder();
            for (int i = 0; i < event.getDrops().size(); i++) {
                net.minecraft.world.item.ItemStack stack = event.getDrops().get(i);
                if (i > 0) dropInfo.append(", ");
                dropInfo.append(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()))
                        .append(" x").append(stack.getCount());
            }
            DaFishingMod.LOGGER.info("[dafishingmod] CATCH recorded at {} | drops=[{}] | hookPos=({}, {}, {}) playerPos=({}, {}, {}) | dist={} | depletion={} | hookClass={} | player={}",
                    bobberPos.toShortString(),
                    dropInfo,
                    String.format("%.1f", hook.getX()), String.format("%.1f", hook.getY()), String.format("%.1f", hook.getZ()),
                    String.format("%.1f", player.getX()), String.format("%.1f", player.getY()), String.format("%.1f", player.getZ()),
                    String.format("%.1f", Math.sqrt(hook.distanceToSqr(player))),
                    String.format("%.3f", depletionAfter),
                    hook.getClass().getSimpleName(),
                    player.getName().getString());
        }
    }

    private static void sendSoftFeedback(Player player, ServerLevel level, double quality, double depletionFactor) {
        if (!DaFishingModConfig.showFeedbackMessages.get()) return;

        long currentTick = level.getGameTime();
        Long lastTick = lastSoftMessageTick.get(player.getUUID());
        if (lastTick != null && currentTick - lastTick < SOFT_MESSAGE_COOLDOWN_TICKS) return;

        lastSoftMessageTick.put(player.getUUID(), currentTick);

        String message;
        if (depletionFactor < 0.4 && quality >= 0.4) {
            message = "These waters have been fished hard lately. Try somewhere new.";
        } else if (quality < 0.4 && depletionFactor >= 0.4) {
            message = "The fishing doesn't seem great around here. Try further afield.";
        } else if (quality < 0.4 && depletionFactor < 0.4) {
            message = "The waters are quiet and fished out. Best to move on.";
        } else {
            message = "Nothing bites... patience.";
        }

        player.displayClientMessage(Component.literal(message), true);
    }

    private static void sendFeedback(Player player, String message) {
        if (DaFishingModConfig.showFeedbackMessages.get()) {
            player.displayClientMessage(Component.literal(message), true);
        }
    }

    private static class BlockedHookState {
        final int hookId;
        int ticksBlocked;
        boolean messageSent;

        BlockedHookState(int hookId) {
            this.hookId = hookId;
            this.ticksBlocked = 0;
            this.messageSent = false;
        }
    }
}
