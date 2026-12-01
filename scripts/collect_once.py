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
SOURCES = ("openrouter", "deepinfra", "models-dev", "huggingface", "veselo")

def request(url, post=False, timeout=100):
    req = urllib.request.Request(url, method="POST" if post else "GET")
    with urllib.request.urlopen(req, timeout=timeout) as response:
        return json.load(response)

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

    import uuid
    results = []
    for source in SOURCES:
        result = {"source": source, "startedAt": datetime.now(timezone.utc).isoformat()}
        try:
            receipts = request(INGEST + f"/api/v1/sources/{source}/collect?taskId={uuid.uuid4()}", post=True)
            receipts = receipts if isinstance(receipts, list) else [receipts]
            waiting = {receipt["taskId"] for receipt in receipts}
            result["taskIds"] = sorted(waiting)
            deadline = time.monotonic() + 60
            while waiting and time.monotonic() < deadline:
                # The full set of service IDs is small and may grow after a directory collection.
                for service in request(REPORT + "/api/v1/market/services"):
                    history = request(REPORT + f"/api/v1/services/{service}/history?limit=20")
                    waiting.difference_update(row["taskId"] for row in history)
                if waiting:
                    time.sleep(1)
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
    path.write_text(json.dumps({"completedAt": datetime.now(timezone.utc).isoformat(), "sources": results},
                               ensure_ascii=False, indent=2), encoding="utf-8")
    # Persist partial successes. The workflow reports the degraded run after saving state.
    if not any(row["status"] == "persisted" for row in results):
        raise SystemExit("No source was persisted.")

if __name__ == "__main__":
    main()
