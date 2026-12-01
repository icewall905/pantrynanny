from uuid import UUID

from pydantic import BaseModel, Field

from .common import Qty
from .shopping import Price


class PricePut(BaseModel):
    name: str = Field(min_length=1, max_length=200)
    product_id: UUID | None = None
    price: Price


class PriceOut(BaseModel):
    name_key: str
    price: Qty
    source: str
