package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class PublicationIndexTest {
    private val a="11111111-1111-1111-1111-111111111111"
    private val b="22222222-2222-2222-2222-222222222222"
    @Test fun cancellationAfterCompletedReportKeepsThePublishedAttempt() {
        val root=Files.createTempDirectory("publication-cancel").toFile()
        val legacy={ PublicationSelection() }
        PublicationIndex.update(root,legacy,{ PublicationSelection(bundle=a) })
        assertFalse(PublicationIndex.mayPublishDiagnostic(false,"cancelled","complete: diagnostic prepared"))
        assertFalse(PublicationIndex.mayPublishDiagnostic(false,"cancelled",null))
        assertEquals(a,PublicationIndex.read(root,legacy).bundle)
        assertEquals("bundle:$a",PublicationIndex.report(PublicationIndex.read(root,legacy)))
    }
    @Test fun staleAndStoppedSupervisorsCannotPublish() {
        assertTrue(PublicationIndex.ownsAttempt(a,a,a,false))
        assertFalse(PublicationIndex.ownsAttempt(a,b,b,false))
        assertFalse(PublicationIndex.ownsAttempt(a,a,b,false))
        assertFalse(PublicationIndex.ownsAttempt(a,a,a,true))
    }
    @Test fun interruptionAndRestartKeepPreviousBundle() {
        val root=Files.createTempDirectory("publication-index").toFile()
        val legacy={ PublicationSelection() }
        PublicationIndex.update(root,legacy,{ PublicationSelection(bundle=a) })
        assertThrows(IllegalStateException::class.java) { PublicationIndex.update(root,legacy,{ PublicationSelection(bundle=b) },{ error("interrupted") }) }
        val afterRestart=PublicationIndex.read(root,legacy)
        assertEquals(a,afterRestart.bundle)
        assertEquals("$a/bundle/evidence.json",PublicationIndex.evidence(afterRestart))
        assertEquals("$a/bundle/windows.json",PublicationIndex.windows(afterRestart))
        assertEquals("bundle:$a",PublicationIndex.report(afterRestart))
        PublicationIndex.update(root,legacy,{ PublicationSelection(bundle=b) })
        assertEquals(b,PublicationIndex.read(root,legacy).bundle)
    }
    @Test fun legacyReportsRemainAccessibleAndMatchingBundleMigrates() {
        assertEquals(a,PublicationIndex.legacy("$a/bundle/evidence.json","bundle:$a").bundle)
        val old=PublicationIndex.legacy("$a/evidence.json",b)
        assertEquals("$a/evidence.json",PublicationIndex.evidence(old))
        assertEquals(b,PublicationIndex.report(old))
    }
    @Test fun corruptSelectionFailsClosed() {
        val root=Files.createTempDirectory("publication-corrupt").toFile()
        root.resolve("publication-selection.json").writeText("{broken")
        assertThrows(Exception::class.java) { PublicationIndex.read(root) { PublicationSelection(bundle=a) } }
    }
}
