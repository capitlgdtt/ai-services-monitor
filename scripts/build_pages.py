"""Build the static dashboard from an exported dataset and persisted reference data."""
import argparse
import gzip
import hashlib
import json
import shutil
import subprocess
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path

def query(sql):
    result = subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-XAt",
                             "-v", "ON_ERROR_STOP=1", "-U", "monitor", "-d", "monitor", "-c", sql],
                            stdout=subprocess.PIPE, check=True)
    return json.loads(result.stdout.decode("utf-8").strip() or "[]")

def build(dataset, output):
    if output.exists() and any(output.iterdir()):
        raise ValueError("Choose an empty site directory")
    output.mkdir(parents=True, exist_ok=True)
    rows = json.loads((dataset / "observations.json").read_text(encoding="utf-8"))
    by_service = defaultdict(list)
    for row in rows:
        row["observed_at"] = datetime.fromisoformat(row["observed_at"]).astimezone(timezone.utc).isoformat()
        by_service[row["service"]].append(row)
    files = {}
    for service, records in by_service.items():
        payload = gzip.compress(json.dumps(records, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), mtime=0)
        name = "data-" + hashlib.sha256(payload).hexdigest()[:20] + ".json.gz"
        (output / name).write_bytes(payload)
        files[service] = name
    rates = query("SELECT coalesce(json_agg(json_build_object('date',requested_date,"
                  "'effectiveDate',effective_date,'rubPerUsd',rub_per_usd,'source',source)), '[]') FROM usd_rub_rate")
    classifications = query("SELECT coalesce(json_agg(payload), '[]') FROM snapshot_classification")
    result_file = Path("build/collection-result.json")
    status = json.loads(result_file.read_text(encoding="utf-8")) if result_file.exists() else None
    manifest = {"generatedAt": datetime.now(timezone.utc).isoformat(), "files": files, "rates": rates,
                "classifications": classifications, "collection": status,
                "lastObservedAt": max(row["observed_at"] for row in rows)}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
    static = Path("analytics-service/src/main/resources/static")
    html = (static / "index.html").read_text(encoding="utf-8")
    html = html.replace('<span>Аналитика рынка</span>', '<span>Аналитика рынка</span>')
    html = html.replace('<p id="status"', '<p id="published" role="status"></p><p id="status"')
    html = html.replace('Классифицировать</button>', 'Сохранённая классификация</button>')
    (output / "index.html").write_text(html, encoding="utf-8")
    js = (static / "market.js").read_text(encoding="utf-8")
    start = js.index("async function get(")
    end = js.index("const money =", start)
    js = js[:start] + js[end:]
    js = "import {get, insight as storedInsight, manifest} from './pages-client.js';\n" + js
    js = js.replace("el('to').value=date(0);", "el('to').value=manifest.lastObservedAt.slice(0,10);")
    start = js.index(" const res=await fetch('/api/v1/insights/")
    end = js.index(" if(version===v)message.textContent=", start)
    js = js[:start] + " const answer=await storedInsight(action,params);\n" + js[end:]
    js += """
const stamp=manifest.collection?.completedAt??manifest.generatedAt;
const failures=manifest.collection?.sources.filter(s=>s.status!=='persisted').map(s=>s.source)??[];
el('published').textContent='Последний запуск · '+new Date(stamp).toLocaleString('ru')+
    (failures.length?' · Ошибки источников: '+failures.join(', '):'');
"""
    (output / "market.js").write_text(js, encoding="utf-8")
    shutil.copyfile("scripts/pages-client.js", output / "pages-client.js")
    shutil.copyfile(static / "market.css", output / "market.css")
    (output / ".nojekyll").touch()
    print(f"Built {len(rows)} rows from {len(files)} services into {output}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dataset", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.dataset, args.output)
