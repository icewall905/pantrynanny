package dk.pantrynanny.app.ui.offers

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.AppSettings
import dk.pantrynanny.app.data.OffersRepository
import dk.pantrynanny.app.data.isUnconfigured
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.domain.offers.CheaperElsewhere
import dk.pantrynanny.app.domain.offers.Deal
import dk.pantrynanny.app.domain.offers.IndexedOffer
import dk.pantrynanny.app.domain.offers.ListItem
import dk.pantrynanny.app.domain.offers.Monitor
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.ProductAction
import dk.pantrynanny.app.domain.offers.SameProductIndex
import dk.pantrynanny.app.domain.offers.offersOnList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Snackbar message; [undo] adds an "Fortryd" action. */
class OffersMessage(@StringRes val res: Int, val arg: String? = null, val undo: (() -> Unit)? = null)

class OffersViewModel(private val c: AppContainer) : ViewModel() {
    val repo: OffersRepository = c.offersRepository

    /** Offer prefs (anti-inflammatory / non-food toggles, stores, recent searches) live in settings. */
    val settings: StateFlow<AppSettings> = c.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** Open + checked shopping-list rows (for "on the list" marks). */
    var listItems by mutableStateOf<List<ListItem>>(emptyList())
        private set

    /** Optimistic on-list overrides by offer id until the server answers. */
    var pendingList by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set

    /** Offer key → a cheaper offer for the same product at another store. */
    var cheaper by mutableStateOf<Map<String, CheaperElsewhere>>(emptyMap())
        private set

    var deals by mutableStateOf<List<Deal>>(emptyList())
        private set
    var monitors by mutableStateOf<List<Monitor>>(emptyList())
        private set
    var dealsLoading by mutableStateOf(false)
        private set
    var dealsLoaded by mutableStateOf(false)
        private set
    var dealsUnconfigured by mutableStateOf(false)
        private set
    var dealsError by mutableStateOf<String?>(null)
        private set

    private val _messages = MutableSharedFlow<OffersMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<OffersMessage> = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            repo.state.map { it.offers }.distinctUntilChanged().collectLatest { offers ->
                cheaper = withContext(Dispatchers.Default) {
                    val index = SameProductIndex(offers)
                    offers.mapNotNull { o -> index.cheaperElsewhere(o)?.let { o.key to it } }.toMap()
                }
            }
        }
        viewModelScope.launch {
            // Offline start: the shopping tab's cached list (no offer links, but name + store still match).
            if (listItems.isEmpty()) {
                c.shoppingRepository.cached()?.let { cached ->
                    if (listItems.isEmpty()) listItems = cached.map { ListItem(id = it.id, name = it.name, store = it.store, checked = it.checked) }
                }
            }
        }
        refreshAll()
    }

    fun refreshAll(force: Boolean = false) {
        viewModelScope.launch { repo.refresh(force) }
        refreshList()
        refreshDeals()
    }

    fun refreshList() {
        viewModelScope.launch {
            val r = repo.shoppingItems()
            if (r is ApiResult.Ok) listItems = r.value.map { it.toListItem() }
        }
    }

    fun refreshDeals() {
        viewModelScope.launch {
            dealsLoading = true
            val d = async { repo.deals() }
            val m = async { repo.monitors() }
            val dr = d.await()
            val mr = m.await()
            if (dr is ApiResult.Ok) deals = dr.value
            if (mr is ApiResult.Ok) monitors = mr.value
            dealsUnconfigured = dr.isUnconfigured() || mr.isUnconfigured()
            dealsError = when {
                dealsUnconfigured -> null
                dr is ApiResult.HttpError -> dr.detail ?: "HTTP ${dr.code}"
                dr is ApiResult.NetworkError -> dr.cause.message ?: "offline"
                else -> null
            }
            dealsLoading = false
            dealsLoaded = true
        }
    }

    fun cheaperFor(offer: Offer): CheaperElsewhere? = cheaper[offer.key]

    // --- Shopping list ----------------------------------------------------------------------

    /** Ids of offers on the open list, before optimistic overrides. */
    fun onListIds(indexed: List<IndexedOffer>): Set<String> = offersOnList(listItems, indexed)

    fun isOnList(offer: Offer, onList: Set<String>): Boolean = pendingList[offer.id] ?: (offer.id in onList)

    /** Latest request token per offer id; only the latest tap may clear its optimistic mark. */
    private val listTokens = HashMap<String, Int>()
    private var listSeq = 0

    /** Keeps add/remove requests in tap order, so the server ends up in the last tapped state. */
    private val listMutex = Mutex()

    /** Only offers from browse have a PantryNanny id the server can add (deal passthroughs don't). */
    fun canList(offer: Offer): Boolean = offer.id.isNotEmpty() && repo.state.value.offers.any { it.id == offer.id }

    /** Adds or removes in one tap; the mark flips at once and rolls back if the server refuses. */
    fun toggleList(offer: Offer, currentlyOnList: Boolean) {
        if (!canList(offer)) return
        val add = !currentlyOnList
        val token = ++listSeq
        listTokens[offer.id] = token
        pendingList = pendingList + (offer.id to add)
        viewModelScope.launch {
            val r: ApiResult<*> = listMutex.withLock { if (add) repo.addToList(offer) else repo.removeFromList(offer) }
            val latest = listTokens[offer.id] == token
            if (r is ApiResult.Ok) {
                if (latest) {
                    val fresh = repo.shoppingItems()
                    if (fresh is ApiResult.Ok) listItems = fresh.value.map { it.toListItem() }
                }
                if (listTokens[offer.id] == token) {
                    listTokens.remove(offer.id)
                    pendingList = pendingList - offer.id
                }
                if (latest) {
                    _messages.tryEmit(
                        OffersMessage(if (add) R.string.offers_added_to_list else R.string.offers_removed_from_list, offer.productName) {
                            toggleList(offer, add)
                        },
                    )
                }
            } else {
                if (latest) {
                    listTokens.remove(offer.id)
                    pendingList = pendingList - offer.id
                }
                _messages.tryEmit(failure(r))
            }
        }
    }

    // --- Favourites / hidden -----------------------------------------------------------------

    fun toggleFavourite(offer: Offer, isFav: Boolean) {
        viewModelScope.launch {
            val on = !isFav
            if (repo.setAction(offer.productName, offer.storeName, ProductAction.ACTION_FAVORITE, on)) {
                _messages.tryEmit(
                    OffersMessage(if (on) R.string.offers_saved else R.string.offers_unsaved, offer.productName) { toggleFavourite(offer, on) },
                )
            } else {
                _messages.tryEmit(OffersMessage(R.string.offers_save_failed))
            }
        }
    }

    /** Unfavourite from the "not on offer this week" list (no offer at hand). */
    fun removeFavourite(action: ProductAction) {
        viewModelScope.launch {
            if (repo.setAction(action.productName, action.storeName, ProductAction.ACTION_FAVORITE, false)) {
                _messages.tryEmit(OffersMessage(R.string.offers_unsaved, action.productName) {
                    viewModelScope.launch { repo.setAction(action.productName, action.storeName, ProductAction.ACTION_FAVORITE, true) }
                })
            } else {
                _messages.tryEmit(OffersMessage(R.string.offers_save_failed))
            }
        }
    }

    fun toggleHidden(offer: Offer, hidden: Boolean) {
        viewModelScope.launch {
            val on = !hidden
            if (repo.setAction(offer.productName, offer.storeName, ProductAction.ACTION_BLACKLIST, on)) {
                _messages.tryEmit(
                    OffersMessage(if (on) R.string.offers_hidden else R.string.offers_unhidden, offer.productName) { toggleHidden(offer, on) },
                )
            } else {
                _messages.tryEmit(OffersMessage(R.string.offers_save_failed))
            }
        }
    }

    // --- Monitors ----------------------------------------------------------------------------

    fun setMonitorEnabled(monitor: Monitor, enabled: Boolean) {
        val before = monitors
        monitors = monitors.map { if (it.id == monitor.id) it.copy(enabled = enabled) else it }
        viewModelScope.launch {
            val r = repo.setMonitor(monitor.id, enabled)
            if (r is ApiResult.Ok) {
                refreshDeals()
            } else {
                monitors = before
                _messages.tryEmit(failure(r))
            }
        }
    }

    // --- Settings ----------------------------------------------------------------------------

    fun setAntiInflam(on: Boolean) {
        viewModelScope.launch {
            c.settings.setOffersAntiInflammatory(on)
            if (on) c.settings.setOffersNonFood(false)
        }
    }

    fun setNonFood(on: Boolean) {
        viewModelScope.launch {
            c.settings.setOffersNonFood(on)
            if (on) c.settings.setOffersAntiInflammatory(false)
        }
    }

    fun setStores(stores: Set<String>) {
        viewModelScope.launch { c.settings.setOffersSelectedStores(stores) }
    }

    fun rememberSearch(query: String) {
        if (query.trim().length < 2) return
        viewModelScope.launch { c.settings.addOffersRecentSearch(query.trim()) }
    }

    fun forgetSearches() {
        viewModelScope.launch { c.settings.setOffersRecentSearches(emptyList()) }
    }

    private fun failure(r: ApiResult<*>): OffersMessage = when (r) {
        is ApiResult.NetworkError -> OffersMessage(R.string.edit_offline)
        is ApiResult.HttpError -> OffersMessage(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
        is ApiResult.Ok -> OffersMessage(R.string.edit_failed, "")
    }
}
