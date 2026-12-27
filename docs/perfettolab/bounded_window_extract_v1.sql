-- UNEXECUTED RESEARCH TEMPLATE. Replace each token with validated decimal input.
-- One saved window and one trace-local target UTID per run. No interval join.
-- 5000 rows plus a sentinel per section; group_count exposes incomplete output.
WITH
params AS (SELECT {{WINDOW_ID}} AS wid, {{START_NS}} AS lo,
                  {{END_NS}} AS hi, {{TARGET_UTID}} AS target_utid),
records AS (
 SELECT 'target_state' AS section,p.wid,s.id,s.ts,s.dur,s.utid,t.upid,
        NULL AS cpu,s.state,s.waker_utid,NULL AS event_name,NULL AS target_tid,
        NULL AS target_cpu,s.io_wait,s.blocked_function
 FROM thread_state s JOIN params p ON s.utid=p.target_utid
 LEFT JOIN thread t ON t.utid=s.utid
 WHERE s.ts<p.hi AND (s.dur<0 OR (s.dur>0 AND s.ts+s.dur>p.lo))
 UNION ALL
 SELECT 'target_sched_boundary',p.wid,s.id,s.ts,s.dur,s.utid,t.upid,s.cpu,
        NULL,NULL,NULL,NULL,NULL,NULL,NULL
 FROM sched s JOIN params p ON s.utid=p.target_utid
 LEFT JOIN thread t ON t.utid=s.utid
 WHERE s.dur>0 AND s.ts<=p.hi AND s.ts+s.dur>=p.lo
 UNION ALL
 SELECT 'system_sched',p.wid,s.id,s.ts,s.dur,s.utid,t.upid,s.cpu,
        NULL,NULL,NULL,NULL,NULL,NULL,NULL
 FROM sched s JOIN params p ON s.dur>0 AND s.ts<p.hi AND s.ts+s.dur>p.lo
 LEFT JOIN thread t ON t.utid=s.utid
 UNION ALL
 SELECT 'wakeup',p.wid,f.id,f.ts,NULL,f.utid,t.upid,f.cpu,NULL,NULL,f.name,
        EXTRACT_ARG(f.arg_set_id,'pid'),EXTRACT_ARG(f.arg_set_id,'target_cpu'),NULL,NULL
 FROM ftrace_event f JOIN params p ON f.ts>=p.lo AND f.ts<p.hi
 LEFT JOIN thread t ON t.utid=f.utid
 WHERE f.name IN ('sched_waking','sched_wakeup_new')
), ranked AS (
 SELECT *,row_number() OVER(PARTITION BY section ORDER BY ts,id) AS rn,
        count(*) OVER(PARTITION BY section) AS group_count FROM records
)
SELECT * FROM ranked WHERE rn<=5001 ORDER BY section,rn;
