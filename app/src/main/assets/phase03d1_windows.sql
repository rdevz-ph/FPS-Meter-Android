-- Phase 03D.1: one bounded SQL result set; input substitutions are validated.
-- CPU/runnable intervals are clipped to half-open investigation windows.
WITH
params(package,min_gap_ns,pre_ns,post_ns,max_candidates,cap) AS (
 SELECT {{PACKAGE_LITERAL}},{{MIN_GAP_NS}},{{PRE_NS}},{{POST_NS}},{{MAX_CANDIDATES}},{{CAP}}
),
app AS (
 SELECT p.upid FROM process p,params q
 WHERE p.name=q.package OR p.cmdline=q.package
 OR substr(p.name,1,length(q.package)+1)=q.package||':'
 OR substr(p.cmdline,1,length(q.package)+1)=q.package||':'
),
present AS (
 SELECT f.id,f.frame_number,f.layer_name,f.ts,
        lag(f.ts) OVER(PARTITION BY f.layer_name ORDER BY f.ts,f.id) prev_ts
 FROM frame_slice f,params q WHERE f.name='PresentFenceSignaled'
 AND instr(f.layer_name,'['||q.package||'/')>0
),
ranked_candidates AS (
 SELECT *,row_number() OVER(ORDER BY (ts-prev_ts) DESC,prev_ts,id) candidate_id
 FROM present,params q,trace_bounds b WHERE prev_ts IS NOT NULL AND ts-prev_ts>=q.min_gap_ns AND ts>prev_ts
 AND prev_ts>=b.start_ts AND ts<=b.end_ts
),
windows AS (
 SELECT c.*,max(b.start_ts,c.prev_ts-q.pre_ns) window_start_ns,
        min(b.end_ts,c.ts+q.post_ns) window_end_ns
 FROM ranked_candidates c,trace_bounds b,params q
 WHERE c.candidate_id<=q.max_candidates AND c.prev_ts>=b.start_ts AND c.ts<=b.end_ts
),
thread_cpu AS (
 SELECT w.candidate_id,t.utid,t.upid,t.tid,t.name,t.is_main_thread,
        sum(min(s.ts+s.dur,w.window_end_ns)-max(s.ts,w.window_start_ns)) clipped_ns,
        count(*) event_count
 FROM windows w JOIN sched s ON s.dur>0 AND s.ts<w.window_end_ns AND s.ts+s.dur>w.window_start_ns
 JOIN thread t USING(utid) JOIN app a USING(upid)
 GROUP BY w.candidate_id,t.utid,t.upid,t.tid,t.name,t.is_main_thread
),
thread_runnable AS (
 SELECT w.candidate_id,t.utid,t.upid,t.tid,t.name,t.is_main_thread,s.state,
        sum(min(s.ts+s.dur,w.window_end_ns)-max(s.ts,w.window_start_ns)) clipped_ns,
        count(*) event_count
 FROM windows w JOIN thread_state s ON s.dur>0 AND s.ts<w.window_end_ns AND s.ts+s.dur>w.window_start_ns
 JOIN thread t USING(utid) JOIN app a USING(upid)
 WHERE s.state IN ('R','R+')
 GROUP BY w.candidate_id,t.utid,t.upid,t.tid,t.name,t.is_main_thread,s.state
),
other_cpu AS (
 SELECT w.candidate_id,p.upid,p.pid,p.name,
        sum(min(s.ts+s.dur,w.window_end_ns)-max(s.ts,w.window_start_ns)) clipped_ns,
        count(*) event_count
 FROM windows w JOIN sched s ON s.dur>0 AND s.ts<w.window_end_ns AND s.ts+s.dur>w.window_start_ns
 JOIN thread t USING(utid) JOIN process p USING(upid)
 WHERE (p.pid IS NULL OR p.pid!=0) AND EXISTS(SELECT 1 FROM app)
 AND NOT EXISTS(SELECT 1 FROM app a WHERE a.upid=p.upid)
 GROUP BY w.candidate_id,p.upid,p.pid,p.name
),
memory_samples AS (
 SELECT w.candidate_id,ct.id,ct.name,ct.unit,c.id AS sample_id,c.ts,c.value
 FROM windows w JOIN counter c ON c.ts>=w.window_start_ns AND c.ts<=w.window_end_ns
 JOIN counter_track ct ON c.track_id=ct.id
 WHERE ct.id NOT IN (SELECT id FROM process_counter_track)
 AND ct.name IN ('MemTotal','MemFree','MemAvailable','SwapTotal','SwapFree',
  'pgscan_kswapd','pgsteal_kswapd','pgscan_direct','pgsteal_direct',
  'allocstall_normal','pswpin','pswpout','oom_kill')
),
records(candidate_id,section,entity_id,related_id,name,ts_ns,end_ns,n1,n2,n3,value,unit,detail) AS (
 SELECT 0,'trace',NULL,NULL,NULL,start_ts,end_ts,end_ts-start_ts,NULL,NULL,NULL,'ns',NULL FROM trace_bounds
 UNION ALL
 SELECT 0,'candidate_summary',NULL,NULL,NULL,NULL,NULL,count(*),NULL,NULL,NULL,'count',NULL FROM ranked_candidates
 UNION ALL
 SELECT 0,'target_summary',NULL,NULL,NULL,NULL,NULL,count(*),NULL,NULL,NULL,'count',NULL FROM app
 UNION ALL
 SELECT candidate_id,'candidate',id,frame_number,layer_name,prev_ts,ts,ts-prev_ts,NULL,NULL,NULL,'ns',NULL FROM windows
 UNION ALL
 SELECT candidate_id,'window',NULL,NULL,NULL,window_start_ns,window_end_ns,NULL,NULL,NULL,NULL,'ns',NULL FROM windows
 UNION ALL
 SELECT candidate_id,'target_cpu',utid,upid,name,NULL,NULL,clipped_ns,event_count,is_main_thread,NULL,'ns',cast(tid AS TEXT) FROM thread_cpu
 UNION ALL
 SELECT candidate_id,'runnable',utid,upid,name,NULL,NULL,clipped_ns,event_count,is_main_thread,NULL,'ns',state||':'||cast(tid AS TEXT) FROM thread_runnable
 UNION ALL
 SELECT candidate_id,'other_cpu',upid,pid,name,NULL,NULL,clipped_ns,event_count,NULL,NULL,'ns',NULL FROM other_cpu
 UNION ALL
 SELECT candidate_id,'system_memory',id,sample_id,name,ts,NULL,NULL,NULL,NULL,value,unit,NULL FROM memory_samples
 UNION ALL
 SELECT w.candidate_id,'incomplete_sched',t.utid,t.upid,t.name,s.ts,NULL,NULL,NULL,NULL,NULL,'ns',cast(t.tid AS TEXT)
 FROM windows w JOIN sched s ON s.dur<0 AND s.ts<w.window_end_ns
 JOIN thread t USING(utid) JOIN app a USING(upid)
 UNION ALL
 SELECT w.candidate_id,'incomplete_runnable',t.utid,t.upid,t.name,s.ts,NULL,NULL,NULL,NULL,NULL,'ns',s.state||':'||cast(t.tid AS TEXT)
 FROM windows w JOIN thread_state s ON s.dur<0 AND s.ts<w.window_end_ns
 JOIN thread t USING(utid) JOIN app a USING(upid) WHERE s.state IN ('R','R+')
 UNION ALL
 SELECT 0,'integrity',idx,NULL,name,NULL,NULL,value,NULL,NULL,NULL,NULL,severity||':'||source
 FROM stats WHERE value!=0 AND (severity IN ('error','data_loss') OR name GLOB '*discard*'
 OR name GLOB '*overwrit*' OR name GLOB '*packet_loss*' OR name GLOB '*parser_error*'
 OR name GLOB '*flush*' OR name GLOB '*setup*' OR name GLOB '*overrun*'
 OR name GLOB '*loss*' OR name GLOB 'compact_sched_*_skipped')
)
SELECT candidate_id,section,entity_id,related_id,substr(name,1,4096) AS name,ts_ns,end_ns,n1,n2,n3,value,
 substr(unit,1,4096) AS unit,substr(detail,1,4096) AS detail,
 CASE WHEN length(name)>4096 OR length(unit)>4096 OR length(detail)>4096 THEN 1 ELSE 0 END AS text_truncated
FROM (
 SELECT *,row_number() OVER(PARTITION BY candidate_id,section ORDER BY
  CASE WHEN section IN ('target_cpu','runnable','other_cpu') THEN -n1 END,
  CASE WHEN section='system_memory' THEN name END,ts_ns,entity_id,related_id,detail) output_rank
 FROM records
) WHERE output_rank<=(SELECT cap+1 FROM params) ORDER BY candidate_id,section,output_rank;
