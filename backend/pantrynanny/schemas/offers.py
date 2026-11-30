from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field


class OfferActionCreate(BaseModel):
    product_name: str = Field(min_length=1, max_length=300)
    store_name: str = Field(min_length=1, max_length=120)
    action: Literal["favorite", "blacklist"]


class MonitorPatch(BaseModel):
    enabled: bool


class OfferRef(BaseModel):
    offer_id: UUID
