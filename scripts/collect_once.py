"""Run each source once, and verify acknowledgements against persisted observations."""
import json
import http.client
import os
import time
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from urllib.error import URLError

INGEST = os.getenv("INGESTION_URL", "http://127.0.0.1:8081")
REPORT = os.getenv("ANALYTICS_URL", "http://127.0.0.1:8083")
from collection_health import SOURCE_SERVICES, expected_tasks, result_status, task_id, update_journal

def request(url, post=False, timeout=100):
    req = urllib.request.Request(url, method="POST" if post else "GET")
    with urllib.request.urlopen(req, timeout=timeout) as response:
        return json.load(response)

def persisted_tasks(source):
    services = set(request(REPORT + "/api/v1/market/services", timeout=5))
    return {row["taskId"] for service in SOURCE_SERVICES[source] if service in services
            for row in request(REPORT + f"/api/v1/services/{service}/history?limit=20", timeout=5)}


def main():
    for url in (INGEST, REPORT):
        for attempt in range(90):
            try:
                if request(url + "/actuator/health", timeout=3)["status"] == "UP":
                    break
            except (URLError, TimeoutError, KeyError, http.client.HTTPException, OSError):
                pass
            time.sleep(1)
        else:
            raise RuntimeError(f"Service did not become ready: {url}")

    slot = os.getenv("COLLECTION_SLOT") or None
    mode = os.getenv("COLLECTION_MODE", "manual")
    results = []
    for source in SOURCE_SERVICES:
        result = {"source": source, "startedAt": datetime.now(timezone.utc).isoformat()}
        parent = task_id(source, slot)
        expected = expected_tasks(source, parent)
        result["taskIds"] = sorted(expected)
        try:
            waiting = expected - persisted_tasks(source) if slot else expected.copy()
            if waiting:
                receipts = request(INGEST + f"/api/v1/sources/{source}/collect?taskId={parent}", post=True)
                receipts = receipts if isinstance(receipts, list) else [receipts]
                if {row["taskId"] for row in receipts} != expected:
                    raise RuntimeError("Source returned unexpected task IDs")
                deadline = time.monotonic() + 60
                while waiting and time.monotonic() < deadline:
                    waiting -= persisted_tasks(source)
                    if waiting:
                        time.sleep(1)
            else:
                result["reused"] = True
            if waiting:
                raise RuntimeError(f"Processing not confirmed for {sorted(waiting)}")
            result["status"] = "persisted"
        except Exception as error:
            result.update(status="failed", error=str(error))
        results.append(result)
        print(json.dumps(result, ensure_ascii=False))
    today = datetime.now(timezone.utc).date().isoformat()
    try:
        request(REPORT + "/api/v1/market/fx?date=" + today, timeout=30)
    except Exception as error:
        print("Exchange rate unavailable:", error)
    path = Path("build/collection-result.json")
    path.parent.mkdir(parents=True, exist_ok=True)
    checkpoint = Path("build/runner-state/collection-state.json")
    previous = json.loads(checkpoint.read_text(encoding="utf-8")) if checkpoint.exists() else {}
    outcome = {"completedAt": datetime.now(timezone.utc).isoformat(), "sources": results,
               "slot": slot, "mode": mode, "status": result_status(results)}
    outcome["journal"] = update_journal(previous, outcome)
    path.write_text(json.dumps(outcome, ensure_ascii=False, indent=2), encoding="utf-8")
    # A fully failed run keeps the prior checkpoint.
    if outcome["status"] == "failed":
        raise SystemExit("No source was persisted.")

if __name__ == "__main__":
    main()
