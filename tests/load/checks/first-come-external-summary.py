"""Produce one result per run without treating a sampled screen result as a DB timestamp."""

import csv
import json
import sys
from pathlib import Path


def value(metrics, metric, key, default=None):
    return metrics.get(metric, {}).get("values", {}).get(key, default)


def mysql_statements(folder, phase):
    with (folder / f"mysql-{phase}.csv").open() as source:
        return {
            row["event"].split("/")[-1]: (int(row["count"]), int(row["sumPicoseconds"]))
            for row in csv.DictReader(source)
        }


def summarize(folder):
    metrics = json.loads((folder / "k6-summary.json").read_text())["metrics"]
    sampler_start = int((folder / "sampler-start-unix-ms.txt").read_text())
    first = value(metrics, "request_start_unix_ms", "min")
    last = value(metrics, "request_start_unix_ms", "max")
    sent = int(value(metrics, "response_status", "count", 0))
    accepted = int(value(metrics, "accepted", "count", 0))
    cutoff_ms = last - sampler_start
    with (folder / "progress.csv").open() as source:
        samples = list(csv.DictReader(source))
    seen = max((int(r["dbIssued"]) for r in samples if float(r["sinceSamplerMs"]) <= cutoff_ms), default=0)
    drain = next(
        (max(0, (float(r["sinceSamplerMs"]) - cutoff_ms) / 1000) for r in samples if int(r["dbIssued"]) >= accepted),
        None,
    ) if accepted else None
    decision = folder / "result.txt"
    window = None
    if drain is None and decision.exists() and accepted:
        tail = max((float(row["sinceSamplerMs"]) for row in samples if int(row["dbIssued"]) < accepted), default=cutoff_ms)
        window = [
            max(0, (tail - cutoff_ms) / 1000),
            max(0, decision.stat().st_mtime - last / 1000),
        ]
    before = mysql_statements(folder, "before")
    after = mysql_statements(folder, "after")
    counts = {name: count - before[name][0] for name, (count, _) in after.items()}
    mysql_ms = {name: round((timer - before[name][1]) / 1_000_000_000, 2)
                for name, (_, timer) in after.items()}
    return {
        "run": folder.name,
        **dict(pair.split("=") for pair in (folder / "experiment.txt").read_text().split()),
        "sent": sent,
        "dropped_iterations": int(value(metrics, "dropped_iterations", "count", 0)),
        "request_rate": round((sent - 1) * 1000 / (last - first), 1) if last > first else None,
        "accepted": accepted,
        "ack_p99_ms": value(metrics, "ack_ms", "p(99)"),
        "db_completed_by_last_request": seen,
        "final_db_state": (folder / "result.txt").read_text().strip() if (folder / "result.txt").exists() else None,
        "db_drained_after_last_s": drain,
        "db_last_sample_after_last_s": round(max(0, (float(samples[-1]["sinceSamplerMs"]) - cutoff_ms) / 1000), 3),
        "db_last_sample_issued": int(samples[-1]["dbIssued"]),
        "db_last_sample_accepted_pending": max(0, accepted - int(samples[-1]["dbIssued"])),
        "db_drain_window_s": window,
        "mysql_statement_counts": counts,
        "mysql_statement_total_ms": mysql_ms,
        "screen_p50_ms": value(metrics, "accepted_to_visible_ms", "med"),
        "screen_p95_ms": value(metrics, "accepted_to_visible_ms", "p(95)"),
        "screen_p99_ms": value(metrics, "accepted_to_visible_ms", "p(99)"),
        "screen_censored": int(value(metrics, "result_not_seen", "count", 0)),
    }


if __name__ == "__main__":
    print(json.dumps([summarize(Path(argument)) for argument in sys.argv[1:]], ensure_ascii=False, indent=2))
