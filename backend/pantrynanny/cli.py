"""``pantrynanny-admin`` command line tool for bootstrapping and recovery."""

import argparse
import asyncio
import getpass
import secrets
import sys
import time
import uuid
from datetime import timedelta

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from .config import get_settings
from .db import make_engine, make_sessionmaker
from .errors import AppError
from .models import Household, KioskCode, Session, User
from .security import ROLES, hash_password, hash_token, new_kiosk_code, now
from .services.households import count_households, create_household, create_user


class CliError(Exception):
    pass


async def _household(session: AsyncSession, ref: str | None) -> Household:
    rows = (await session.execute(select(Household).order_by(Household.created_at))).scalars().all()
    if not rows:
        raise CliError("No household exists yet. Run create-household or create-user first.")
    if ref:
        for h in rows:
            if str(h.id) == ref or h.name == ref:
                return h
        raise CliError(f"Household {ref!r} not found")
    if len(rows) > 1:
        raise CliError("Several households exist; pass --household <id or name>")
    return rows[0]


def _password(args: argparse.Namespace) -> tuple[str, bool]:
    if getattr(args, "generate", False):
        return secrets.token_urlsafe(12), True
    if args.password:
        return args.password, False
    pw = getpass.getpass("Password: ")
    if pw != getpass.getpass("Repeat password: "):
        raise CliError("Passwords do not match")
    return pw, False


def _check_password(pw: str) -> None:
    if len(pw) < 8:
        raise CliError("Password must be at least 8 characters")


async def _run(args: argparse.Namespace) -> None:
    engine = make_engine(get_settings())
    sm = make_sessionmaker(engine)
    try:
        if args.command == "backfill-recipes":
            await _backfill(sm, args)
            return
        if args.command == "repair-recipes":
            await _repair(sm, args)
            return
        if args.command == "import-mealie":
            await _import_mealie(sm, args)
            return
        if args.command == "offers-refresh":
            from .services.offers import refresh_from_lifehub

            async with sm() as session:
                count, fetched_at = await refresh_from_lifehub(session, get_settings())
                await session.commit()
            print(f"stored {count} offers (fetched {fetched_at.isoformat()})")
            return
        if args.command == "copy-recipe-photos":
            await _copy_photos(sm, args)
            return
        async with sm() as session:
            await _dispatch(session, args)
            await session.commit()
    finally:
        await engine.dispose()


async def _import_mealie(sm, args: argparse.Namespace) -> None:
    import getpass
    import os

    import httpx

    from .services import mealie_import

    token = os.environ.get("PN_MEALIE_TOKEN", "").strip()
    if args.token_file:
        from pathlib import Path

        token = Path(args.token_file).read_text(encoding="utf-8").strip()  # noqa: ASYNC240
    if not token:
        token = getpass.getpass("Mealie API token: ").strip()
    if not token:
        raise CliError("a Mealie API token is needed (PN_MEALIE_TOKEN, --token-file or prompt)")
    async with sm() as session:
        hh = await _household(session, args.household)

    def progress(st: mealie_import.MealieStats) -> None:
        print(
            f"  {st.seen} seen: {st.created} new, {st.updated} updated, {st.images} photos",
            flush=True,
        )

    async with httpx.AsyncClient(follow_redirects=False) as client:
        st = await mealie_import.run(
            sm,
            hh.id,
            mealie_import.MealieClient(args.url, token, client),
            create=not args.no_create,
            images=not args.no_images,
            replace_images=args.replace_images,
            limit=args.limit,
            progress=progress,
        )
    print(
        f"seen {st.seen}: {st.created} new, {st.updated} updated, {st.unchanged} unchanged, "
        f"{st.skipped} skipped, {st.duplicates} Mealie copies left out; "
        f"photos {st.images} stored, {st.image_failed} unavailable; "
        f"{st.failed} failed"
    )
    if st.last_error:
        print(f"last error: {st.last_error}")


async def _copy_photos(sm, args: argparse.Namespace) -> None:
    """Recipes saved with a photo on another website: store a copy (the app only shows its own
    images). A photo that cannot be fetched is left as it is, so a later run can try again."""
    from datetime import UTC, datetime

    from .models import Recipe
    from .recipes.fetch import fetch_image
    from .services.lookup.media import InvalidImage, store_image

    cfg = get_settings()
    async with sm() as session:
        hh = await _household(session, args.household)
        rows = (
            await session.execute(
                select(Recipe.id, Recipe.image_url).where(
                    Recipe.household_id == hh.id,
                    Recipe.deleted_at.is_(None),
                    Recipe.image_url.like("http%"),
                )
            )
        ).all()
    print(f"{len(rows)} recipes link to a photo on another website", flush=True)
    copied = failed = 0
    for rid, url in rows:
        try:
            name = await store_image(
                await fetch_image(url, cfg.image_download_max_bytes), cfg.upload_dir
            )
        except (AppError, InvalidImage) as exc:
            failed += 1
            print(f"  not copied: {url[:100]} ({exc})", flush=True)
            continue
        async with sm() as session, session.begin():
            r = await session.get(Recipe, rid, with_for_update=True)
            if r is not None and r.image_url == url:
                r.image_url = f"/api/media/{name}"
                r.version += 1
                r.updated_at = datetime.now(UTC)
                copied += 1
    print(f"copied {copied}, not available {failed}")


async def _backfill(sm, args: argparse.Namespace) -> None:
    from .services import recipe_backfill

    async with sm() as session:
        hh = await _household(session, args.household)
        print(f"{await recipe_backfill.remaining(session, hh.id)} recipes lack time or course")
    st = await recipe_backfill.run(
        sm, hh.id, recipe_backfill.BackfillStatus(), delay_s=args.delay, limit=args.limit
    )
    print(
        f"checked {st.checked}: times filled {st.times_filled}, courses filled "
        f"{st.courses_filled}, failed {st.failed}; {st.remaining} left"
    )


async def _repair(sm, args: argparse.Namespace) -> None:
    """Read the source page of recipes whose import left a placeholder, and fill them in."""
    import json
    from pathlib import Path

    from .services import recipe_repair

    overrides: dict = {}
    if args.overrides:
        raw = Path(args.overrides).read_text(encoding="utf-8")  # noqa: ASYNC240
        overrides = {uuid.UUID(k): v for k, v in json.loads(raw).items()}
    async with sm() as session:
        hh = await _household(session, args.household)
        broken = await recipe_repair.remaining(session, hh.id)
        no_link = await recipe_repair.missing_links(session, hh.id)
    print(
        f"{broken} recipes have no real ingredients or instructions "
        f"({len(no_link)} without a link to read again)",
        flush=True,
    )
    reader = None
    if args.ai:
        from functools import partial

        from .ai.client import AIClient
        from .recipes import ai_reader

        ai = AIClient(get_settings())
        await ai.refresh()
        if ai.enabled:
            reader = partial(ai_reader.read, ai)
        else:
            print("--ai ignored: no AI endpoint is configured (Admin - AI)", file=sys.stderr)
    status = recipe_repair.RepairStatus()
    await recipe_repair.run(
        sm,
        hh.id,
        status,
        delay_s=args.delay,
        limit=args.limit,
        dry_run=args.dry_run,
        overrides=overrides,
        reader=reader,
    )
    print(
        f"checked {status.checked}: instructions filled {status.instructions_filled}, "
        f"ingredient lists filled {status.ingredients_filled}, read by the model "
        f"{status.read_by_model}, failed {status.failed}; {status.remaining} left",
        flush=True,
    )
    for row in status.repaired:
        print(
            f"  {'would fill' if status.dry_run else 'filled'}: {row['title'][:60]} "
            f"({row['instructions']} steps, {row['ingredients']} ingredients) {row['url']}",
            flush=True,
        )
    for row in status.problems:
        print(f"  could not repair: {row['title'][:60]} {row['url']} - {row['reason']}", flush=True)
    if args.json:
        report = json.dumps(status.public(), indent=2, default=str)
        Path(args.json).write_text(report, encoding="utf-8")  # noqa: ASYNC240


async def _dispatch(session: AsyncSession, args: argparse.Namespace) -> None:
    cmd = args.command
    if cmd == "create-household":
        hh = await create_household(session, args.name)
        print(f"Created household {hh.name} ({hh.id})")
    elif cmd == "create-user":
        first = await count_households(session) == 0
        if first:
            hh = await create_household(session, args.household or "Hjemmet")
            print(f"Created household {hh.name} ({hh.id})")
        else:
            hh = await _household(session, args.household)
        has_users = await session.scalar(select(User.id).where(User.household_id == hh.id).limit(1))
        role = args.role or ("member" if has_users else "owner")
        pw, generated = _password(args)
        _check_password(pw)
        user = await create_user(
            session,
            household_id=hh.id,
            username=args.username,
            display_name=args.display_name or args.username,
            role=role,
            password=pw,
        )
        print(f"Created {role} {user.username!r} in household {hh.name!r}")
        if generated:
            print(f"Generated password (shown once): {pw}")
    elif cmd == "reset-password":
        user = (
            await session.execute(
                select(User).where(
                    User.username == args.username.strip().lower(), User.deleted_at.is_(None)
                )
            )
        ).scalar_one_or_none()
        if user is None:
            raise CliError(f"No such user {args.username!r}")
        pw, generated = _password(args)
        _check_password(pw)
        user.password_hash = hash_password(pw)
        user.is_active = True
        await session.execute(
            update(Session)
            .where(Session.user_id == user.id, Session.revoked_at.is_(None))
            .values(revoked_at=now())
        )
        print(f"Password reset for {user.username!r}; existing sessions revoked")
        if generated:
            print(f"Generated password (shown once): {pw}")
    elif cmd == "list-users":
        rows = await session.execute(
            select(User, Household.name)
            .join(Household, Household.id == User.household_id)
            .where(User.deleted_at.is_(None))
            .order_by(Household.name, User.created_at)
        )
        for user, hh_name in rows.all():
            state = "active" if user.is_active else "disabled"
            print(f"{user.username}\t{user.role}\t{state}\t{user.display_name}\t{hh_name}")
    elif cmd == "import-seed":
        from pathlib import Path

        from .services.seed import DEFAULT_SEED_FILE, import_seed, read_meta

        path = Path(args.file) if args.file else DEFAULT_SEED_FILE
        if not path.exists():
            raise CliError(f"seed file not found: {path}")
        t0 = time.monotonic()
        status, rows = await import_seed(session, path, if_changed=args.if_changed)
        version = read_meta(path)["dataset_version"]
        secs = time.monotonic() - t0
        print(f"seed catalogue {status}: {rows} rows, version {version}, {secs:.1f}s")
    elif cmd == "create-kiosk-code":
        hh = await _household(session, args.household)
        code = new_kiosk_code()
        session.add(
            KioskCode(
                household_id=hh.id,
                name=args.name,
                code_hash=hash_token(code),
                expires_at=now() + timedelta(minutes=15),
            )
        )
        print(f"Kiosk pairing code (valid 15 minutes, single use): {code}")
    elif cmd == "classify-recipes":
        from .services.recipe_backfill import classify_all

        hh = await _household(session, args.household)
        print(f"stored a course for {await classify_all(session, hh.id)} recipes")
    elif cmd == "reparse-ingredients":
        from .services.ingredient_reparse import reparse

        hh = await _household(session, args.household)
        res = await reparse(session, hh.id, dry_run=args.dry_run, samples=args.samples)
        verb = "would update" if args.dry_run else "updated"
        print(
            f"checked {res.checked} ingredient lines: {verb} {res.changed} in {res.recipes} recipes"
        )
        for x in res.samples:
            print(f"  [{x['recipe'][:40]}] {x['raw'][:80]!r}")
            print(f"      {x['old']} -> {x['new']}")


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="pantrynanny-admin", description=__doc__)
    sub = p.add_subparsers(dest="command", required=True)

    s = sub.add_parser(
        "create-household", help="Create a household with default locations/categories"
    )
    s.add_argument("--name", required=True)

    s = sub.add_parser("create-user", help="Create a user (and a household if none exists)")
    s.add_argument("--username", required=True)
    s.add_argument("--display-name")
    s.add_argument("--role", choices=ROLES, help="default: owner for the first user, else member")
    s.add_argument("--household", help="household id or name (when several exist)")
    g = s.add_mutually_exclusive_group()
    g.add_argument("--password", help="visible in shell history; prefer the prompt")
    g.add_argument("--generate", action="store_true", help="generate and print a password once")

    s = sub.add_parser("reset-password", help="Set a new password and revoke the user's sessions")
    s.add_argument("--username", required=True)
    g = s.add_mutually_exclusive_group()
    g.add_argument("--password")
    g.add_argument("--generate", action="store_true")

    sub.add_parser("list-users", help="List users")

    s = sub.add_parser("import-seed", help="Import the bundled open-data barcode seed catalogue")
    s.add_argument("--file", help="alternative .jsonl.gz seed file (default: bundled Danish seed)")
    s.add_argument("--if-changed", action="store_true", help="skip when this version is loaded")

    s = sub.add_parser("create-kiosk-code", help="Print a 15 minute kiosk pairing code")
    s.add_argument("--name", required=True, help="device label, e.g. 'Kitchen iPad'")
    s.add_argument("--household")

    s = sub.add_parser(
        "backfill-recipes",
        help="Re-read recipe pages to fill in missing cooking time and course (resumable)",
    )
    s.add_argument("--limit", type=int, help="at most this many recipes in this run")
    s.add_argument("--delay", type=float, default=2.0, help="seconds between page fetches")
    s.add_argument("--household")

    s = sub.add_parser(
        "repair-recipes",
        help="Read the source page again for recipes whose import left a placeholder instead of "
        "the ingredients or the method, and fill those two in (nothing else is changed)",
    )
    s.add_argument("--limit", type=int, help="at most this many recipes in this run")
    s.add_argument("--delay", type=float, default=2.0, help="seconds between page fetches")
    s.add_argument(
        "--dry-run", action="store_true", help="read the pages but change nothing (check first)"
    )
    s.add_argument(
        "--ai",
        action="store_true",
        help="for pages that carry no recipe data, read the ingredients and the method off the "
        "page with the household's own model (every line is checked against the page text)",
    )
    s.add_argument(
        "--overrides",
        help="JSON file {recipe id: url} for recipes whose own link is gone (a page found by "
        "searching for the recipe)",
    )
    s.add_argument("--json", help="write the full report (what was filled, what failed) here")
    s.add_argument("--household")

    s = sub.add_parser(
        "import-mealie",
        help="Import or re-import recipes from Mealie with categories, tags and photos "
        "(re-runnable; token from PN_MEALIE_TOKEN, --token-file or a prompt)",
    )
    s.add_argument("--url", required=True, help="Mealie base URL, e.g. https://mealie.example.com")
    s.add_argument("--token-file", help="file holding a Mealie API token")
    s.add_argument("--household")
    s.add_argument("--limit", type=int, help="at most this many Mealie recipes in this run")
    s.add_argument("--no-create", action="store_true", help="only update recipes already here")
    s.add_argument("--no-images", action="store_true", help="do not copy photos")
    s.add_argument(
        "--replace-images", action="store_true", help="re-copy photos even when one is stored"
    )

    s = sub.add_parser(
        "copy-recipe-photos",
        help="Store a copy of recipe photos that still link to another website",
    )
    s.add_argument("--household")

    sub.add_parser(
        "offers-refresh",
        help="Copy current and upcoming store offers from LifeHub now (PN_OFFERS_LIFEHUB_URL)",
    )

    s = sub.add_parser(
        "reparse-ingredients",
        help="Read every stored ingredient line again with the current parser and update the "
        "quantity, unit, name and note of lines whose reading changed (no network)",
    )
    s.add_argument("--dry-run", action="store_true", help="only count and show samples")
    s.add_argument("--samples", type=int, default=20, help="changed lines to print")
    s.add_argument("--household")

    s = sub.add_parser(
        "classify-recipes",
        help="Store the keyword classifier's course for recipes without one (no network; run "
        "backfill-recipes first so page categories win)",
    )
    s.add_argument("--household")
    return p


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        asyncio.run(_run(args))
    except (CliError, AppError) as exc:
        print(f"error: {getattr(exc, 'detail', exc)}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
