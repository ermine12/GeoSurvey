"""Report per-segment field evidence from a consistent GeoSurvey SQLite export."""
import argparse
import csv
import math
import sqlite3
import sys
from pathlib import Path

SECOND = 1_000_000_000


def coverage(start, end, deliveries):
    """Fraction of observed time covered by a fresh, eligible delivered fix."""
    if end is None or end <= start:
        return None
    cursor = start
    covered = 0
    for receipt, measured in deliveries:
        left = max(start, cursor, receipt)
        right = min(end, measured + 5 * SECOND)
        if right > left:
            covered += right - left
            cursor = right
    return covered / (end - start)


def reports(db):
    db.row_factory = sqlite3.Row
    for stream in db.execute("""
        SELECT s.*, w.mode, w.controlNote FROM TrackStream s
        JOIN Walk w ON w.id=s.walkId ORDER BY s.walkId,s.segment,s.source
    """):
        sid = stream["id"]
        start = stream["startNs"]
        events = list(db.execute("""
            SELECT kind, detail, elapsedNs FROM WalkEvent
            WHERE walkId=? AND segment=? ORDER BY id
        """, (stream["walkId"], stream["segment"])))
        # Process-death detection can happen on a later boot. Its detection time
        # cannot serve as the physical end time of the interrupted occupation.
        terminal = next((e for e in events if e["kind"] in ("Paused", "Stopped", "Interrupted")), None)
        end = terminal["elapsedNs"] if terminal and terminal["kind"] != "Interrupted" else None
        networks = {e["detail"] for e in events if e["kind"] == "Connectivity"}
        networks.update(row[0] for row in db.execute(
            "SELECT DISTINCT network FROM WalkFix WHERE streamId=?", (sid,)))
        fresh = db.execute("SELECT receiptNs,fixNs FROM WalkFix WHERE streamId=? AND fresh=1 ORDER BY id", (sid,))
        errors = [row[0] for row in db.execute("""
            SELECT controlErrorM FROM WalkFix WHERE streamId=? AND controlErrorM IS NOT NULL
            ORDER BY controlErrorM
        """, (sid,))]
        first = stream["firstFreshReceiptNs"]
        yield dict(survey=stream["walkId"], segment=stream["segment"], mode=stream["mode"], source=stream["source"],
                   connectivity=" / ".join(sorted(networks)) or "Unknown", committed=stream["committed"],
                   fresh=stream["freshCount"], known_failures=stream["failed"],
                   first_fresh_s=(first - start) / SECOND if first is not None else None,
                   fresh_time_fraction=coverage(start, end, fresh),
                   longest_between_fresh_s=stream["maxFreshGapNs"] / SECOND if stream["freshCount"] >= 2 else None,
                   control=stream["controlNote"], control_n=len(errors),
                   horizontal_rmse_m=math.sqrt(sum(x*x for x in errors) / len(errors)) if errors else None,
                   horizontal_p95_m=errors[math.ceil(.95 * len(errors)) - 1] if errors else None)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("database", type=Path)
    args = parser.parse_args()
    with sqlite3.connect(args.database.resolve().as_uri() + "?mode=ro", uri=True) as db:
        db.execute("BEGIN")
        writer = None
        for row in reports(db):
            if writer is None:
                writer = csv.DictWriter(sys.stdout, fieldnames=row)
                writer.writeheader()
            writer.writerow(row)


if __name__ == "__main__":
    main()
