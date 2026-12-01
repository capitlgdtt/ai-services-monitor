"""Export real observations from the local Compose database as matching CSV and JSON files."""
import argparse
import csv
import io
import json
import subprocess
from pathlib import Path

QUERY = """
WITH records AS (
    SELECT o.task_id, o.observed_at, o.service, o.source, o.complete_catalog,
           m.model AS item, 'model' AS record_type, 'million_tokens' AS unit, m.currency,
           m.price_per_million_tokens AS input, m.output_price_per_million_tokens AS output,
           NULL::numeric AS amount
    FROM observation o JOIN observation_model m USING (task_id)
    WHERE o.source <> 'fixture'
    UNION ALL
    SELECT o.task_id, o.observed_at, o.service, o.source, o.complete_catalog,
           t.item, 'tariff', t.unit, t.currency, NULL, NULL, t.amount
    FROM observation o JOIN observation_tariff t USING (task_id)
    WHERE o.source <> 'fixture'
)
SELECT * FROM records ORDER BY observed_at, task_id, record_type, item, unit
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="New or empty destination")
    dest = parser.parse_args().directory
    dest.mkdir(parents=True, exist_ok=True)
    if any(dest.iterdir()):
        parser.error("Choose an empty destination directory.")
    sql = "COPY (" + QUERY + ") TO STDOUT WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')"
    result = subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-Xq",
                             "-v", "ON_ERROR_STOP=1", "-U", "monitor", "-d", "monitor", "-c", sql],
                            cwd=Path(__file__).resolve().parents[1], check=True, stdout=subprocess.PIPE)
    payload = result.stdout.decode("utf-8")
    rows = list(csv.DictReader(io.StringIO(payload)))
    if not rows:
        raise SystemExit("No real observations found.")
    # Keep decimals as exact strings in both formats. Empty numeric fields carry no price.
    for row in rows:
        row["complete_catalog"] = row["complete_catalog"] == "t"
        for field in ("input", "output", "amount"):
            row[field] = row[field] or None
    (dest / "observations.csv").write_bytes(result.stdout)
    (dest / "observations.json").write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{len(rows)} rows; {len({r['service'] for r in rows})} services; "
          f"{len({r['task_id'] for r in rows})} snapshots.")
    print(rows[0]["observed_at"], "through", rows[-1]["observed_at"])


if __name__ == "__main__":
    main()
