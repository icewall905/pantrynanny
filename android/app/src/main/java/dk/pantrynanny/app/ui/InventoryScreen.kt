package dk.pantrynanny.app.ui

import android.widget.Toast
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
    val items: List<ProductWithQty> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class InventoryViewModel(private val c: AppContainer) : ViewModel() {
    /** What is in the search box: Compose state, so the field updates in the same frame as the key press. */
    var queryText by mutableStateOf("")
        private set
    private val query = MutableStateFlow("")
    private val unknownOnly = MutableStateFlow(false)
    private val locationId = MutableStateFlow<String?>(null)

    // the list (a DB query) only follows once typing pauses
    private val filters = combine(query.debounce { if (it.isEmpty()) 0L else 250L }, unknownOnly, locationId) { q, u, l -> Triple(q, u, l) }

    private val items = filters.flatMapLatest { (q, u, l) ->
        c.db.productDao().observeProducts(q.trim().lowercase(), if (u) 1 else 0, l)
    }

    val state: StateFlow<InventoryUiState> = combine(
        filters, c.db.locationDao().observeAll(), items,
    ) { (q, u, l), locations, all ->
        // "På lager" hides empty products unless the user is searching.
        val shown = if (u || q.isNotBlank()) all else all.filter { it.displayQuantity > QuantityMath.EPSILON }
        InventoryUiState(q, u, l, locations, shown)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InventoryUiState())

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
}

@Composable
fun InventoryScreen(container: AppContainer, onOpenProduct: (String) -> Unit, startUnknown: Boolean = false) {
    val vm: InventoryViewModel = viewModel(factory = viewModelFactory { initializer { InventoryViewModel(container) } })
    val ui by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(startUnknown) { if (startUnknown) vm.setUnknownOnly(true) }
    var manualOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalResources.current
    if (manualOpen) {
        ManualAddDialog(container, onDismiss = { manualOpen = false }, onDone = { name ->
            manualOpen = false
            Toast.makeText(context, resources.getString(R.string.manual_added, name), Toast.LENGTH_SHORT).show()
        })
    }

    CollapsingScaffold(
        title = stringResource(R.string.nav_inventory),
        actions = {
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
            if (ui.items.isEmpty()) {
                EmptyState(
                    emoji = if (ui.unknownOnly) "🏷️" else "🥫",
                    title = stringResource(if (ui.unknownOnly) R.string.empty_unknown else R.string.empty_inventory),
                )
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ui.items, key = { it.product.id }) { item ->
                    ProductRow(item, onClick = { onOpenProduct(item.product.id) })
                }
            }
        }
    }
}

@Composable
private fun ProductRow(item: ProductWithQty, onClick: () -> Unit) {
    val p = item.product
    val low = QuantityMath.isLowStock(item.displayQuantity, p.minStock)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PantryRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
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
        }
    }
}
