"""Store offers (copied from LifeHub), favourite/hidden products and LifeHub's deal monitors."""

import uuid

from fastapi import APIRouter, Depends, Query, Request, Response
from fastapi.responses import JSONResponse
from sqlalchemy.ext.asyncio import AsyncSession

from ..db import get_session
from ..errors import not_found
from ..schemas.offers import MonitorPatch, OfferActionCreate
from ..security import Principal, get_principal, require_admin
from ..services import offers as svc

router = APIRouter(tags=["offers"])


@router.get("/offers/browse")
async def browse(
    request: Request,
    _: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    """Current and upcoming offers; hidden products are filtered by the client."""
    return await svc.browse(session, request.app.state.settings)


@router.get("/offers/image")
async def image(url: str = Query(max_length=2048), session: AsyncSession = Depends(get_session)):
    """Offer photo / store logo via this origin. No auth (image loaders send no token); only
    hosts that appear in the stored offers are fetched."""
    if not await svc.allowed_image_host(session, url):
        raise not_found("Image not available")
    await session.close()  # do not hold a DB connection while the image downloads
    data, ctype = await svc.fetch_image(url)
    return Response(
        content=data,
        media_type=ctype,
        headers={"Cache-Control": "public, max-age=86400", "X-Content-Type-Options": "nosniff"},
    )


@router.get("/offers/actions")
async def list_actions(
    principal: Principal = Depends(get_principal), session: AsyncSession = Depends(get_session)
):
    return [svc.action_out(a) for a in await svc.list_actions(session, principal.household_id)]


@router.post("/offers/actions", status_code=201)
async def add_action(
    body: OfferActionCreate,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    row, created = await svc.add_action(
        session, principal.household_id, body.product_name, body.store_name, body.action
    )
    await session.commit()
    return JSONResponse(svc.action_out(row), status_code=201 if created else 200)


@router.delete("/offers/actions/{action_id}", status_code=204)
async def delete_action(
    action_id: uuid.UUID,
    principal: Principal = Depends(get_principal),
    session: AsyncSession = Depends(get_session),
):
    await svc.delete_action(session, principal.household_id, action_id)
    await session.commit()
    return Response(status_code=204)


@router.get("/offers/deals")
async def deals(
    request: Request,
    days: int = Query(default=30, ge=1, le=365),
    _: Principal = Depends(get_principal),
):
    """LifeHub's active deal alerts (monitors are evaluated by LifeHub)."""
    return await svc.lifehub(
        request.app.state.settings,
        "GET",
        "/api/offer-monitors/history",
        params={"days": days, "activeOnly": "true"},
    )


@router.get("/offers/monitors")
async def monitors(request: Request, _: Principal = Depends(get_principal)):
    return await svc.lifehub(request.app.state.settings, "GET", "/api/offer-monitors")


@router.put("/offers/monitors/{monitor_id}")
async def update_monitor(
    monitor_id: int,
    body: MonitorPatch,
    request: Request,
    _: Principal = Depends(get_principal),
):
    return await svc.lifehub(
        request.app.state.settings,
        "PUT",
        f"/api/offer-monitors/{monitor_id}",
        json={"enabled": body.enabled},
    )


@router.post("/offers/refresh")
async def refresh(
    request: Request,
    _: Principal = Depends(require_admin),
    session: AsyncSession = Depends(get_session),
):
    count, fetched_at = await svc.refresh_from_lifehub(session, request.app.state.settings)
    await session.commit()
    return {"count": count, "fetchedAt": fetched_at.isoformat()}
