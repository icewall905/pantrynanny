"""shopping price estimates, offer price history, pieces per pack (additive)

Revision ID: 0016
Revises: 0015
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0016"
down_revision: str | None = "0015"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.add_column("products", sa.Column("pieces_per_package", sa.Numeric(12, 3), nullable=True))

    op.create_table(
        "item_prices",
        sa.Column("id", sa.UUID(), server_default=sa.text("gen_random_uuid()"), nullable=False),
        sa.Column("household_id", sa.UUID(), nullable=False),
        sa.Column("name_key", sa.Text(), nullable=False),
        sa.Column("product_id", sa.UUID(), nullable=True),
        sa.Column("price", sa.Numeric(10, 2), nullable=False),
        sa.Column("per", sa.Text(), nullable=True),
        sa.Column("source", sa.String(16), nullable=False),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(["household_id"], ["households.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["product_id"], ["products.id"], ondelete="SET NULL"),
        sa.PrimaryKeyConstraint("id", name="pk_item_prices"),
        sa.UniqueConstraint("household_id", "name_key", name="uq_item_prices_name"),
        sa.CheckConstraint("source IN ('verified', 'offers', 'ai')", name="ck_item_prices_source"),
    )

    op.create_table(
        "offer_price_seen",
        sa.Column("id", sa.UUID(), server_default=sa.text("gen_random_uuid()"), nullable=False),
        sa.Column("name_key", sa.Text(), nullable=False),
        sa.Column("store", sa.Text(), nullable=False),
        sa.Column("source_id", sa.Text(), nullable=False),
        sa.Column("price", sa.Numeric(10, 2), nullable=False),
        sa.Column(
            "seen_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.PrimaryKeyConstraint("id", name="pk_offer_price_seen"),
        sa.UniqueConstraint("store", "source_id", name="uq_offer_price_seen_offer"),
    )
    op.create_index("ix_offer_price_seen_name", "offer_price_seen", ["name_key"])


def downgrade() -> None:
    op.drop_index("ix_offer_price_seen_name", table_name="offer_price_seen")
    op.drop_table("offer_price_seen")
    op.drop_table("item_prices")
    op.drop_column("products", "pieces_per_package")
