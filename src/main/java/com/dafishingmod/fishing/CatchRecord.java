package com.dafishingmod.fishing;

/**
 * Records the position and time of a single fish catch for depletion tracking.
 */
public record CatchRecord(int x, int z, long timestamp) {
}
