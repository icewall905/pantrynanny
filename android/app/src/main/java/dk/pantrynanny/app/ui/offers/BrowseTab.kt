@file:OptIn(ExperimentalMaterial3Api::class)

package dk.pantrynanny.app.ui.offers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.OffersState
import dk.pantrynanny.app.domain.offers.AISLE_BY_ID
import dk.pantrynanny.app.domain.offers.ALL_AISLES
import dk.pantrynanny.app.domain.offers.ANTI_INFLAM_BY_ID
import dk.pantrynanny.app.domain.offers.ANTI_INFLAM_GROUPS
import dk.pantrynanny.app.domain.offers.DateFilter
import dk.pantrynanny.app.domain.offers.IndexedOffer
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.POPULAR_SEARCHES
import dk.pantrynanny.app.domain.offers.antiInflamExcluded
import dk.pantrynanny.app.domain.offers.buildVocabulary
import dk.pantrynanny.app.domain.offers.name
import dk.pantrynanny.app.domain.offers.text
import dk.pantrynanny.app.domain.offers.tokenize
import dk.pantrynanny.app.ui.PantryRadius
import dk.pantrynanny.app.ui.design.EmptyState
import dk.pantrynanny.app.ui.design.PillTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the cards need to know about each offer, computed once per screen. */
class OfferMarks(
    val onList: Set<String>,
    val favourites: Set<String>,
    val hidden: Set<String>,
    val logos: Map<String, String>,
)

@Composable
fun BrowseTab(
    vm: OffersViewModel,
    state: OffersState,
    marks: OfferMarks,
    onOpen: (Offer) -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val lang = offerLang()

    var query by rememberSaveable { mutableStateOf("") }
    var aisle by rememberSaveable { mutableStateOf<String?>(null) }
    var quick by rememberSaveable { mutableStateOf(setOf<QuickFilter>()) }
    var sort by rememberSaveable { mutableStateOf(OfferSort.Smart) }
    var date by rememberSaveable { mutableStateOf(DateFilter.Any) }
    var aiGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val antiInflam = settings.offersAntiInflammatory
    val nonFood = settings.offersNonFood
    val stores = settings.offersSelectedStores

    // Debounce typing a little so the grid doesn't re-sort on every key.
    var debounced by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) delay(150)
        debounced = query
    }

    val filters = BrowseFilters(debounced.trim(), stores, aisle, quick, sort, date, antiInflam, aiGroup.takeIf { antiInflam }, nonFood)
    val cheaper = vm.cheaper
    val results by produceState<List<IndexedOffer>?>(null, state.indexed, filters, marks.hidden, marks.favourites, cheaper) {
        value = withContext(Dispatchers.Default) {
            filterOffers(state.indexed, filters, marks.hidden, marks.favourites, hasCheaper = { cheaper.containsKey(it.key) })
        }
    }
    val vocabulary = remember(state.indexed) { buildVocabulary(state.indexed) }
    val storeNames = remember(state.indexed) { storeNames(state.indexed) }
    val aiCount = remember(state.indexed) { state.indexed.count { it.antiInflam != null } }
    val aisleCountMap by produceState(emptyMap<String, Int>(), state.indexed, marks.hidden) {
        value = withContext(Dispatchers.Default) { aisleCounts(state.indexed, marks.hidden) }
    }
    val antiCounts by produceState(emptyMap<String, Int>(), state.indexed, marks.hidden) {
        value = withContext(Dispatchers.Default) { antiInflamCounts(state.indexed, marks.hidden) }
    }
    val age = remember(state.fetchedAt, state.freshness) {
        dk.pantrynanny.app.domain.offers.relativeAge(state.fetchedAt ?: state.freshness.values.maxOrNull())
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(filters) { gridState.scrollToItem(0) }

    fun clearFilters() {
        query = ""; aisle = null; aiGroup = null; quick = emptySet(); date = DateFilter.Any; sort = OfferSort.Smart
        vm.setStores(emptySet())
    }

    Column(Modifier.fillMaxSize()) {
        val n = if (antiInflam) aiCount else state.offers.size
        PillTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = when {
                n == 0 -> stringResource(R.string.offers_search_hint_empty)
                antiInflam -> stringResource(R.string.offers_search_hint_anti, n)
                else -> stringResource(R.string.offers_search_hint, n)
            },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                vm.rememberSearch(query)
                focusManager.clearFocus()
            }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).onFocusChanged { searchFocused = it.isFocused },
        )
        Spacer(Modifier.height(8.dp))
        FilterRow(
            storeNames = storeNames,
            stores = stores, onStores = vm::setStores,
            quick = quick, onQuick = { quick = it },
            sort = sort, onSort = { sort = it },
            date = date, onDate = { date = it },
            aisle = aisle, onClearAisle = { aisle = null },
            antiInflam = antiInflam, onAntiInflam = { on -> vm.setAntiInflam(on); if (!on) aiGroup = null },
            nonFood = nonFood, onNonFood = { on -> vm.setNonFood(on); if (on) aiGroup = null },
            aiGroup = filters.aiGroup, onClearAiGroup = { aiGroup = null },
        )
        SuggestionRow(
            visible = searchFocused,
            query = query,
            recent = settings.offersRecentSearches,
            vocabulary = vocabulary,
            onPick = {
                query = it
                vm.rememberSearch(it)
                focusManager.clearFocus()
            },
            onForget = vm::forgetSearches,
        )

        PullToRefreshBox(
            isRefreshing = state.loading && state.offers.isNotEmpty(),
            onRefresh = { vm.refreshAll(force = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            val list = results
            when {
                state.offers.isEmpty() && state.unconfigured -> ScrollableEmpty {
                    EmptyState(
                        emoji = "🏷️",
                        title = stringResource(R.string.offers_unconfigured_title),
                        body = stringResource(R.string.offers_unconfigured_body),
                    )
                }
                state.offers.isEmpty() && state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.offers.isEmpty() && state.error != null -> ScrollableEmpty {
                    EmptyState(
                        emoji = "📡",
                        title = stringResource(R.string.offers_error_title),
                        body = state.error,
                        action = { AssistChip(onClick = { vm.refreshAll(force = true) }, label = { Text(stringResource(R.string.retry)) }) },
                    )
                }
                state.offers.isEmpty() -> ScrollableEmpty {
                    EmptyState(
                        emoji = "🏷️",
                        title = stringResource(R.string.offers_empty_title),
                        body = stringResource(R.string.offers_empty_body),
                    )
                }
                else -> LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(164.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (filters.browsing && antiInflam) {
                        header { AntiInflamIntro() }
                        val counts = antiCounts
                        val groups = ANTI_INFLAM_GROUPS.filter { (counts[it.id] ?: 0) > 0 }
                        if (groups.isNotEmpty()) {
                            header { SectionTitle(stringResource(R.string.offers_categories)) }
                            header {
                                TileRow(groups.map { Tile(it.id, it.emoji, it.name(lang), counts[it.id] ?: 0, null) }) { aiGroup = it }
                            }
                        }
                        header { SectionTitle(stringResource(R.string.offers_newest_anti)) }
                    } else if (filters.browsing) {
                        header {
                            Text(
                                listOfNotNull(
                                    stringResource(R.string.offers_summary, state.offers.size, storeNames.size),
                                    age?.let { stringResource(R.string.offers_updated, it.text(lang)) },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        val counts = aisleCountMap
                        val aisles = ALL_AISLES.filter { (counts[it.id] ?: 0) > 0 }
                        if (aisles.isNotEmpty()) {
                            header { SectionTitle(stringResource(R.string.offers_aisles)) }
                            header {
                                TileRow(aisles.map { Tile(it.id, it.emoji, it.name(lang), counts[it.id] ?: 0, Color(it.color)) }) { aisle = it }
                            }
                        }
                        header { SectionTitle(stringResource(R.string.offers_newest)) }
                    } else {
                        header {
                            val size = list?.size ?: 0
                            val where = filters.aiGroup?.let { ANTI_INFLAM_BY_ID[it]?.name(lang) } ?: aisle?.let { AISLE_BY_ID[it]?.name(lang) }
                            Text(
                                if (where != null) stringResource(R.string.offers_results_in, size, where) else stringResource(R.string.offers_results, size),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        if (list != null && list.isEmpty()) {
                            header {
                                EmptyState(
                                    emoji = if (antiInflam) "🌿" else if (nonFood) "🧽" else "🔍",
                                    title = stringResource(R.string.offers_nothing_found),
                                    body = stringResource(
                                        when {
                                            antiInflam -> R.string.offers_nothing_found_anti
                                            nonFood -> R.string.offers_nothing_found_nonfood
                                            else -> R.string.offers_nothing_found_body
                                        },
                                    ),
                                    action = { AssistChip(onClick = ::clearFilters, label = { Text(stringResource(R.string.offers_clear_filters)) }) },
                                )
                            }
                        }
                    }
                    items(list.orEmpty(), key = { it.offer.key }) { o ->
                        val onList = vm.isOnList(o.offer, marks.onList)
                        OfferCard(
                            offer = o.offer,
                            onList = onList,
                            favourite = isFavourite(o.offer, marks.favourites),
                            cheaper = cheaper[o.offer.key],
                            logo = marks.logos[o.offer.storeName],
                            onOpen = { onOpen(o.offer) },
                            onToggleList = { vm.toggleList(o.offer, onList) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

/** Empty states must scroll so pull-to-refresh still works. */
@Composable
internal fun ScrollableEmpty(content: @Composable () -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) { item { content() } }
}

internal fun LazyGridScope.header(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 4.dp, top = 12.dp),
    )
}

private class Tile(val id: String, val emoji: String, val label: String, val count: Int, val color: Color?)

@Composable
private fun TileRow(tiles: List<Tile>, onPick: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
        items(tiles, key = { it.id }) { t ->
            Surface(
                onClick = { onPick(t.id) },
                shape = RoundedCornerShape(PantryRadius.card),
                color = t.color?.copy(alpha = 0.18f) ?: MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.width(112.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(t.emoji, fontSize = 28.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(t.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2)
                    Text("${t.count}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AntiInflamIntro() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val lang = offerLang()
    Surface(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(PantryRadius.card),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.offers_anti_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.offers_anti_body), style = MaterialTheme.typography.bodySmall)
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text(antiInflamExcluded(lang), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(
                    stringResource(R.string.offers_anti_more),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun sortLabel(s: OfferSort): String = stringResource(
    when (s) {
        OfferSort.Smart -> R.string.offers_sort_smart
        OfferSort.Unit -> R.string.offers_sort_unit
        OfferSort.Price -> R.string.offers_sort_price
        OfferSort.Ending -> R.string.offers_sort_ending
        OfferSort.Start -> R.string.offers_sort_start
        OfferSort.Newest -> R.string.offers_sort_newest
        OfferSort.Name -> R.string.offers_sort_name
    },
)

@Composable
private fun quickLabel(q: QuickFilter): String = stringResource(
    when (q) {
        QuickFilter.New -> R.string.offers_quick_new
        QuickFilter.Ending -> R.string.offers_quick_ending
        QuickFilter.Upcoming -> R.string.offers_quick_upcoming
        QuickFilter.Favourites -> R.string.offers_quick_favourites
        QuickFilter.Cheaper -> R.string.offers_quick_cheaper
    },
)

@Composable
private fun CheckIcon() = Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize))

@Composable
private fun FilterRow(
    storeNames: List<String>,
    stores: Set<String>, onStores: (Set<String>) -> Unit,
    quick: Set<QuickFilter>, onQuick: (Set<QuickFilter>) -> Unit,
    sort: OfferSort, onSort: (OfferSort) -> Unit,
    date: DateFilter, onDate: (DateFilter) -> Unit,
    aisle: String?, onClearAisle: () -> Unit,
    antiInflam: Boolean, onAntiInflam: (Boolean) -> Unit,
    nonFood: Boolean, onNonFood: (Boolean) -> Unit,
    aiGroup: String?, onClearAiGroup: () -> Unit,
) {
    val lang = offerLang()
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.padding(bottom = 6.dp),
    ) {
        item(key = "anti") {
            FilterChip(
                selected = antiInflam,
                onClick = { onAntiInflam(!antiInflam) },
                label = { Text(stringResource(R.string.offers_filter_anti)) },
                leadingIcon = if (antiInflam) ({ CheckIcon() }) else null,
            )
        }
        item(key = "nonfood") {
            FilterChip(
                selected = nonFood,
                onClick = { onNonFood(!nonFood) },
                label = { Text(stringResource(R.string.offers_filter_nonfood)) },
                leadingIcon = if (nonFood) ({ CheckIcon() }) else null,
            )
        }
        if (aiGroup != null) {
            item(key = "ai-group") {
                val g = ANTI_INFLAM_BY_ID[aiGroup]
                InputChip(
                    selected = true,
                    onClick = onClearAiGroup,
                    label = { Text("${g?.emoji.orEmpty()} ${g?.name(lang).orEmpty()}") },
                    trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.ds_clear), Modifier.size(InputChipDefaults.IconSize)) },
                )
            }
        }
        if (aisle != null) {
            item(key = "aisle") {
                val a = AISLE_BY_ID[aisle]
                InputChip(
                    selected = true,
                    onClick = onClearAisle,
                    label = { Text("${a?.emoji.orEmpty()} ${a?.name(lang).orEmpty()}") },
                    trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.ds_clear), Modifier.size(InputChipDefaults.IconSize)) },
                )
            }
        }
        if (storeNames.isNotEmpty()) {
            item(key = "stores") {
                var open by remember { mutableStateOf(false) }
                Box {
                    FilterChip(
                        selected = stores.isNotEmpty(),
                        onClick = { open = true },
                        label = {
                            Text(
                                when (stores.size) {
                                    0 -> stringResource(R.string.offers_filter_stores)
                                    1 -> stores.first()
                                    else -> stringResource(R.string.offers_filter_stores_n, stores.size)
                                },
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.Storefront, null, Modifier.size(FilterChipDefaults.IconSize)) },
                        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.offers_all_stores)) },
                            leadingIcon = { if (stores.isEmpty()) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = { onStores(emptySet()); open = false },
                        )
                        HorizontalDivider()
                        storeNames.forEach { s ->
                            val on = s in stores
                            DropdownMenuItem(
                                text = { OfferStoreBadge(s, null, size = 18.dp) },
                                leadingIcon = { Checkbox(checked = on, onCheckedChange = null) },
                                onClick = { onStores(if (on) stores - s else stores + s) },
                            )
                        }
                    }
                }
            }
        }
        item(key = "sort") {
            var open by remember { mutableStateOf(false) }
            Box {
                FilterChip(
                    selected = sort != OfferSort.Smart,
                    onClick = { open = true },
                    label = { Text(sortLabel(sort)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(FilterChipDefaults.IconSize)) },
                    trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    OfferSort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(sortLabel(s)) },
                            leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = { onSort(s); open = false },
                        )
                    }
                }
            }
        }
        item(key = "date") {
            var open by remember { mutableStateOf(false) }
            Box {
                FilterChip(
                    selected = date != DateFilter.Any,
                    onClick = { open = true },
                    label = { Text(date.text(lang)) },
                    leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(FilterChipDefaults.IconSize)) },
                    trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DateFilter.entries.forEach { d ->
                        DropdownMenuItem(
                            text = { Text(d.text(lang)) },
                            leadingIcon = { if (d == date) Icon(Icons.Filled.Check, null) else Spacer(Modifier.size(24.dp)) },
                            onClick = { onDate(d); open = false },
                        )
                    }
                }
            }
        }
        items(QuickFilter.entries, key = { "q-${it.name}" }) { q ->
            val on = q in quick
            FilterChip(
                selected = on,
                onClick = { onQuick(if (on) quick - q else quick + q) },
                label = { Text(quickLabel(q)) },
                leadingIcon = if (on) ({ CheckIcon() }) else null,
            )
        }
    }
}

@Composable
private fun SuggestionRow(
    visible: Boolean,
    query: String,
    recent: List<String>,
    vocabulary: List<Pair<String, Int>>,
    onPick: (String) -> Unit,
    onForget: () -> Unit,
) {
    if (!visible) return
    val last = tokenize(query).lastOrNull()
    val suggestions: List<Pair<String, Boolean>> = when {
        query.isBlank() -> recent.map { it to true } +
            POPULAR_SEARCHES.filter { p -> recent.none { it.equals(p, true) } }.map { it to false }
        last != null && last.length >= 2 -> vocabulary.asSequence().filter { it.first.startsWith(last) && it.first != last }.take(10)
            .map { (w, _) -> (query.trim().dropLast(last.length) + w).trim() to false }.toList()
        else -> emptyList()
    }
    if (suggestions.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
            modifier = Modifier.weight(1f).padding(bottom = 6.dp),
        ) {
            items(suggestions, key = { it.first + it.second }) { (text, isRecent) ->
                SuggestionChip(
                    onClick = { onPick(text) },
                    label = { Text(text) },
                    icon = { Icon(if (isRecent) Icons.Outlined.History else Icons.AutoMirrored.Outlined.TrendingUp, null, Modifier.size(16.dp)) },
                )
            }
        }
        if (query.isBlank() && recent.isNotEmpty()) {
            TextButton(onClick = onForget) { Text(stringResource(R.string.offers_clear_recent)) }
        }
    }
}
