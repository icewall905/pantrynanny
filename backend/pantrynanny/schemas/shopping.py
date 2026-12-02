from datetime import datetime
from decimal import Decimal
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, Field

from .common import MAX_OP_QTY, ORM, Qty, Unit

Price = Annotated[Qty, Field(ge=0, lt=Decimal("100000000"), decimal_places=2)]


class ShoppingItemOut(ORM):
    id: UUID
    version: int
    product_id: UUID | None
    name: str
    quantity: Qty
    unit: str | None
    category_id: UUID | None
    note: str | None
    store: str | None = None
    icon: str | None = None
    price: Qty | None = None
    offer_id: UUID | None = None
    offer_valid_until: datetime | None = None
    # `price` is a sale price; `sale_ended` once its offer is over (or unknown): then the item is
    # priced by its estimate instead, like an item without a price.
    price_is_sale: bool = False
    sale_ended: bool = False
    # Normal-price estimate, only while `price` is unset; `line_total` = (price or estimate) x
    # quantity for piece units, the price as-is for weights/volumes.
    estimated_price: Qty | None = None
    # A current offer of the same name at the item's store (item not linked to a live offer): it
    # prices the item while it runs; `price` keeps the item's own set price. Read-only.
    store_offer_id: UUID | None = None
    store_offer_price: Qty | None = None
    store_offer_until: datetime | None = None
    price_source: Literal["offer", "manual", "verified", "web", "offers", "ai"] | None = None
    line_total: Qty | None = None
    checked: bool
    checked_at: datetime | None
    source: str
    created_at: datetime
    updated_at: datetime


class ShoppingCreate(BaseModel):
    product_id: UUID | None = None
    name: str | None = Field(default=None, min_length=1, max_length=200)
    quantity: Qty = Field(default=1, gt=0, le=MAX_OP_QTY, decimal_places=3)
    unit: Unit | None = None
    category_id: UUID | None = None
    note: str | None = Field(default=None, max_length=500)
    store: str | None = Field(default=None, max_length=60)
    icon: str | None = Field(default=None, max_length=32)
    price: Price | None = None
    # With `price`: it is a sale price (e.g. the shopping bridge copying a LifeHub offer label).
    price_is_sale: bool = False


class ShoppingPatch(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=200)
    quantity: Qty | None = Field(default=None, gt=0, le=MAX_OP_QTY, decimal_places=3)
    unit: Unit | None = None
    category_id: UUID | None = None
    note: str | None = Field(default=None, max_length=500)
    store: str | None = Field(default=None, max_length=60)
    icon: str | None = Field(default=None, max_length=32)
    price: Price | None = None
    # With `price`: it is a sale price. A price sent without it is the user's own (not a sale).
    price_is_sale: bool = False
    # null unlinks the item from its offer (it keeps name, store and price); an offer id links it
    # (store and price come from the offer unless also sent).
    offer_id: UUID | None = None
    checked: bool | None = None
    # With `price`: also remember it as this item's verified normal price.
    save_as_normal: bool = False


class FromOffer(BaseModel):
    offer_id: UUID


class FromOfferOut(BaseModel):
    status: Literal["added", "exists"]
    item: ShoppingItemOut
