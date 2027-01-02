# Changelog

## 2027-01-02 – a plain meat or fish finds every cut

- `find_recipes` with "chicken" also finds kyllingefilet, kyllingelår and chicken thighs, and the same for beef, pork, lamb, turkey,
  salmon, cod, tuna and shrimp. Stock and sauce do not count.

## 2027-01-02 – find recipes by ingredient over MCP

- New MCP tool `find_recipes`: saved recipes by what goes in them, in Danish or English, without named ingredients, food groups or
  cuisines, by diet, kind of dish and time. Each comes with its ingredient lines and what is not in the house. Read-only.

## 2027-01-02 – plan a recipe from the recipe list

- Every recipe card (main list and search results) has a button that puts it on the meal plan. Its pop-up has the day
  and meal, and asks "Also add ingredients to shopping list?": Yes also adds what is not at home (web and Android).

## 2026-12-30 – prices count per piece on the shopping list

- A price on an item is for one piece; the row shows it times the quantity (4 × 3 kr = 12 kr), and the price fields
  say "per piece". Weights and volumes keep one price for the whole amount (web and Android).

## 2026-12-30 – look at an offer before buying it there

- Clicking the offer hint on a shopping item opens a close-up of the offer (picture, price, unit price, dates) with
  "Buy here" and Cancel. The item is linked to the offer and its store only on "Buy here" (web and Android).
- Small offer pictures (list rows, suggestions, edit dialog, deals) and the close-up open full screen on click.
- "Unlink" in the edit dialog of a linked item makes it a plain one again, without the offer's store and price.

## 2026-12-30 – shopping −/+ lands on whole numbers

- −/+ on a shopping item with a fractional quantity (e.g. 1.5 added by another app) goes to the next whole number
  (2 or 1) instead of keeping the fraction (web and Android).

## 2026-12-02 – offers at the item's store beat its set price

- Shopping items with a store get `store_offer_id` / `store_offer_price` / `store_offer_until` when a current offer
  of the same name runs at that store (and the item is not linked to a live offer). The offer prices the line
  (`price_source: offer`) while it runs; `price` keeps the set price, which counts again once the offer is over.
  Web and Android show the offer price with its days left and the set price struck through; MCP prices follow.

## 2026-12-01 – sale prices end with their offer

- Shopping items get `price_is_sale` and `sale_ended` (migration 0018; existing prices with a store or an offer
  become sale prices). Sale prices link to the current offer by name + store to learn its end date; once the sale
  is over the item is priced by its normal-price estimate (web and Android show the old price struck through).
  The shopping bridge flags LifeHub offer labels as sale prices. MCP `needs_price` includes ended sales.

## 2026-12-01 – paged shopping list for agents

- MCP/assistant `get_shopping_list` takes `offset`/`limit` (max 100) and returns `next_offset`; lists longer than
  40 items were cut off before. `needs_price: true` lists only items without a real or checked price. Paged results
  cut by the size cap now resume exactly where they stopped.

## 2026-12-01 – web-found prices from agents

- MCP `set_price_estimate {name, price, per?}` (full scope): an agent saves a normal supermarket price it found
  on the web. New price source `web` (migration 0017): beats offers-learned and AI estimates, never replaces a
  verified price; offer syncs and AI guesses never overwrite it.

## 2026-12-01 – shopping-list price estimates

- Shopping items get `estimated_price`, `price_source` and `line_total`: verified price, else learned from past
  offers (median × 1.25), else an AI guess (feature `prices`). `PUT /api/prices`, `GET /api/prices`,
  `save_as_normal` on `PATCH /api/shopping/{id}`.
- Products: `pieces_per_package` (stock units per scanned pack) with optional `?convert_stock=true`; `packs` on
  add ops; inventory sorts `storage` and `category` with `location_id` / `group_last` hints.

## 2026-12-01 – agent-friendly inventory listing

- MCP: `list_inventory` (whole pantry, compact rows, paged, category/location by name, `"none"` = uncategorised)
  and `list_categories_and_locations`.
- `GET /api/inventory` takes optional `limit`/`offset` and returns the total in `X-Total-Count`.

## 2026-12-01 – MCP server for agents

- `POST /api/mcp` ([docs/mcp.md](docs/mcp.md)): agents read stock, expiring food, the shopping list, the
  meal plan and saved recipes, and can add/remove recipe tags (`set_recipe_tags`, full-scope token only).
  Bearer device tokens only; a read-scope token may POST to this one path.

## 2026-11-30 – web: offers, new shopping list and a choosable bottom bar

- **Tilbud** page on the web (Gennemse · Deals · Gemt), the same as on Android: search with typo tolerance,
  store / aisle / date filters, sort, quick filters, anti-inflammatory and non-food toggles, favourites and
  hidden products, price-monitor hits, add to the list in one tap with undo.
- **Indkøb** rebuilt: offers suggested while you type, the cheapest current offer for plain items (one click
  links it), grouping by store / aisle / list, sort, a "Handler i <butik>" mode, round ticks, an edit dialog with
  emoji icons and matching offers, undo on delete; failed changes roll back.
- **Mobile bottom bar**: choose 2–4 pages around the Scan button (Settings → Hurtigbjælke), per device.
- Offer and list logic shared with Android lives in `web/src/lib/offers`. Feature strings can live in
  `web/src/i18n/features/<name>.<lng>.json`.

## 2026-11-30 – complete recipes made in the background

- The worker now prepares **Komplet opskrift** for every meal in the next 14 days with two or more recipes,
  one meal at a time, so it is ready when opened — and served instantly whatever language the app asks in
  ("Generér igen" remakes it in yours). A meal the
  model fails on is retried after 6 hours.
- AI client: prefers a model server's `currentmodel` alias, follows a model swap ("currently serving …"),
  and retries a JSON answer cut off by a thinking model once without thinking and with a bigger budget.
  Combined plans get 12,000 tokens and 5 minutes; nginx and the apps wait up to 330 s.

## 2026-11-30 – shopping list and offers in PantryNanny, new Android look

- **Offers (tilbud)** ([docs/offers.md](docs/offers.md)): the backend pulls this week's offers from a LifeHub
  server (`PN_OFFERS_LIFEHUB_URL`) every 30 minutes and serves them at `/api/offers/*`, with household
  favourites and hidden products, LifeHub's price-monitor hits ("Deals") and a picture proxy limited to the
  offers' own hosts. `pantrynanny-admin offers-refresh` refreshes by hand.
- **Shopping list and offers are linked**: `POST /api/shopping/from-offer`, `/remove-offer`, and shopping items
  now carry `icon`, `price`, `offer_id` and `offer_valid_until`. The shopping bridge writes such items to LifeHub
  as `"Name (Store - 12.50kr)"` and reads that label back into store and price.
- **Android: Tilbud and Indkøb rebuilt** from the LifeHub Shopping and Offers apps: offer search with typo
  tolerance, filters and sort, Deals, Gemt; the list suggests offers while you type, shows the cheapest current
  offer for plain items, groups by store or aisle, has a "Handler i <butik>" mode, swipe to tick or delete with
  undo, an emoji icon picker and share-to-add.
- **Android: new look** taken from the LifeHub apps — collapsing headers, pill search fields, rounder cards,
  emoji aisle icons — with light, dark or system theme and optional Material You (Settings → Udseende).
- **Android: choose the bottom bar** (Settings → Hurtigbjælke): 2–5 of Scan, Lager, Indkøb, Tilbud, Mad,
  Madplan, Assistent, Overblik, Aktivitet, plus Mere. Default Scan · Lager · Indkøb · Tilbud · Mad. The app
  opens on the first item.
- **"What we can make" is fast**: `GET /api/recipes/suggest` and `/api/recipes` are cached per household and
  invalidated by any change to recipes, products or stock; repeat loads went from about 1.3 s to about 45 ms on
  500 recipes, with `ETag` / `304`. Android shows the last list at once and refreshes it in the background.
- **Komplet opskrift** (web and Android): a meal in the plan with two or more recipes (say meatballs, mashed
  potatoes and salad) gets a button that asks the household's model for one coordinated plan — what to start
  first, what runs in parallel, shared prep, oven and hob use, everything ready together — built only from those
  recipes and scaled to the planned servings. `POST /api/meal-plan/combine`; the answer is kept until the
  recipes change.
- Migrations `0014_offers` and `0015_meal_combined`.

## 2026-11-29 – stricter anti-inflammatory toggle

- The **Anti-inflammatory** toggle (web and Android) still needs Mealie's tag, but now also hides tagged recipes
  with clearly pro-inflammatory ingredients: cream (fløde, crème fraîche), added sugar and syrup, processed meat
  (bacon, pølse, salami…), white flour (hvedemel, mel) and margarine. Sugar snap peas, oat flour and similar
  are not caught. Butter is still allowed.

## 2026-11-28 – repairing recipes that arrived with a placeholder

- **`pantrynanny-admin repair-recipes`** reads the source page again for recipes that have no real
  ingredients or no real method — Mealie stores *"Could not detect instructions"* when its scraper gives
  up and the import copied that in. Only those two fields are replaced; title, photo, times, tags and
  course stay as they are, and a page with nothing on it leaves the recipe untouched and is reported.
  `--dry-run` shows what it would fill, `--overrides {id: url}` takes a page found elsewhere for a dead
  link, `--json report.json` writes the run.
- **`--ai`**: for pages that never had schema.org data (small blogs, page builders, videos), the
  household's own model ([recipes/ai_reader.py](backend/pantrynanny/recipes/ai_reader.py)) copies the
  ingredients and the method off the page text. Every returned line is checked against the page's own
  words and dropped when it is not there; an answer mostly not from the page is discarded entirely.
  A page whose readable text is thin (a video, a script-driven page) is read through its own
  description, and a very long article is cut from its ingredient heading so the recipe stays in view.
- Run by hand on the live collection (2,153 recipes): 40 of the 44 had both lists missing and now have
  ingredients and method; the last 4 have ingredients but no method, because no page or archive found
  holds one as text. Nothing else about those recipes changed (photo, times, tags, course, servings).

## 2026-11-28 – AVIF photos

- AVIF images are accepted (and stored as WebP). Recipe sites often send AVIF, even behind a `.jpeg` name, so
  those imports came without a photo.

## 2026-11-27 – recipe photos are stored, not linked

- Saving a recipe with a photo from another website (import, browser extension, typed link) stores a copy under
  `/api/media/`, fetched with the same private-network protection as page imports. The app only shows its own
  images (CSP), so linked photos never appeared. A photo that cannot be fetched is dropped.
- `pantrynanny-admin copy-recipe-photos` copies photos for recipes saved before this.
- Browser extension 1.1: logs in with username/password (device token), reads the recipe from the page and saves it
  in one click (`POST /recipes/import/save`; a page already saved opens that recipe).
- Mealie import leaves out Mealie's own copies ("Name (1)" with the same source page).

## 2026-11-27 – Mealie-style recipe cards, every recipe in "What can we cook?", browser extension

- **Recipe cards look like Mealie's**: photo on top (description on hover), title, coloured tag chips, time,
  have/needed count and a ready/missing badge; 1–3 columns by width.
- **"What can we cook?" lists every saved recipe** (web and Android), most of it in the house first.
  `GET /recipes/suggest?show_all=true` ignores `max_missing`; recipes with nothing to check sort last.
- **Browser extension** ([browser-extension/](browser-extension/README.md), Chrome/Edge/Firefox, MV3): toolbar button
  and right-click menu open `/recipes?import=<page>`, which runs "Import a recipe" at once. The web build packs it to
  `/downloads/pantrynanny-recipe-import.zip`; Recipes → "Browser extension" links it, plus a bookmarklet.

## 2026-11-27 – every cookable recipe, live search, Mealie photos and categories

- **"What can we cook?" shows every match**, not the first 20: `GET /recipes/suggest` returns all matches unless
  `limit` is given, and takes `q`. Web pages 24 cards at a time, Android 20, with a page count.
- **Live filter** on "What can we cook?" (web and Android): every word must appear in the title, tags, categories,
  course, ingredients, description, source or what it uses up; `#tag` works too. On Android, other saved recipes
  that match (but miss more) are listed below.
- **Mealie import** (`pantrynanny-admin import-mealie`, [docs/mealie-import.md](docs/mealie-import.md)): re-runnable,
  matches recipes from an earlier import, copies photos into PantryNanny's own storage, and brings categories and
  tags. Recipes have a new `categories` list (migration 0012, also `external_id`), filter `category=` on
  `/recipes` and `/recipes/suggest`.
- Recipe cards show the photo and categories; a category picker sits next to the other filters (web) or as chips
  (Android).
- **Anti-inflammatory toggle** on the recipe lists (web and Android), remembered per device: only recipes tagged
  Anti-Inflammatory (Mealie's tag) are shown.
- **Shopping from a recipe or the meal plan adds amounts and merges**: a line without a linked product now goes on
  the list with the recipe's amount for the planned servings (3 spsk → 45 ml, 2 × 1 dl over the week → 2 dl) instead
  of "1". Something already on the list (same product or same name) gets the amount added, converted when units mix
  (300 ml + 4 dl = 700 ml); when they do not (200 g onto "1"), the extra is noted. The recipe names go in the note,
  and asking again for the same recipe changes nothing.
- **Back keeps your place**: the meal plan's week and the recipe lists' tab, filters and page are kept in the address
  (web), and the Android recipe page survives the refresh on coming back.

## 2026-10-25 – recipes and stock data good enough for a diet coach

- **Matching recipe lines to products** (measured with the new `scripts/match_eval.py` on a hand-checked golden set
  of 317 ingredient names, `backend/tests/fixtures/match_golden.json`): precision 0.869 → 1.000, recall 0.521 →
  0.982.
  - Danish adjective endings (finvalset = finvalsede), the main product name before " - variant", ", variant",
    "(…)", pack size or percentage ("Boo Chopped Tomatoes - Herbs" is chopped tomatoes), unit words the parser left
    ("c. tahini", "can black beans") and Korean/other-script labels are handled.
  - Synonyms moved to a data file, `backend/pantrynanny/recipes/synonyms.txt`, applied to both sides, with
    "kind of" rules (sunflower oil is a neutral oil, cannellini beans are white beans).
  - New traps: a colour the recipe names must be the product's ("sorte bønner" ≠ "hvide bønner", brown rice ≠
    jasmine rice), "tamari" ≠ Tamarind, vanilla sugar ≠ sugar, "tomatoes" ≠ canned chopped tomatoes,
    "flour" ≠ whole-wheat flour, "ice" ≠ juice, a bare "sauce" ≠ Gochujang Sauce.
- **Staples are a household list** (Admin → Indstillinger; `GET/PATCH /settings` `staples`), seeded with salt,
  pepper, water, oil, olive oil, sugar, wheat flour, baking powder, bicarbonate and common dried spices.
  "salt og friskkværnet peber", "kosher salt", "flagesalt", "water or broth" now count. A staple the household keeps
  as a product is reported from stock like any product. On the real data, staple lines went from 4.6 % to 19.7 %
  and missing lines from 84 % to 64 %.
- **Courses and ranking.** Recipes have a `course` (breakfast, lunch, dinner, side, dessert, baking, drink, snack,
  condiment) from the page's category, else the title, else the ingredients; editable. `/recipes` and
  `/recipes/suggest` take `course`, `exclude_course`, `tag`, `min_ingredients` and `include=summary` (flat rows for
  machine clients). Ranking uses smoothed coverage `have / (required + 2)`, so a two-line sweet no longer beats a
  real dish.
- **Cooking times.** Imports read schema.org microdata when there is no JSON-LD (valdemarsro.dk), and use the total
  time when it is longer than prep + cook. An admin job (`POST /admin/recipes/backfill`,
  `pantrynanny-admin backfill-recipes`) re-reads source pages for recipes without time or course: safe fetcher,
  one page every 2 s, resumable.
- **Stock data at scan time** (web and Android): after an add, one-tap expiry chips (+3 d, +1 u, +1 m, +6 m,
  ingen; the category's default highlighted) and location chips (`POST /inventory/place`). Categories remember where
  their things go and have a default shelf life. New **"Ryd op"** screen (`/fix-up`) sets location/expiry for many
  items at once (`POST /batches/fix-up`).
- **Read-only device tokens**: `POST /auth/token {…, "scope": "read"}` can only read.
- Migration 0011 (reversible): `household_settings.staples`, `recipes.course`, `recipes.source_checked_at`,
  `categories.default_expiry_days`, `categories.default_location_id`, `sessions.scope`.

## 2026-10-20 – Android app parity, photos of unknown items

- **Android is now a full app.** It still opens in the scanner. Five tabs: Scan · Lager · Indkøb · Mad · Mere.
  - **Product screen:** nutrition per 100 g, ingredients, allergens, history, run-out forecast and favourite.
    You can take out N, count, move and set expiry (+N days), and add the product to the shopping list.
  - **Native screens:** shopping list (shops, suggestions, put away), recipes ("what can we cook", cook with
    confirmation and undo, missing items to the list, import from a link, editor), week meal plan, overview,
    activity and assistant (suggested actions only on tap).
  - The "Indkøbsliste" launcher shortcut now opens the app's own list.
- **Photos of unknown items.** When a barcode is not recognised, the scanner (web and Android) keeps the camera
  frame and uploads it as the item's photo once its placeholder exists. Offline, it waits until the next sync.
  - It is stored as a *snapshot*: never replaces a real photo, not locked, and replaced automatically when
    Open Food Facts later finds the product (migration 0010 adds `products.image_is_snapshot`).
  - `POST /products/{id}/photo?snapshot=true`.

## 2026-10-20 – server review follow-ups

- **Locations.** Items with no known place now go to the fridge (Køleskab) instead of the pantry. Migration 0009
  only changes households that still have the original seed default. Moving a product's stock to another place
  makes that its place for future scans, and undoing the move undoes that too. The first add with an explicit
  location also sets it.
- **Lookups.** Open Beauty / Pet Food / Products Facts stay enabled, but only the background worker asks them.
  A scan never waits for them, and each has its own rate budget (the docs said "disabled by default"; corrected).
- **Fewer PostgreSQL errors.** Concurrent creation of the same new barcode is serialised with an advisory lock,
  instead of relying on a duplicate-key error caught by a savepoint.
- **Deploys.**
  - nginx answers `503` + `Retry-After` (JSON `code: restarting`) instead of `502` while the API restarts.
    Clients already retry it.
  - The health-check timer is paused during a deploy.
  - Releases leave out sourcemaps and backend tests, and the last 3 releases are kept instead of 5.
- **Logging.** The nginx access log records the forwarded scheme and host, request time and upstream time.
- **Unknown products.**
  - The dashboard nudges when products still need a name.
  - Products you named yourself link to Open Food Facts so you can add them there. Nothing is uploaded
    automatically.
- **Docs.** README documents restoring from a pre-deploy dump.

## 2026-10 – "from functional to outstanding"

Database migrations 0005–0008 only add tables and columns. `install.sh` now takes a verified `pg_dump` into
`/var/backups/pantrynanny/pre-deploy/` before every migration (the last 10 are kept), and the dump can be restored
with `restore.sh`.

### Scanning
- Bluetooth/USB hand scanners in keyboard mode work on `/scan`. A burst of fast keystrokes ending in Enter/Tab is
  treated as a scan. Normal typing, text fields and shortcuts are ignored, and a bounced trigger is debounced.
- A camera-off "hand scanner only" station mode.
- `+1 / +2 / +5` (or `−…`) after a scan, for several identical items. Each tap is its own undoable op.
- Scan sessions start automatically and end after 10 minutes idle or on exit. The summary shows added, removed and
  unknown items, plus a link to name the unknown ones. The last 10 sessions per device are listed under Settings › Scanner.

### Kitchen mode (`/kitchen`)
- A glanceable tablet screen: clock, big Scan in / Scan out / shopping / use-soon actions.
- "Took one" tiles for favourites and most-used products. One tap removes one, with an 8 s undo.
- Use-first and running-low lists, a dim mode, and the screen is kept awake while the page is open.

### Recipes and meal plan
- Recipes with a Danish/English ingredient parser: fractions, ranges, units, notes, and "evt."/"optional".
- Deterministic pantry matching: aliases, an en→da synonym table, and Danish compounds (*letmælk* matches *mælk*) with
  explicit traps (*løg* ≠ *hvidløg*, *mel* ≠ *karamel*). Amounts are converted to stock units (2 dl of a 1 l carton = 0.2).
- "What can we cook?" ranks saved recipes: cookable first, then coverage, then recipes that use up food expiring soon.
  Time filters are available.
- Import from a link (schema.org JSON-LD). The fetch is SSRF-safe, and the draft is reviewed before it is saved.
- "Cook this" shows exactly what will be taken out of stock. You can edit or untick each line, nothing happens until
  you confirm, and there is one-tap undo.
- Missing ingredients go to the shopping list (no duplicates).
- Week meal planner with cooked check-off and "shop for the week". Planning never deducts stock.

### Everyday
- Activity timeline (`/activity`): who changed what, when, with undo.
- Run-out forecasts from your own usage, with a confidence level. There is no forecast when there is too little data.
- Expiry quick dates: +1/+3/+7/+14/+30 days, or no date.
- Shopping list: an optional shop per item, grouping by shop, and "put the shopping away" (ticked items go into stock
  after you confirm).

### Assistant (optional local AI)
- AI endpoint, key, model, timeout, token limit, temperature, "disable thinking" and per-feature switches are editable
  in Admin › AI. A connectivity test checks models, text and vision. Env values stay the defaults.
- Reasoning models that spend the whole budget "thinking" are retried once without thinking. If the answer is still
  empty, the error message says what to change.
- New grounded tools: saved recipes, meal plan and run-out forecasts.
- The assistant can **suggest** actions (shopping, plan a meal, take out of stock). They appear as buttons and only
  happen when you tap them.

### Android
- Launcher shortcuts: Scan in, Scan out, Shopping list.
