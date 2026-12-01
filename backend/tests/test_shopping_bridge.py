"""Run without the PostgreSQL harness: python -m unittest discover -s tests -p test_shopping_bridge.py."""

import copy
import tempfile
import unittest
from pathlib import Path

import httpx

from pantrynanny.shopping_bridge import Endpoint, Store, cycle, parse_tag, tagged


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

    def test_offer_tag_parse_and_format(self):
        self.assertEqual(
            parse_tag("MAMMEN Hytteost (Lidl - 14.95kr)"), ("MAMMEN Hytteost", ["Lidl", 14.95])
        )
        self.assertEqual(parse_tag("Kaffe (Netto - 59,5 kr)"), ("Kaffe", ["Netto", 59.5]))
        self.assertEqual(parse_tag("agurk"), ("agurk", None))
        self.assertEqual(parse_tag("Æg (hvide)"), ("Æg (hvide)", None))
        self.assertEqual(tagged("Baguette", ["Lidl", 5.0]), "Baguette (Lidl - 5kr)")
        self.assertEqual(tagged("Kaffe", ["Lidl", 59.9]), "Kaffe (Lidl - 59.90kr)")
        self.assertEqual(tagged("Kaffe", None), "Kaffe")

    async def test_offer_tag_round_trips_without_duplicates(self):
        # PantryNanny offer item -> LifeHub labelled name; LifeHub reads it back as the same item.
        self.endpoints["pantry"].rows = {"1": {**row(name="Kaffe"), "tag": ["Lidl", 59.95]}}
        self.endpoints["life"] = LifeFake()
        for at in range(0, 300, 30):
            await self.tick(at)
        life = self.endpoints["life"]
        self.assertEqual([r["raw"] for r in life.raw.values()], ["Kaffe (Lidl - 59.95kr)"])
        self.assertEqual(len(life.creates), 1)
        self.assertFalse(life.updates)
        self.assertEqual(len(self.endpoints["pantry"].rows), 1)
        self.assertEqual(self.endpoints["ha"].rows["1"]["name"], "Kaffe")
        # a price change in PantryNanny relabels the LifeHub item
        self.endpoints["pantry"].rows["1"]["tag"] = ["Lidl", 49.0]
        await self.tick(300)
        await self.tick(330)
        self.assertEqual([r["raw"] for r in life.raw.values()], ["Kaffe (Lidl - 49kr)"])
        self.assertEqual(len(self.store.state["groups"]), 1)

    async def test_lifehub_offer_item_reaches_pantry_with_store_and_price(self):
        self.endpoints["life"] = LifeFake()
        self.endpoints["life"].raw = {
            "7": {"id": "7", "raw": "Agurk (Netto - 5kr)", "checked": False}
        }
        for at in range(0, 150, 30):
            await self.tick(at)
        pantry = self.endpoints["pantry"]
        self.assertEqual(
            pantry.creates, [{"name": "Agurk", "checked": False, "tag": ["Netto", 5.0]}]
        )
        self.assertEqual(len(pantry.rows), 1)
        self.assertFalse(self.endpoints["life"].creates)
        self.assertFalse(self.endpoints["life"].updates)

    async def test_existing_untagged_state_adopts_lifehub_tag(self):
        # State from before tags were shared: the LifeHub label was the item's whole name.
        self.endpoints["pantry"].rows = {"1": row(name="Kaffe (Lidl - 59.95kr)")}
        self.endpoints["life"].rows = {"1": row(name="Kaffe (Lidl - 59.95kr)")}
        await self.tick()
        await self.tick(30)
        self.endpoints["pantry"].rows["1"]["tag"] = None
        self.endpoints["life"] = LifeFake()
        self.endpoints["life"].raw = {
            "1": {"id": "1", "raw": "Kaffe (Lidl - 59.95kr)", "checked": False}
        }
        for at in range(60, 240, 30):
            await self.tick(at)
        self.assertEqual(self.endpoints["pantry"].rows["1"]["name"], "Kaffe")
        self.assertEqual(self.endpoints["pantry"].rows["1"]["tag"], ["Lidl", 59.95])
        self.assertEqual(self.endpoints["life"].raw["1"]["raw"], "Kaffe (Lidl - 59.95kr)")
        self.assertEqual(len(self.store.state["groups"]), 1)

    async def test_endpoint_bodies_carry_tag(self):
        requests = []

        def handler(request):
            requests.append(request)
            if request.method == "GET" and "life" in str(request.url):
                return httpx.Response(
                    200, json=[{"id": 4, "name": "Kaffe (Lidl - 59.95kr)", "checked": False}]
                )
            if request.method == "GET":
                return httpx.Response(
                    200,
                    json=[
                        {
                            "id": "a",
                            "name": "Te",
                            "checked": False,
                            "store": "Rema",
                            "price": 20.0,
                            "version": 3,
                        }
                    ],
                )
            return httpx.Response(200, json={"id": 9})

        import json

        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            life = Endpoint(client, "life", "https://life.test")
            pantry = Endpoint(client, "pantry", "https://pantry.test", "t")
            rows = await life.snapshot()
            self.assertEqual(rows["4"]["name"], "Kaffe")
            self.assertEqual(rows["4"]["tag"], ["Lidl", 59.95])
            prow = (await pantry.snapshot())["a"]
            self.assertEqual(prow["tag"], ["Rema", 20.0])
            desired = {"name": "Te", "checked": True, "tag": ["Rema", 20.0]}
            await life.create(desired)
            await life.update(rows["4"], desired)
            await pantry.create(desired)
            await pantry.update(prow, {**desired, "tag": None})
            # same tag as PantryNanny already has (e.g. only checked): price fields untouched,
            # so a user's own price is never re-flagged as a sale price
            await pantry.update(prow, {**desired, "tag": ["Rema", 20.0]})
        bodies = [json.loads(r.content) for r in requests if r.method != "GET"]
        self.assertEqual(bodies[0], {"name": "Te (Rema - 20kr)", "store_name": "Rema"})
        self.assertEqual(
            bodies[1], {"name": "Te (Rema - 20kr)", "store_name": "Rema", "checked": True}
        )
        self.assertEqual(
            bodies[2], {"name": "Te", "store": "Rema", "price": 20.0, "price_is_sale": True}
        )
        self.assertEqual(bodies[3], {"name": "Te", "price": None, "checked": True})
        self.assertEqual(bodies[4], {"name": "Te", "checked": True})


class LifeFake(FakeEndpoint):
    """LifeHub as the bridge sees it: labelled names in, parsed name + tag out."""

    def __init__(self):
        super().__init__()
        self.raw = {}

    async def snapshot(self):
        out = {}
        for uid, r in self.raw.items():
            name, tag = parse_tag(r["raw"])
            out[uid] = {"id": uid, "name": name, "checked": r["checked"], "tag": tag}
        return out

    async def create(self, desired):
        self.creates.append(desired.copy())
        uid = f"L{len(self.raw) + 1}"
        self.raw[uid] = {
            "id": uid,
            "raw": tagged(desired["name"], desired.get("tag")),
            "checked": False,
        }
        return uid

    async def update(self, item, desired):
        self.updates.append(desired.copy())
        self.raw[item["id"]].update(
            raw=tagged(desired["name"], desired.get("tag")), checked=desired["checked"]
        )


if __name__ == "__main__":
    unittest.main()
