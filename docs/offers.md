# Offers (tilbud)

PantryNanny shows this week's supermarket offers and links them to the shopping list. It does not scrape
stores itself: the backend pulls the offers from a LifeHub server, which already collects them.

## Setup

Set the LifeHub base URL in the backend environment (see [`.env.example`](../.env.example)):

```
PN_OFFERS_LIFEHUB_URL=https://life.example.com
PN_OFFERS_REFRESH_MIN=30
```

With a URL set, the API process refreshes on start and then every `PN_OFFERS_REFRESH_MIN` minutes. A manual
refresh is `pantrynanny-admin offers-refresh` or `POST /api/offers/refresh` (admin). Without a URL the offers
endpoints answer empty (browse) or `503 offers_unconfigured` (deals, monitors), and the apps say so.

## What is stored where

| Data | Owner |
|---|---|
| Offers (cached copy, global) | PantryNanny `offers` table, refreshed from LifeHub `/api/offers/browse` + `/api/offers/aisles` |
| Favourites and hidden products | PantryNanny `offer_product_actions`, per household |
| Price monitors and their hits ("Deals") | LifeHub; PantryNanny proxies them |
| Shopping items added from an offer | PantryNanny `shopping_items` (`offer_id`, `price`, `offer_valid_until`, `icon`) |

Offers that ended more than a day ago, or that LifeHub no longer lists, are removed; shopping items keep their
name, store, price and end date and only lose the link.

Offer pictures go through `GET /api/offers/image?url=…`. It needs no login (image loaders do not send one) but
only fetches from hosts that appear in the stored offers, only raster images, at most 8 MB, no redirects.

## API

See [api-contract.md §9](api-contract.md#9-offers-and-shopping-list-additions-november-2026).

## Android

The **Tilbud** tab has *Gennemse* (search with typo tolerance and Danish/English synonyms, store / aisle / date
filters, sort, anti-inflammatory and non-food toggles), *Deals* (price-monitor hits) and *Gemt* (favourites).
The **Indkøb** tab suggests offers while you type, shows the cheapest current offer for plain items, groups by
store or aisle and has a "Handler i <butik>" mode. Offers and the list are cached on the phone and work offline.
The matching logic is a port of LifeHub's and lives in `android/.../domain/offers`.
