-- Phase 03A extraction. The caller supplies one safely quoted SQL literal in
-- place of the package placeholder. No trace processing happens when rendering.
-- Values are measurements, not diagnostic conclusions. Timestamps/durations ns.
WITH
 target(package) AS (SELECT {{PACKAGE_LITERAL}}),
 app AS (
   SELECT p.upid,p.pid,p.name,p.cmdline,p.start_ts,p.end_ts
   FROM process p, target t
   WHERE p.name=t.package OR p.cmdline=t.package
      OR substr(p.name,1,length(t.package)+1)=t.package||':'
      OR substr(p.cmdline,1,length(t.package)+1)=t.package||':'
 ),
 app_thread AS (SELECT t.utid,t.tid,t.upid,t.name,t.is_main_thread FROM thread t JOIN app p USING(upid)),
 cpu AS (
   SELECT t.upid, count(*) n, sum(CASE WHEN s.dur>=0 THEN s.dur END) cpu_ns,
          sum(CASE WHEN s.dur<0 THEN 1 ELSE 0 END) incomplete
   FROM sched s JOIN thread t USING(utid) GROUP BY t.upid
 ),
 runnable AS (
   SELECT t.upid,count(*) n,sum(CASE WHEN s.dur>=0 THEN s.dur END) wait_ns,
          sum(CASE WHEN s.dur<0 THEN 1 ELSE 0 END) incomplete
   FROM thread_state s JOIN thread t USING(utid)
   WHERE s.state IN ('R','R+') GROUP BY t.upid
 ),
 system_memory AS (
   SELECT ct.id,ct.name,ct.unit,c.ts,c.value,
          row_number() OVER(PARTITION BY ct.id ORDER BY c.ts,c.id) first_n,
          row_number() OVER(PARTITION BY ct.id ORDER BY c.ts DESC,c.id DESC) last_n,
          count(*) OVER(PARTITION BY ct.id) samples
   FROM counter_track ct JOIN counter c ON c.track_id=ct.id
   WHERE ct.id NOT IN (SELECT id FROM process_counter_track)
     AND (ct.name GLOB 'mem.*' OR ct.name GLOB 'vmstat.*'
       OR ct.name IN ('MemTotal','MemFree','MemAvailable','SwapTotal','SwapFree',
          'pgscan_kswapd','pgsteal_kswapd','pgscan_direct','pgsteal_direct',
          'allocstall_normal','pswpin','pswpout','oom_kill'))
 ),
 app_memory AS (
   SELECT pct.upid,pct.id,pct.name,pct.unit,c.ts,c.value,
          row_number() OVER(PARTITION BY pct.id ORDER BY c.ts,c.id) first_n,
          row_number() OVER(PARTITION BY pct.id ORDER BY c.ts DESC,c.id DESC) last_n,
          count(*) OVER(PARTITION BY pct.id) samples
   FROM process_counter_track pct JOIN app USING(upid)
   JOIN counter c ON c.track_id=pct.id WHERE pct.name GLOB 'mem.*'
 ),
 present AS (
   SELECT f.layer_name,f.ts,f.frame_number,
          lag(f.ts) OVER(PARTITION BY f.layer_name ORDER BY f.ts,f.id) prev_ts
   FROM frame_slice f, target t
   WHERE f.name='PresentFenceSignaled'
     AND instr(f.layer_name,'['||t.package||'/')>0
 ),
 records(section,entity_id,related_id,name,ts_ns,end_ns,n1,n2,n3,value,unit,detail) AS (
   SELECT 'trace',NULL,NULL,NULL,start_ts,end_ts,end_ts-start_ts,NULL,NULL,NULL,'ns',NULL FROM trace_bounds
   UNION ALL
   SELECT 'integrity',idx,NULL,name,NULL,NULL,value,NULL,NULL,NULL,NULL,severity||':'||source FROM stats
   WHERE (value!=0 OR name IN ('traced_buf_bytes_overwritten','traced_buf_chunks_overwritten',
     'traced_buf_chunks_discarded','traced_buf_sequence_packet_loss','traced_buf_trace_writer_packet_loss',
     'ftrace_setup_errors','traced_flushes_requested','traced_flushes_succeeded','traced_flushes_failed',
     'traced_final_flush_failed')) AND (severity IN ('error','data_loss') OR name GLOB '*overwrit*' OR name GLOB '*discard*'
     OR name GLOB '*packet_loss*' OR name GLOB '*overrun*' OR name GLOB '*setup*'
     OR name GLOB '*flush*' OR name GLOB '*parser_error*' OR name GLOB 'compact_sched_*_skipped')
   UNION ALL
   SELECT 'process',upid,pid,name,start_ts,end_ts,NULL,NULL,NULL,NULL,NULL,cmdline FROM app
   UNION ALL
   SELECT 'thread',utid,upid,name,NULL,NULL,tid,is_main_thread,NULL,NULL,NULL,NULL FROM app_thread
   UNION ALL
   SELECT 'cpu',a.upid,a.pid,a.name,NULL,NULL,c.n,c.cpu_ns,c.incomplete,NULL,'ns',NULL
   FROM app a JOIN cpu c USING(upid)
   UNION ALL
   SELECT 'runnable',a.upid,a.pid,a.name,NULL,NULL,r.n,r.wait_ns,r.incomplete,NULL,'ns',NULL
   FROM app a JOIN runnable r USING(upid)
   UNION ALL
   SELECT 'system_memory',id,NULL,name,ts,NULL,samples,first_n,last_n,value,unit,NULL
   FROM system_memory WHERE first_n=1 OR last_n=1
   UNION ALL
   SELECT 'process_memory',id,upid,name,ts,NULL,samples,first_n,last_n,value,unit,NULL
   FROM app_memory WHERE first_n=1 OR last_n=1
   UNION ALL
   SELECT 'presentation',frame_number,NULL,layer_name,prev_ts,ts,NULL,ts-prev_ts,NULL,NULL,'ns',NULL
   FROM present WHERE prev_ts IS NOT NULL AND ts>=prev_ts
   UNION ALL
   SELECT 'background_cpu',p.upid,p.pid,p.name,NULL,NULL,c.n,c.cpu_ns,c.incomplete,NULL,'ns',p.cmdline
   FROM cpu c JOIN process p USING(upid) WHERE (p.pid IS NULL OR p.pid != 0) AND EXISTS(SELECT 1 FROM app) AND NOT EXISTS(SELECT 1 FROM app a WHERE a.upid=p.upid)
 )
SELECT section,entity_id,related_id,substr(name,1,4096) AS name,ts_ns,end_ns,n1,n2,n3,value,
       substr(unit,1,4096) AS unit,substr(detail,1,4096) AS detail,
       CASE WHEN length(name)>4096 OR length(unit)>4096 OR length(detail)>4096 THEN 1 ELSE 0 END AS text_truncated
FROM (
 SELECT *,row_number() OVER(PARTITION BY section ORDER BY
  CASE WHEN section='background_cpu' THEN -n2 END,
  CASE WHEN section='presentation' THEN -n2 END,
  entity_id,ts_ns,name,detail) AS output_rank FROM records
)
WHERE output_rank<=201 ORDER BY section,output_rank;
