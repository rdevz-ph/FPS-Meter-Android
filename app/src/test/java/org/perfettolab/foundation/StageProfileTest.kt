package org.perfettolab.foundation

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class StageProfileTest {
    @Test fun checkpointsSurviveInterruptedStagesAndRejectStaleAttempts() {
        val dir=Files.createTempDirectory("profile-test").toFile(); val file=dir.resolve("profile.txt")
        val id="01234567-89ab-cdef-0123-456789abcdef"; var now=1000L
        val profile=StageProfile(file,id,{ now },{ 1_000_000L to 100L })
        now=1200; profile.enter("trace_ingestion_and_finalization")
        now=5200; profile.enter("phase03a_sql_and_jni")
        now=6200; profile.observe(1234); profile.checkpoint()
        now=9000
        val recovered=StageProfile.summary(file,id,now)
        assertTrue(recovered.contains("Last checkpoint stage: phase03a_sql_and_jni"))
        assertTrue(recovered.contains("duration.trace_ingestion_and_finalization=4000"))
        assertTrue(recovered.contains("1234 KiB")); assertTrue(recovered.contains("8000 ms"))
        assertTrue(StageProfile.summary(file,"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",now).contains("does not match"))
    }
    @Test fun missingMeasurementsAreNotZero() {
        val dir=Files.createTempDirectory("profile-test").toFile(); val file=dir.resolve("profile.txt")
        val id="01234567-89ab-cdef-0123-456789abcdef"
        StageProfile(file,id,{ 1000L },{ null to null })
        assertTrue(file.readText().contains("memory.worker_initialization=unavailable,unavailable"))
        assertTrue(StageProfile.summary(file,id,2000).contains("unavailable KiB"))
    }
    @Test fun interruptedIngestionSqlAndAnalysisRemainDistinguishable() {
        val root=Files.createTempDirectory("profile-interruption").toFile()
        val id="01234567-89ab-cdef-0123-456789abcdef"; var now=100L
        for(stage in listOf("trace_ingestion_and_finalization","phase03a_sql_and_jni","phase03d1_sql_and_jni","diagnostic_pipeline")) {
            val file=root.resolve("$stage.txt"); val profile=StageProfile(file,id,{ now },{ 1000L to 20L })
            now+=10; profile.enter(stage); now+=5
            assertTrue(StageProfile.summary(file,id,now).contains("Last checkpoint stage: $stage"))
        }
    }
    @Test fun checkpointRetainsDiagnosticBuildTimeout() {
        val file=Files.createTempDirectory("profile-build").toFile().resolve("profile.txt")
        val id="01234567-89ab-cdef-0123-456789abcdef"
        StageProfile(file,id,{1000L},{1_000_000L to 300L},buildMode="diagnostic",timeoutMs=600_000L)
        val summary=StageProfile.summary(file,id,2000L)
        assertTrue(summary.contains("Checkpoint build: diagnostic; timeout: 600000 ms"))
    }
}
