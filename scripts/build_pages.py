"""Build the static dashboard from an exported dataset and persisted reference data."""
import argparse
import gzip
import hashlib
import json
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


def write_asset(output, name, content):
    data = content.encode("utf-8")
    stem, suffix = name.rsplit(".", 1)
    versioned = f"{stem}-{hashlib.sha256(data).hexdigest()[:16]}.{suffix}"
    (output / versioned).write_bytes(data)
    return versioned


def build(dataset, output):
    if output.exists() and any(output.iterdir()):
        raise ValueError("Choose an empty site directory")
    output.mkdir(parents=True, exist_ok=True)
    rows = json.loads((dataset / "observations.json").read_text(encoding="utf-8"))
    by_service = defaultdict(list)
    model_dates = defaultdict(lambda: defaultdict(set))
    for row in rows:
        row["observed_at"] = datetime.fromisoformat(row["observed_at"]).astimezone(timezone.utc).isoformat()
        by_service[row["service"]].append(row)
        if row["record_type"] == "model":
            model_dates[row["service"]][row["item"]].add(row["observed_at"][:10])
    files = {service: write_data(output, records) for service, records in by_service.items()}
    catalogue = write_data(output, {
        service: {name: sorted(dates) for name, dates in sorted(models.items())}
        for service, models in sorted(model_dates.items())
    })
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
    manifest_data = json.dumps(manifest, ensure_ascii=False).encode("utf-8")
    (output / "manifest.json").write_bytes(manifest_data)
    revision = hashlib.sha256(manifest_data).hexdigest()[:16]
    static = Path("analytics-service/src/main/resources/static")
    html = (static / "index.html").read_text(encoding="utf-8")
    health = """<details class="freshness-panel" aria-labelledby="freshness-heading">
<summary id="freshness-heading">Свежесть данных</summary>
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
</details>
"""
    html = html.replace('<form id="filters">', health + '<form id="filters">')
    html = html.replace('Классифицировать</button>', 'Сохранённая классификация</button>')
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
    for path in (static / "comparison.js", static / "model-catalogue.js", static / "regional-access.js",
                 Path("scripts/pages-client.js"), Path("scripts/pages-freshness.js")):
        content = path.read_text(encoding="utf-8")
        if path.name == "pages-client.js":
            content = content.replace("fetch('manifest.json',", f"fetch('manifest.json?v={revision}',")
        asset = write_asset(output, path.name, content)
        js = js.replace(f"'./{path.name}'", f"'./{asset}'")
    entry = write_asset(output, "market.js", js)
    css = (static / "market.css").read_text(encoding="utf-8")
    css += """
.freshness-panel { margin: 0 0 20px; }
.freshness-panel > summary { cursor: pointer; font-weight: 600; }
.health-stale { color: #974111; font-weight: 600; }
.health-fresh { color: #12634d; font-weight: 600; }
.collection-details { margin-top: 12px; }
.collection-details summary { cursor: pointer; }
"""
    css_asset = write_asset(output, "market.css", css)
    html = html.replace('src="market.js"', f'src="{entry}"')
    html = html.replace('href="market.css"', f'href="{css_asset}"')
    (output / "index.html").write_text(html, encoding="utf-8")
    (output / ".nojekyll").touch()
    print(f"Built {len(rows)} rows from {len(files)} services into {output}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dataset", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.dataset, args.output)
