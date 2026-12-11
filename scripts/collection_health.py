"""Collection windows, stable task IDs and dashboard freshness."""
from datetime import datetime, timedelta, timezone
from hashlib import md5
import uuid

SOURCE_SERVICES = {
    "openrouter": ("openrouter",),
    "deepinfra": ("deepinfra",),
    "models-dev": ("openai", "anthropic", "google", "mistral", "cohere", "togetherai", "fireworks-ai", "xai"),
    "huggingface": ("huggingface",),
    "veselo": ("veselo",),
}
INTERVAL = timedelta(hours=12)
SLOT_OFFSET = timedelta(minutes=17)
GRACE = timedelta(minutes=30)
FRESHNESS = INTERVAL + GRACE


def collection_slot(now):
    shifted = now.astimezone(timezone.utc) - SLOT_OFFSET
    midnight = shifted.replace(hour=0, minute=0, second=0, microsecond=0)
    return midnight + ((shifted - midnight) // INTERVAL) * INTERVAL + SLOT_OFFSET


def should_collect(mode, now, slot, previous, published):
    if mode == "manual":
        return True
    if mode == "recovery" and now < slot + GRACE:
        return False
    return not (published and previous.get("slot") == slot.isoformat() and previous.get("status") == "complete")


def task_id(source, slot):
    return uuid.uuid5(uuid.NAMESPACE_URL, f"ai-services-monitor/{source}/{slot}") if slot else uuid.uuid4()


def expected_tasks(source, parent):
    if source != "models-dev":
        return {str(parent)}
    return {str(uuid.UUID(bytes=md5(f"{parent}:{service}".encode(), usedforsecurity=False).digest(), version=3))
            for service in SOURCE_SERVICES[source]}


def result_status(results):
    count = sum(row["status"] == "persisted" for row in results)
    return "failed" if not count else "complete" if count == len(SOURCE_SERVICES) else "partial"


def freshness(rows, collection):
    latest = {}
    for row in rows:
        key = (row["service"], row["source"])
        observed = datetime.fromisoformat(row["observed_at"])
        latest[key] = max(observed, latest.get(key, observed))
    # Identify channels by provenance as well as service name.
    urls = {
        "openrouter": "https://openrouter.ai/api/v1/models",
        "deepinfra": "https://api.deepinfra.com/models/list",
        "models-dev": "https://models.dev/api.json",
        "huggingface": "https://huggingface.co/pricing",
        "veselo": "https://veselo.ai/docs/models",
    }
    outcomes = {r["source"]: r for r in (collection or {}).get("sources", [])}
    result = []
    for source, services in SOURCE_SERVICES.items():
        stamps = [latest.get((service, urls[source])) for service in services]
        # The directory is only as fresh as the oldest of its expected catalogs.
        last = min(stamps).isoformat() if all(stamps) else None
        outcome = outcomes.get(source, {})
        result.append({"source": source, "lastSuccessAt": last, "lastAttemptStatus": outcome.get("status"),
                       "services": len(services)})
    return result


def update_journal(previous, result):
    journal = {row["slot"]: row for row in (previous or {}).get("journal", [])}
    if result["slot"]:
        slot = result["slot"]
        journal[slot] = {"slot": slot, "mode": result["mode"], "status": result["status"],
                         "completedAt": result["completedAt"],
                         "attempts": journal.get(slot, {}).get("attempts", 0) + 1,
                         "sources": {row["source"]: row["status"] for row in result["sources"]}}
    return [journal[slot] for slot in sorted(journal)[-124:]]
