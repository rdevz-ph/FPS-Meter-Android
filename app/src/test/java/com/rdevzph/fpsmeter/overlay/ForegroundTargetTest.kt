package com.rdevzph.fpsmeter.overlay

import org.junit.Assert.*
import org.junit.Test

class ForegroundTargetTest {
    private fun focused(pkg:String) = ForegroundTarget.eligible(ForegroundTarget.resolve(
        "mFocusedApp=old.game/.Main\nmCurrentFocus=Window{a u0 $pkg/.Main}") { error("unexpected poll") }, "vendor.home")
    @Test fun focusOverridesStaleAppOnHomeMediaAndGameChanges() {
        assertEquals("first.game",focused("first.game"))
        assertNull(focused("vendor.home"))
        assertNull(focused("com.android.launcher3"))
        assertEquals("com.google.android.youtube",focused("com.google.android.youtube"))
        assertEquals("other.game",focused("other.game"))
        assertNull(focused("com.rdevzph.fpsmeter"))
    }
    @Test fun nonFocusableMenuKeepsUnderlyingActivityButUnknownFocusCannotReviveHistory() {
        assertEquals("first.game",ForegroundTarget.resolve("mCurrentFocus=Window{com.rdevzph.fpsmeter overlay}") {
            "topResumedActivity=ActivityRecord{u0 first.game/.Play}" })
        assertNull(ForegroundTarget.resolve("mCurrentFocus=null") { "mResumedActivity=old.game/.Main" })
        assertNull(ForegroundTarget.resolve("mFocusedApp=old.game/.Main") { "" })
        assertNull(ForegroundTarget.resolve("mCurrentFocus=a.game/.A\nmCurrentFocus=b.game/.B") { "" })
    }
}
