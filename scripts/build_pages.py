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

from collection_health import FRESHNESS, GRACE, INTERVAL, SLOT_OFFSET, freshness

def query(sql):
    result = subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-XAt",
                             "-v", "ON_ERROR_STOP=1", "-U", "monitor", "-d", "monitor", "-c", sql],
                            stdout=subprocess.PIPE, check=True)
    return json.loads(result.stdout.decode("utf-8").strip() or "[]")

def write_data(output, records):
    payload = gzip.compress(json.dumps(records, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), mtime=0)
    filename = "data-" + hashlib.sha256(payload).hexdigest()[:20] + ".json.gz"
    (output / filename).write_bytes(payload)
    return filename


def build(dataset, output):
    if output.exists() and any(output.iterdir()):
        raise ValueError("Choose an empty site directory")
    output.mkdir(parents=True, exist_ok=True)
    rows = json.loads((dataset / "observations.json").read_text(encoding="utf-8"))
    by_service = defaultdict(list)
    model_dates = defaultdict(set)
    for row in rows:
        row["observed_at"] = datetime.fromisoformat(row["observed_at"]).astimezone(timezone.utc).isoformat()
        by_service[row["service"]].append(row)
        if row["record_type"] == "model":
            model_dates[row["item"]].add(row["observed_at"][:10])
    files = {service: write_data(output, records) for service, records in by_service.items()}
    catalogue = write_data(output, {name: sorted(dates) for name, dates in sorted(model_dates.items())})
    rates = query("SELECT coalesce(json_agg(json_build_object('date',requested_date,"
                  "'effectiveDate',effective_date,'rubPerUsd',rub_per_usd,'source',source)), '[]') FROM usd_rub_rate")
    classifications = query("SELECT coalesce(json_agg(payload), '[]') FROM snapshot_classification")
    result_file = Path("build/collection-result.json")
    status = json.loads(result_file.read_text(encoding="utf-8")) if result_file.exists() else None
    manifest = {"generatedAt": datetime.now(timezone.utc).isoformat(), "files": files, "rates": rates,
                "classifications": classifications, "collection": status, "modelCatalogue": catalogue,
                "lastObservedAt": max(row["observed_at"] for row in rows),
                "freshness": {"maxAgeSeconds": int(FRESHNESS.total_seconds()),
                              "graceSeconds": int(GRACE.total_seconds()),
                              "intervalSeconds": int(INTERVAL.total_seconds()),
                              "offsetSeconds": int(SLOT_OFFSET.total_seconds()), "sources": freshness(rows, status)}}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
    static = Path("analytics-service/src/main/resources/static")
    html = (static / "index.html").read_text(encoding="utf-8")
    health = """<section aria-labelledby="freshness-heading">
<h2 id="freshness-heading">Свежесть данных</h2>
<p id="published" role="status"></p>
<div class="scroll"><table>
<thead><tr><th>Источник</th><th>Последние данные</th><th>Возраст</th><th>Свежесть</th><th>Последняя попытка</th></tr></thead>
<tbody id="source-freshness"></tbody>
</table></div>
<details class="collection-details"><summary>Журнал окон сбора</summary>
<p>Окно длится 12 часов. Резервный сбор проверяет его после 30 минут ожидания.</p>
<div class="scroll"><table>
<thead><tr><th>Окно</th><th>Запуск</th><th>Результат</th><th>Завершён</th></tr></thead>
<tbody id="collection-journal"></tbody>
</table></div></details>
</section>
"""
    html = html.replace('<form id="filters">', health + '<form id="filters">')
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
    js = "import {renderFreshness} from './pages-freshness.js';\n" + js
    js = js.replace("let maxGapMs = DEFAULT_GAP_MS;", "const maxGapMs = manifest.freshness.maxAgeSeconds * 1000;")
    js += "\nrenderFreshness(manifest);\nsetInterval(() => renderFreshness(manifest), 60_000);\n"
    (output / "market.js").write_text(js, encoding="utf-8")
    shutil.copyfile(static / "comparison.js", output / "comparison.js")
    for name in ("pages-client.js", "pages-freshness.js"):
        shutil.copyfile(Path("scripts") / name, output / name)
    css = (static / "market.css").read_text(encoding="utf-8")
    (output / "market.css").write_text(css + """
section[aria-labelledby="freshness-heading"] { margin: 0 0 20px; }
.health-stale { color: #974111; font-weight: 600; }
.health-fresh { color: #12634d; font-weight: 600; }
.collection-details { margin-top: 12px; }
.collection-details summary { cursor: pointer; }
""", encoding="utf-8")
    (output / ".nojekyll").touch()
    print(f"Built {len(rows)} rows from {len(files)} services into {output}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dataset", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.dataset, args.output)
