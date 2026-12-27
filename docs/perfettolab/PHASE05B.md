# Phase 05B scheduling continuation guide

## What was researched

The objective was to reconstruct a bounded frame investigation window from scheduler intervals, thread states, wakeups, blocking and concurrent execution. The work established trace-local accounting, independent comparison methods and bounded extraction alternatives. Runtime integration currently retains scheduler and blocking projections through [retained_direct.sql](../../app/src/main/assets/retained_direct.sql), [retained_blocking.sql](../../app/src/main/assets/retained_blocking.sql) and the [foundation worker](../../app/src/main/java/org/perfettolab/foundation/WorkerFamilies.kt). Rich per-window timeline correlation, causal inference safeguards, wakeup pairing and competing execution remain research or follow-up integration.

| Historical comparison | What matched and what it establishes |
|---|---|
| 57/57 saved report rows | Counts and durations in the report matched its hash-linked window aggregates. This verifies consistency of saved outputs. |
| 637/637 Standard window rows | Previously retained target CPU, runnable and other-process CPU calculations matched a separately expressed comparison over five saved windows. |
| 163 per-core groups | Per-thread counts and duration aggregated from the extended per-core projection matched the earlier reference totals. |
| 324/324 Window 3 groups | Independent offline reconstruction matched per-core, state and observed transition groups from parsed slices. |
| 138/138 optimized CPU rows | Optimized CPU-reference query returned the same original aggregate rows for Window 3. |
| 41/41 blocking groups | Independent aggregation matched positive target D-state intervals with observed I/O-wait and blocked-function metadata on a separate blocking trace. |
| 52,052/52,052 competing execution groups | CPU-partitioned indexed intersection and independent event sweep matched across eligible target threads and the five extracts. Both consumed the same parsed source. |
| 15,498/15,498 optimized raw rows | Replacing an OR scheduling-reference lookup with separate start/end boundary joins gave the same Window 3 multiset. On that host, elapsed time changed from 54.091 to 5.060 seconds and sampled RSS from 644,332 to 547,072 KiB. These measurements apply to that comparison. |

The five windows can overlap. The blocking trace is a distinct workload. None of these counts reports captured event completeness or whole-device coverage. Output row caps limit returned rows while scan and intermediate join costs still need supervision.

## Reproduce the methodology with new fixtures

1. Start with a synthetic trace or a self-generated non-sensitive workload with known target/worker lifetimes. Include intervals crossing each edge, overlapping windows, repeated thread names, a reused PID, idle CPU, a missing wakeup and an unqualified blocking function. Freeze the trace, processor revision, schema and expected target associations before running production queries.
2. Select one real presentation gap and bind it to a surface/track and the correct process lifetime. Specify duration versus expanded investigation window. Use half-open intervals `[start,end)`. For an interval intersecting the window, compute `max(0,min(end,hi)-max(start,lo))`. Keep the original state and boundary-crossing metadata and reject unknown-ended durations unless there is a defined interpretation. A row count, time sum and distinct CPU count measure different things.
3. Separate scheduler execution from `R` and `R+` runnable states. Associate a wakeup only when event identity, time, thread lifetime and the first eligible run support the pair. Keep candidate matches with ambiguous wakers as ambiguous. Observed CPU changes within kept slices cannot establish complete migration, allowed affinity or queue placement.
4. Report D-state intervals, I/O-wait flags and available blocked-function names without turning them into inferred cause. Unbound target rows should withhold conclusions. Compare per-thread target rows and separate system-context rows against an independently written interval model.
5. Compute competing execution by partitioning observed runs by CPU and intersecting them with target runnable ranges. Deposit overlaps by target UPID/UTID, state, competitor CPU/UPID/UTID and category. Verify with a separate event-sweep implementation. Temporal overlap establishes co-occurrence on the observed timeline. It leaves causation and continuous run-queue placement unresolved.
6. Compare typed projected multisets, including NULL values, identities and ns counts. Check boundary sentinels, coverage, unknown-ended states, missing columns, trace order, losses and processor warnings before reporting parity. Measure memory, elapsed and scan costs outside output parsing. Save a synthetic expected-value fixture independent of the SQL expression.

The [bounded extraction template](bounded_window_extract_v1.sql) is a reviewed historical research template. It takes one validated decimal window and target UTID per run. Replace each token only with validated decimal integers. The original template itself was not the accepted optimized reference query. Keep data and output local and use resource supervision for actual traces. Begin integration with a small deterministic fixture and [Testing](../../TESTING.md), then compare against an independently implemented reference before expanding coverage.
