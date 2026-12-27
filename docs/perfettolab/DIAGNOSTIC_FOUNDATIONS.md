# Diagnostic foundations and report research

## Ingestion and supervision

The initial Kotlin diagnostic core and JNI harness separated native parsing, extraction and interpretation. The descriptor reader duplicates a regular file descriptor, bounds the read, checks the expected size and detects truncation or change. The production [worker](../../app/src/main/java/org/perfettolab/foundation/ProcessingWorker.kt) uses a verified snapshot and runs under the [supervisor](../../app/src/main/java/org/perfettolab/foundation/ProcessingSupervisor.kt). Deadline, worker RSS, available memory and shutdown evidence matter together. Solving output caps alone cannot bound native query scans or memory.

## Phase 03 extraction and presentation windows

[Core extraction SQL](../../app/src/main/assets/phase03a_extract.sql) produces typed trace inventory, selected process and thread rows and scoped observations. [Window SQL](../../app/src/main/assets/phase03d1_windows.sql) relates bounded scheduler intervals to presentation gaps with trace bounds and fence checks. Use trace-local UPID/UTID and lifetime association. A matching package string, numeric PID or thread name alone is inadequate when names are duplicated or identities reused. Keep duration units explicit and do not add overlapping windows to infer unique elapsed time.

The [WindowAssembler](../../app/src/main/java/perfettolab/WindowAssembler.kt) and [QualityAssessor](../../app/src/main/java/perfettolab/QualityAssessor.kt) turn observed inputs into scoped findings. A trace can parse successfully while missing packets, target identity, prior/following events or relevant markers. Sparse output or a zero interval count only means zero under a qualified input and query.

## Phase 04 presentation, rendering and persistence

[Presentation stages](../../app/src/main/assets/phase04a_presentation_stages.sql) preserve surface, track and window provenance. [Rendering markers](../../app/src/main/assets/phase04b_rendering_markers.sql) inventory supported events. Marker attribution depends on the selected scope and source. FrameTimeline, paired Vulkan markers, swap/presentation evidence and real on-screen events do not share interchangeable semantics.

Phase 04C tested report persistence and recovery with captured evidence. Phase 04D and 04D.1 refined presentation/interpretation, especially clipped windows, unknown/missing evidence and trace health. The historical checkpoint had 377 verified manifest entries across application/build inputs, documentation and historical records. It is a recoverability and change-boundary result. It does not qualify the current APK's report behavior. The current [report generation](../../app/src/main/java/org/perfettolab/foundation/ReportGeneration.kt), [presentation](../../app/src/main/java/org/perfettolab/foundation/ReportPresentation.kt) and [saved report path](../../app/src/main/java/org/perfettolab/foundation/SavedDiagnosticReport.kt) retain the design intent.

## Phase 05A and the transfer boundary

The capability and SQL inventory established which parsed tables, marker sources, rows, units and identities support which family. Production [evidence contracts](../../app/src/main/java/org/perfettolab/foundation/contracts) gate these families independently. Qualify trace validity, retained coverage, target association and processor support at their own boundaries. The 141 scheduler, 48 presentation and 51 blocking row comparisons used specific frozen references. [Physical evidence and limits](QUALIFICATION.md)

Next work should keep the existing snapshot and report contracts and add one independently validated family at a time. Preserve unknown units and absent fields. Use loss, overwrite and parser health as explanatory observations without silently reclassifying the result as complete. See the [diagnostic roadmap](../../ROADMAP.md).
