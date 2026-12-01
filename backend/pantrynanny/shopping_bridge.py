"""Optional three-way shopping bridge. Run with --check before enabling the service.

Names and completion are shared; PantryNanny and LifeHub also share an offer's store and price,
which LifeHub keeps in the name as "Name (Store - 12.50kr)" (its own offer label). Absence
from HA/LifeHub is never interpreted as deletion; PantryNanny never hides items, so an item
removed there counts as completed.
Writes remain pending until observed, so cached reads cannot undo local actions.
"""

import argparse
import asyncio
import fcntl
import hashlib
import json
import re
import sqlite3
import time
from pathlib import Path

import httpx
from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class BridgeSettings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="PN_BRIDGE_", extra="ignore")
    pantry_url: str = "https://pantry.example.com"
    pantry_token: str = ""
    ha_url: str = "https://ha.example.com"
    ha_token: str = ""
    ha_entity: str = "todo.shopping_list"
    life_url: str = "https://life.example.com"
    life_token: str = ""
    state_path: str = "/var/lib/pantrynanny/shopping-bridge.sqlite3"
    interval_s: int = Field(default=30, ge=10)


# Lists that return every item (open and completed) straight from their database.
REMOVAL_MEANS_DONE = {"pantry"}


# LifeHub's offer label (index.js from-offer, ListUtils.kt parseItemName).
OFFER_TAG = re.compile(r"^(.*?)\s*\(([^()]*?)\s*-\s*([\d.,]+)\s*kr\)\s*$", re.IGNORECASE)


def key(name):
    return " ".join(name.split()).casefold()


def make_tag(store, price):
    """[store, price] when both are known, else None (JSON-friendly, compared by value)."""
    try:
        price = round(float(price), 2) if price is not None else None
    except (TypeError, ValueError):
        price = None
    store = (store or "").strip()
    return [store, price] if store and price and price > 0 else None


def parse_tag(name):
    """'Kaffe (Lidl - 59.95kr)' -> ('Kaffe', ['Lidl', 59.95]); untagged -> (name, None)."""
    m = OFFER_TAG.match(name.strip())
    if not m or not m.group(1).strip():
        return name, None
    return m.group(1).strip(), make_tag(m.group(2), m.group(3).replace(",", "."))


def tagged(name, tag):
    """LifeHub's label: whole kroner without decimals, else two decimals."""
    if not tag:
        return name
    store, price = tag
    label = str(int(price)) if float(price).is_integer() else f"{price:.2f}"
    return f"{name} ({store} - {label}kr)"


def equivalent(left, right):
    same_tag = "tag" not in left or "tag" not in right or left["tag"] == right["tag"]
    return (
        key(left["name"]) == key(right["name"]) and left["checked"] == right["checked"] and same_tag
    )


def fields(item):
    # Only PantryNanny and LifeHub rows carry a "tag"; Home Assistant gets plain names.
    out = {"name": item["name"], "checked": item["checked"]}
    if "tag" in item:
        out["tag"] = item["tag"]
    return out


class Endpoint:
    def __init__(self, client, kind, url, token="", entity=""):
        self.client, self.kind, self.url, self.entity = client, kind, url.rstrip("/"), entity
        self.headers = {"Authorization": f"Bearer {token}"} if token else {}

    async def request(self, method, path, **kwargs):
        response = await self.client.request(
            method, self.url + path, headers=self.headers, **kwargs
        )
        response.raise_for_status()
        return response.json()

    async def snapshot(self):
        if self.kind == "ha":
            state = await self.request("GET", f"/api/states/{self.entity}")
            if state.get("state") in ("unavailable", "unknown"):
                raise ValueError("Home Assistant list is unavailable")
            data = await self.request(
                "POST",
                "/api/services/todo/get_items?return_response",
                json={"entity_id": self.entity, "status": ["needs_action", "completed"]},
            )
            rows = data["service_response"][self.entity]["items"]
            rows = [
                {"id": r["uid"], "name": r["summary"], "checked": r["status"] == "completed"}
                for r in rows
            ]
        else:
            rows = await self.request("GET", "/api/shopping")
        if not isinstance(rows, list):
            raise ValueError("Expected a shopping list")
        result = {}
        for row in rows:
            if not isinstance(row["name"], str) or not key(row["name"]):
                raise ValueError("Invalid shopping item name")
            if not isinstance(row["checked"], bool):
                raise ValueError("Invalid completion status")
            row = {**row, "id": str(row["id"])}
            if self.kind == "life":
                row["name"], row["tag"] = parse_tag(row["name"])
            elif self.kind == "pantry":
                row["tag"] = make_tag(row.get("store"), row.get("price"))
            result[row["id"]] = row
        return result

    def body(self, desired, *, create, current=None):
        """Request body for this list: LifeHub gets the labelled name, PantryNanny the fields."""
        tag = desired.get("tag")
        if self.kind == "life":
            out = {"name": tagged(desired["name"], tag)}
            if tag:
                out["store_name"] = tag[0]
        else:
            out = {"name": desired["name"]}
            if not create and current is not None and desired.get("tag") == current.get("tag"):
                pass  # price unchanged: leave it (and whether it is a sale price) as it is
            elif tag:
                out["store"], out["price"] = (tag[0] or "")[:60] or None, tag[1]
                out["price_is_sale"] = True  # LifeHub's label is an offer price
            elif "tag" in desired and not create:
                out["price"] = None  # the price was dropped elsewhere; keep the store
        if not create:
            out["checked"] = desired["checked"]
        return out

    async def create(self, desired):
        if self.kind == "ha":
            await self.request(
                "POST",
                "/api/services/todo/add_item",
                json={
                    "entity_id": self.entity,
                    "item": desired["name"],
                },
            )
            # HA's add action returns no UID. The next snapshot confirms the write.
            return None
        row = await self.request("POST", "/api/shopping", json=self.body(desired, create=True))
        return str(row["id"])

    async def update(self, item, desired):
        if self.kind == "ha":
            await self.request(
                "POST",
                "/api/services/todo/update_item",
                json={
                    "entity_id": self.entity,
                    "item": item["id"],
                    "rename": desired["name"],
                    "status": "completed" if desired["checked"] else "needs_action",
                },
            )
        else:
            headers = dict(self.headers)
            if self.kind == "pantry":
                headers["If-Match"] = str(item["version"])
            response = await self.client.request(
                "PATCH" if self.kind == "pantry" else "PUT",
                f"{self.url}/api/shopping/{item['id']}",
                headers=headers,
                json=self.body(desired, create=False, current=item),
            )
            response.raise_for_status()


class Store:
    """Durable intent journal; checkpoint BEFORE sending every remote mutation."""

    def __init__(self, path, identity):
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.execute("CREATE TABLE IF NOT EXISTS bridge (id INTEGER PRIMARY KEY, value TEXT)")
        saved = self.db.execute("SELECT value FROM bridge WHERE id = 1").fetchone()
        self.state = json.loads(saved[0]) if saved else {"identity": identity, "groups": []}
        if self.state["identity"] != identity:
            raise ValueError("Bridge endpoints changed; use a new state file for a different list")

    def save(self):
        with self.db:
            self.db.execute(
                "INSERT OR REPLACE INTO bridge VALUES (1, ?)", (json.dumps(self.state),)
            )


async def cycle(endpoints, store, now=None):
    now = time.time() if now is None else now
    # A failed endpoint aborts before reconciliation or writes; failure is not an empty list.
    snapshots = dict(
        zip(
            endpoints,
            await asyncio.gather(*(endpoint.snapshot() for endpoint in endpoints.values())),
            strict=True,
        )
    )
    groups = store.state["groups"]
    changes = {}
    for group in groups:
        changes[id(group)] = {}
        removed = []
        for source, link in group["links"].items():
            rows = snapshots[source]
            row = rows.get(link["id"])
            pending = link.get("pending")
            if row is None and link["id"] is None and pending:
                claimed = {g["links"][source]["id"] for g in groups if source in g["links"]}
                matches = [
                    r
                    for r in rows.values()
                    if key(r["name"]) == key(pending["name"]) and r["id"] not in claimed
                ]
                if len(matches) == 1:
                    row = matches[0]
                    link["id"] = row["id"]
            if row is None:
                if source in REMOVAL_MEANS_DONE and link["id"] is not None:
                    # Removed in PantryNanny (clear checked, put away, reset, delete): done.
                    removed.append(source)
                    changes[id(group)].setdefault("checked", []).append(True)
                # Providers may hide completed items or return a stale cached list.
                continue
            observed = fields(row)
            if pending:
                if equivalent(observed, pending):
                    link["seen"] = observed
                    link.pop("pending")
                # Do not interpret an unacknowledged write as an external edit.
                continue
            for field, value in observed.items():
                if field not in link["seen"]:
                    # First look at a field (state from before tags were shared): adopt a tag
                    # the group lacks, never treat the first observation as a removal.
                    if value is not None and group.get(field) is None:
                        changes[id(group)].setdefault(field, []).append(value)
                elif value != link["seen"][field]:
                    changes[id(group)].setdefault(field, []).append(value)
            link["seen"] = observed
        for source in removed:
            # Unlinked, so reopening the item elsewhere adds it to PantryNanny again.
            del group["links"][source]
        for field, values in changes[id(group)].items():
            # On simultaneous check/uncheck, completion wins. Endpoint order breaks rename ties.
            group[field] = any(values) if field == "checked" else values[0]

    # Attach by stable IDs; only use names to merge initial/imported items.
    for source, rows in snapshots.items():
        claimed = {g["links"][source]["id"] for g in groups if source in g["links"]}
        unresolved = {
            key(g["links"][source]["pending"]["name"])
            for g in groups
            if source in g["links"] and g["links"][source]["id"] is None
        }
        for row in rows.values():
            if row["id"] in claimed or key(row["name"]) in unresolved:
                continue
            candidates = [
                g
                for g in groups
                if source not in g["links"]
                and key(g["name"]) == key(row["name"])
                and not g["checked"]
            ]
            if len(candidates) == 1:
                group = candidates[0]
                group["checked"] = group["checked"] or row["checked"]
                if row.get("tag") and not group.get("tag"):
                    group["tag"] = row["tag"]
            elif row["checked"]:
                continue  # Do not import years of completed history.
            else:
                group = {**fields(row), "links": {}}
                groups.append(group)
            group["links"][source] = {"id": row["id"], "seen": fields(row)}
    store.save()

    for group in groups:
        desired = fields(group)
        for source, endpoint in endpoints.items():
            link = group["links"].get(source)
            if link is None:
                if group["checked"]:
                    continue
                # Reserve before sending: a timeout/restart must not create a duplicate.
                link = {"id": None, "seen": None, "pending": desired.copy(), "sent_at": now}
                group["links"][source] = link
                store.save()
                link["id"] = await endpoint.create(desired)
                store.save()
                continue
            row = snapshots[source].get(link["id"])
            if row is None:
                continue
            pending = link.get("pending")
            if pending:
                if now - link["sent_at"] < 120:
                    continue
                # Updates are idempotent. Creates are never blindly retried.
            elif equivalent(fields(row), desired):
                continue
            link.update(pending=desired.copy(), sent_at=now)
            store.save()
            try:
                await endpoint.update(row, desired)
            except httpx.HTTPStatusError as exc:
                if exc.response.status_code in (409, 412):
                    # A concurrent local edit rejected this write. Reconcile that edit next poll.
                    link.pop("pending")
                    store.save()
                raise
    return sum(bool(link.get("pending")) for g in groups for link in g["links"].values())


def endpoints_for(client, config):
    if not config.pantry_token or not config.ha_token:
        raise ValueError("PN_BRIDGE_PANTRY_TOKEN and PN_BRIDGE_HA_TOKEN are required")
    if not config.ha_entity.startswith("todo."):
        raise ValueError("PN_BRIDGE_HA_ENTITY must be a todo entity")
    return {
        "pantry": Endpoint(client, "pantry", config.pantry_url, config.pantry_token),
        "ha": Endpoint(client, "ha", config.ha_url, config.ha_token, config.ha_entity),
        "life": Endpoint(client, "life", config.life_url, config.life_token),
    }


async def run(check=False, once=False):
    config = BridgeSettings()
    async with httpx.AsyncClient(timeout=20, follow_redirects=False) as client:
        endpoints = endpoints_for(client, config)
        if check:
            for source, endpoint in endpoints.items():
                rows = await endpoint.snapshot()
                print(f"{source}: {len(rows)} items; connection OK", flush=True)
            return
        lock_path = config.state_path + ".lock"
        Path(lock_path).parent.mkdir(parents=True, exist_ok=True)
        with open(lock_path, "a") as lock:  # noqa: ASYNC230 -- one-time process lock
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            identity = hashlib.sha256(
                json.dumps([(s, e.url, e.entity) for s, e in endpoints.items()]).encode()
            ).hexdigest()
            store = Store(config.state_path, identity)
            while True:
                try:
                    pending = await cycle(endpoints, store)
                    print(
                        f"shopping bridge: cycle OK; {pending} writes awaiting confirmation",
                        flush=True,
                    )
                except Exception as exc:
                    # Avoid credentials, response bodies and shopping contents in logs.
                    print(f"shopping bridge: cycle failed ({type(exc).__name__})", flush=True)
                    if once:
                        raise SystemExit(1) from None
                if once:
                    break
                await asyncio.sleep(config.interval_s)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Read-only connection checks")
    parser.add_argument("--once", action="store_true", help="Apply one synchronization cycle")
    args = parser.parse_args()
    asyncio.run(run(check=args.check, once=args.once))


if __name__ == "__main__":
    main()
