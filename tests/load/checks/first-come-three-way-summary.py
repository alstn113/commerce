"""Summarize response and first DB observation separately for each benchmark round."""

import argparse
import csv
import json
import math
import statistics
from pathlib import Path


def read_csv(path):
    with path.open() as source:
        return list(csv.DictReader(source))


def percentile(samples, percentile_rank):
    if samples:
        return round(sorted(samples)[math.ceil(len(samples) * percentile_rank / 100) - 1], 3)
    return None


def fields(path):
    return dict(field.split("=", 1) for field in path.read_text().removesuffix("\\n").split())


def commits(path):
    return int(next(row["count"] for row in read_csv(path) if row["event"] == "statement/sql/commit"))


def summarize(directory):
    cases = fields(directory / "experiment.txt")
    db = fields(directory / "result.txt")
    requests = read_csv(directory / "requests.csv")
    send_times = {int(item["user"]): int(item["sent_unix_ms"]) for item in requests}
    seen = {int(row["user"]): int(row["db_seen_unix_ms"]) for row in read_csv(directory / "db-observed.csv")}
    assert len(send_times) == len(requests) == int(cases["rate"]) * int(cases["seconds"]), directory
    assert seen.keys() <= send_times.keys(), directory
    first_sent, last_sent = min(send_times.values()), max(send_times.values())
    observed_latency = [seen[user] - send_times[user] for user in seen]
    assert all(latency >= 0 for latency in observed_latency), directory
    expected = "200" if cases["mode"] == "direct" else "202"
    successes = [row for row in requests if row["status"] == expected and row["failed"] == "false"]
    success_users = {int(row["user"]) for row in successes}
    response = [float(row["response_ms"]) for row in successes]
    first_second = [float(row["response_ms"]) for row in successes if int(row["sent_unix_ms"]) - first_sent < 1000]
    later = [float(row["response_ms"]) for row in successes if int(row["sent_unix_ms"]) - first_sent >= 1000]
    statuses = {}
    for request in requests:
        status = "no_response" if request["failed"] == "true" else request["status"]
        statuses[status] = statuses.get(status, 0) + 1
    final_counts = {key: int(db[key]) for key in ("issued", "decisions", "counter", "distinct")}
    assert len(set(final_counts.values())) == 1, directory
    assert final_counts["issued"] <= int(cases["capacity"]), directory
    return {
        "round": directory.name,
        "mode": cases["mode"],
        "configured_rate": int(cases["rate"]),
        "configured_seconds": int(cases["seconds"]),
        "capacity": int(cases["capacity"]),
        "sent": len(requests),
        "send_span_ms": last_sent - first_sent,
        "send_lag_p99_ms": percentile([float(r["send_lag_ms"]) for r in requests], 99),
        "statuses": statuses,
        "success_response_p99_ms": percentile(response, 99),
        "first_second_response_p99_ms": percentile(first_second, 99),
        "post_first_second_response_p99_ms": percentile(later, 99),
        "first_second_responses_above_80ms": sum(latency > 80 for latency in first_second),
        "responses_above_80ms": sum(latency > 80 for latency in response),
        "db_observed": len(seen),
        "successful_response_without_db_observation": len(success_users - seen.keys()),
        "db_observed_without_successful_response": len(seen.keys() - success_users),
        "db_visible_p95_ms": percentile(observed_latency, 95),
        "db_visible_p99_ms": percentile(observed_latency, 99),
        "all_db_visible_after_first_send_ms": max(seen.values()) - first_sent if len(seen) == len(requests) else None,
        "all_db_visible_after_last_send_ms": max(0, max(seen.values()) - last_sent) if len(seen) == len(requests) else None,
        "db_commits": commits(directory / "mysql-after.csv") - commits(directory / "mysql-before.csv"),
        **final_counts,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("matrix_directory", type=Path)
    parser.add_argument("--worker-overlap", action="store_true")
    args = parser.parse_args()
    prefix = args.matrix_directory
    if args.worker_overlap:
        rounds = []
        for i in range(1, 3):
            for state in ("active", "paused"):
                directory = prefix.with_name(f"{prefix.name}-{i}-{state}")
                result = summarize(directory)
                check = fields(directory / "worker-overlap.txt")
                assert check["overlap"] == state, directory
                issued = int(check["issued_at_end_of_responses"])
                assert (issued == 0) == (state == "paused"), directory
                result["worker_during_admission"] = state
                result["issued_at_end_of_responses"] = issued
                rounds.append(result)
        print(json.dumps({"rounds": rounds}, indent=2, ensure_ascii=False))
        return
    modes = ("direct", "single", "batch")
    rounds = [summarize(prefix.with_name(f"{prefix.name}-{i}-{mode}")) for i in range(1, 4) for mode in modes]
    comparisons = {}
    for mode in modes:
        matching = [item for item in rounds if item["mode"] == mode]
        comparisons[mode] = {}
        for key in (
            "success_response_p99_ms", "db_visible_p95_ms", "db_visible_p99_ms", "db_commits",
            "all_db_visible_after_first_send_ms", "all_db_visible_after_last_send_ms",
        ):
            values = [item[key] for item in matching if item[key] is not None]
            comparisons[mode][key] = statistics.median(values) if len(values) == len(matching) else None
    print(json.dumps({"rounds": rounds, "round_medians": comparisons}, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
