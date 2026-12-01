package dk.pantrynanny.app.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import dk.pantrynanny.app.data.EditResult
import dk.pantrynanny.app.data.local.BatchEntity
import dk.pantrynanny.app.data.local.CategoryEntity
import dk.pantrynanny.app.domain.InvCategory
import dk.pantrynanny.app.domain.InvItem
import dk.pantrynanny.app.domain.InvLocation
import dk.pantrynanny.app.domain.InvSection
import dk.pantrynanny.app.domain.InventorySort
import dk.pantrynanny.app.domain.InventorySorter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.local.LocationEntity
import dk.pantrynanny.app.data.local.ProductWithQty
import dk.pantrynanny.app.domain.QuantityMath
import dk.pantrynanny.app.ui.design.CollapsingScaffold
import dk.pantrynanny.app.ui.design.EmptyState
import dk.pantrynanny.app.ui.design.PillTextField
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class InventoryUiState(
    val query: String = "",
    val unknownOnly: Boolean = false,
    val locationId: String? = null,
    val locations: List<LocationEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val sort: InventorySort = InventorySort.STORAGE,
    val hiddenCategoryIds: Set<String> = emptySet(),
    val hiddenCount: Int = 0,
    val sections: List<InvSection> = emptyList(),
    val byId: Map<String, ProductWithQty> = emptyMap(),
) {
    val isEmpty: Boolean get() = sections.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class InventoryViewModel(private val c: AppContainer) : ViewModel() {
    /** What is in the search box: Compose state, so the field updates in the same frame as the key press. */
    var queryText by mutableStateOf("")
        private set
    private val query = MutableStateFlow("")
    private val unknownOnly = MutableStateFlow(false)
    private val locationId = MutableStateFlow<String?>(null)

    private val _events = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val events: SharedFlow<UiMessage> = _events.asSharedFlow()

    // the list (a DB query) only follows once typing pauses
    private val filters = combine(query.debounce { if (it.isEmpty()) 0L else 250L }, unknownOnly, locationId) { q, u, l -> Triple(q, u, l) }

    private val items = filters.flatMapLatest { (q, u, l) ->
        c.db.productDao().observeProducts(q.trim().lowercase(), if (u) 1 else 0, l)
    }

    private val refs = combine(
        c.db.locationDao().observeAll(), c.db.categoryDao().observeAll(), c.db.batchDao().observeAll(),
    ) { l, cat, b -> Triple(l, cat, b) }

    private val prefs = c.settings.flow
        .map { InventorySort.fromKey(it.inventorySort) to it.hiddenCategoryIds }
        .distinctUntilChanged()

    val state: StateFlow<InventoryUiState> = combine(filters, refs, items, prefs) { (q, u, l), (locations, categories, batches), all, (sort, hidden) ->
        // "På lager" hides empty products unless the user is searching.
        val shown = if (u || q.isNotBlank()) all else all.filter { it.displayQuantity > QuantityMath.EPSILON }
        val byProduct = batches.groupBy { it.productId }
        val inv = shown.map { toInvItem(it, byProduct[it.product.id].orEmpty()) }
        val searching = q.isNotBlank()
        val visible = InventorySorter.filterHidden(inv, hidden, searching)
        val sections = InventorySorter.sort(
            visible, sort,
            locations.map { InvLocation(it.id, it.name, it.sortOrder) },
            categories.map { InvCategory(it.id, it.name, it.sortOrder) },
        )
        InventoryUiState(
            query = q, unknownOnly = u, locationId = l, locations = locations, categories = categories,
            sort = sort, hiddenCategoryIds = hidden,
            hiddenCount = if (searching) 0 else InventorySorter.hiddenCount(inv, hidden),
            sections = sections, byId = shown.associateBy { it.product.id },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InventoryUiState())

    private fun toInvItem(p: ProductWithQty, batches: List<BatchEntity>): InvItem {
        val byLoc = batches.groupBy { it.locationId }.mapValues { (_, v) -> v.sumOf { it.quantity } }
        val loc = byLoc.maxByOrNull { it.value }?.key ?: p.product.defaultLocationId
        return InvItem(
            id = p.product.id, name = p.product.name, categoryId = p.product.categoryId, locationId = loc,
            earliestExpiry = batches.mapNotNull { it.expiresAt }.minOrNull(),
            quantity = p.displayQuantity, minStock = p.product.minStock,
        )
    }

    fun setQuery(q: String) {
        queryText = q
        query.value = q
    }

    fun setUnknownOnly(on: Boolean) {
        unknownOnly.value = on
    }

    fun setLocation(id: String?) {
        locationId.value = if (locationId.value == id) null else id
    }

    fun setSort(sort: InventorySort) {
        viewModelScope.launch { c.settings.setInventorySort(sort.key) }
    }

    fun setHidden(hide: Boolean, id: String) {
        viewModelScope.launch { c.settings.updateHiddenCategoryIds { if (hide) it + id else it - id } }
    }

    fun setHidden(ids: Set<String>) {
        viewModelScope.launch { c.settings.setHiddenCategoryIds(ids) }
    }

    /** "Tag ud…": a remove op in the offline queue, like the product screen. */
    fun takeOut(productId: String, qty: Double) {
        if (qty <= 0) return
        viewModelScope.launch(Dispatchers.IO) {
            c.scanRepository.enqueueOp("remove", productId, qty)
            _events.tryEmit(UiMessage(R.string.change_queued))
            c.requestSync()
        }
    }

    /** Edit sheet: product fields (online PATCH), then the count (queued adjust) unless the stock was converted. */
    fun saveEdit(item: ProductWithQty, v: ProductEditValues, convertStock: Boolean, onDone: () -> Unit) {
        viewModelScope.launch {
            val r = saveProductEdit(c, item.product, v, convertStock)
            when (r) {
                EditResult.Saved, EditResult.NothingChanged -> {
                    if (v.count != null && !convertStock) {
                        withContext(Dispatchers.IO) {
                            // Delta against the quantity now, not when the sheet opened.
                            val now = c.db.productDao().getWithQty(item.product.id)?.displayQuantity ?: item.displayQuantity
                            QuantityMath.countAdjustDelta("", v.count, now)?.let {
                                c.scanRepository.enqueueOp("adjust", item.product.id, it)
                            }
                        }
                        c.requestSync()
                    }
                    if (r == EditResult.Saved) _events.tryEmit(UiMessage(R.string.edit_saved))
                    onDone()
                }
                EditResult.Conflict -> _events.tryEmit(UiMessage(R.string.edit_conflict))
                EditResult.Offline -> _events.tryEmit(UiMessage(R.string.edit_offline))
                is EditResult.Failed -> _events.tryEmit(UiMessage(R.string.edit_failed, r.message))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(container: AppContainer, onOpenProduct: (String) -> Unit, startUnknown: Boolean = false) {
    val vm: InventoryViewModel = viewModel(factory = viewModelFactory { initializer { InventoryViewModel(container) } })
    val ui by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(startUnknown) { if (startUnknown) vm.setUnknownOnly(true) }
    var manualOpen by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var hideSheet by remember { mutableStateOf(false) }
    var editId by remember { mutableStateOf<String?>(null) }
    var takeId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.events.collect { Toast.makeText(context, it.resolve(context), Toast.LENGTH_SHORT).show() }
    }
    if (manualOpen) {
        ManualAddDialog(container, onDismiss = { manualOpen = false }, onDone = { name ->
            manualOpen = false
            Toast.makeText(context, resources.getString(R.string.manual_added, name), Toast.LENGTH_SHORT).show()
        })
    }

    CollapsingScaffold(
        title = stringResource(R.string.nav_inventory),
        actions = {
            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(R.string.inv_sort))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    for (s in InventorySort.entries) {
                        DropdownMenuItem(
                            text = { Text(stringResource(sortLabel(s))) },
                            leadingIcon = { if (s == ui.sort) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = { sortMenu = false; vm.setSort(s) },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.inv_hide_categories)) },
                        onClick = { sortMenu = false; hideSheet = true },
                    )
                }
            }
            IconButton(onClick = { manualOpen = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.manual_add_title))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PillTextField(
                value = vm.queryText,
                onValueChange = vm::setQuery,
                placeholder = stringResource(R.string.search_hint),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                item(key = "stock") {
                    FilterChip(
                        selected = !ui.unknownOnly,
                        onClick = { vm.setUnknownOnly(false) },
                        label = { Text(stringResource(R.string.tab_in_stock)) },
                    )
                }
                item(key = "unknown") {
                    FilterChip(
                        selected = ui.unknownOnly,
                        onClick = { vm.setUnknownOnly(true) },
                        label = { Text(stringResource(R.string.tab_unknown)) },
                    )
                }
                if (ui.hiddenCount > 0 && !ui.unknownOnly) {
                    item(key = "hidden") {
                        AssistChip(
                            onClick = { vm.setHidden(emptySet()) },
                            label = { Text(stringResource(R.string.inv_hidden_chip, ui.hiddenCount)) },
                        )
                    }
                }
                if (!ui.unknownOnly) {
                    items(ui.locations, key = { it.id }) { loc ->
                        FilterChip(
                            selected = ui.locationId == loc.id,
                            onClick = { vm.setLocation(loc.id) },
                            label = { Text(loc.name) },
                        )
                    }
                }
            }
            if (ui.isEmpty) {
                EmptyState(
                    emoji = if (ui.unknownOnly) "🏷️" else "🥫",
                    title = stringResource(if (ui.unknownOnly) R.string.empty_unknown else R.string.empty_inventory),
                )
            }
            val spicesTitle = stringResource(R.string.inv_spices)
            val noneTitle = stringResource(if (ui.sort == InventorySort.CATEGORY) R.string.inv_no_category else R.string.inv_no_location)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (section in ui.sections) {
                    val title = if (section.spices) spicesTitle else section.title?.ifEmpty { noneTitle }
                    if (title != null) {
                        item(key = "h:" + section.key) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                            )
                        }
                    }
                    items(section.items, key = { it.id }) { inv ->
                        val item = ui.byId[inv.id] ?: return@items
                        ProductRow(
                            item,
                            onClick = { onOpenProduct(item.product.id) },
                            onEdit = { editId = item.product.id },
                            onTakeOut = { takeId = item.product.id },
                        )
                    }
                }
            }
        }
    }

    editId?.let { id ->
        val item = ui.byId[id]
        if (item == null) {
            LaunchedEffect(id) { editId = null }
        } else {
            ModalBottomSheet(onDismissRequest = { editId = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                    ProductEditForm(
                        key = item.product.id + ":" + item.product.version,
                        item = item,
                        categories = ui.categories,
                        locations = ui.locations,
                        showCount = true,
                        onCancel = { editId = null },
                        onSave = { values, convert -> vm.saveEdit(item, values, convert) { editId = null } },
                    )
                }
            }
        }
    }
    takeId?.let { id ->
        QuantityDialog(
            title = stringResource(R.string.action_take_out),
            initial = "1",
            confirm = stringResource(R.string.action_take_out),
            onDismiss = { takeId = null },
            onConfirm = { q -> takeId = null; vm.takeOut(id, q) },
        )
    }
    if (hideSheet) {
        ModalBottomSheet(onDismissRequest = { hideSheet = false }) {
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                item(key = "t") {
                    Text(
                        stringResource(R.string.inv_hide_categories), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                items(ui.categories, key = { it.id }) { cat ->
                    val shown = cat.id !in ui.hiddenCategoryIds
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { vm.setHidden(shown, cat.id) }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = shown,
                            onCheckedChange = { vm.setHidden(!it, cat.id) },
                        )
                        Text(cat.name)
                    }
                }
                item(key = "done") {
                    TextButton(onClick = { hideSheet = false }, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(stringResource(R.string.inv_done))
                    }
                }
            }
        }
    }
}

private fun sortLabel(s: InventorySort): Int = when (s) {
    InventorySort.STORAGE -> R.string.inv_sort_storage
    InventorySort.CATEGORY -> R.string.inv_sort_category
    InventorySort.NAME -> R.string.inv_sort_name
    InventorySort.EXPIRY -> R.string.inv_sort_expiry
    InventorySort.LOW -> R.string.inv_sort_low
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProductRow(item: ProductWithQty, onClick: () -> Unit, onEdit: () -> Unit, onTakeOut: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val p = item.product
    val low = QuantityMath.isLowStock(item.displayQuantity, p.minStock)
    Surface(
        shape = RoundedCornerShape(PantryRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { menu = true }),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ProductImage(p.imageUrl, null, Modifier.size(52.dp).clip(RoundedCornerShape(PantryRadius.icon)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                p.brand?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (p.status != "known" || low) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (p.status != "known") Pill(stringResource(R.string.status_unknown_badge), WarnColor)
                        if (low) Pill(stringResource(R.string.low_stock), WarnColor)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.quantity_with_unit, QuantityMath.format(maxOf(item.displayQuantity, 0.0)), unitLabel(p.stockUnit)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.inv_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.inv_edit)) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.inv_take_out)) }, onClick = { menu = false; onTakeOut() })
                }
            }
        }
    }
}
