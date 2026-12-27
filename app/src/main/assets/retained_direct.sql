-- WP3 direct projection with validated trace-local bindings.
-- CPU-specific overlapping execution.
-- Previous and subsequent execution CPUs are observations,
-- not evidence of continuous runnable queue placement.

WITH
runnable AS MATERIALIZED (
    SELECT id, utid, state, ts, dur,
           ts + dur AS end_ts
    FROM thread_state
    WHERE utid = {{UTID}}
      AND state IN ('R', 'R+')
      AND dur > 0
      AND ts >= {{START}}
      AND ts + dur < {{END}}
),
-- Candidate: build boundary lookups once; retain duplicate counts.
reference_sched AS MATERIALIZED (
    SELECT ts, ts + dur AS end_ts, cpu
    FROM sched
    WHERE utid = {{UTID}} AND dur > 0
      AND ts < {{END}} AND ts + dur >= {{START}}
),
previous_lookup AS MATERIALIZED (
    SELECT end_ts AS boundary, count(*) AS matches, min(cpu) AS cpu
    FROM reference_sched GROUP BY end_ts
),
next_lookup AS MATERIALIZED (
    SELECT ts AS boundary, count(*) AS matches, min(cpu) AS cpu
    FROM reference_sched GROUP BY ts
),
paired AS MATERIALIZED (
    SELECT r.*, coalesce(p.matches, 0) AS previous_matches,
           p.cpu AS previous_cpu, coalesce(n.matches, 0) AS next_matches,
           n.cpu AS next_cpu
    FROM runnable r
    LEFT JOIN previous_lookup p ON p.boundary = r.ts
    LEFT JOIN next_lookup n ON n.boundary = r.end_ts
),
cpu_references AS (
    SELECT id, state, ts, end_ts, dur,
           'previous_cpu' AS relationship,
           previous_cpu AS cpu
    FROM paired
    WHERE previous_matches = 1

    UNION ALL

    SELECT id, state, ts, end_ts, dur,
           'subsequent_cpu', next_cpu
    FROM paired
    WHERE next_matches = 1
),
execution AS MATERIALIZED (
    SELECT s.id, s.utid, s.cpu, s.ts, s.dur,
           t.upid,
           t.name AS thread_name,
           p.name AS process_name,
           CASE
               WHEN s.utid = 0 THEN 'idle'
               WHEN s.utid = {{UTID}} THEN 'target_thread'
               WHEN t.upid = {{UPID}} THEN 'same_process'
               WHEN t.upid IS NULL THEN 'unresolved'
               ELSE 'other_process'
           END AS category
    FROM sched s
    LEFT JOIN thread t USING(utid)
    LEFT JOIN process p USING(upid)
    WHERE s.dur > 0
      AND s.ts < {{END}}
      AND s.ts + s.dur > {{START}}
),
overlaps AS (
    SELECT
        r.id AS runnable_id,
        r.state,
        r.relationship,
        r.cpu,
        e.utid,
        e.upid,
        e.thread_name,
        e.process_name,
        e.category,
        min(r.end_ts, e.ts + e.dur)
          - max(r.ts, e.ts) AS overlap_ns
    FROM cpu_references r
    JOIN execution e
      ON e.cpu = r.cpu
     AND e.ts < r.end_ts
     AND e.ts + e.dur > r.ts
),
records AS (
    SELECT
        'reference' AS section,
        state,
        relationship,
        cpu,
        NULL AS category,
        NULL AS upid,
        NULL AS utid,
        NULL AS name,
        sum(dur) AS duration_ns,
        count(*) AS intervals
    FROM cpu_references
    GROUP BY state, relationship, cpu

    UNION ALL

    SELECT
        'category', state, relationship,
        cpu, category, NULL, NULL, NULL,
        sum(overlap_ns), count(*)
    FROM overlaps
    GROUP BY state, relationship, cpu, category

    UNION ALL

    SELECT
        'thread', state, relationship,
        cpu, category, upid, utid, thread_name,
        sum(overlap_ns), count(*)
    FROM overlaps
    GROUP BY state, relationship, cpu,
             category, upid, utid, thread_name

    UNION ALL

    SELECT
        'process', state, relationship,
        cpu, category, upid, NULL, process_name,
        sum(overlap_ns), count(*)
    FROM overlaps
    GROUP BY state, relationship, cpu,
             category, upid, process_name

    UNION ALL

    SELECT
        'pairing', state,
        CASE
            WHEN previous_matches = 1 AND next_matches = 1
                THEN 'both'
            WHEN previous_matches = 1 THEN 'previous_only'
            WHEN next_matches = 1 THEN 'subsequent_only'
            ELSE 'neither'
        END,
        NULL, NULL, NULL, NULL, NULL,
        sum(dur), count(*)
    FROM paired
    GROUP BY state, 3
)
SELECT * FROM records

UNION ALL SELECT 'check_bounds',NULL,NULL,NULL,NULL,NULL,NULL,NULL,start_ts,end_ts FROM trace_bounds
UNION ALL SELECT 'check_fence',NULL,NULL,NULL,NULL,NULL,id,layer_name,ts,dur FROM frame_slice WHERE id={{FENCE}} AND name='PresentFenceSignaled'
UNION ALL SELECT 'check_health',severity,NULL,NULL,NULL,NULL,NULL,name,value,0 FROM stats WHERE value!=0 AND (severity IN ('error','data_loss') OR name GLOB '*setup*' OR name GLOB '*overwrit*' OR name GLOB '*packet_loss*')

LIMIT 2049;
