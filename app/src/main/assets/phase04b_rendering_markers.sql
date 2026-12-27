-- Candidate only. Target is a SQL-quoted package supplied by the guarded runner.
-- Counts cover matching slices on explicitly target-associated thread tracks;
-- row_number bounds output, not the scan, sort or aggregation cost.
WITH
target(package) AS (VALUES ({{TARGET_PACKAGE}})),
thread_identity AS (
  SELECT t.utid,t.tid,t.name AS thread_name,p.pid,p.name AS process_name,tt.id AS track_id,
         CASE WHEN p.name=target.package OR substr(p.name,1,length(target.package)+1)=target.package||':'
              THEN 'process_name' ELSE 'same_thread_surfaceview' END AS attribution
  FROM thread_track tt JOIN thread t ON t.utid=tt.utid
  LEFT JOIN process p ON p.upid=t.upid CROSS JOIN target
  WHERE p.name=target.package OR substr(p.name,1,length(target.package)+1)=target.package||':'
     OR EXISTS (SELECT 1 FROM slice identity_slice JOIN thread_track identity_track ON identity_track.id=identity_slice.track_id
                WHERE identity_track.utid=t.utid AND instr(identity_slice.name,'SurfaceView['||target.package||'/')>0)
),
matched AS (
 SELECT s.id,s.ts,s.dur,s.name,s.track_id,i.tid,i.thread_name,i.pid,i.process_name,i.attribution,
        CASE WHEN lower(s.name) LIKE '%waituntil%' THEN 'wait'
             WHEN lower(s.name) LIKE '%swappy%' THEN 'swappy'
             WHEN lower(s.name) LIKE '%queuesubmit%' OR lower(s.name) LIKE '%queuepresentkhr%'
               OR lower(s.name) LIKE '%acquirenextimagekhr%' THEN 'vulkan'
        END AS family
 FROM thread_identity i JOIN slice s ON s.track_id=i.track_id
 WHERE lower(s.name) LIKE '%waituntil%' OR lower(s.name) LIKE '%swappy%'
    OR lower(s.name) LIKE '%queuesubmit%' OR lower(s.name) LIKE '%queuepresentkhr%'
    OR lower(s.name) LIKE '%acquirenextimagekhr%'
),
ranked AS (SELECT *,row_number() OVER (PARTITION BY family ORDER BY ts,id) AS rn FROM matched),
families(family) AS (VALUES ('vulkan'),('swappy'),('wait')),
output(section,family,event_id,ts_ns,duration_ns,event_name,track_id,pid,tid,thread_name,process_name,attribution,matching_count,retained_count,truncated,longest_duration_ns,first_ts_ns,last_ts_ns) AS (
 SELECT 'trace_bounds',NULL,NULL,start_ts,end_ts-start_ts,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL FROM trace_bounds
 UNION ALL
 SELECT 'summary',f.family,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,count(m.id),
        min(count(m.id),50),CASE WHEN count(m.id)>50 THEN 1 ELSE 0 END,
        max(CASE WHEN m.dur>=0 THEN m.dur END),min(m.ts),max(m.ts)
 FROM families f LEFT JOIN matched m ON m.family=f.family GROUP BY f.family
 UNION ALL
 SELECT 'event',family,id,ts,dur,name,track_id,pid,tid,thread_name,process_name,attribution,NULL,NULL,NULL,NULL,NULL,NULL
 FROM ranked WHERE rn<=50
)
SELECT * FROM output ORDER BY section,family,ts_ns,event_id;
