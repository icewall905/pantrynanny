package dk.pantrynanny.app.data

import android.util.AtomicFile
import dk.pantrynanny.app.data.remote.ApiClient
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.data.remote.AppJson
import dk.pantrynanny.app.data.remote.ErrorBody
import dk.pantrynanny.app.domain.offers.BrowseResponse
import dk.pantrynanny.app.domain.offers.Deal
import dk.pantrynanny.app.domain.offers.FlexibleDouble
import dk.pantrynanny.app.domain.offers.IndexedOffer
import dk.pantrynanny.app.domain.offers.ListItem
import dk.pantrynanny.app.domain.offers.Monitor
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.ProductAction
import dk.pantrynanny.app.domain.offers.indexOffers
import dk.pantrynanny.app.domain.offers.normalize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

/** What the offers screens (and the shopping list) see. Loaded from disk first, so it works offline. */
data class OffersState(
    val offers: List<Offer> = emptyList(),
    val indexed: List<IndexedOffer> = emptyList(),
    val freshness: Map<String, String> = emptyMap(),
    val fetchedAt: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** The server has no offers source (PN_OFFERS_LIFEHUB_URL unset) and nothing was ever imported. */
    val unconfigured: Boolean = false,
    val actions: List<ProductAction> = emptyList(),
)

/** POST /api/shopping/from-offer response. */
@Serializable
data class FromOfferResult(val status: String = "added", val item: OfferListItem? = null)

/** The fields of a shopping item that the offers screens need (GET /api/shopping, from-offer). */
@Serializable
data class OfferListItem(
    val id: String = "",
    val name: String = "",
    val store: String? = null,
    val checked: Boolean = false,
    @Serializable(with = FlexibleDouble::class) val price: Double? = null,
    @SerialName("offer_id") val offerId: String? = null,
    @SerialName("offer_valid_until") val offerValidUntil: String? = null,
    val icon: String? = null,
) {
    fun toListItem() = ListItem(
        id = id, name = name, store = store, price = price, offerId = offerId, icon = icon,
        checked = checked, offerValidUntil = offerValidUntil,
    )
}

/** Error code from a `{"detail","code"}` body (`offers_unconfigured`, `offers_unreachable`, ...). */
fun ApiResult.HttpError.errorCode(): String? = try {
    body?.let { AppJson.decodeFromString(ErrorBody.serializer(), it).code }
} catch (_: Exception) {
    null
}

/** Only the server's own `offers_unconfigured` code counts; a bare 503 (proxy, restart) is an outage. */
fun ApiResult<*>.isUnconfigured(): Boolean =
    this is ApiResult.HttpError && errorCode() == OffersRepository.CODE_UNCONFIGURED

/**
 * Store offers, favourites/hidden products and LifeHub deal monitors, through the PantryNanny server.
 * Offers and actions are cached as JSON in filesDir so the UI is instant and works offline.
 */
class OffersRepository(
    private val api: ApiClient,
    dir: File,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val offersDisk = AtomicFile(File(dir, "offers.json"))
    private val actionsDisk = AtomicFile(File(dir, "actions.json"))
    private val actionsSerializer = ListSerializer(ProductAction.serializer())
    private val refreshMutex = Mutex()

    /** Serialises every change to state.actions and every actions.json write. */
    private val actionsMutex = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    private val _state = MutableStateFlow(OffersState())
    val state: StateFlow<OffersState> = _state.asStateFlow()

    /** Wall-clock millis of the last successful network fetch in this process (0 = never). */
    @Volatile private var lastFetchMs = 0L

    init {
        scope.launch(Dispatchers.IO) {
            val cached = read(offersDisk, BrowseResponse.serializer())
            val actions = read(actionsDisk, actionsSerializer)
            if (cached != null) {
                val indexed = indexOffers(cached.offers)
                _state.update {
                    // A network result that raced ahead wins.
                    if (it.fetchedAt != null || it.offers.isNotEmpty()) it
                    else it.copy(
                        offers = cached.offers, indexed = indexed,
                        freshness = cleanFreshness(cached.freshness), fetchedAt = cached.fetchedAt,
                    )
                }
            }
            if (actions != null) _state.update { if (it.actions.isEmpty()) it.copy(actions = actions) else it }
            loaded.complete(Unit)
        }
    }

    /** Fetches offers (and actions) when older than 10 minutes or [force]; offline keeps the cache. */
    suspend fun refresh(force: Boolean = false) {
        loaded.await()
        refreshMutex.withLock {
            if (!force && lastFetchMs != 0L && clock() - lastFetchMs < MAX_AGE_MS) return
            _state.update { it.copy(loading = true) }
            when (val r = api.get("api/offers/browse", BrowseResponse.serializer())) {
                is ApiResult.Ok -> {
                    lastFetchMs = clock()
                    val body = r.value
                    val indexed = withContext(Dispatchers.Default) { indexOffers(body.offers) }
                    // Nothing ever imported: ask whether the server has an offers source at all.
                    val unconfigured = body.offers.isEmpty() && body.fetchedAt == null &&
                        api.get("api/offers/monitors", ListSerializer(Monitor.serializer())).isUnconfigured()
                    _state.update {
                        it.copy(
                            offers = body.offers, indexed = indexed, freshness = cleanFreshness(body.freshness),
                            fetchedAt = body.fetchedAt, loading = false, error = null, unconfigured = unconfigured,
                        )
                    }
                    write(offersDisk, BrowseResponse.serializer(), body)
                }
                is ApiResult.HttpError -> _state.update {
                    it.copy(loading = false, error = r.detail ?: "HTTP ${r.code}", unconfigured = r.isUnconfigured())
                }
                is ApiResult.NetworkError -> _state.update { it.copy(loading = false, error = r.cause.message ?: "offline") }
            }
        }
        actions()
    }

    /** Favourites and hidden products (household); falls back to the cached list. */
    suspend fun actions(): List<ProductAction> {
        loaded.await()
        actionsMutex.withLock {
            val r = api.get("api/offers/actions", actionsSerializer)
            if (r is ApiResult.Ok) {
                _state.update { it.copy(actions = r.value) }
                write(actionsDisk, actionsSerializer, r.value)
            }
            return _state.value.actions
        }
    }

    /**
     * Turns a favourite / hidden mark on or off. Updates [state] optimistically and rolls back on
     * failure. Off removes every matching entry. Turning one on needs a store name (the server
     * keys actions on product + store); a blank store returns false.
     */
    suspend fun setAction(productName: String, storeName: String?, action: String, on: Boolean): Boolean {
        loaded.await()
        if (on && storeName.isNullOrBlank()) return false
        return actionsMutex.withLock {
            val matching = _state.value.actions.filter { matches(it, productName, storeName, action) }
            if (on == matching.isNotEmpty()) return@withLock true
            if (on) {
                val temp = ProductAction(TEMP_ID, productName, storeName, action)
                _state.update { it.copy(actions = it.actions + temp) }
                val body = buildJsonObject {
                    put("product_name", productName)
                    put("store_name", storeName)
                    put("action", action)
                }
                when (val r = api.post("api/offers/actions", body, ProductAction.serializer())) {
                    is ApiResult.Ok -> {
                        _state.update { s -> s.copy(actions = s.actions.map { if (it === temp) r.value else it }) }
                        write(actionsDisk, actionsSerializer, _state.value.actions)
                        true
                    }
                    else -> {
                        _state.update { s -> s.copy(actions = s.actions.filterNot { it === temp }) }
                        false
                    }
                }
            } else {
                _state.update { s -> s.copy(actions = s.actions - matching.toSet()) }
                val failed = matching.filter { a ->
                    if (a.id.isEmpty() || a.id == TEMP_ID) return@filter false
                    val r = api.call("DELETE", "api/offers/actions/${a.id}")
                    r !is ApiResult.Ok && !(r is ApiResult.HttpError && r.code == 404)
                }
                // Put back only what the server still has; never restore a stale snapshot.
                if (failed.isNotEmpty()) _state.update { it.copy(actions = it.actions + failed) }
                write(actionsDisk, actionsSerializer, _state.value.actions)
                failed.isEmpty()
            }
        }
    }

    /** Forgets offers and the household's actions, in memory and on disk (logout / other server or household). */
    suspend fun reset() {
        loaded.await()
        refreshMutex.withLock {
            actionsMutex.withLock {
                lastFetchMs = 0L
                _state.value = OffersState()
                withContext(Dispatchers.IO) {
                    offersDisk.delete()
                    actionsDisk.delete()
                }
            }
        }
    }

    suspend fun deals(days: Int = 30): ApiResult<List<Deal>> =
        api.get("api/offers/deals", ListSerializer(Deal.serializer()), query = mapOf("days" to days.toString()))

    suspend fun monitors(): ApiResult<List<Monitor>> =
        api.get("api/offers/monitors", ListSerializer(Monitor.serializer()))

    suspend fun setMonitor(id: String, enabled: Boolean): ApiResult<Unit> =
        api.call("PUT", "api/offers/monitors/$id", buildJsonObject { put("enabled", enabled) })

    suspend fun addToList(offer: Offer): ApiResult<FromOfferResult> =
        api.post("api/shopping/from-offer", buildJsonObject { put("offer_id", offer.id) }, FromOfferResult.serializer())

    suspend fun removeFromList(offer: Offer): ApiResult<Unit> =
        api.call("POST", "api/shopping/remove-offer", buildJsonObject { put("offer_id", offer.id) })

    /** The open shopping list, for "already on the list" marks. */
    suspend fun shoppingItems(): ApiResult<List<OfferListItem>> =
        api.get("api/shopping", ListSerializer(OfferListItem.serializer()))

    private fun <T> read(file: AtomicFile, serializer: KSerializer<T>): T? = try {
        file.openRead().bufferedReader(Charsets.UTF_8).use { AppJson.decodeFromString(serializer, it.readText()) }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun <T> write(file: AtomicFile, serializer: KSerializer<T>, value: T) = withContext(Dispatchers.IO) {
        try {
            val stream = file.startWrite()
            try {
                stream.write(AppJson.encodeToString(serializer, value).toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
            }
        } catch (_: IOException) {
            // A cache that can't be written only costs the offline copy.
        }
    }

    companion object {
        const val MAX_AGE_MS = 10 * 60_000L
        const val CODE_UNCONFIGURED = "offers_unconfigured"
        const val CODE_UNREACHABLE = "offers_unreachable"
        private const val TEMP_ID = "tmp"

        private fun cleanFreshness(raw: Map<String, String?>): Map<String, String> =
            raw.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()

        /** Same rule as LifeHub: favourites match name+store exactly; a hide matches by normalised name and store (or any store). */
        fun matches(a: ProductAction, productName: String, storeName: String?, action: String): Boolean {
            if (a.action != action) return false
            return if (action == ProductAction.ACTION_FAVORITE) {
                a.productName == productName && a.storeName.orEmpty() == storeName.orEmpty()
            } else {
                normalize(a.productName) == normalize(productName) &&
                    normalize(a.storeName) == normalize(storeName)
            }
        }
    }
}
