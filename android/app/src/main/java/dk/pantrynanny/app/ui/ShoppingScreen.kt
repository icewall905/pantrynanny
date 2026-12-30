@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package dk.pantrynanny.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Checkbox
import dk.pantrynanny.app.domain.offers.sumTotals
import dk.pantrynanny.app.domain.offers.isLinked
import dk.pantrynanny.app.domain.offers.parsePrice
import dk.pantrynanny.app.domain.offers.unlinkPlan
import dk.pantrynanny.app.domain.offers.plainPrice
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.AppSettings
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.data.remote.FromOfferDto
import dk.pantrynanny.app.data.remote.InventoryItemDto
import dk.pantrynanny.app.data.remote.ShoppingItemDto
import dk.pantrynanny.app.domain.QuantityMath
import dk.pantrynanny.app.domain.offers.AISLE_BY_ID
import dk.pantrynanny.app.domain.offers.ANY_STORE_VALUE
import dk.pantrynanny.app.domain.offers.Entry
import dk.pantrynanny.app.domain.offers.Group
import dk.pantrynanny.app.domain.offers.GroupBy
import dk.pantrynanny.app.domain.offers.ICONS
import dk.pantrynanny.app.domain.offers.ListItem as ShopListItem
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.OfferLang
import dk.pantrynanny.app.domain.offers.SortBy
import dk.pantrynanny.app.domain.offers.Tone
import dk.pantrynanny.app.domain.offers.capitalize
import dk.pantrynanny.app.domain.offers.enrichItems
import dk.pantrynanny.app.domain.offers.formatKr
import dk.pantrynanny.app.domain.offers.groupEntries
import dk.pantrynanny.app.domain.offers.offerListKey
import dk.pantrynanny.app.domain.offers.offersOnList
import dk.pantrynanny.app.domain.offers.parseItemName
import dk.pantrynanny.app.domain.offers.searchOffers
import dk.pantrynanny.app.domain.offers.storeColor
import dk.pantrynanny.app.domain.offers.text
import dk.pantrynanny.app.domain.offers.title
import dk.pantrynanny.app.domain.offers.validity
import dk.pantrynanny.app.ui.design.CollapsingScaffold
import dk.pantrynanny.app.ui.design.EmptyState
import dk.pantrynanny.app.ui.design.IconCell
import dk.pantrynanny.app.ui.design.OfferImage
import dk.pantrynanny.app.ui.design.PillTextField
import dk.pantrynanny.app.ui.design.StickyGroupHeader
import dk.pantrynanny.app.ui.design.StoreBadge
import dk.pantrynanny.app.ui.design.SwipeRow
import dk.pantrynanny.app.ui.design.TickCircle
import dk.pantrynanny.app.ui.offers.DealSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Hand-off from outside the screen: text shared into the app (ACTION_SEND) and the
 * "Add item" launcher shortcut. MainActivity fills it and opens the shopping tab.
 */
object ShoppingInbox {
    val shared = MutableStateFlow<String?>(null)
    val focusAdd = MutableStateFlow(false)
}

/**
 * Lines of shared text as list items: bullets and numbering stripped, blanks dropped, at most
 * [max] lines of at most 200 characters (the server's name limit), from the first 10 000 characters.
 */
fun sharedLines(text: String, max: Int = 50): List<String> = text.take(10_000).lines()
    .map { it.trim().trimStart('-', '*', '•', '·', '–', '□', '☐', '✓', ' ').replace(Regex("^\\d+[.)]\\s+"), "").trim().take(200).trim() }
    .filter { it.isNotBlank() }
    .take(max)

data class ShoppingData(val items: List<ShoppingItemDto>, val suggestions: List<InventoryItemDto>)

private fun ShoppingItemDto.toListItem() = ShopListItem(
    id = id, name = name, store = store, price = price, offerId = offerId, icon = icon,
    checked = checked, createdAt = createdAt, offerValidUntil = offerValidUntil,
    estimatedPrice = estimatedPrice, priceSource = priceSource, lineTotal = lineTotal,
    saleEnded = saleEnded,
    storeOfferId = storeOfferId, storeOfferPrice = storeOfferPrice, storeOfferUntil = storeOfferUntil,
    pieces = if (pricedPerPiece(unit)) quantity else 1.0,
)

/** Pieces, packages and unit-less items are priced per piece; weights and volumes as a whole. */
private fun pricedPerPiece(unit: String?): Boolean = unit == null || unit == "pcs" || unit == "pkg"

/** Same item for duplicate detection: tag stripped, case and spacing ignored. */
private fun nameKey(name: String): String = offerListKey(parseItemName(name).title)

class ShoppingViewModel(c: AppContainer) : RemoteVm<ShoppingData>(c) {
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    override suspend fun fetch(): ApiResult<ShoppingData> {
        val items = when (val r = c.shoppingRepository.refresh()) {
            is ApiResult.Ok -> r.value
            is ApiResult.HttpError -> {
                if (r.code != 408 && r.code != 429 && r.code < 500) return r
                return c.shoppingRepository.cached()?.let { ApiResult.Ok(ShoppingData(it, emptyList())) } ?: r
            }
            is ApiResult.NetworkError -> return c.shoppingRepository.cached()?.let {
                ApiResult.Ok(ShoppingData(it, emptyList()))
            } ?: r
        }
        val sugg = (c.api.get("api/shopping/suggestions", ListSerializer(InventoryItemDto.serializer())) as? ApiResult.Ok)?.value
        return ApiResult.Ok(ShoppingData(items, sugg.orEmpty()))
    }

    init {
        viewModelScope.launch {
            c.shoppingRepository.cached()?.let { showData(ShoppingData(it, emptyList())) }
            refresh()
        }
    }

    private fun current(): ShoppingData? = (state.value as? Load.Ok)?.value

    /** Show a change at once; the server's answer (or the refresh after an error) settles it. */
    private fun optimistic(change: (List<ShoppingItemDto>) -> List<ShoppingItemDto>) {
        current()?.let { showData(it.copy(items = change(it.items))) }
    }

    /** Like [act], but also reloads after a failure so optimistic changes (or a 409/412) are settled. */
    private fun <T> perform(block: suspend () -> ApiResult<T>, onOk: suspend (T) -> Unit = {}): Job =
        viewModelScope.launch {
            when (val r = block()) {
                is ApiResult.Ok -> onOk(r.value)
                is ApiResult.NetworkError -> message(R.string.edit_offline)
                is ApiResult.HttpError -> message(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
            }
            refresh()
        }

    /** Pending deletes by item id, so an Undo waits for its delete to land first. */
    private val deletes = HashMap<String, Job>()

    /** Pull to refresh: keeps the list on screen and reports a failed reload. */
    fun pull() {
        viewModelScope.launch {
            _refreshing.value = true
            when (val r = fetch()) {
                is ApiResult.Ok -> showData(r.value)
                is ApiResult.NetworkError -> message(R.string.load_offline)
                is ApiResult.HttpError -> message(R.string.load_failed)
            }
            _refreshing.value = false
        }
    }

    private fun createBody(name: String, store: String? = null) = buildJsonObject {
        put("name", JsonPrimitive(name.trim()))
        put("quantity", JsonPrimitive(1))
        store?.takeIf { it.isNotBlank() }?.let { put("store", JsonPrimitive(it)) }
    }

    /** Plain add. An open item with the same name stays as it is; a ticked one is put back instead. */
    fun addText(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val same = current()?.items.orEmpty().filter { nameKey(it.name) == nameKey(n) }
        when {
            same.any { !it.checked } -> message(R.string.shop_already)
            same.isNotEmpty() -> {
                val i = same.first()
                optimistic { list -> list.map { if (it.id == i.id) it.copy(checked = false) else it } }
                perform({ patchChecked(i.id, false) }) { message(R.string.shop_restored) }
            }
            else -> act(null) { c.api.post("api/shopping", createBody(n), ShoppingItemDto.serializer()) }
        }
    }

    /** Shared text: one item per line. Open items are skipped, ticked ones put back. */
    fun addLines(lines: List<String>) {
        if (lines.isEmpty()) return
        viewModelScope.launch {
            val existing = current()?.items ?: c.shoppingRepository.cached().orEmpty()
            val open = existing.filter { !it.checked }.mapTo(HashSet()) { nameKey(it.name) }
            val ticked = existing.filter { it.checked }.associateBy { nameKey(it.name) }
            var added = 0
            var error: ApiResult<*>? = null
            for (line in lines) {
                val key = nameKey(line)
                if (key.isEmpty() || key in open) continue
                val back = ticked[key]
                val r = if (back != null) patchChecked(back.id, false)
                else c.api.post("api/shopping", createBody(capitalize(line)), ShoppingItemDto.serializer())
                if (r is ApiResult.Ok) {
                    added++
                    open.add(key)
                } else {
                    error = r
                    break
                }
            }
            when {
                error is ApiResult.HttpError && added == 0 -> message(R.string.edit_failed, error.detail ?: "HTTP ${error.code}")
                error != null && added == 0 -> message(R.string.edit_offline)
                else -> message(R.string.added_n_to_shopping, added.toString())
            }
            refresh()
        }
    }

    /** One tap from an offer (POST /shopping/from-offer); the server says when it is already on the list. */
    fun addFromOffer(o: Offer) = perform({
        c.api.post("api/shopping/from-offer", buildJsonObject { put("offer_id", JsonPrimitive(o.id)) }, FromOfferDto.serializer())
    }) { r ->
        if (r.status == "exists") message(R.string.shop_already)
        else message(R.string.shop_added_offer, "${o.storeName} · ${formatKr(o.price)} kr")
    }

    fun addProduct(productId: String) = act(R.string.added_to_shopping) {
        c.api.post(
            "api/shopping",
            buildJsonObject {
                put("product_id", JsonPrimitive(productId))
                put("quantity", JsonPrimitive(1))
            },
            ShoppingItemDto.serializer(),
        )
    }

    private suspend fun patchChecked(id: String, checked: Boolean) =
        c.api.patch("api/shopping/$id", buildJsonObject { put("checked", JsonPrimitive(checked)) }, ShoppingItemDto.serializer())

    // Ticking is last-write-wins (no If-Match); other edits keep optimistic concurrency.
    fun toggle(i: ShoppingItemDto) {
        optimistic { list -> list.map { if (it.id == i.id) it.copy(checked = !i.checked) else it } }
        perform({ patchChecked(i.id, !i.checked) })
    }

    /** Quantity taps waiting out the debounce, by item id. */
    private val quantityJobs = HashMap<String, Job>()
    /** Version returned by the last quantity PATCH, by item id (newer than the list until it reloads). */
    private val quantityVersions = HashMap<String, Int>()
    private val quantityMutex = Mutex()

    /** −/+ shows at once; quick taps coalesce (400 ms) into one PATCH of the final quantity. */
    fun setQuantity(i: ShoppingItemDto, q: Double) {
        optimistic { list -> list.map { if (it.id == i.id) it.copy(quantity = q, lineTotal = null) else it } }
        // Only a job still in its delay is in the map, so a PATCH in flight is never cancelled.
        quantityJobs.remove(i.id)?.cancel()
        quantityJobs[i.id] = viewModelScope.launch {
            delay(400)
            quantityJobs.remove(i.id)
            quantityMutex.withLock {
                val version = maxOf(i.version, quantityVersions[i.id] ?: 0)
                val r = c.api.patch(
                    "api/shopping/${i.id}",
                    buildJsonObject { put("quantity", JsonPrimitive(q)) },
                    ShoppingItemDto.serializer(),
                    ifMatch = version,
                )
                when (r) {
                    is ApiResult.Ok -> quantityVersions[i.id] = r.value.version
                    is ApiResult.NetworkError -> message(R.string.edit_offline)
                    is ApiResult.HttpError -> message(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
                }
                refresh()
            }
        }
    }

    /**
     * Name / store / icon from the edit sheet; only changed fields are sent (null clears).
     * [shownStore] is the store the sheet started with (the item's own, its tag's or its offer's).
     * "Any store" on an item whose offer or tagged name implies a store is stored as "*".
     */
    fun update(
        i: ShoppingItemDto, shownStore: String?, name: String, store: String?, icon: String?,
        price: Double? = i.price, saveAsNormal: Boolean = false,
    ) {
        val body = buildJsonObject {
            if (name.isNotBlank() && name != parseItemName(i.name).title) put("name", JsonPrimitive(name.trim()))
            if (store != shownStore) {
                val impliesStore = i.offerId != null || parseItemName(i.name).tagged
                val value = store ?: if (impliesStore) ANY_STORE_VALUE else null
                put("store", value?.let { JsonPrimitive(it) } ?: JsonNull)
            }
            if (icon.orEmpty() != i.icon.orEmpty()) put("icon", icon?.let { JsonPrimitive(it) } ?: JsonNull)
            if (price != i.price || (saveAsNormal && price != null)) put("price", price?.let { JsonPrimitive(it) } ?: JsonNull)
            if (saveAsNormal && price != null) put("save_as_normal", JsonPrimitive(true))
        }
        if (body.isEmpty()) return
        perform({ c.api.patch("api/shopping/${i.id}", body, ShoppingItemDto.serializer(), ifMatch = i.version) })
    }

    /**
     * Link [i] to offer [o] in place (PATCH offer_id): it keeps its quantity, note, icon and
     * product; the server fills store, price and the offer's last day.
     */
    fun useOffer(i: ShoppingItemDto, o: Offer) {
        perform({
            c.api.patch(
                "api/shopping/${i.id}",
                buildJsonObject { put("offer_id", JsonPrimitive(o.id)) },
                ShoppingItemDto.serializer(),
                ifMatch = i.version,
            )
        }) { message(R.string.shop_added_offer, "${o.storeName} · ${formatKr(o.price)} kr") }
    }

    /** Undo a link to an offer: the item goes back to a plain one, without the offer's store and price. */
    fun unlinkOffer(i: ShoppingItemDto, entry: Entry) {
        val plan = unlinkPlan(entry, i.priceIsSale)
        val body = buildJsonObject {
            put("offer_id", JsonNull)
            plan.name?.let { put("name", JsonPrimitive(it)) }
            if (plan.clearStore) put("store", JsonNull)
            if (plan.clearPrice) put("price", JsonNull)
        }
        perform({ c.api.patch("api/shopping/${i.id}", body, ShoppingItemDto.serializer(), ifMatch = i.version) }) {
            message(R.string.shop_unlinked, entry.title)
        }
    }

    fun delete(i: ShoppingItemDto) {
        optimistic { list -> list.filter { it.id != i.id } }
        val job = perform({ c.api.call("DELETE", "api/shopping/${i.id}") })
        deletes[i.id] = job
        job.invokeOnCompletion { if (deletes[i.id] === job) deletes.remove(i.id) }
    }

    /** Undo a delete: once the delete has landed, re-create the item with its fields, offer link and tick. */
    fun restore(i: ShoppingItemDto) {
        optimistic { list -> if (list.any { it.id == i.id }) list else list + i }
        val pending = deletes.remove(i.id)
        perform({
            pending?.join()
            val body = buildJsonObject {
                i.productId?.let { put("product_id", JsonPrimitive(it)) }
                put("name", JsonPrimitive(i.name))
                put("quantity", JsonPrimitive(i.quantity))
                i.unit?.let { put("unit", JsonPrimitive(it)) }
                i.categoryId?.let { put("category_id", JsonPrimitive(it)) }
                i.note?.let { put("note", JsonPrimitive(it)) }
                i.store?.let { put("store", JsonPrimitive(it)) }
                i.icon?.let { put("icon", JsonPrimitive(it)) }
                if (!i.saleEnded) i.price?.let { put("price", JsonPrimitive(it)) }
            }
            c.api.post("api/shopping", body, ShoppingItemDto.serializer())
        }) { created ->
            if (i.offerId == null && !i.checked) return@perform
            // A product item merged into an open one for the same product: leave that one alone.
            if (i.productId != null && created.quantity != i.quantity) return@perform
            val patch = buildJsonObject {
                if (i.offerId != null) {
                    put("offer_id", JsonPrimitive(i.offerId))
                    // keep the item's own store and price, not the offer's
                    put("store", i.store?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("price", i.price?.takeIf { !i.saleEnded }?.let { JsonPrimitive(it) } ?: JsonNull)
                }
                if (i.checked) put("checked", JsonPrimitive(true))
            }
            val r = c.api.patch("api/shopping/${created.id}", patch, ShoppingItemDto.serializer(), ifMatch = created.version)
            // A vanished offer (404) just leaves the item unlinked, without an error; keep the tick.
            if (r is ApiResult.HttpError && r.code == 404 && i.checked) patchChecked(created.id, true)
        }
    }

    fun clearChecked() = act(null) { c.api.call("POST", "api/shopping/clear-checked") }

    /** Reset: every item off the list, checked or not. */
    fun clearAll() = act(null) { c.api.call("POST", "api/shopping/clear") }

    /** "Put the shopping away": ticked items linked to a product go into stock (offline queue), then off the list. */
    fun putAway(items: List<ShoppingItemDto>) {
        viewModelScope.launch(Dispatchers.IO) {
            var n = 0
            items.filter { it.checked && it.productId != null }.forEach { i ->
                if (c.scanRepository.enqueueOp("add", i.productId!!, i.quantity) != null) n++
            }
            c.requestSync()
            message(R.string.put_away_done, n.toString())
            clearChecked()
        }
    }
}

@Composable
fun ShoppingScreen(
    container: AppContainer,
    snackbar: SnackbarHostState,
    onBack: (() -> Unit)? = null,
    onOpenOffers: (() -> Unit)? = null,
) {
    val vm: ShoppingViewModel = viewModel(factory = viewModelFactory { initializer { ShoppingViewModel(container) } })
    val load by vm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val offersState by container.offersRepository.state.collectAsStateWithLifecycle()
    val settings by container.settings.flow.collectAsStateWithLifecycle(initialValue = null)
    CollectMessages(vm.messages, snackbar)
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val view = LocalView.current
    val lang = OfferLang.from(LocalConfiguration.current.locales[0])

    LaunchedEffect(Unit) {
        vm.refresh()
        container.offersRepository.refresh(force = false)
    }

    val s = settings ?: AppSettings()
    val groupBy = runCatching { GroupBy.valueOf(s.shoppingGroupBy) }.getOrDefault(GroupBy.Store)
    val sort = runCatching { SortBy.valueOf(s.shoppingSort) }.getOrDefault(SortBy.Aisle)
    val atStore = s.shoppingAtStore?.takeIf { it.isNotBlank() }
    fun setAtStore(store: String?) = scope.launch { container.settings.setShoppingAtStore(store) }

    var draft by rememberSaveable { mutableStateOf("") }
    var inputFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var viewingDeal by remember { mutableStateOf<Pair<String, Offer>?>(null) } // item id + its hinted offer
    var pickingStore by remember { mutableStateOf(false) }
    var confirmPutAway by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // Shared text and the "Add item" shortcut.
    LaunchedEffect(Unit) {
        ShoppingInbox.shared.collect { text ->
            if (text != null) {
                ShoppingInbox.shared.value = null
                vm.addLines(sharedLines(text))
            }
        }
    }
    LaunchedEffect(Unit) {
        ShoppingInbox.focusAdd.collect { wanted ->
            if (wanted) {
                ShoppingInbox.focusAdd.value = false
                delay(200)
                runCatching { focus.requestFocus() }
            }
        }
    }

    val data = (load as? Load.Ok)?.value
    val items = data?.items.orEmpty()
    val indexed = offersState.indexed
    val entries = remember(items, indexed, atStore) { enrichItems(items.map { it.toListItem() }, indexed, atStore) }
    val byId = remember(items) { items.associateBy { it.id } }
    val logos = remember(indexed) {
        val m = HashMap<String, String>()
        for (o in indexed) o.offer.logoUrl?.let { if (o.offer.storeName !in m) m[o.offer.storeName] = it }
        m
    }
    val offerStores = remember(indexed) { indexed.map { it.offer.storeName }.filter { it.isNotBlank() }.distinct().sorted() }
    val onList = remember(items, indexed) { offersOnList(items.map { it.toListItem() }, indexed) }
    val visible = entries.filter { atStore == null || it.store == null || it.store == atStore }
    val effectiveGroup = if (atStore != null && groupBy == GroupBy.Store) GroupBy.None else groupBy
    val groups = remember(visible, effectiveGroup, sort) { groupEntries(visible, effectiveGroup, sort) }
    val ticked = remember(entries, sort) { groupEntries(entries.filter { it.item.checked }, GroupBy.None, sort).flatMap { it.entries } }
    val openCount = visible.count { !it.item.checked }
    val (openSum, openEstimated) = remember(visible) { sumTotals(visible.filter { !it.item.checked }) }
    val hidden = if (atStore != null) entries.count { !it.item.checked && it.store != null && it.store != atStore } else 0
    val storeOptions = remember(offerStores, entries) {
        val counts = LinkedHashMap<String, Int>()
        for (name in offerStores) counts[name] = 0
        for (e in entries) e.store?.let { counts[it] = (counts[it] ?: 0) + if (e.item.checked) 0 else 1 }
        counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }
    }

    fun haptic(confirm: Boolean) {
        view.performHapticFeedback(
            if (confirm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK,
        )
    }

    fun toggle(e: Entry) {
        val dto = byId[e.item.id] ?: return
        haptic(!dto.checked)
        vm.toggle(dto)
    }

    fun remove(e: Entry) {
        val dto = byId[e.item.id] ?: return
        vm.delete(dto)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                resources.getString(R.string.shop_deleted, e.title),
                actionLabel = resources.getString(R.string.shop_undo),
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) vm.restore(dto)
        }
    }

    fun addPlain() {
        if (draft.isBlank()) return
        vm.addText(capitalize(draft))
        haptic(false)
        draft = ""
    }

    fun addOffer(o: Offer) {
        vm.addFromOffer(o)
        haptic(false)
        draft = ""
    }

    val subtitle = when {
        data == null -> null
        openCount > 0 -> stringResource(R.string.shop_left, openCount)
        else -> stringResource(R.string.ds_group_done)
    }?.let { if (atStore != null) stringResource(R.string.shop_subtitle_at, it, atStore) else it }

    CollapsingScaffold(
        title = stringResource(R.string.nav_shopping),
        subtitle = subtitle,
        onBack = onBack,
        actions = {
            if (onOpenOffers != null) {
                IconButton(onClick = onOpenOffers) {
                    Icon(Icons.Outlined.LocalOffer, contentDescription = stringResource(R.string.shop_open_offers))
                }
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(R.string.shop_sort))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Text(
                        stringResource(R.string.shop_sort),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    SortBy.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.text(lang)) },
                            leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = {
                                menu = false
                                scope.launch { container.settings.setShoppingSort(option.name) }
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.refresh)) },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                        onClick = {
                            menu = false
                            vm.pull()
                            scope.launch { container.offersRepository.refresh(force = true) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shopping_reset), color = MaterialTheme.colorScheme.error) },
                        enabled = items.isNotEmpty(),
                        leadingIcon = { Icon(Icons.Outlined.RestartAlt, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            confirmReset = true
                        },
                    )
                }
            }
        },
        bottomBar = {
            Column(Modifier.imePadding()) {
                AnimatedVisibility(
                    visible = inputFocused && draft.trim().length >= 2,
                    enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
                ) {
                    val query = draft.trim()
                    val found = remember(query, indexed, atStore) { searchOffers(indexed, query, atStore, 12) }
                    OfferSuggestions(query, found, atStore, onList, lang, onAddPlain = ::addPlain, onPick = ::addOffer)
                }
                AddBar(draft, { draft = it }, ::addPlain, focus) { inputFocused = it }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            LoadBox(load, onRetry = { vm.refresh(spinner = true) }) { d ->
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = {
                        vm.pull()
                        scope.launch { container.offersRepository.refresh(force = true) }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                        if (d.suggestions.isNotEmpty()) {
                            item(key = "suggestions") { LowStockChips(d.suggestions) { vm.addProduct(it) } }
                        }
                        if (d.items.isNotEmpty()) {
                            item(key = "controls") {
                                Controls(
                                    openSum = openSum,
                                    openEstimated = openEstimated,
                                    atStore = atStore,
                                    groupBy = effectiveGroup,
                                    lang = lang,
                                    hidden = hidden,
                                    onGroupBy = { g -> scope.launch { container.settings.setShoppingGroupBy(g.name) } },
                                    onPickStore = { pickingStore = true },
                                    onShowAll = { setAtStore(null) },
                                )
                            }
                        }
                        if (openCount == 0) {
                            item(key = "empty") {
                                if (d.items.isEmpty()) {
                                    EmptyState("🧺", stringResource(R.string.shop_empty_title), body = stringResource(R.string.shop_empty_body))
                                } else {
                                    EmptyState("🧺", stringResource(R.string.shop_nothing_title), body = stringResource(R.string.shop_nothing_body))
                                }
                            }
                        }
                        for (group in groups) {
                            val open = group.entries.filter { !it.item.checked }
                            if (open.isEmpty()) continue
                            stickyHeader(key = "h-${group.key}") { GroupHeader(group, effectiveGroup, atStore, logos, lang) }
                            items(open, key = { it.item.id }) { e ->
                                ItemRow(
                                    entry = e,
                                    dto = byId[e.item.id],
                                    showStore = effectiveGroup != GroupBy.Store,
                                    atStore = atStore,
                                    logos = logos,
                                    lang = lang,
                                    onToggle = { toggle(e) },
                                    onEdit = { editing = e.item.id },
                                    onDelete = { remove(e) },
                                    onShowDeal = { o -> viewingDeal = e.item.id to o },
                                    onQuantity = { q -> byId[e.item.id]?.let { vm.setQuantity(it, q) } },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                        if (ticked.isNotEmpty()) {
                            item(key = "basket") {
                                BasketHeader(
                                    count = ticked.size,
                                    canPutAway = ticked.any { byId[it.item.id]?.productId != null },
                                    onPutAway = { confirmPutAway = true },
                                    onClear = vm::clearChecked,
                                )
                            }
                            items(ticked, key = { it.item.id }) { e ->
                                ItemRow(
                                    entry = e,
                                    dto = byId[e.item.id],
                                    showStore = true,
                                    atStore = atStore,
                                    logos = logos,
                                    lang = lang,
                                    onToggle = { toggle(e) },
                                    onEdit = { editing = e.item.id },
                                    onDelete = { remove(e) },
                                    onShowDeal = {},
                                    onQuantity = {},
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val editEntry = editing?.let { id -> entries.firstOrNull { it.item.id == id } }
    val editDto = editing?.let { byId[it] }
    if (editEntry != null && editDto != null) {
        EditSheet(
            entry = editEntry,
            indexedStores = (offerStores + listOfNotNull(editEntry.store)).distinct(),
            matchesFor = { title, store ->
                val featured = editEntry.offer ?: editEntry.deal
                val found = searchOffers(indexed, title, store ?: atStore, 4)
                if (featured == null) found else (listOf(featured) + found.filter { it.key != featured.key }).take(4)
            },
            featured = editEntry.offer ?: editEntry.deal,
            lang = lang,
            onDismiss = { editing = null },
            onSave = { name, store, icon, price, saveNormal -> vm.update(editDto, editEntry.store, name, store, icon, price, saveNormal) },
            onUse = { o -> vm.useOffer(editDto, o) },
            onUnlink = if (isLinked(editEntry, editDto.priceIsSale)) ({ vm.unlinkOffer(editDto, editEntry) }) else null,
            pricePerPiece = pricedPerPiece(editDto.unit),
            onDelete = { remove(editEntry) },
        )
    } else if (editing != null && data != null) {
        // The item is gone (deleted here or elsewhere): close the sheet.
        LaunchedEffect(editing) { editing = null }
    }

    viewingDeal?.let { (id, offer) ->
        // The current item, so linking uses its latest version.
        val dto = byId[id]?.takeIf { !it.checked }
        if (dto != null) {
            DealSheet(
                offer = offer,
                logo = logos[offer.storeName],
                onDismiss = { viewingDeal = null },
                onBuy = { vm.useOffer(dto, offer) },
            )
        } else if (data != null) {
            // Gone or ticked meanwhile: close the sheet.
            LaunchedEffect(id) { viewingDeal = null }
        }
    }

    if (pickingStore) {
        StorePicker(
            current = atStore,
            options = storeOptions,
            logos = logos,
            onPick = { setAtStore(it); pickingStore = false },
            onDismiss = { pickingStore = false },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.shopping_reset)) },
            text = { Text(stringResource(R.string.shopping_reset_confirm, items.size.toString())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    vm.clearAll()
                }) { Text(stringResource(R.string.shopping_reset)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmPutAway) {
        val done = items.filter { it.checked }
        AlertDialog(
            onDismissRequest = { confirmPutAway = false },
            title = { Text(stringResource(R.string.put_away_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.put_away_hint))
                    done.forEach { i ->
                        Text(
                            "• ${QuantityMath.format(i.quantity)} ${unitLabel(i.unit)} × ${i.name}" +
                                if (i.productId == null) " (" + stringResource(R.string.not_linked) + ")" else "",
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmPutAway = false
                    vm.putAway(done)
                }) { Text(stringResource(R.string.put_away_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmPutAway = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun LowStockChips(suggestions: List<InventoryItemDto>, onAdd: (String) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(
            stringResource(R.string.shopping_suggestions),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(suggestions.take(12), key = { it.product.id }) { s ->
                AssistChip(
                    onClick = { onAdd(s.product.id) },
                    label = {
                        Text(
                            "${s.product.name} · ${QuantityMath.format(s.totalQuantity)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add), Modifier.size(18.dp)) },
                )
            }
        }
    }
}

@Composable
private fun Controls(
    openSum: Double,
    openEstimated: Boolean,
    atStore: String?,
    groupBy: GroupBy,
    lang: OfferLang,
    hidden: Int,
    onGroupBy: (GroupBy) -> Unit,
    onPickStore: () -> Unit,
    onShowAll: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
        if (openSum > 0) {
            Text(
                stringResource(R.string.shop_sum, (if (openEstimated) "~" else "") + formatKr(openSum)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        Surface(
            onClick = onPickStore,
            shape = RoundedCornerShape(PantryRadius.info),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.shop_shopping_at), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                Text(
                    atStore ?: stringResource(R.string.shop_all_stores),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Outlined.ExpandMore, null)
            }
        }
        if (hidden > 0) {
            TextButton(onClick = onShowAll, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.shop_hidden, hidden))
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }
        val options = GroupBy.entries.filter { !(atStore != null && it == GroupBy.Store) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, g ->
                SegmentedButton(
                    selected = groupBy == g,
                    onClick = { onGroupBy(g) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = groupBy == g) {
                            Icon(
                                when (g) {
                                    GroupBy.Store -> Icons.Outlined.Storefront
                                    GroupBy.Aisle -> Icons.Outlined.ViewAgenda
                                    GroupBy.None -> Icons.AutoMirrored.Outlined.ViewList
                                },
                                null,
                                Modifier.size(SegmentedButtonDefaults.IconSize),
                            )
                        }
                    },
                ) { Text(g.text(lang)) }
            }
        }
    }
}

@Composable
private fun GroupHeader(group: Group, groupBy: GroupBy, atStore: String?, logos: Map<String, String>, lang: OfferLang) {
    val total = if (group.sum > 0) "${if (group.estimated) "~" else ""}${formatKr(group.sum)} kr" else null
    val leading: (@Composable () -> Unit)? = when {
        groupBy == GroupBy.Store && !group.isAnyStore -> {
            { StoreBadge(group.key, Color(storeColor(group.key)), logo = logos[group.key], size = 24.dp) }
        }
        groupBy == GroupBy.None && atStore != null -> {
            { StoreBadge(atStore, Color(storeColor(atStore)), logo = logos[atStore], size = 24.dp) }
        }
        else -> null
    }
    val title = when (groupBy) {
        GroupBy.Aisle -> "${AISLE_BY_ID[group.key]?.emoji.orEmpty()}  ${group.title(groupBy, lang)}".trim()
        GroupBy.Store -> if (group.isAnyStore) "🛒  ${group.title(groupBy, lang)}" else group.title(groupBy, lang)
        GroupBy.None -> stringResource(R.string.shop_everything)
    }
    StickyGroupHeader(title = title, open = group.open, total = group.total, totalText = total, leading = leading)
}

@Composable
private fun BasketHeader(count: Int, canPutAway: Boolean, onPutAway: () -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)) {
        Text(
            stringResource(R.string.shop_basket, count),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canPutAway) {
                Button(onClick = onPutAway) {
                    Icon(Icons.Outlined.Inventory2, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.put_away, count.toString()))
                }
            }
            OutlinedButton(onClick = onClear) {
                Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.clear_checked))
            }
        }
    }
}

@Composable
private fun ItemRow(
    entry: Entry,
    dto: ShoppingItemDto?,
    showStore: Boolean,
    atStore: String?,
    logos: Map<String, String>,
    lang: OfferLang,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onShowDeal: (Offer) -> Unit,
    onQuantity: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val done = entry.item.checked
    SwipeRow(modifier = modifier, onSwipeRight = onToggle, onSwipeLeft = onDelete) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .clickable(onClick = onEdit)
                .heightIn(min = 64.dp)
                .padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TickCircle(done, onToggle)
            Spacer(Modifier.width(4.dp))
            ItemIcon(entry, done)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Supporting(entry, dto, showStore, atStore, logos, lang, onShowDeal = if (done) null else onShowDeal, onEditPrice = onEdit)
            }
            if (dto != null && !done) {
                QuantityStepper(dto, onQuantity)
            } else if (dto != null && dto.quantity != 1.0) {
                Text(
                    "${QuantityMath.format(dto.quantity)} ${unitLabel(dto.unit)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Supporting(
    entry: Entry,
    dto: ShoppingItemDto?,
    showStore: Boolean,
    atStore: String?,
    logos: Map<String, String>,
    lang: OfferLang,
    onShowDeal: ((Offer) -> Unit)?,
    onEditPrice: () -> Unit,
) {
    val store = entry.store.takeIf { showStore }
    val note = dto?.note?.takeIf { it.isNotBlank() }
    val deal = entry.deal
    if (store == null && entry.price == null && entry.estimate == null && entry.endedPrice == null && !entry.ended && !entry.endsSoon && deal == null && note == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) {
        val style = MaterialTheme.typography.bodySmall
        // Prices are per piece; the row shows what the whole line costs.
        val pieces = entry.item.pieces
        if (store != null) StoreBadge(store, Color(storeColor(store)), logo = logos[store], size = 16.dp)
        if (entry.price != null) {
            Row(Modifier.clickable(onClick = onEditPrice), verticalAlignment = Alignment.CenterVertically) {
                Text("${formatKr(entry.price * pieces)} kr", style = style, fontWeight = FontWeight.SemiBold)
                if (entry.verified) {
                    Icon(
                        Icons.Filled.Check, stringResource(R.string.shop_price_verified),
                        Modifier.padding(start = 2.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (entry.endedPrice != null) {
                // the item's set price, beaten by a current offer at its store
                val beatenDesc = stringResource(R.string.shop_set_price_beaten)
                Text(
                    "${formatKr(entry.endedPrice * pieces)} kr", style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    textDecoration = TextDecoration.LineThrough,
                    modifier = Modifier.semantics { contentDescription = beatenDesc },
                )
            }
        } else if (entry.estimate != null || entry.endedPrice != null) {
            if (entry.endedPrice != null) {
                val endedDesc = stringResource(R.string.shop_sale_expired)
                Text(
                    "${formatKr(entry.endedPrice * pieces)} kr", style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    textDecoration = TextDecoration.LineThrough,
                    modifier = Modifier.semantics { contentDescription = endedDesc },
                )
            }
            if (entry.estimate != null) Text(
                "~${formatKr(entry.estimate * pieces)} kr", style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.clickable(onClick = onEditPrice),
            )
        }
        val each = entry.price ?: entry.estimate
        if (each != null && pieces != 1.0) {
            Text("${QuantityMath.format(pieces)} × ${formatKr(each)} kr", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (entry.ended) {
            Text(stringResource(R.string.shop_offer_ended), style = style, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        } else if (entry.endsSoon) {
            Text(entry.validityLabel.text(lang), style = style, color = urgentColor(), fontWeight = FontWeight.SemiBold)
        }
        if (deal != null) {
            val label = if (atStore != null && deal.storeName == atStore) {
                stringResource(R.string.shop_deal_here, formatKr(deal.price))
            } else {
                stringResource(R.string.shop_deal_hint, deal.storeName, formatKr(deal.price))
            }
            Text(
                "💡 $label",
                style = style,
                color = dealColor(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(PantryRadius.pill))
                    .then(if (onShowDeal != null) Modifier.clickable { onShowDeal(deal) } else Modifier),
            )
        }
        if (note != null) Text(note, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuantityStepper(i: ShoppingItemDto, onQuantity: (Double) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { if (i.quantity > 1) onQuantity(QuantityMath.stepWhole(i.quantity, up = false)) },
            enabled = i.quantity > 1,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(36.dp),
        ) { Text("−", fontSize = 18.sp) }
        Text("${QuantityMath.format(i.quantity)} ${unitLabel(i.unit)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        TextButton(
            onClick = { onQuantity(QuantityMath.stepWhole(i.quantity, up = true)) },
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(36.dp),
        ) { Text("+", fontSize = 18.sp) }
    }
}

@Composable
private fun ItemIcon(entry: Entry, done: Boolean = false, size: Dp = 44.dp, iconOverride: String? = entry.item.icon) {
    val alpha = if (done) 0.5f else 1f
    val shape = RoundedCornerShape(PantryRadius.icon)
    val image = entry.offer?.imageUrl
    if (iconOverride == null && image != null) {
        OfferImage(image, Modifier.size(size).clip(shape).alpha(alpha), zoomable = true)
    } else {
        Box(
            Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest).alpha(alpha),
            contentAlignment = Alignment.Center,
        ) {
            Text(iconOverride ?: AISLE_BY_ID[entry.aisle]?.emoji ?: "🛍️", fontSize = (size.value * 0.48f).sp)
        }
    }
}

@Composable
private fun AddBar(value: String, onValueChange: (String) -> Unit, onSubmit: () -> Unit, focus: FocusRequester, onFocusChange: (Boolean) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            PillTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = stringResource(R.string.shop_add_placeholder),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { onFocusChange(it.isFocused) },
            )
            Spacer(Modifier.width(10.dp))
            FilledIconButton(onClick = onSubmit, enabled = value.isNotBlank(), modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add))
            }
        }
    }
}

@Composable
private fun OfferSuggestions(
    query: String,
    offers: List<Offer>,
    atStore: String?,
    onList: Set<String>,
    lang: OfferLang,
    onAddPlain: () -> Unit,
    onPick: (Offer) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(PantryRadius.sheet),
    ) {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            item(key = "plain") {
                ListItem(
                    modifier = Modifier.clickable(onClick = onAddPlain),
                    leadingContent = {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(PantryRadius.icon)).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
                    },
                    headlineContent = { Text(stringResource(R.string.shop_add_plain, capitalize(query)), fontWeight = FontWeight.Medium) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                HorizontalDivider()
            }
            if (offers.isEmpty()) {
                item(key = "none") {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Search, null) },
                        headlineContent = { Text(stringResource(R.string.shop_no_offers, query), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            } else {
                item(key = "label") {
                    Text(
                        if (atStore != null) stringResource(R.string.shop_on_offer_first, atStore) else stringResource(R.string.shop_on_offer),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
                    )
                }
                items(offers, key = { it.key }) { o ->
                    val v = o.validity()
                    ListItem(
                        modifier = Modifier.clickable { onPick(o) },
                        leadingContent = { OfferImage(o.imageUrl, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)), zoomable = true) },
                        headlineContent = { Text(o.productName, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) },
                        supportingContent = {
                            Text(
                                listOfNotNull(o.storeName, o.quantity?.takeIf { it != "1 pcs" }, v.label.text(lang).ifEmpty { null }).joinToString(" · "),
                                color = if (v.tone == Tone.Urgent) urgentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End) {
                                if (o.price != null) Text("${formatKr(o.price)} kr", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                if (o.id in onList) Text(stringResource(R.string.shop_on_list), style = MaterialTheme.typography.labelSmall, color = dealColor())
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun StorePicker(
    current: String?,
    options: List<Pair<String, Int>>,
    logos: Map<String, String>,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Text(
            stringResource(R.string.shop_shopping_at),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "*all") {
                ListItem(
                    modifier = Modifier.clickable { onPick(null) },
                    leadingContent = { Icon(Icons.Outlined.Storefront, null) },
                    headlineContent = { Text(stringResource(R.string.shop_all_stores)) },
                    trailingContent = { if (current == null) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            items(options, key = { it.first }) { (name, count) ->
                ListItem(
                    modifier = Modifier.clickable { onPick(name) },
                    leadingContent = { StoreBadge(name, Color(storeColor(name)), logo = logos[name], size = 28.dp, showName = false) },
                    headlineContent = { Text(name) },
                    supportingContent = if (count > 0) ({ Text(stringResource(R.string.shop_on_list_count, count)) }) else null,
                    trailingContent = { if (current == name) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun EditSheet(
    entry: Entry,
    indexedStores: List<String>,
    matchesFor: (title: String, store: String?) -> List<Offer>,
    featured: Offer?,
    lang: OfferLang,
    onDismiss: () -> Unit,
    onSave: (name: String, store: String?, icon: String?, price: Double?, saveAsNormal: Boolean) -> Unit,
    onUse: (Offer) -> Unit,
    /** null = the item is not linked to an offer */
    onUnlink: (() -> Unit)?,
    pricePerPiece: Boolean,
    onDelete: () -> Unit,
) {
    var title by remember(entry.item.id) { mutableStateOf(entry.title) }
    var store by remember(entry.item.id) { mutableStateOf(entry.store ?: "") }
    var icon by remember(entry.item.id) { mutableStateOf(entry.item.icon ?: "") }
    val initialPriceText = remember(entry.item.id) { entry.item.price?.takeIf { !entry.item.saleEnded }?.let { plainPrice(it) } ?: "" }
    var priceText by remember(entry.item.id) { mutableStateOf(initialPriceText) }
    var saveNormal by remember(entry.item.id) { mutableStateOf(false) }
    // Untouched text keeps the exact stored price (no re-parse, no rounding, no needless PATCH).
    val priceValue = if (priceText == initialPriceText) entry.item.price.takeIf { !entry.item.saleEnded } else parsePrice(priceText)
    val matches = remember(entry.title, store, featured) { matchesFor(entry.title, store.ifEmpty { null }) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    fun close() {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    fun save() {
        onSave(capitalize(title), store.ifEmpty { null }, icon.ifEmpty { null }, priceValue, saveNormal && priceValue != null)
        close()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "name") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ItemIcon(entry, size = 56.dp, iconOverride = icon.ifEmpty { null })
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(R.string.shop_name)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (onUnlink != null) {
                item(key = "linked") {
                    Surface(shape = RoundedCornerShape(PantryRadius.info), color = MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.shop_linked_to), style = MaterialTheme.typography.labelLarge)
                                Text(
                                    listOfNotNull(entry.offer?.productName, entry.offer?.storeName ?: entry.store).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { onUnlink(); close() }) { Text(stringResource(R.string.shop_unlink)) }
                        }
                    }
                }
            }
            item(key = "price") {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it.filter { c -> c.isDigit() || c == ',' || c == '.' } },
                    label = { Text(stringResource(if (pricePerPiece) R.string.shop_price_each else R.string.shop_price)) },
                    placeholder = {
                        (entry.price ?: entry.estimate)?.let { Text("${if (entry.price == null) "~" else ""}${formatKr(it)}") }
                    },
                    suffix = { Text("kr") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = priceValue != null) { saveNormal = !saveNormal },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = saveNormal && priceValue != null, onCheckedChange = { saveNormal = it }, enabled = priceValue != null)
                    Text(stringResource(R.string.shop_save_normal_price))
                }
            }
            item(key = "store") {
                SectionLabel(stringResource(R.string.shop_store))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = store.isEmpty(), onClick = { store = "" }, label = { Text("🛒 " + stringResource(R.string.shop_all_stores)) })
                    for (name in indexedStores) {
                        FilterChip(
                            selected = store == name,
                            onClick = { store = name },
                            label = { Text(name) },
                            leadingIcon = if (store == name) ({ Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                        )
                    }
                }
            }
            item(key = "icon") {
                SectionLabel(stringResource(R.string.shop_icon))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconCell(selected = icon.isEmpty(), onClick = { icon = "" }) {
                        Text(stringResource(R.string.shop_icon_auto), style = MaterialTheme.typography.labelSmall)
                    }
                    for (choice in ICONS) {
                        IconCell(selected = icon == choice.emoji, onClick = { icon = choice.emoji }) { Text(choice.emoji, fontSize = 20.sp) }
                    }
                }
            }
            if (matches.isNotEmpty()) {
                item(key = "offers") {
                    SectionLabel(stringResource(R.string.shop_offers_now))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (o in matches) {
                            val linked = entry.offer?.id == o.id
                            Surface(
                                shape = RoundedCornerShape(PantryRadius.info),
                                color = if (featured != null && o.key == featured.key) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OfferImage(o.imageUrl, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)), zoomable = true)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(o.productName, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            listOfNotNull(o.storeName, o.price?.let { "${formatKr(it)} kr" }, o.validity().label.text(lang).ifEmpty { null }).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (linked) {
                                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.shop_on_list), tint = MaterialTheme.colorScheme.primary)
                                    } else {
                                        FilledTonalButton(onClick = {
                                            onUse(o)
                                            close()
                                        }) { Text(stringResource(R.string.shop_use)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { onDelete(); close() }, modifier = Modifier.height(52.dp)) {
                        Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.delete))
                    }
                    Button(onClick = { save() }, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
}
