"""store offers copied from LifeHub, household favourite/hidden offer products, offer fields on
shopping-list items (additive)

Revision ID: 0014
Revises: 0013
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0014"
down_revision: str | None = "0013"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _ts(name: str, nullable: bool = True) -> sa.Column:
    return sa.Column(name, sa.DateTime(timezone=True), nullable=nullable)


def upgrade() -> None:
    op.create_table(
        "offers",
        sa.Column("id", sa.UUID(), server_default=sa.text("gen_random_uuid()"), nullable=False),
        sa.Column("source_id", sa.Text(), nullable=False),
        sa.Column("store_name", sa.Text(), nullable=False),
        sa.Column("product_name", sa.Text(), nullable=False),
        sa.Column("description", sa.Text(), nullable=True),
        sa.Column("price", sa.Numeric(10, 2), nullable=True),
        sa.Column("quantity", sa.Text(), nullable=True),
        _ts("validity_start"),
        _ts("validity_end"),
        _ts("source_created_at"),
        sa.Column("image_url", sa.Text(), nullable=True),
        sa.Column("logo_url", sa.Text(), nullable=True),
        sa.Column("price_per_kg", sa.Float(), nullable=True),
        sa.Column("price_per_l", sa.Float(), nullable=True),
        sa.Column("price_per_can", sa.Float(), nullable=True),
        sa.Column("price_per_item", sa.Float(), nullable=True),
        sa.Column("aisle", sa.Text(), nullable=True),
        sa.Column(
            "fetched_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.PrimaryKeyConstraint("id", name="pk_offers"),
        sa.UniqueConstraint("store_name", "source_id", name="uq_offers_store_source"),
    )
    op.create_index("ix_offers_validity_end", "offers", ["validity_end"])

    op.create_table(
        "offer_product_actions",
        sa.Column("id", sa.UUID(), server_default=sa.text("gen_random_uuid()"), nullable=False),
        sa.Column("household_id", sa.UUID(), nullable=False),
        sa.Column("product_name", sa.Text(), nullable=False),
        sa.Column("store_name", sa.Text(), nullable=False),
        sa.Column("action", sa.String(16), nullable=False),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint(
            "action IN ('favorite','blacklist')", name="ck_offer_product_actions_action"
        ),
        sa.ForeignKeyConstraint(["household_id"], ["households.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id", name="pk_offer_product_actions"),
        sa.UniqueConstraint(
            "household_id",
            "product_name",
            "store_name",
            "action",
            name="uq_offer_product_actions",
        ),
    )

    op.add_column("shopping_items", sa.Column("icon", sa.Text(), nullable=True))
    op.add_column("shopping_items", sa.Column("price", sa.Numeric(10, 2), nullable=True))
    op.add_column("shopping_items", sa.Column("offer_id", sa.UUID(), nullable=True))
    op.add_column("shopping_items", _ts("offer_valid_until"))
    op.create_foreign_key(
        "fk_shopping_items_offer_id_offers",
        "shopping_items",
        "offers",
        ["offer_id"],
        ["id"],
        ondelete="SET NULL",
    )
    op.create_index("ix_shopping_items_offer_id", "shopping_items", ["offer_id"])


def downgrade() -> None:
    op.drop_index("ix_shopping_items_offer_id", table_name="shopping_items")
    op.drop_constraint("fk_shopping_items_offer_id_offers", "shopping_items", type_="foreignkey")
    for col in ("offer_valid_until", "offer_id", "price", "icon"):
        op.drop_column("shopping_items", col)
    op.drop_table("offer_product_actions")
    op.drop_index("ix_offers_validity_end", table_name="offers")
    op.drop_table("offers")
