"""Join FrameTimeline presentations to FrameMetrics windows. Requires the perfetto Python package."""
import csv
import sys
from pathlib import Path
from perfetto.trace_processor import TraceProcessor

prefix = Path(sys.argv[1])
pid = int(prefix.with_suffix(".pid").read_text())
with TraceProcessor(trace=str(prefix.with_suffix(".trace"))) as tp:
    with prefix.with_suffix(".csv").open() as f:
        rows = list(csv.DictReader(f))
    for row in rows:
        start, end = int(row["startNs"]), int(row["endNs"])
        frames = list(tp.query(f"""
          SELECT count(distinct display_frame_token) AS presented,
                 count(distinct display_frame_token) FILTER (WHERE jank_type != 'None') AS janky
          FROM actual_frame_timeline_slice a JOIN process p USING(upid)
          WHERE p.pid={pid} AND a.ts >= {start} AND a.ts < {end}
                AND a.dur > 0 AND a.present_type NOT LIKE '%Dropped%'
                AND a.layer_name LIKE '%ProfileActivity%'
        """))[0]
        if not frames.presented:
            raise ValueError(f"No presented frames in {row['mode']} window {start}")
        row.update(presented=frames.presented, janky=frames.janky,
                   presentedPerSec=round(frames.presented * 1e9 / (end-start), 2))
with prefix.with_suffix(".frames.csv").open("w") as f:
    writer = csv.DictWriter(f, fieldnames=list(rows[0]), lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
print(f"{prefix}: verified {len(rows)} windows")
