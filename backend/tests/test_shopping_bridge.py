"""Run without the PostgreSQL harness: python -m unittest discover -s tests -p test_shopping_bridge.py."""

import copy
import tempfile
import unittest
from pathlib import Path

import httpx

from pantrynanny.shopping_bridge import Endpoint, Store, cycle


class FakeEndpoint:
    def __init__(self, *rows):
        self.rows = {str(r["id"]): r.copy() for r in rows}
        self.creates = []
        self.updates = []
        self.error = False
        self.lag = False

    async def snapshot(self):
        if self.error:
            raise ConnectionError("unavailable")
        return copy.deepcopy(self.rows)

    async def create(self, desired):
        self.creates.append(desired.copy())
        if self.lag:
            return None
        uid = str(len(self.rows) + 1)
        self.rows[uid] = {"id": uid, **desired}
        return uid

    async def update(self, item, desired):
        self.updates.append(desired.copy())
        if not self.lag:
            self.rows[item["id"]].update(desired)


def row(uid="1", name="Mælk", checked=False):
    return {"id": uid, "name": name, "checked": checked}


class BridgeTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.store = Store(":memory:", "test")
        self.endpoints = {name: FakeEndpoint() for name in ("pantry", "ha", "life")}

    def tearDown(self):
        self.store.db.close()

    async def tick(self, at=0):
        return await cycle(self.endpoints, self.store, now=at)

    async def seed(self):
        self.endpoints["pantry"].rows = {"1": row()}
        await self.tick()
        await self.tick(30)

    async def test_add_from_any_list_and_repeated_polls_do_not_duplicate(self):
        self.endpoints["life"].rows = {"1": row()}
        for at in range(0, 300, 30):
            await self.tick(at)
        for endpoint in self.endpoints.values():
            self.assertEqual(len(endpoint.rows), 1)
        self.assertEqual(len(self.endpoints["pantry"].creates), 1)

    async def test_initial_merge_ignores_case_and_whitespace(self):
        self.endpoints["pantry"].rows = {"1": row(name="mælk")}
        self.endpoints["life"].rows = {"8": row("8", " Mælk ")}
        await self.tick()
        self.assertEqual(len(self.store.state["groups"]), 1)
        self.assertFalse(self.endpoints["life"].creates)

    async def test_check_and_uncheck_flow_from_life_to_other_lists(self):
        await self.seed()
        for at, checked in [(60, True), (120, False)]:
            self.endpoints["life"].rows["1"]["checked"] = checked
            await self.tick(at)
            await self.tick(at + 30)
            for endpoint in self.endpoints.values():
                self.assertEqual(endpoint.rows["1"]["checked"], checked)

    async def test_delayed_ha_response_cannot_undo_checkmark(self):
        await self.seed()
        self.endpoints["ha"].lag = True
        self.endpoints["life"].rows["1"]["checked"] = True
        await self.tick(60)
        for at in range(90, 420, 30):
            await self.tick(at)
            self.assertTrue(self.endpoints["pantry"].rows["1"]["checked"])
            self.assertTrue(self.endpoints["life"].rows["1"]["checked"])
        self.endpoints["ha"].rows["1"]["checked"] = True
        self.assertEqual(await self.tick(450), 0)

    async def test_delayed_creation_never_retried_or_imported_twice(self):
        self.endpoints["pantry"].rows = {"1": row()}
        self.endpoints["ha"].lag = True
        await self.tick()
        for at in range(30, 600, 30):
            await self.tick(at)
        self.assertEqual(len(self.endpoints["ha"].creates), 1)
        self.endpoints["ha"].rows = {"uid-9": row("uid-9")}
        await self.tick(600)
        self.assertEqual(len(self.store.state["groups"]), 1)
        self.assertEqual(self.store.state["groups"][0]["links"]["ha"]["id"], "uid-9")

    async def test_missing_items_never_delete_or_uncheck_other_lists(self):
        await self.seed()
        self.endpoints["ha"].rows.clear()
        for at in (60, 300, 3600):
            await self.tick(at)
        self.assertEqual(len(self.endpoints["pantry"].rows), 1)
        self.assertEqual(len(self.endpoints["ha"].creates), 1)

    async def test_removal_from_pantry_completes_other_lists(self):
        await self.seed()
        self.endpoints["pantry"].rows["1"]["checked"] = True
        self.endpoints["pantry"].rows.clear()  # checked and cleared within one poll
        await self.tick(60)
        for source in ("ha", "life"):
            self.assertTrue(self.endpoints[source].rows["1"]["checked"])
        self.assertNotIn("pantry", self.store.state["groups"][0]["links"])
        await self.tick(90)
        self.assertFalse(self.endpoints["pantry"].rows)  # not re-added while completed

    async def test_reopened_after_pantry_removal_is_added_back(self):
        await self.seed()
        self.endpoints["pantry"].rows.clear()
        await self.tick(60)
        await self.tick(90)  # completion confirmed
        self.endpoints["life"].rows["1"]["checked"] = False
        await self.tick(120)
        await self.tick(150)
        self.assertEqual(len(self.endpoints["pantry"].rows), 1)
        self.assertFalse(self.endpoints["ha"].rows["1"]["checked"])

    async def test_ambiguous_ha_creation_does_not_amplify_duplicates(self):
        self.endpoints["pantry"].rows = {"1": row(), "2": row("2")}
        self.endpoints["ha"].lag = True
        await self.tick()
        self.endpoints["ha"].rows = {"a": row("a"), "b": row("b")}
        for at in range(30, 600, 30):
            await self.tick(at)
        self.assertEqual(len(self.store.state["groups"]), 2)
        self.assertEqual(len(self.endpoints["ha"].creates), 2)
        self.assertEqual(len(self.endpoints["life"].rows), 2)

    async def test_simultaneous_edits_to_different_fields_merge(self):
        await self.seed()
        self.endpoints["life"].rows["1"]["name"] = "Havremælk"
        self.endpoints["ha"].rows["1"]["checked"] = True
        await self.tick(60)
        await self.tick(90)
        for endpoint in self.endpoints.values():
            self.assertEqual(endpoint.rows["1"]["name"], "Havremælk")
            self.assertTrue(endpoint.rows["1"]["checked"])

    async def test_later_local_action_wins_after_earlier_write_acknowledged(self):
        await self.seed()
        self.endpoints["ha"].lag = True
        self.endpoints["life"].rows["1"]["checked"] = True
        await self.tick(60)
        self.endpoints["life"].rows["1"]["checked"] = False
        await self.tick(90)
        self.endpoints["ha"].lag = False
        self.endpoints["ha"].rows["1"]["checked"] = True
        await self.tick(120)
        await self.tick(150)
        for endpoint in self.endpoints.values():
            self.assertFalse(endpoint.rows["1"]["checked"])

    async def test_unavailable_source_prevents_all_writes(self):
        self.endpoints["life"].rows = {"1": row()}
        self.endpoints["ha"].error = True
        with self.assertRaises(ConnectionError):
            await self.tick()
        self.assertFalse(self.endpoints["pantry"].creates)
        self.assertEqual(self.store.state["groups"], [])

    async def test_rename_retains_identity(self):
        await self.seed()
        self.endpoints["ha"].rows["1"]["name"] = "Havremælk"
        await self.tick(60)
        await self.tick(90)
        self.assertEqual(len(self.store.state["groups"]), 1)
        self.assertEqual(self.endpoints["pantry"].rows["1"]["name"], "Havremælk")

    async def test_restart_retains_unacknowledged_writes(self):
        with tempfile.TemporaryDirectory() as directory:
            path = str(Path(directory) / "state.sqlite3")
            store = Store(path, "test")
            self.endpoints["pantry"].rows = {"1": row()}
            self.endpoints["ha"].lag = True
            await cycle(self.endpoints, store, now=0)
            store.db.close()
            store = Store(path, "test")
            await cycle(self.endpoints, store, now=600)
            self.assertEqual(len(self.endpoints["ha"].creates), 1)
            store.db.close()

    async def test_different_entity_cannot_reuse_mapping(self):
        with tempfile.TemporaryDirectory() as directory:
            path = str(Path(directory) / "state.sqlite3")
            store = Store(path, "old-entity")
            store.save()
            store.db.close()
            with self.assertRaises(ValueError):
                Store(path, "new-entity")

    async def test_ha_requests_both_statuses_and_updates_by_uid(self):
        requests = []

        def handler(request):
            requests.append(request)
            if request.method == "GET":
                return httpx.Response(200, json={"state": "1"})
            if "get_items" in str(request.url):
                return httpx.Response(
                    200,
                    json={
                        "service_response": {
                            "todo.grocery_shopping_3": {
                                "items": [
                                    {
                                        "uid": "stable-uid",
                                        "summary": "Mælk",
                                        "status": "needs_action",
                                    }
                                ]
                            },
                        }
                    },
                )
            return httpx.Response(200, json=[])

        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            endpoint = Endpoint(
                client, "ha", "https://ha.test", "secret", "todo.grocery_shopping_3"
            )
            rows = await endpoint.snapshot()
            await endpoint.update(rows["stable-uid"], {"name": "Smør", "checked": True})
        import json

        self.assertEqual(json.loads(requests[1].content)["status"], ["needs_action", "completed"])
        self.assertEqual(json.loads(requests[2].content)["item"], "stable-uid")


if __name__ == "__main__":
    unittest.main()
