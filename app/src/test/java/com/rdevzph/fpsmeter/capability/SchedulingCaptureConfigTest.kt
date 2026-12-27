package com.rdevzph.fpsmeter.capability

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SchedulingCaptureConfigTest {
    @Test fun reproducesReviewedWireBytesAndNeverSilentlyShortensRequests() {
        val id = UUID.fromString("00000000-0000-4000-a000-000000000123")
        val hex = "0a05088008200112500a4e0a0c6c696e75782e6674726163651000a2063b0a1273636865642f73636865645f7377697463680a1273636865642f73636865645f77616b696e670a117461736b2f7461736b5f6e65777461736b121e0a1c0a136c696e75782e70726f636573735f73746174731000ba06021001188827400148e8075080808004b20124"
        val prefix = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(prefix + id.toString().toByteArray(), SchedulingCaptureConfig.encode(id, 5, 5))
        assertThrows(IllegalArgumentException::class.java) { SchedulingCaptureConfig.encode(id, 60, 5) }
        assertFalse(SchedulingCaptureConfig.encode(id, 60, 60).contentEquals(SchedulingCaptureConfig.encode(id, 5, 60)))
    }
}
