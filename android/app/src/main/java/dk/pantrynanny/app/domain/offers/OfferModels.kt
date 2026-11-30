package dk.pantrynanny.app.domain.offers

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Wire models for /api/offers/*. Field names mirror LifeHub's so the ported matching code works unchanged.

/** Postgres numerics arrive as either JSON numbers or strings ("30.00"); accept both. */
object FlexibleDouble : KSerializer<Double?> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleDouble", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeDouble()
        if (element is JsonNull) return null
        val p = element as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.content.replace(',', '.').toDoubleOrNull()
    }

    override fun serialize(encoder: Encoder, value: Double?) {
        if (value == null) encoder.encodeNull() else encoder.encodeDouble(value)
    }
}

/** Ids are uuids in PantryNanny but numbers in LifeHub passthroughs (deals, monitors); keep both as strings. */
object FlexibleId : KSerializer<String> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleId", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        if (element is JsonNull) return ""
        return (element as? JsonPrimitive)?.content ?: ""
    }

    override fun serialize(encoder: Encoder, value: String) {
        val n = value.toLongOrNull()
        if (n != null) encoder.encodeLong(n) else encoder.encodeString(value)
    }
}

@Serializable
data class Offer(
    /** PantryNanny uuid. */
    @Serializable(with = FlexibleId::class) val id: String = "",
    /** The source's own id. */
    @SerialName("offer_id") val offerId: String? = null,
    @SerialName("store_name") val storeName: String = "",
    @SerialName("product_name") val productName: String = "",
    val description: String? = null,
    @Serializable(with = FlexibleDouble::class) val price: Double? = null,
    val quantity: String? = null,
    @SerialName("validity_start") val validityStart: String? = null,
    @SerialName("validity_end") val validityEnd: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
    @SerialName("price_per_kg") @Serializable(with = FlexibleDouble::class) val pricePerKg: Double? = null,
    @SerialName("price_per_l") @Serializable(with = FlexibleDouble::class) val pricePerL: Double? = null,
    @SerialName("price_per_can") @Serializable(with = FlexibleDouble::class) val pricePerCan: Double? = null,
    @SerialName("price_per_item") @Serializable(with = FlexibleDouble::class) val pricePerItem: Double? = null,
    @SerialName("ai_aisle") val aiAisle: String? = null,
) {
    /** Stable key for lists and favourites. */
    val key: String get() = "$storeName|${offerId ?: id}"
}

@Serializable
data class BrowseResponse(
    val offers: List<Offer> = emptyList(),
    val freshness: Map<String, String?> = emptyMap(),
    val fetchedAt: String? = null,
)

/** A monitor hit from GET /offers/deals (LifeHub passthrough). */
@Serializable
data class Deal(
    @Serializable(with = FlexibleId::class) val id: String = "",
    @SerialName("monitor_id") @Serializable(with = FlexibleId::class) val monitorId: String = "",
    @SerialName("offer_id") val offerId: String? = null,
    @SerialName("store_name") val storeName: String = "",
    @SerialName("product_name") val productName: String = "",
    @SerialName("raw_price_dkk") @Serializable(with = FlexibleDouble::class) val rawPrice: Double? = null,
    @SerialName("alert_price_dkk") @Serializable(with = FlexibleDouble::class) val alertPrice: Double? = null,
    val unit: String? = null,
    val quantity: String? = null,
    @SerialName("validity_start") val validityStart: String? = null,
    @SerialName("validity_end") val validityEnd: String? = null,
    @SerialName("first_seen_at") val firstSeenAt: String? = null,
    @SerialName("ai_reason") val aiReason: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
    @SerialName("monitor_name") val monitorName: String? = null,
) {
    fun asOffer() = Offer(
        id = id, offerId = offerId, storeName = storeName, productName = productName,
        price = rawPrice, quantity = quantity, validityStart = validityStart, validityEnd = validityEnd,
        imageUrl = imageUrl, logoUrl = logoUrl,
    )
}

/** GET /offers/monitors (LifeHub passthrough, camelCase there). */
@Serializable
data class Monitor(
    @Serializable(with = FlexibleId::class) val id: String = "",
    val name: String = "",
    val enabled: Boolean = true,
    val targetUnit: String? = null,
    @Serializable(with = FlexibleDouble::class) val maxPriceDkk: Double? = null,
    val canonicalTerms: List<String> = emptyList(),
    val negativeTerms: List<String> = emptyList(),
)

/** Favourite / blacklist entry (household). */
@Serializable
data class ProductAction(
    @Serializable(with = FlexibleId::class) val id: String = "",
    @SerialName("product_name") val productName: String = "",
    @SerialName("store_name") val storeName: String? = null,
    /** [ACTION_FAVORITE] or [ACTION_BLACKLIST]. */
    val action: String = "",
    @SerialName("created_at") val createdAt: String? = null,
) {
    companion object {
        const val ACTION_FAVORITE = "favorite"
        const val ACTION_BLACKLIST = "blacklist"
    }
}
