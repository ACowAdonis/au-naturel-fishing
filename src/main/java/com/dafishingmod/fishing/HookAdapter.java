package com.dafishingmod.fishing;

import com.dafishingmod.DaFishingMod;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;

import java.lang.reflect.Field;

/**
 * Abstracts over vanilla FishingHook and Tide 2's TideFishingHook so that
 * our mod's fishing mechanics work with both. Detection is by class name
 * at runtime -- no compile-time dependency on Tide 2.
 */
public class HookAdapter {

    private static final String HOOK_ACCESSOR_CLASS = "com.li64.tide.registries.entities.misc.fishing.HookAccessor";
    private static final String TIDE_HOOK_CLASS = "com.li64.tide.registries.entities.misc.fishing.TideFishingHook";

    // Tide 2 reflection fields, resolved once on first use
    private static boolean tideReflectionResolved = false;
    private static boolean tideAvailable = false;
    private static Field tideHookField;          // HookAccessor.hook -> TideFishingHook
    private static Field tideTimeUntilLured;     // TideFishingHook.timeUntilLured
    private static Field tideTimeUntilHooked;    // TideFishingHook.timeUntilHooked
    private static Field tideNibble;             // TideFishingHook.nibble
    private static Field tideCurrentState;       // TideFishingHook.currentState
    private static Object tideBobbing;           // FishHookState.BOBBING enum constant

    private final Entity entity;       // the actual hook entity (vanilla FishingHook or TideFishingHook)
    private final boolean isTideHook;

    private HookAdapter(Entity entity, boolean isTideHook) {
        this.entity = entity;
        this.isTideHook = isTideHook;
    }

    /**
     * Attempts to get a HookAdapter for the player's active fishing hook.
     * Returns null if the player is not fishing or the hook type is unrecognised.
     */
    public static HookAdapter get(Player player) {
        FishingHook fishing = player.fishing;
        if (fishing == null) return null;

        resolveTideReflection();

        // Check if this is a Tide 2 HookAccessor
        if (tideAvailable && tideHookField != null
                && fishing.getClass().getName().equals(HOOK_ACCESSOR_CLASS)) {
            try {
                Entity realHook = (Entity) tideHookField.get(fishing);
                if (realHook != null) {
                    return new HookAdapter(realHook, true);
                }
            } catch (Exception e) {
                DaFishingMod.LOGGER.debug("[dafishingmod] Failed to get Tide hook via reflection", e);
            }
            return null;
        }

        // Vanilla FishingHook
        return new HookAdapter(fishing, false);
    }

    public BlockPos blockPosition() {
        return entity.blockPosition();
    }

    public int getId() {
        return entity.getId();
    }

    /**
     * Returns true if the hook is in water and ready for fishing.
     * For vanilla: FishingHook.isInWater()
     * For Tide 2: currentState == BOBBING
     */
    public boolean isActiveInWater() {
        if (isTideHook) {
            try {
                Object state = tideCurrentState.get(entity);
                return state == tideBobbing;
            } catch (Exception e) {
                return false;
            }
        }
        return ((FishingHook) entity).isInWater();
    }

    /**
     * Gets the current timeUntilLured value.
     */
    public int getTimeUntilLured() {
        if (isTideHook) {
            try {
                return tideTimeUntilLured.getInt(entity);
            } catch (Exception e) {
                return -1;
            }
        }
        return ((FishingHook) entity).timeUntilLured;
    }

    /**
     * Gets the current timeUntilHooked value (approach countdown).
     */
    public int getTimeUntilHooked() {
        if (isTideHook) {
            try {
                return tideTimeUntilHooked.getInt(entity);
            } catch (Exception e) {
                return -1;
            }
        }
        return ((FishingHook) entity).timeUntilHooked;
    }

    /**
     * Gets the current nibble value (bite window countdown).
     */
    public int getNibble() {
        if (isTideHook) {
            try {
                return tideNibble.getInt(entity);
            } catch (Exception e) {
                return -1;
            }
        }
        return ((FishingHook) entity).nibble;
    }

    /**
     * Sets the timeUntilLured value. Used for blocking (high value) and
     * resetting after a failed roll (new random wait).
     */
    public void setTimeUntilLured(int value) {
        if (isTideHook) {
            try {
                tideTimeUntilLured.setInt(entity, value);
            } catch (Exception e) {
                DaFishingMod.LOGGER.debug("[dafishingmod] Failed to set Tide timeUntilLured", e);
            }
            return;
        }
        ((FishingHook) entity).timeUntilLured = value;
    }

    /**
     * Triggers the fish approach phase. Called when a probability roll passes.
     *
     * Vanilla: set timeUntilLured = 0. The vanilla catchingFish() method
     * handles the transition when it decrements to 0 inside the > 0 block.
     * Since we run at START phase before entity ticking, setting to 0 here
     * means the entity tick will see 0, skip the timeUntilLured > 0 block,
     * and fall into the else branch. But in vanilla, the else branch for
     * timeUntilLured is the initial setup. So for vanilla we set to 1 and
     * let it decrement to 0 naturally within the block.
     *
     * Tide 2: The state machine requires timeUntilLured to decrement to 0
     * INSIDE the (timeUntilLured > 0) block. If we set it to 0 externally,
     * the else branch reinitializes it. Instead, we set timeUntilLured = 0
     * and directly set timeUntilHooked to start the approach.
     */
    public void triggerApproach(RandomSource random) {
        if (isTideHook) {
            try {
                tideTimeUntilLured.setInt(entity, 0);
                tideTimeUntilHooked.setInt(entity, Mth.nextInt(random, 20, 80));
            } catch (Exception e) {
                DaFishingMod.LOGGER.debug("[dafishingmod] Failed to trigger Tide approach", e);
            }
            return;
        }
        // Vanilla: set to 1 so catchingFish() decrements it to 0 and triggers
        // the approach within the (timeUntilLured > 0) block this tick.
        ((FishingHook) entity).timeUntilLured = 1;
    }

    public boolean isTideHook() {
        return isTideHook;
    }

    private static void resolveTideReflection() {
        if (tideReflectionResolved) return;
        tideReflectionResolved = true;

        try {
            Class<?> accessorClass = Class.forName(HOOK_ACCESSOR_CLASS);
            Class<?> hookClass = Class.forName(TIDE_HOOK_CLASS);

            tideHookField = accessorClass.getDeclaredField("hook");
            tideHookField.setAccessible(true);

            tideTimeUntilLured = hookClass.getDeclaredField("timeUntilLured");
            tideTimeUntilLured.setAccessible(true);

            tideTimeUntilHooked = hookClass.getDeclaredField("timeUntilHooked");
            tideTimeUntilHooked.setAccessible(true);

            tideNibble = hookClass.getDeclaredField("nibble");
            tideNibble.setAccessible(true);

            tideCurrentState = hookClass.getDeclaredField("currentState");
            tideCurrentState.setAccessible(true);

            // Resolve the BOBBING enum constant
            Class<?> stateEnum = null;
            for (Class<?> inner : hookClass.getDeclaredClasses()) {
                if (inner.isEnum() && inner.getSimpleName().equals("FishHookState")) {
                    stateEnum = inner;
                    break;
                }
            }
            if (stateEnum != null) {
                for (Object constant : stateEnum.getEnumConstants()) {
                    if (constant.toString().equals("BOBBING")) {
                        tideBobbing = constant;
                        break;
                    }
                }
            }

            tideAvailable = (tideHookField != null && tideTimeUntilLured != null
                    && tideTimeUntilHooked != null && tideNibble != null
                    && tideCurrentState != null && tideBobbing != null);

            if (tideAvailable) {
                DaFishingMod.LOGGER.info("[dafishingmod] Tide 2 detected -- compatibility enabled");
            }
        } catch (ClassNotFoundException e) {
            // Tide 2 not present -- normal
            tideAvailable = false;
        } catch (Exception e) {
            DaFishingMod.LOGGER.warn("[dafishingmod] Failed to resolve Tide 2 reflection targets", e);
            tideAvailable = false;
        }
    }
}
