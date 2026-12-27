WITH requested(package) AS (VALUES ({{PACKAGE_LITERAL}})), target AS (
    SELECT upid, pid, name
    FROM process, requested
    WHERE name = requested.package
       OR name GLOB (requested.package || ':*')
       OR cmdline = requested.package
       OR cmdline GLOB (requested.package || ':*')
),
blocked AS MATERIALIZED (
    SELECT
        s.id,
        s.utid,
        t.upid,
        t.name AS thread_name,
        s.state,
        s.ts,
        s.dur,
        s.io_wait,
        s.blocked_function
    FROM thread_state s
    JOIN thread t USING(utid)
    WHERE s.state = 'D'
      AND s.dur > 0
),
records AS (
    SELECT
        'bounds' AS section,
        'trace_start' AS name,
        NULL AS upid,
        NULL AS utid,
        NULL AS category,
        start_ts AS value,
        NULL AS duration_ns
    FROM trace_bounds

    UNION ALL

    SELECT
        'bounds', 'trace_end',
        NULL, NULL, NULL,
        end_ts, NULL
    FROM trace_bounds

    UNION ALL

    SELECT
        'target', name,
        upid, NULL, NULL,
        pid, NULL
    FROM target

    UNION ALL

    SELECT
        'event', name,
        NULL, NULL, NULL,
        count(*), NULL
    FROM ftrace_event
    WHERE name IN (
        'sched_blocked_reason',
        'sched_stat_iowait',
        'sched_stat_blocked',
        'sched_switch',
        'sched_waking',
        'sched_wakeup_new'
    )
    GROUP BY name

    UNION ALL

    SELECT
        'system_io_wait',
        'D',
        NULL, NULL,
        CASE
            WHEN io_wait = 1 THEN 'io_wait'
            WHEN io_wait = 0 THEN 'non_io_wait'
            WHEN io_wait IS NULL THEN 'unknown'
            ELSE 'unexpected'
        END,
        count(*),
        sum(dur)
    FROM blocked
    GROUP BY 5

    UNION ALL

    SELECT
        'target_io_wait',
        'D',
        b.upid, NULL,
        CASE
            WHEN b.io_wait = 1 THEN 'io_wait'
            WHEN b.io_wait = 0 THEN 'non_io_wait'
            WHEN b.io_wait IS NULL THEN 'unknown'
            ELSE 'unexpected'
        END,
        count(*),
        sum(b.dur)
    FROM blocked b
    JOIN target p USING(upid)
    GROUP BY b.upid, 5

    UNION ALL

    SELECT
        'target_thread_io_wait',
        b.thread_name,
        b.upid,
        b.utid,
        CASE
            WHEN b.io_wait = 1 THEN 'io_wait'
            WHEN b.io_wait = 0 THEN 'non_io_wait'
            WHEN b.io_wait IS NULL THEN 'unknown'
            ELSE 'unexpected'
        END,
        count(*),
        sum(b.dur)
    FROM blocked b
    JOIN target p USING(upid)
    GROUP BY b.upid, b.utid, b.thread_name, 5

    UNION ALL

    SELECT
        'target_blocked_function',
        b.blocked_function,
        b.upid, NULL,
        CASE
            WHEN b.blocked_function IS NULL
                THEN 'unknown'
            ELSE 'present'
        END,
        count(*),
        sum(b.dur)
    FROM blocked b
    JOIN target p USING(upid)
    GROUP BY b.upid, b.blocked_function, 5

    UNION ALL

    SELECT
        'system_function_coverage',
        'D',
        NULL, NULL,
        CASE
            WHEN blocked_function IS NULL
                THEN 'unknown'
            ELSE 'present'
        END,
        count(*),
        sum(dur)
    FROM blocked
    GROUP BY 5

    UNION ALL

    SELECT
        'health',
        name,
        NULL, NULL, severity,
        value, NULL
    FROM stats
    WHERE value != 0
      AND (
          severity IN ('error', 'data_loss')
          OR name GLOB '*setup*'
          OR name GLOB '*overwrit*'
          OR name GLOB '*packet_loss*'
      )
)
SELECT *
FROM records
ORDER BY section, duration_ns DESC, name LIMIT 1025;
