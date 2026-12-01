"""Seed an empty runner database from the committed real observations."""
import json
import subprocess
from decimal import Decimal
from pathlib import Path

def literal(value):
    if value is None:
        return "NULL"
    return "'" + str(value).replace("'", "''") + "'"

def seed():
    rows = json.loads(Path("data/2026-12-01/observations.json").read_text(encoding="utf-8"))
    snapshots = {}
    sql = ["BEGIN;"]
    for row in rows:
        meta = tuple(row[k] for k in ("task_id", "service", "observed_at", "source"))
        snapshots[row["task_id"]] = (*meta, row["complete_catalog"])
    for snapshot in snapshots.values():
        values = ",".join(literal(value) for value in snapshot)
        sql.append("INSERT INTO observation(task_id,service,observed_at,source,complete_catalog) VALUES ("
                   + values + ") ON CONFLICT DO NOTHING;")
    for row in rows:
        if row["source"] == "fixture":
            raise ValueError("Seed must contain only real observations")
        for field in ("input", "output", "amount"):
            if row[field] is not None and Decimal(row[field]) < 0:
                raise ValueError("Negative seed price")
        if row["record_type"] == "model":
            columns = ("task_id", "item", "currency", "input", "output")
            table = "observation_model(task_id,model,currency,price_per_million_tokens,output_price_per_million_tokens)"
        else:
            columns = ("task_id", "item", "unit", "currency", "amount")
            table = "observation_tariff(task_id,item,unit,currency,amount)"
        sql.append("INSERT INTO " + table + " VALUES (" + ",".join(literal(row[k]) for k in columns)
                   + ") ON CONFLICT DO NOTHING;")
    sql.append("COMMIT;")
    subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-Xq",
                    "-v", "ON_ERROR_STOP=1", "-U", "monitor", "-d", "monitor"],
                   input="\n".join(sql).encode("utf-8"), check=True)
    print(f"Seeded {len(snapshots)} real observations.")

if __name__ == "__main__":
    seed()
