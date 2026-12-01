"""Compute SUS scores from one anonymous response per participant."""
import csv
import sys
from pathlib import Path
from statistics import mean

def scores(path):
    results = {}
    with path.open(encoding="utf-8-sig", newline="") as stream:
        for index, row in enumerate(csv.DictReader(stream), 2):
            name = row["participant"].strip()
            ratings = [int(row[f"q{i}"]) for i in range(1, 11)]
            if not name or name in results or any(v < 1 or v > 5 for v in ratings):
                raise ValueError(f"Invalid participant or rating on row {index}")
            results[name] = 2.5 * sum(v - 1 if i % 2 else 5 - v for i, v in enumerate(ratings, 1))
    return results

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python scripts/score_sus.py responses.csv")
    data = scores(Path(sys.argv[1]))
    for name, value in data.items():
        print(f"{name}: {value:.1f}")
    if len(data) < 5:
        raise SystemExit("At least five responses are required for acceptance.")
    print(f"n={len(data)}, mean SUS={mean(data.values()):.1f}")
