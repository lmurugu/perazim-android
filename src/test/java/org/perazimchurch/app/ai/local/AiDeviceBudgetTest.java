package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AiDeviceBudgetTest {
    @Test
    public void downloadKeepsDeviceReserveAndAccountsForResumablePartial() {
        assertEquals(OnDeviceAi.MODEL_BYTES + 256L * AiDeviceBudget.MIB,
                AiDeviceBudget.requiredDownloadSpace(OnDeviceAi.MODEL_BYTES, 0L));
        assertEquals(OnDeviceAi.MODEL_BYTES / 2L + 256L * AiDeviceBudget.MIB,
                AiDeviceBudget.requiredDownloadSpace(OnDeviceAi.MODEL_BYTES, OnDeviceAi.MODEL_BYTES / 2L));
        assertEquals(256L * AiDeviceBudget.MIB,
                AiDeviceBudget.requiredDownloadSpace(OnDeviceAi.MODEL_BYTES, OnDeviceAi.MODEL_BYTES));
    }

    @Test
    public void modelRequiresHealthyDeviceMemoryWithA1GibWorkingSetBudget() {
        assertFalse(AiDeviceBudget.hasInferenceMemory(true, false, 2L * 1024L * AiDeviceBudget.MIB));
        assertFalse(AiDeviceBudget.hasInferenceMemory(false, true, 2L * 1024L * AiDeviceBudget.MIB));
        assertFalse(AiDeviceBudget.hasInferenceMemory(false, false, AiDeviceBudget.MIN_AVAILABLE_RAM_BYTES - 1L));
        assertTrue(AiDeviceBudget.hasInferenceMemory(false, false, AiDeviceBudget.MIN_AVAILABLE_RAM_BYTES));
    }

    @Test
    public void downloadRequirementCanBePresentedAsWholeMebibytes() {
        long required = AiDeviceBudget.requiredDownloadSpace(OnDeviceAi.MODEL_BYTES, 0L);
        assertEquals(725L, AiDeviceBudget.requiredMiB(required));
    }
}
