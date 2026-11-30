# Shared shopping lists

The optional `pantrynanny.shopping_bridge` service connects PantryNanny, Home Assistant
(a to-do entity such as `todo.shopping_list`) and LifeHub's `/api/shopping`.
LifeHub participates through its existing API: no LifeHub code deployment or old sync loop
is required. Saving its Home Assistant entity setting alone does not enable synchronization.

## Running it

The bridge runs on the PantryNanny host as `pantrynanny-shopping-bridge.service`, connecting
the PantryNanny API, Home Assistant (for example `https://ha.example.com`) and LifeHub (for
example `https://life.example.com`). Use a dedicated PantryNanny member account (for example
`shopping-bridge`) and a Home Assistant token chosen by the household owner.
Secrets are stored in `/etc/pantrynanny/shopping-bridge.env` (root:pantrynanny, mode 0640).
The journal is `PN_BRIDGE_STATE_PATH` (default `/var/lib/pantrynanny/shopping-bridge.sqlite3`); include it and the
configuration in protected backups. Pre-sync list snapshots are under
`/var/backups/pantrynanny/shopping-bridge/`.

Revoke the PantryNanny device token under Admin → Devices and the HA token under
Profile → Security when retiring this integration. Stop the bridge before restoring its
journal or configuration, and restart it after rotating either token.

## Behavior

- Two-way additions, renames and check/uncheck actions across all three apps, every 30 seconds.
- Initial open items merge by name (ignoring case and extra spaces); subsequent updates use IDs.
  Multiple identical names on the same list remain separate items.
- Store and price travel as a label: LifeHub gets `"Name (Store - 12.50kr)"` (the format its apps parse),
  PantryNanny gets the plain name with `store` and `price` set, Home Assistant gets the plain name.
- Quantities, units, product links, notes and icons stay in their original app. Imported
  PantryNanny items start with quantity one and no product link.
- Missing items **do not delete or complete other copies**. Providers can hide completed items or
  return cached data. Use check-off to share completion; deletion/clear actions remain local.
- Pending writes persist until a later snapshot confirms them. Cached responses cannot undo a tick
  or remove a fresh addition. Simultaneous check/uncheck resolves to checked; conflicting renames
  prefer PantryNanny, then HA, then LifeHub. Edits to different fields merge.
- Completed history is not exported as new items. Matching completed items encountered while
  attaching an existing open item can mark that item completed; review lists before the first run.
- A failed/unavailable endpoint aborts a cycle before writes. Existing pending writes survive restarts.
- Creates are journaled **before** sending. If a create times out, the bridge waits to find the item
  by name instead of blindly retrying and duplicating it. If the request never reached the server,
  that entry requires manual journal repair after verifying the destination. Back up the journal
  first; do not delete the whole state file. Pending counts are printed each cycle for diagnosis.

## Setup and validation

The configured target is production, as requested by the household owner. Install the service
disabled, then check connectivity and verify additions and checkmarks before enabling continuous
synchronization. Use a uniquely named item to distinguish validation from household shopping.

1. Create a dedicated **full member device token** in PantryNanny (see
   [Home Assistant authentication](home-assistant.md#1-create-a-token), omit `scope: read`).
   Obtain a Home Assistant long-lived token for the bridge. Keep tokens out of Git and chat.
2. Copy `deployment/shopping-bridge.env.example` to
   `/etc/pantrynanny/shopping-bridge.env`, owner `root:pantrynanny`, mode `0640`.
   Supply tokens and the intended URLs/entity. LifeHub currently exposes its shopping API without an
   application bearer token; supply `PN_BRIDGE_LIFE_TOKEN` only if required by your proxy.
3. Deploy PantryNanny code using its normal deployment workflow. The installer copies the new
   unit but **does not enable it**. Create the environment file separately; the installer never
   overwrites it. The standalone bridge script is installed under
   `/opt/pantrynanny/integrations/`, so changing the application release symlink does not remove it.
   Restart the bridge service after future upgrades to load its latest code.
4. Run read-only checks as the service account (the connection check does not create state):

   ```bash
   cd /opt/pantrynanny/current/backend
   set -a
   . /etc/pantrynanny/shopping-bridge.env
   set +a
   runuser -u pantrynanny --preserve-environment -- \
     /opt/pantrynanny/current/venv/bin/python /opt/pantrynanny/integrations/shopping_bridge.py --check
   ```

5. Run `--once` with the same command/environment to **apply** a cycle. Add a uniquely named
   validation item in each app, run cycles until pending counts reach zero, check and uncheck it in
   each app, then rename it. Confirm each action arrives in the other two apps and retains
   PantryNanny quantities/store metadata. Check off the validation items after validation.
6. Use a **different state path** when changing any configured endpoint or entity. The bridge
   refuses to reuse mappings across changed URLs/entities. Back up the journal with household data.
7. Once configuration and write validation are complete:

   ```bash
   systemctl daemon-reload
   systemctl enable --now pantrynanny-shopping-bridge
   journalctl -u pantrynanny-shopping-bridge -f
   ```

Stop synchronization with `systemctl disable --now pantrynanny-shopping-bridge`. Shopping lists
remain usable independently. Run only one bridge for a given set of lists; a file lock prevents
multiple instances using the same journal on one host. Keep any older LifeHub/HA sync loop disabled.

## Local tests

These tests use mock endpoints and an isolated SQLite journal, with no PostgreSQL or network:

```bash
cd backend
.venv/bin/python -m unittest discover -s tests -p test_shopping_bridge.py -v
.venv/bin/ruff check pantrynanny/shopping_bridge.py tests/test_shopping_bridge.py
```

The Home Assistant adapter follows the official
[to-do actions](https://www.home-assistant.io/integrations/todo/) and
[REST service response API](https://contributors.home-assistant.io/core/internals/rest-api/).
