import uuid

from fastapi import APIRouter, Depends, Request, Response
from sqlalchemy.ext.asyncio import AsyncSession

from ..db import get_session
from ..schemas.inventory import InventoryItemOut
from ..schemas.shopping import (
    FromOffer,
    FromOfferOut,
    ShoppingCreate,
    ShoppingItemOut,
    ShoppingPatch,
)
from ..security import Principal, get_principal
from ..services import prices as prices_svc
from ..services import shopping as svc
from ._common import if_match_optional, item_out

router = APIRouter(tags=["shopping"])


async def _out(request: Request, session: AsyncSession, principal: Principal, items: list):
    """Items with price estimates; caches learned prices and queues AI guesses."""
    out = await prices_svc.decorate(session, principal.household_id, items, request.app)
    await session.commit()
    return out


@router.get("/shopping", response_model=list[ShoppingItemOut])
async def list_shopping(
    request: Request,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    return await _out(
        request, session, principal, await svc.list_items(session, principal.household_id)
    )


# Static paths first so they are not captured by /shopping/{item_id}.
@router.get("/shopping/suggestions", response_model=list[InventoryItemOut])
async def shopping_suggestions(
    principal: Principal = Depends(get_principal), session: AsyncSession = Depends(get_session)
):
    return [item_out(v) for v in await svc.suggestions(session, principal.household_id)]


@router.post("/shopping/clear-checked")
async def clear_checked(
    principal: Principal = Depends(get_principal), session: AsyncSession = Depends(get_session)
):
    removed = await svc.clear_checked(session, principal.household_id)
    await session.commit()
    return {"removed": removed}


@router.post("/shopping/clear")
async def clear_all(
    principal: Principal = Depends(get_principal), session: AsyncSession = Depends(get_session)
):
    """Reset the shopping list: remove every item, checked or not."""
    removed = await svc.clear_all(session, principal.household_id)
    await session.commit()
    return {"removed": removed}


@router.post("/shopping/from-offer", response_model=FromOfferOut)
async def from_offer(
    request: Request,
    body: FromOffer,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    """Add a store offer to the list unless it (or the same product at that store) is on it."""
    item, created = await svc.add_from_offer(session, principal.household_id, body.offer_id)
    await session.commit()
    (out,) = await _out(request, session, principal, [item])
    return {"status": "added" if created else "exists", "item": out}


@router.post("/shopping/remove-offer", status_code=204)
async def remove_offer(
    body: FromOffer,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    await svc.remove_offer(session, principal.household_id, body.offer_id)
    await session.commit()
    return Response(status_code=204)


@router.post("/shopping", response_model=ShoppingItemOut, status_code=201)
async def add_shopping(
    request: Request,
    body: ShoppingCreate,
    response: Response,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    item, created = await svc.add_item(session, principal.household_id, body)
    await session.commit()
    if not created:
        response.status_code = 200  # merged into an existing open item
    return (await _out(request, session, principal, [item]))[0]


@router.patch("/shopping/{item_id}", response_model=ShoppingItemOut)
async def patch_shopping(
    request: Request,
    item_id: uuid.UUID,
    body: ShoppingPatch,
    version: int | None = Depends(if_match_optional),
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    item = await svc.patch_item(session, principal.household_id, item_id, body, version)
    await session.commit()
    return (await _out(request, session, principal, [item]))[0]


@router.delete("/shopping/{item_id}", status_code=204)
async def delete_shopping(
    item_id: uuid.UUID,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    await svc.delete_item(session, principal.household_id, item_id)
    await session.commit()
    return Response(status_code=204)
