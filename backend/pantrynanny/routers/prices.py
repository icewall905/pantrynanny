from fastapi import APIRouter, Depends
from sqlalchemy.ext.asyncio import AsyncSession

from ..db import get_session
from ..errors import AppError
from ..schemas.prices import PriceOut, PricePut
from ..security import Principal, get_principal
from ..services import prices as svc
from ..services.products import get_product

router = APIRouter(tags=["prices"])


@router.get("/prices", response_model=list[PriceOut])
async def list_prices(
    principal: Principal = Depends(get_principal), session: AsyncSession = Depends(get_session)
):
    return await svc.list_prices(session, principal.household_id)


@router.put("/prices", response_model=PriceOut)
async def put_price(
    body: PricePut,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    """Save the normal (non-offer) price of an item name as verified."""
    key = svc.name_key(body.name)
    if not key:
        raise AppError(422, "validation_error", "name is required")
    if body.product_id:
        await get_product(session, principal.household_id, body.product_id)
    await svc.set_verified(session, principal.household_id, body.name, body.price, body.product_id)
    await session.commit()
    return {"name_key": key, "price": body.price, "source": "verified"}
