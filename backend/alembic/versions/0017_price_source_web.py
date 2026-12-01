"""item_prices.source gains 'web' (prices found on supermarket sites by an agent)

Revision ID: 0017
Revises: 0016
"""

from collections.abc import Sequence

from alembic import op

revision: str = "0017"
down_revision: str | None = "0016"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


# 0016 created the check with a doubled name (the naming convention was applied to an already
# prefixed name); drop either spelling and recreate it under the name the model declares.
_DROP = (
    "ALTER TABLE item_prices DROP CONSTRAINT IF EXISTS ck_item_prices_ck_item_prices_source, "
    "DROP CONSTRAINT IF EXISTS ck_item_prices_source"
)


def _check(sources: str) -> str:
    return f"ALTER TABLE item_prices ADD CONSTRAINT ck_item_prices_source CHECK (source IN ({sources}))"


def upgrade() -> None:
    op.execute(_DROP)
    op.execute(_check("'verified', 'web', 'offers', 'ai'"))


def downgrade() -> None:
    op.execute("DELETE FROM item_prices WHERE source = 'web'")
    op.execute(_DROP)
    op.execute(_check("'verified', 'offers', 'ai'"))
