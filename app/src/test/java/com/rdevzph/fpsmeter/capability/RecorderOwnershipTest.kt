package com.rdevzph.fpsmeter.capability

import com.rdevzph.fpsmeter.capability.RecorderOwnership.Strategy
import com.rdevzph.fpsmeter.capability.RecorderOwnership.Visibility
import org.junit.Assert.assertEquals
import org.junit.Test

class RecorderOwnershipTest {
    @Test fun legacyVisibilityOffersReviewWhileModernRequiresVerifiedAbsence() {
        assertEquals(Strategy.EXACT_SESSION, RecorderOwnership.resolve(true, true, Visibility.AUTHORITATIVE, 0))
        assertEquals(Strategy.READ_ONLY, RecorderOwnership.resolve(true, true, Visibility.AUTHORITATIVE, 1))
        assertEquals(Strategy.CONNECTION_REVIEW, RecorderOwnership.resolve(true, true, Visibility.OMITTED, -1))
        assertEquals(Strategy.CONNECTION_REVIEW, RecorderOwnership.resolve(true, true, Visibility.UNAVAILABLE, -1))
        assertEquals(Strategy.READ_ONLY, RecorderOwnership.resolve(true, true, Visibility.UNKNOWN, -1))
    }

    @Test fun advertisementsAloneDoNotPickARecordingStrategy() {
        assertEquals(Strategy.READ_ONLY, RecorderOwnership.resolve(false, true, Visibility.AUTHORITATIVE, 0))
        assertEquals(Strategy.READ_ONLY, RecorderOwnership.resolve(true, false, Visibility.AUTHORITATIVE, 0))
    }
}
