"""shopping_items.price_is_sale: the price is a sale price (offer or LifeHub offer label) that ends

Revision ID: 0018
Revises: 0017
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0018"
down_revision: str | None = "0017"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.add_column(
        "shopping_items",
        sa.Column("price_is_sale", sa.Boolean(), server_default=sa.text("false"), nullable=False),
    )
    # Prices linked to an offer, or that came with a store (the shopping bridge copies LifeHub's
    # "(Store - 12kr)" offer labels into store + price), are sale prices.
    op.execute(
        "UPDATE shopping_items SET price_is_sale = true "
        "WHERE price IS NOT NULL AND (offer_id IS NOT NULL OR store IS NOT NULL)"
    )


def downgrade() -> None:
    op.drop_column("shopping_items", "price_is_sale")
