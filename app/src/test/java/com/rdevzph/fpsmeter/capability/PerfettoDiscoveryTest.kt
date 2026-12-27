package com.rdevzph.fpsmeter.capability

import org.junit.Assert.*
import org.junit.Test

class PerfettoDiscoveryTest {
    @Test fun onlyLocalSourceNamesCount() {
        val listing = "DATA SOURCES REGISTERED:\nNAME   PRODUCER    DETAILS\n===  =====  ====\n" +
            "other  producer linux.process_stats\nlinux.ftrace  traced_probes (2)"
        assertEquals(setOf("linux.ftrace"), PerfettoDiscovery.advertised(listing))
        assertNull(PerfettoDiscovery.advertised(listing.replace("PRODUCER", "PRODUCER MACHINE")))
        assertNull(PerfettoDiscovery.advertised("permission denied: linux.ftrace"))
    }
}
