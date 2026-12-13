package org.perazimchurch.app.ai.local;

/** Resource limits for the optional on-device model. The rest of the assistant remains usable without Qwen. */
final class AiDeviceBudget {
    static final long MIB = 1024L * 1024L;
    static final long DOWNLOAD_RESERVE_BYTES = 256L * MIB;
    static final long MIN_AVAILABLE_RAM_BYTES = 1024L * MIB;

    private AiDeviceBudget() {}

    static long requiredDownloadSpace(long modelBytes, long partialBytes) {
        long remaining = Math.max(0L, modelBytes - Math.max(0L, partialBytes));
        return remaining + DOWNLOAD_RESERVE_BYTES;
    }

    static boolean hasInferenceMemory(boolean lowRamDevice, boolean systemLowMemory, long availableBytes) {
        return !lowRamDevice && !systemLowMemory && availableBytes >= MIN_AVAILABLE_RAM_BYTES;
    }

    static long requiredMiB(long bytes) {
        return (bytes + MIB - 1L) / MIB;
    }
}
