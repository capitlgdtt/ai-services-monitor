import unittest
from datetime import datetime, timezone

from collection_health import (
    SOURCE_SERVICES, collection_slot, expected_tasks, freshness, result_status,
    should_collect, task_id, update_journal,
)


def utc(hour, minute):
    return datetime(2026, 12, 11, hour, minute, tzinfo=timezone.utc)


class CollectionHealthTests(unittest.TestCase):
    def test_recovery_waits_then_checks_the_latest_window(self):
        slot = collection_slot(utc(12, 46))
        self.assertEqual(utc(12, 17), slot)
        self.assertFalse(should_collect("recovery", utc(12, 46), slot, {}, False))
        self.assertTrue(should_collect("recovery", utc(12, 47), slot, {}, False))
        self.assertEqual(utc(0, 17), collection_slot(utc(12, 16)))

    def test_published_complete_window_is_not_repeated(self):
        slot = utc(12, 17)
        previous = {"slot": slot.isoformat(), "status": "complete"}
        self.assertFalse(should_collect("recovery", utc(13, 47), slot, previous, True))
        self.assertFalse(should_collect("primary", utc(13, 47), slot, previous, True))
        self.assertTrue(should_collect("recovery", utc(13, 47), slot, previous, False))
        self.assertTrue(should_collect("manual", utc(13, 47), slot, previous, True))
        self.assertTrue(should_collect("recovery", utc(13, 47), slot, {**previous, "status": "partial"}, True))

    def test_task_ids_stay_stable_across_attempts_and_match_java(self):
        import uuid
        slot = utc(12, 17).isoformat()
        parent = task_id("models-dev", slot)
        self.assertEqual(parent, task_id("models-dev", slot))
        self.assertNotEqual(parent, task_id("models-dev", utc(0, 17).isoformat()))
        self.assertEqual(8, len(expected_tasks("models-dev", parent)))
        fixed = uuid.UUID("12345678-1234-5678-1234-567812345678")
        self.assertIn("10d53220-a424-308a-a0b0-bcc65aea9b80", expected_tasks("models-dev", fixed))

    def test_partial_run_keeps_oldest_catalog_time_and_failed_attempt(self):
        directory = "https://models.dev/api.json"
        rows = [{"service": service, "source": directory, "observed_at": utc(7, 0).isoformat()}
                for service in SOURCE_SERVICES["models-dev"]]
        rows[0]["observed_at"] = utc(1, 0).isoformat()
        rows.append({"service": rows[0]["service"], "source": "fixture", "observed_at": utc(7, 30).isoformat()})
        outcomes = [{"source": "models-dev", "status": "failed"}, {"source": "veselo", "status": "persisted"}]
        result = {row["source"]: row for row in freshness(rows, {"sources": outcomes})}
        self.assertEqual(utc(1, 0).isoformat(), result["models-dev"]["lastSuccessAt"])
        self.assertEqual("failed", result["models-dev"]["lastAttemptStatus"])
        self.assertIsNone(result["veselo"]["lastSuccessAt"])

    def test_journal_distinguishes_partial_and_successful_retry(self):
        outcomes = [{"source": name, "status": "persisted"} for name in SOURCE_SERVICES]
        outcomes[-1]["status"] = "failed"
        first = {"slot": utc(12, 17).isoformat(), "mode": "primary", "status": result_status(outcomes),
                 "sources": outcomes, "completedAt": utc(12, 20).isoformat()}
        self.assertEqual("partial", first["status"])
        history = update_journal({}, first)
        outcomes[-1]["status"] = "persisted"
        second = {**first, "mode": "recovery", "status": result_status(outcomes),
                  "completedAt": utc(12, 49).isoformat()}
        updated = update_journal({"journal": history}, second)
        self.assertEqual(1, len(updated))
        self.assertEqual(2, updated[0]["attempts"])
        self.assertEqual("complete", updated[0]["status"])
        self.assertEqual("recovery", updated[0]["mode"])


if __name__ == "__main__":
    unittest.main()
