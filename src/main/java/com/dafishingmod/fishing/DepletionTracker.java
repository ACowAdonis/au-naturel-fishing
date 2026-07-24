package com.dafishingmod.fishing;

import com.dafishingmod.DaFishingMod;
import com.dafishingmod.DaFishingModConfig;
import com.dafishingmod.util.RegionKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks recent fish catches per area and computes depletion-based catch probability.
 * Uses a 64x64 block grid as a spatial index for efficient distance queries.
 * Persists to world save via SavedData (stored in the overworld).
 */
public class DepletionTracker extends SavedData {

    private static final String DATA_NAME = "dafishingmod_depletion";

    private final ConcurrentHashMap<RegionKey, List<CatchRecord>> catchHistory = new ConcurrentHashMap<>();

    public DepletionTracker() {}

    /**
     * Gets the DepletionTracker for the given server, loading from disk if needed.
     * Data is stored in the overworld regardless of which dimension catches occur in.
     */
    public static DepletionTracker get(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(
                DepletionTracker::load, DepletionTracker::new, DATA_NAME
        );
    }

    public void recordCatch(int blockX, int blockZ, ResourceKey<Level> dimension) {
        RegionKey key = RegionKey.fromBlockPos(blockX, blockZ, dimension);
        catchHistory.computeIfAbsent(key, k -> new ArrayList<>())
                .add(new CatchRecord(blockX, blockZ, System.currentTimeMillis()));
        setDirty();
    }

    /**
     * Computes the catch success probability at a position based on nearby recent catches.
     * Scans the 3x3 grid of regions around the position (covering 192x192 blocks),
     * then applies distance-weighted depletion from each catch within the configured radius.
     */
    public double getSuccessProbability(int blockX, int blockZ, ResourceKey<Level> dimension) {
        long now = System.currentTimeMillis();
        long windowMs = DaFishingModConfig.depletionWindowMinutes.get() * 60_000L;
        int radius = DaFishingModConfig.depletionRadius.get();
        double radiusSq = (double) radius * radius;
        double maxScore = DaFishingModConfig.depletionMaxScore.get();
        double minProb = DaFishingModConfig.depletionMinProbability.get();

        int regionX = blockX >> 6;
        int regionZ = blockZ >> 6;

        double score = 0.0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                RegionKey key = new RegionKey(regionX + dx, regionZ + dz, dimension);
                List<CatchRecord> records = catchHistory.get(key);
                if (records == null) continue;

                for (CatchRecord record : records) {
                    long age = now - record.timestamp();
                    if (age > windowMs) continue;

                    double distX = blockX - record.x();
                    double distZ = blockZ - record.z();
                    double distSq = distX * distX + distZ * distZ;

                    if (distSq >= radiusSq) continue;

                    double dist = Math.sqrt(distSq);
                    double distanceWeight = 1.0 - (dist / radius);
                    double timeWeight = 1.0 - ((double) age / windowMs);
                    score += distanceWeight * timeWeight;
                }
            }
        }

        if (score <= 0.0) return 1.0;
        if (score >= maxScore) return minProb;

        return 1.0 - (score / maxScore) * (1.0 - minProb);
    }

    /**
     * Removes catch records older than the depletion time window.
     * Called periodically from the server tick handler.
     */
    public void cleanup() {
        long now = System.currentTimeMillis();
        long windowMs = DaFishingModConfig.depletionWindowMinutes.get() * 60_000L;
        boolean removed = false;

        Iterator<Map.Entry<RegionKey, List<CatchRecord>>> it = catchHistory.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<RegionKey, List<CatchRecord>> entry = it.next();
            if (entry.getValue().removeIf(record -> now - record.timestamp() > windowMs)) {
                removed = true;
            }
            if (entry.getValue().isEmpty()) {
                it.remove();
            }
        }

        if (removed) {
            setDirty();
        }
    }

    // --- SavedData serialization ---

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag regionList = new ListTag();

        for (Map.Entry<RegionKey, List<CatchRecord>> entry : catchHistory.entrySet()) {
            RegionKey key = entry.getKey();
            List<CatchRecord> records = entry.getValue();
            if (records.isEmpty()) continue;

            CompoundTag regionTag = new CompoundTag();
            regionTag.putInt("rx", key.x());
            regionTag.putInt("rz", key.z());
            regionTag.putString("dim", key.dimension().location().toString());

            ListTag catchList = new ListTag();
            for (CatchRecord record : records) {
                CompoundTag catchTag = new CompoundTag();
                catchTag.putInt("x", record.x());
                catchTag.putInt("z", record.z());
                catchTag.putLong("t", record.timestamp());
                catchList.add(catchTag);
            }
            regionTag.put("catches", catchList);
            regionList.add(regionTag);
        }

        tag.put("regions", regionList);
        DaFishingMod.LOGGER.debug("[dafishingmod] Saved {} depletion regions", regionList.size());
        return tag;
    }

    public static DepletionTracker load(CompoundTag tag) {
        DepletionTracker tracker = new DepletionTracker();
        ListTag regionList = tag.getList("regions", Tag.TAG_COMPOUND);
        long now = System.currentTimeMillis();
        long windowMs = DaFishingModConfig.depletionWindowMinutes.get() * 60_000L;
        int totalRecords = 0;
        int expiredRecords = 0;

        for (int i = 0; i < regionList.size(); i++) {
            CompoundTag regionTag = regionList.getCompound(i);
            int rx = regionTag.getInt("rx");
            int rz = regionTag.getInt("rz");
            ResourceKey<Level> dimension = ResourceKey.create(
                    Registries.DIMENSION, new ResourceLocation(regionTag.getString("dim")));
            RegionKey key = new RegionKey(rx, rz, dimension);

            ListTag catchList = regionTag.getList("catches", Tag.TAG_COMPOUND);
            List<CatchRecord> records = new ArrayList<>();
            for (int j = 0; j < catchList.size(); j++) {
                CompoundTag catchTag = catchList.getCompound(j);
                long timestamp = catchTag.getLong("t");
                // Skip expired records on load
                if (now - timestamp > windowMs) {
                    expiredRecords++;
                    continue;
                }
                records.add(new CatchRecord(catchTag.getInt("x"), catchTag.getInt("z"), timestamp));
                totalRecords++;
            }

            if (!records.isEmpty()) {
                tracker.catchHistory.put(key, records);
            }
        }

        DaFishingMod.LOGGER.info("[dafishingmod] Loaded {} depletion records ({} expired and discarded)",
                totalRecords, expiredRecords);
        return tracker;
    }
}
