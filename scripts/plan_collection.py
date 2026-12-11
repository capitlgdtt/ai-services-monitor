"""Decide whether the current collection window needs work."""
import json
import os
from datetime import datetime, timezone
from pathlib import Path

from actions_state import api
from collection_health import collection_slot, should_collect


def main():
    mode = os.environ["COLLECTION_MODE"]
    now = datetime.now(timezone.utc)
    slot = collection_slot(now)
    directory = Path("build/runner-state")
    state_path = directory / "collection-state.json"
    previous = json.loads(state_path.read_text(encoding="utf-8")) if state_path.exists() else {}
    if previous.get("slot") != slot.isoformat():
        previous = next((row for row in previous.get("journal", []) if row["slot"] == slot.isoformat()), {})
    run_id_path = directory / "restored-run-id"
    published = False
    if previous.get("slot") == slot.isoformat() and previous.get("status") == "complete" and run_id_path.exists():
        with api("/actions/runs/" + run_id_path.read_text().strip()) as response:
            published = json.load(response)["conclusion"] == "success"
    collect = should_collect(mode, now, slot, previous, published)
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
        print(f"collect={str(collect).lower()}", file=output)
        print(f"slot={slot.isoformat() if mode != 'manual' else ''}", file=output)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        print(f"Collection window: {slot.isoformat()} ({mode})", file=summary)
        if not collect:
            print("Collection skipped: window complete or recovery grace period still active.", file=summary)


if __name__ == "__main__":
    main()
