-- Candidate only. Window rows are generated from the already selected,
-- hash-verified Phase 03D.1 windows; no independent window selection occurs.
-- cap=50 per window, plus one sentinel. LIMIT bounds output, not scan cost.
WITH
windows(window_id,start_ns,end_ns,gap_end_ns,fence_id,layer_name) AS (VALUES
{{WINDOW_ROWS}}
),
matches AS (
 SELECT w.window_id,f.id AS source_id,f.name AS event_name,f.ts AS ts_ns,
        f.dur AS duration_ns,f.track_id,t.type AS track_type,t.name AS track_name,
        f.layer_name,f.frame_number,w.start_ns,w.end_ns,
        CASE WHEN f.dur>0 THEN max(f.ts,w.start_ns) WHEN f.dur=0 THEN f.ts END AS clipped_start_ns,
        CASE WHEN f.dur>0 THEN min(f.ts+f.dur,w.end_ns) WHEN f.dur=0 THEN f.ts END AS clipped_end_ns
 FROM windows w JOIN frame_slice f ON f.layer_name=w.layer_name
   AND f.name IN ('Queue','Latch','AcquireFenceSignaled','PresentFenceSignaled')
   AND ((f.dur>0 AND f.ts<w.end_ns AND f.ts+f.dur>w.start_ns)
        OR (f.dur<=0 AND f.ts>=w.start_ns AND f.ts<w.end_ns))
 LEFT JOIN track t ON t.id=f.track_id
),
ranked AS (
 SELECT *,row_number() OVER (PARTITION BY window_id ORDER BY ts_ns,source_id) AS rn,
        count(*) OVER (PARTITION BY window_id) AS observed_count
 FROM matches
),
output(section,window_id,source_id,event_name,ts_ns,duration_ns,track_id,track_type,track_name,layer_name,frame_number,clipped_start_ns,clipped_end_ns,observed_count,truncated,detail) AS (
 SELECT 'trace_bounds',NULL,NULL,NULL,start_ts,end_ts,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,'start/end in ts_ns/duration_ns' FROM trace_bounds
 UNION ALL
 SELECT 'fence_check',w.window_id,w.fence_id,'PresentFenceSignaled',w.gap_end_ns,NULL,NULL,NULL,NULL,w.layer_name,NULL,w.start_ns,w.end_ns,count(f.id),NULL,
        CASE WHEN count(f.id)=1 THEN 'match' ELSE 'MISMATCH' END
 FROM windows w LEFT JOIN frame_slice f ON f.id=w.fence_id AND f.ts=w.gap_end_ns AND f.name='PresentFenceSignaled' AND f.layer_name=w.layer_name
 GROUP BY w.window_id,w.fence_id,w.gap_end_ns,w.layer_name,w.start_ns,w.end_ns
 UNION ALL
 SELECT 'window_summary',w.window_id,NULL,NULL,w.start_ns,w.end_ns,NULL,NULL,NULL,w.layer_name,NULL,NULL,NULL,count(m.source_id),
        CASE WHEN count(m.source_id)>50 THEN 1 ELSE 0 END,
        'count is matching observed rows, not proof of complete capture'
 FROM windows w LEFT JOIN matches m ON m.window_id=w.window_id
 GROUP BY w.window_id,w.start_ns,w.end_ns,w.layer_name
 UNION ALL
 SELECT 'event',window_id,source_id,event_name,ts_ns,duration_ns,track_id,track_type,track_name,layer_name,frame_number,clipped_start_ns,clipped_end_ns,observed_count,
        CASE WHEN observed_count>50 THEN 1 ELSE 0 END,
        CASE WHEN duration_ns<0 THEN 'unknown duration; start in window only' WHEN duration_ns=0 THEN 'point in half-open window' ELSE 'positive duration clipped to window' END
 FROM ranked WHERE rn<=51
)
SELECT * FROM output ORDER BY section,window_id,ts_ns,source_id;
