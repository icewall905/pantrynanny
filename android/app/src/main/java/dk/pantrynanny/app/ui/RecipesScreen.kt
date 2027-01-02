package dk.pantrynanny.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.content.Context
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.RecipeSuggestCache
import dk.pantrynanny.app.data.remote.AppJson
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.data.remote.AvailabilityDto
import dk.pantrynanny.app.data.remote.Conditional
import dk.pantrynanny.app.data.remote.IngredientDto
import dk.pantrynanny.app.data.remote.MealDto
import dk.pantrynanny.app.data.remote.RecipeDraftDto
import dk.pantrynanny.app.data.remote.RecipeDto
import dk.pantrynanny.app.data.remote.RecipeSummaryDto
import dk.pantrynanny.app.data.remote.ShoppingFromDto
import dk.pantrynanny.app.domain.QuantityMath
import dk.pantrynanny.app.domain.RecipeFilter
import dk.pantrynanny.app.ui.design.CollapsingScaffold
import dk.pantrynanny.app.ui.design.EmptyState
import dk.pantrynanny.app.ui.design.PillTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.io.IOException

/** "Opskrifter | Madplan": the two halves of the food tab. */
@Composable
fun FoodTabs(onRecipes: Boolean, onSelectRecipes: () -> Unit, onSelectPlan: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = onRecipes, onClick = onSelectRecipes, label = { Text(stringResource(R.string.nav_recipes)) })
        FilterChip(selected = !onRecipes, onClick = onSelectPlan, label = { Text(stringResource(R.string.nav_plan)) })
    }
}

/** Cookable recipes (all of them, ranked) plus, while searching, other saved recipes that match. */
data class RecipesData(val cookable: List<RecipeSummaryDto>, val others: List<RecipeSummaryDto> = emptyList())

class RecipesViewModel(c: AppContainer) : RemoteVm<RecipesData>(c) {
    var maxMinutes: Int? = null
        private set

    /** What is in the search box: Compose state, so fast typing never loses a letter. */
    var queryText by mutableStateOf("")
        private set

    /** The search the list uses: follows [queryText] once typing pauses. */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Fetches in flight; [updating] is true while any of them runs (the shown list may be cached). */
    private val inFlight = MutableStateFlow(0)
    val updating: StateFlow<Boolean> = inFlight.map { it > 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val cache = c.recipeSuggestCache
    private val listSer = ListSerializer(RecipeSummaryDto.serializer())
    private var searchJob: Job? = null
    private var cacheJob: Job? = null
    private var shown = false

    /** Cache key of the list last shown from the server, so an older disk copy never replaces it. */
    @Volatile private var serverKey: String? = null

    /** The cookable list filters live on the phone; other saved recipes come from the server. */
    fun setQuery(q: String) {
        queryText = q
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (q.isNotBlank()) delay(300)
            val wasBlank = _query.value.isBlank()
            _query.value = q
            if (!(q.isBlank() && wasBlank)) refresh()
        }
    }

    private fun suggestQuery(): Map<String, String> =
        mapOf("show_all" to "true") + (maxMinutes?.let { mapOf("max_minutes" to it.toString()) } ?: emptyMap())

    private fun decode(body: String): List<RecipeSummaryDto>? =
        try { AppJson.decodeFromString(listSer, body) } catch (_: IllegalArgumentException) { null }

    /** Revalidates the cached list with If-None-Match; keeps the cached one on 304 or when offline. */
    private suspend fun cookable(params: Map<String, String>): ApiResult<List<RecipeSummaryDto>> {
        val key = RecipeSuggestCache.key(params)
        val gen = cache.generation
        val entry = withContext(Dispatchers.IO) { cache.read(key) }
        val old = entry?.let { decode(it.body) }
        return when (val r = c.api.getConditional("api/recipes/suggest", params, entry?.etag?.takeIf { old != null })) {
            is ApiResult.Ok -> when (val v = r.value) {
                Conditional.NotModified -> old?.let { ApiResult.Ok(it) }
                    ?: c.api.get("api/recipes/suggest", listSer, params)
                is Conditional.Fresh -> {
                    val list = decode(v.body) ?: return ApiResult.NetworkError(IOException("Unexpected server response"))
                    withContext(Dispatchers.IO) { cache.write(key, RecipeSuggestCache.Entry(v.etag, v.body), gen) }
                    ApiResult.Ok(list)
                }
            }
            is ApiResult.NetworkError -> old?.let { ApiResult.Ok(it) } ?: r
            is ApiResult.HttpError -> r
        }
    }

    private suspend fun load(params: Map<String, String>, q: String): ApiResult<RecipesData> {
        val cookable = when (val r = cookable(params)) {
            is ApiResult.Ok -> r.value
            is ApiResult.HttpError -> return r
            is ApiResult.NetworkError -> return r
        }
        if (q.isEmpty()) return ApiResult.Ok(RecipesData(cookable))
        val ids = cookable.mapTo(HashSet()) { it.recipe.id }
        val others = (c.api.get("api/recipes", listSer, mapOf("q" to q)) as? ApiResult.Ok)?.value
            ?.filter { it.recipe.id !in ids }.orEmpty()
        return ApiResult.Ok(RecipesData(cookable, others))
    }

    /** Overlapping refreshes (filter, search, actions) can finish out of order: each returns data for the filters current when it ends. */
    override suspend fun fetch(): ApiResult<RecipesData> {
        inFlight.update { it + 1 }
        try {
            val (params, r) = latest({ suggestQuery() to _query.value.trim() }) { (p, q) -> load(p, q) }
            if (r is ApiResult.Ok) serverKey = RecipeSuggestCache.key(params.first)
            return r
        } finally {
            inFlight.update { it - 1 }
        }
    }

    /** Show the cached list for the current filters at once (if any), then revalidate. */
    private fun showCachedThenRefresh() {
        cacheJob?.cancel()
        inFlight.update { it + 1 }
        cacheJob = viewModelScope.launch {
            try {
                val key = RecipeSuggestCache.key(suggestQuery())
                val list = withContext(Dispatchers.IO) { cache.read(key)?.let { decode(it.body) } }
                if (list != null && key == RecipeSuggestCache.key(suggestQuery()) && serverKey != key) {
                    showData(RecipesData(list, (state.value as? Load.Ok)?.value?.others.orEmpty()))
                    refresh()
                } else if (list != null) {
                    refresh()
                } else {
                    refresh(spinner = true)
                }
            } finally {
                inFlight.update { it - 1 }
            }
        }
    }

    fun setMax(m: Int?) {
        maxMinutes = m
        serverKey = null
        showCachedThenRefresh()
    }

    /** Put [r] on the meal plan and, with [shop], its missing ingredients on the shopping list. */
    fun plan(r: RecipeDto, day: String, slot: String, shop: Boolean) {
        viewModelScope.launch {
            val meal = buildJsonObject {
                put("day", JsonPrimitive(day))
                put("slot", JsonPrimitive(slot))
                put("recipe_id", JsonPrimitive(r.id))
                put("servings", JsonPrimitive(r.servings))
            }
            when (val planned = c.api.post("api/meal-plan", meal, MealDto.serializer())) {
                is ApiResult.Ok -> Unit
                is ApiResult.NetworkError -> return@launch message(R.string.edit_offline)
                is ApiResult.HttpError -> return@launch message(R.string.edit_failed, planned.detail ?: "HTTP ${planned.code}")
            }
            if (!shop) return@launch message(R.string.planned)
            val body = buildJsonObject { put("servings", JsonPrimitive(r.servings)) }
            val shopped = c.api.post("api/recipes/${r.id}/shopping", body, ShoppingFromDto.serializer())
            when {
                shopped !is ApiResult.Ok -> message(R.string.planned_not_shopped)
                shopped.value.added.isEmpty() -> message(R.string.planned_nothing_to_buy)
                else -> message(R.string.planned_and_shopped, shopped.value.added.size.toString())
            }
        }
    }

    /** The screen came (back) into view; the first time, init is already loading. */
    fun onShown() {
        if (shown) refresh() else shown = true
    }

    init {
        showCachedThenRefresh()
    }
}

/**
 * Runs [load] for the current [params] and repeats while they changed during the call, so a slow
 * response for old filters is never returned as the answer. Returns the params used with the result.
 */
internal suspend fun <P, R> latest(params: () -> P, load: suspend (P) -> R): Pair<P, R> {
    while (true) {
        val p = params()
        val r = load(p)
        if (p == params()) return p to r
    }
}

private fun RecipeSummaryDto.searchFields(): List<String> =
    listOfNotNull(recipe.title, recipe.description, recipe.sourceName) + recipe.tags + recipe.categories +
        recipe.ingredients.map { it.name.ifBlank { it.raw } } + availability.usesExpiring

/** "What can we cook?": saved recipes ranked by what is at home. */
@Composable
fun RecipesScreen(
    container: AppContainer,
    snackbar: SnackbarHostState,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onPlan: () -> Unit,
) {
    val vm: RecipesViewModel = viewModel(factory = viewModelFactory { initializer { RecipesViewModel(container) } })
    val load by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val updating by vm.updating.collectAsStateWithLifecycle()
    CollectMessages(vm.messages, snackbar)
    LaunchedEffect(Unit) { vm.onShown() }
    var planning by remember { mutableStateOf<RecipeSummaryDto?>(null) }
    planning?.let { s ->
        PlanDialog(
            onDismiss = { planning = null },
            onSave = { day, slot, shop ->
                planning = null
                vm.plan(s.recipe, day, slot, shop)
            },
            askShopping = s,
        )
    }
    CollapsingScaffold(
        title = stringResource(R.string.tab_food),
        subtitle = stringResource(R.string.recipes_subtitle),
        actions = {
            IconButton(onClick = onNew) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.recipe_new)) }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            FoodTabs(onRecipes = true, onSelectRecipes = {}, onSelectPlan = onPlan)
            PillTextField(
                value = vm.queryText,
                onValueChange = vm::setQuery,
                placeholder = stringResource(R.string.recipes_search_hint),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf<Int?>(null, 30, 60).forEach { m ->
                    FilterChip(
                        selected = vm.maxMinutes == m,
                        onClick = { vm.setMax(m) },
                        label = { Text(if (m == null) stringResource(R.string.any_time) else stringResource(R.string.max_minutes, m.toString())) },
                    )
                }
                Spacer(Modifier.weight(1f))
                if (updating && load is Load.Ok) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.recipes_updating),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            LoadBox(load, onRetry = { vm.refresh(spinner = true) }) { data ->
                val categories = remember(data) {
                    (data.cookable + data.others).flatMap { it.recipe.categories }
                        .distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
                }
                var picked by rememberSaveable { mutableStateOf<String?>(null) }
                // remembered on this device: a standing diet choice, not a one-off filter
                val prefs = LocalContext.current.getSharedPreferences("recipes", Context.MODE_PRIVATE)
                var antiInfl by remember { mutableStateOf(prefs.getBoolean("anti_inflammatory", false)) }
                var highProt by remember { mutableStateOf(prefs.getBoolean("high_protein", false)) }
                val cat = picked?.takeIf { p -> categories.any { it.equals(p, ignoreCase = true) } }
                fun keep(s: RecipeSummaryDto) =
                    (cat == null || s.recipe.categories.any { it.equals(cat, ignoreCase = true) }) &&
                        (!antiInfl || RecipeFilter.isAntiInflammatory(
                            s.recipe.tags, s.recipe.ingredients.map { it.name.ifBlank { it.raw } }, s.recipe.title,
                        )) &&
                        (!highProt || RecipeFilter.isHighProtein(s.recipe.tags)) &&
                        RecipeFilter.matches(query, s.searchFields())
                val shown = remember(data, query, cat, antiInfl, highProt) { data.cookable.filter(::keep) }
                val others = remember(data, query, cat, antiInfl, highProt) { data.others.filter(::keep) }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "anti") {
                        FilterChip(
                            selected = antiInfl,
                            onClick = {
                                antiInfl = !antiInfl
                                prefs.edit().putBoolean("anti_inflammatory", antiInfl).apply()
                            },
                            label = { Text(stringResource(R.string.anti_inflammatory)) },
                        )
                    }
                    item(key = "protein") {
                        FilterChip(
                            selected = highProt,
                            onClick = {
                                highProt = !highProt
                                prefs.edit().putBoolean("high_protein", highProt).apply()
                            },
                            label = { Text(stringResource(R.string.high_protein)) },
                        )
                    }
                    if (categories.isNotEmpty()) {
                        item {
                            FilterChip(selected = cat == null, onClick = { picked = null }, label = { Text(stringResource(R.string.all_categories)) })
                        }
                        items(categories, key = { "c$it" }) { c ->
                            FilterChip(
                                selected = cat.equals(c, ignoreCase = true),
                                onClick = { picked = if (cat.equals(c, ignoreCase = true)) null else c },
                                label = { Text(c) },
                            )
                        }
                    }
                }
                // Saveable and keyed on the filters only: a refresh on coming back keeps the page.
                var page by rememberSaveable(query, cat, antiInfl, highProt, vm.maxMinutes) { mutableStateOf(0) }
                val pages = RecipeFilter.pageCount(shown.size)
                if (page > pages - 1) page = pages - 1
                val listState = rememberLazyListState()
                val scope = rememberCoroutineScope()
                fun goTo(p: Int) {
                    page = p
                    scope.launch { listState.scrollToItem(0) }
                }
                if (shown.isEmpty() && others.isEmpty()) {
                    EmptyState(
                        emoji = "🍳",
                        title = if (query.isNotBlank()) stringResource(R.string.recipes_search_empty, query.trim())
                        else stringResource(R.string.recipes_empty),
                    )
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(RecipeFilter.page(shown, page), key = { it.recipe.id }) { s ->
                        RecipeCard(s, onClick = { onOpen(s.recipe.id) }, onPlan = { planning = s })
                    }
                    if (shown.isNotEmpty()) {
                        item(key = "pager") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { goTo(page - 1) }, enabled = page > 0) { Text(stringResource(R.string.page_prev)) }
                                Text(
                                    stringResource(R.string.page_of, (page + 1).toString(), pages.toString(), shown.size.toString()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                )
                                TextButton(onClick = { goTo(page + 1) }, enabled = page < pages - 1) { Text(stringResource(R.string.page_next)) }
                            }
                        }
                    }
                    if (others.isNotEmpty()) {
                        item(key = "others") {
                            Text(
                                stringResource(R.string.recipes_other_matches),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                            )
                        }
                        items(others, key = { "o" + it.recipe.id }) { s ->
                            RecipeCard(s, onClick = { onOpen(s.recipe.id) }, onPlan = { planning = s })
                        }
                    }
                }
            }
        }
    }
}

/** LifeHub-style card: photo on top (20 dp corners), title, availability pill, time and servings. */
@Composable
private fun RecipeCard(s: RecipeSummaryDto, onClick: () -> Unit, onPlan: () -> Unit) {
    val a = s.availability
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PantryRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            if (s.recipe.imageUrl != null) {
                ProductImage(
                    s.recipe.imageUrl, null,
                    Modifier.fillMaxWidth().height(160.dp)
                        .clip(RoundedCornerShape(topStart = PantryRadius.card, topEnd = PantryRadius.card)),
                )
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        s.recipe.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    if (a.missing == 0 && a.swaps > 0) Pill(stringResource(R.string.ready_swaps, a.swaps.toString()), AddColor)
                    else if (a.missing == 0) Pill(stringResource(R.string.all_home), AddColor)
                    else Pill(stringResource(R.string.missing_n, a.missing.toString()), WarnColor)
                }
                val meta = listOfNotNull(
                    s.recipe.totalMinutes.takeIf { it > 0 }?.let { "⏱ " + stringResource(R.string.minutes, it.toString()) },
                    "🍽 " + stringResource(R.string.servings, s.recipe.servings.toString()),
                ) + s.recipe.categories.take(2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    OutlinedButton(onClick = onPlan) { Text(stringResource(R.string.plan)) }
                }
                LinearProgressIndicator(
                    progress = { a.coverage.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    drawStopIndicator = {},
                    gapSize = 0.dp,
                )
                if (a.usesExpiring.isNotEmpty()) {
                    Text(stringResource(R.string.uses_up, a.usesExpiring.joinToString(", ")), color = WarnColor, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ---- detail ------------------------------------------------------------------------------------

data class RecipeData(val recipe: RecipeDto, val availability: AvailabilityDto)

class RecipeDetailViewModel(c: AppContainer, private val id: String, initialServings: Int?) : RemoteVm<RecipeData>(c) {
    var servings: Int? = initialServings
        private set

    /** Op ids of the last "cook", for undo. */
    private val _cooked = MutableStateFlow<List<String>>(emptyList())
    val cooked: StateFlow<List<String>> = _cooked.asStateFlow()

    override suspend fun fetch(): ApiResult<RecipeData> {
        val r = when (val x = c.api.get("api/recipes/$id", RecipeDto.serializer())) {
            is ApiResult.Ok -> x.value
            is ApiResult.HttpError -> return x
            is ApiResult.NetworkError -> return x
        }
        val q = (servings ?: r.servings).toString()
        return when (val a = c.api.get("api/recipes/$id/availability", AvailabilityDto.serializer(), mapOf("servings" to q))) {
            is ApiResult.Ok -> ApiResult.Ok(RecipeData(r, a.value))
            is ApiResult.HttpError -> a
            is ApiResult.NetworkError -> a
        }
    }

    init {
        refresh()
    }

    fun setServings(n: Int) {
        if (n < 1) return
        servings = n
        refresh()
    }

    fun shopMissing() {
        viewModelScope.launch {
            val body = buildJsonObject { servings?.let { put("servings", JsonPrimitive(it)) } }
            when (val r = c.api.post("api/recipes/$id/shopping", body, ShoppingFromDto.serializer())) {
                is ApiResult.Ok -> message(
                    if (r.value.added.isEmpty()) R.string.nothing_to_buy else R.string.added_n_to_shopping,
                    r.value.added.size.toString(),
                )
                is ApiResult.NetworkError -> message(R.string.edit_offline)
                is ApiResult.HttpError -> message(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
            }
        }
    }

    fun plan(day: String, slot: String) = act(R.string.planned) {
        c.api.post(
            "api/meal-plan",
            buildJsonObject {
                put("day", JsonPrimitive(day))
                put("slot", JsonPrimitive(slot))
                put("recipe_id", JsonPrimitive(id))
                servings?.let { put("servings", JsonPrimitive(it)) }
            },
            MealDto.serializer(),
        )
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            if (c.api.call("DELETE", "api/recipes/$id") is ApiResult.Ok) onDone() else message(R.string.edit_offline)
        }
    }

    /** Take the confirmed amounts out of stock (offline queue, one op per product). */
    fun cook(lines: List<Pair<String, Double>>, mealId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val ids = lines.mapNotNull { (pid, q) -> c.scanRepository.enqueueOp("remove", pid, q)?.clientOpId }
            _cooked.value = ids
            c.requestSync()
            if (mealId != null) {
                c.api.patch("api/meal-plan/$mealId", buildJsonObject { put("cooked", JsonPrimitive(true)) }, MealDto.serializer())
            }
            message(R.string.cooked_n, ids.size.toString())
        }
    }

    fun undoCook() {
        val ids = _cooked.value
        _cooked.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            ids.forEach { c.scanRepository.undo(it) }
            c.requestSync()
            message(R.string.cook_undone)
        }
    }
}

@Composable
fun RecipeDetailScreen(
    container: AppContainer,
    id: String,
    servings: Int?,
    mealId: String?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    val vm: RecipeDetailViewModel = viewModel(
        key = "recipe-$id",
        factory = viewModelFactory { initializer { RecipeDetailViewModel(container, id, servings) } },
    )
    val load by vm.state.collectAsStateWithLifecycle()
    val cooked by vm.cooked.collectAsStateWithLifecycle()
    CollectMessages(vm.messages, snackbar)
    var cookOpen by remember { mutableStateOf(false) }
    var planOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val title = (load as? Load.Ok)?.value?.recipe?.title ?: ""
    CollapsingScaffold(title = title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LoadBox(load, onRetry = { vm.refresh(spinner = true) }) { data ->
                val r = data.recipe
                val a = data.availability
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    r.imageUrl?.let { url ->
                        ProductImage(url, r.title, Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(PantryRadius.card)))
                    }
                    r.description?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    Text(
                        listOfNotNull(
                            r.totalMinutes.takeIf { it > 0 }?.let { stringResource(R.string.minutes, it.toString()) },
                            r.sourceName ?: r.sourceUrl,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { cookOpen = true }) { Text(stringResource(R.string.cook_this)) }
                        OutlinedButton(onClick = vm::shopMissing, enabled = a.missing > 0) {
                            Text(stringResource(R.string.missing_to_list))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { planOpen = true }) { Text(stringResource(R.string.plan)) }
                        OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                        TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.delete)) }
                    }
                    if (cooked.isNotEmpty()) {
                        OutlinedButton(onClick = vm::undoCook) { Text(stringResource(R.string.undo_cook)) }
                    }
                    SectionCard(stringResource(R.string.ingredients)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.servings, a.servings.toString()), modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.setServings(a.servings - 1) }) { Text("−") }
                            TextButton(onClick = { vm.setServings(a.servings + 1) }) { Text("+") }
                        }
                        Text(
                            if (a.missing == 0 && a.swaps > 0) stringResource(R.string.ready_swaps, a.swaps.toString())
                            else if (a.missing == 0) stringResource(R.string.all_home)
                            else stringResource(R.string.coverage, a.have.toString(), a.required.toString()),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        a.items.forEach { row ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(scaledLine(row.ingredient, r.servings, a.servings))
                                    row.product?.let { p ->
                                        Text(
                                            stringResource(R.string.matched_product, p.name, QuantityMath.format(p.totalQuantity)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    row.substitute?.let { p ->
                                        Text(
                                            stringResource(R.string.use_instead, p.name, QuantityMath.format(p.totalQuantity)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = WarnColor,
                                        )
                                    }
                                }
                                StatusPill(row.status)
                            }
                            HorizontalDivider()
                        }
                    }
                    if (r.instructions.isNotEmpty()) {
                        SectionCard(stringResource(R.string.method)) {
                            r.instructions.forEachIndexed { i, step ->
                                Text("${i + 1}. $step", modifier = Modifier.padding(vertical = 4.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
                if (cookOpen) {
                    CookDialog(a, onDismiss = { cookOpen = false }, onConfirm = { lines ->
                        cookOpen = false
                        vm.cook(lines, mealId)
                    })
                }
                if (planOpen) {
                    PlanDialog(onDismiss = { planOpen = false }, onSave = { day, slot, _ ->
                        planOpen = false
                        vm.plan(day, slot)
                    })
                }
                if (confirmDelete) {
                    AlertDialog(
                        onDismissRequest = { confirmDelete = false },
                        title = { Text(stringResource(R.string.recipe_delete_q)) },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmDelete = false
                                vm.delete(onBack)
                            }) { Text(stringResource(R.string.delete)) }
                        },
                        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
        }
    }
}

@Composable
fun StatusPill(status: String) {
    when (status) {
        "have" -> Pill(stringResource(R.string.st_have), AddColor)
        "low" -> Pill(stringResource(R.string.st_low), WarnColor)
        "missing" -> Pill(stringResource(R.string.st_missing), RemoveColor)
        "swap" -> Pill(stringResource(R.string.st_swap), WarnColor)
        "staple" -> Pill(stringResource(R.string.st_staple))
        else -> Pill(stringResource(R.string.st_optional))
    }
}

private class CookLine(val productId: String, val name: String, val unit: String, val stock: Double, qty: String, on: Boolean) {
    var qty by mutableStateOf(qty)
    var on by mutableStateOf(on)
}

/** Shows exactly what will be taken out of stock; nothing happens until "Take out". */
@Composable
private fun CookDialog(a: AvailabilityDto, onDismiss: () -> Unit, onConfirm: (List<Pair<String, Double>>) -> Unit) {
    val lines = remember(a) {
        mutableStateListOf<CookLine>().apply {
            a.items.filter { it.product != null && it.product.totalQuantity > 0 && it.status != "staple" }.forEach { row ->
                val p = row.product!!
                val need = row.need?.let { n -> minOf(n, p.totalQuantity) }
                add(CookLine(p.id, p.name, p.stockUnit, p.totalQuantity, need?.let { n -> QuantityMath.format(n) } ?: "", need != null && need > 0))
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cook_this)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.cook_hint), style = MaterialTheme.typography.bodySmall)
                if (lines.isEmpty()) Text(stringResource(R.string.cook_none))
                lines.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = l.on, onCheckedChange = { l.on = it })
                        Text(l.name, modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            value = l.qty,
                            onValueChange = {
                                l.qty = it
                                l.on = it.isNotBlank()
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(0.35f),
                        )
                        Text(" " + unitLabel(l.unit))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    lines.filter { it.on }.mapNotNull { l ->
                        parseQty(l.qty)?.takeIf { it > 0 }?.let { l.productId to minOf(it, l.stock) }
                    },
                )
            }) { Text(stringResource(R.string.take_out)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

val SLOTS = listOf("breakfast", "lunch", "dinner", "snack")

@Composable
fun slotLabel(slot: String): String = when (slot) {
    "breakfast" -> stringResource(R.string.slot_breakfast)
    "lunch" -> stringResource(R.string.slot_lunch)
    "snack" -> stringResource(R.string.slot_snack)
    else -> stringResource(R.string.slot_dinner)
}

/**
 * Day + meal. With [askShopping] it also asks whether that recipe's missing ingredients go on the
 * shopping list: Yes and No both save, the answer is the last argument of [onSave].
 */
@Composable
fun PlanDialog(
    onDismiss: () -> Unit,
    onSave: (day: String, slot: String, shop: Boolean) -> Unit,
    initialDay: LocalDate = LocalDate.now(),
    askShopping: RecipeSummaryDto? = null,
) {
    var day by remember { mutableStateOf(initialDay) }
    var slot by remember { mutableStateOf("dinner") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plan)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (askShopping != null) Text(askShopping.recipe.title, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { day = day.minusDays(1) }) { Text("‹") }
                    Text(dayLabel(day), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { day = day.plusDays(1) }) { Text("›") }
                }
                SLOTS.forEach { s ->
                    FilterChip(selected = slot == s, onClick = { slot = s }, label = { Text(slotLabel(s)) })
                }
                if (askShopping != null) {
                    val missing = askShopping.availability.missing
                    Text(stringResource(R.string.plan_shop_ask), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (missing > 0) stringResource(R.string.plan_shop_missing, missing.toString()) else stringResource(R.string.plan_shop_none),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (askShopping != null) {
                TextButton(onClick = { onSave(day.toString(), slot, false) }) { Text(stringResource(R.string.no)) }
                TextButton(onClick = { onSave(day.toString(), slot, true) }) { Text(stringResource(R.string.yes)) }
            } else {
                TextButton(onClick = { onSave(day.toString(), slot, false) }) { Text(stringResource(R.string.save)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

fun dayLabel(d: LocalDate): String =
    d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d. MMM", java.util.Locale.getDefault()))
        .replaceFirstChar { it.uppercase() }

// ---- editor ------------------------------------------------------------------------------------

class RecipeEditViewModel(c: AppContainer, private val id: String?) : RemoteVm<RecipeDto?>(c) {
    override suspend fun fetch(): ApiResult<RecipeDto?> =
        if (id == null) ApiResult.Ok(null)
        else when (val r = c.api.get("api/recipes/$id", RecipeDto.serializer())) {
            is ApiResult.Ok -> ApiResult.Ok(r.value)
            is ApiResult.HttpError -> r
            is ApiResult.NetworkError -> r
        }

    init {
        refresh()
    }

    private val _draft = MutableStateFlow<RecipeDraftDto?>(null)
    val draft: StateFlow<RecipeDraftDto?> = _draft.asStateFlow()

    fun import(url: String) {
        viewModelScope.launch {
            when (val r = c.api.post("api/recipes/import", buildJsonObject { put("url", JsonPrimitive(url.trim())) }, RecipeDraftDto.serializer())) {
                is ApiResult.Ok -> _draft.value = r.value
                is ApiResult.NetworkError -> message(R.string.edit_offline)
                is ApiResult.HttpError -> message(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
            }
        }
    }

    fun save(form: RecipeForm, onSaved: (String) -> Unit) {
        val body = buildJsonObject {
            put("title", JsonPrimitive(form.title.trim()))
            put("description", form.description.trim().ifEmpty { null }?.let { JsonPrimitive(it) } ?: JsonNull)
            put("servings", JsonPrimitive(form.servings.toIntOrNull()?.coerceIn(1, 100) ?: 4))
            put("prep_min", form.prep.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonNull)
            put("cook_min", form.cook.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonNull)
            put("instructions", JsonArray(form.method.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) }))
            put("tags", JsonArray(emptyList<JsonElement>()))
            put("source_url", form.sourceUrl?.let { JsonPrimitive(it) } ?: JsonNull)
            put("source_name", form.sourceName?.let { JsonPrimitive(it) } ?: JsonNull)
            put("image_url", form.imageUrl?.let { JsonPrimitive(it) } ?: JsonNull)
            put(
                "ingredients",
                JsonArray(
                    form.ingredients.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(100).map { line ->
                        buildJsonObject { put("raw", JsonPrimitive(line)) }
                    },
                ),
            )
        }
        viewModelScope.launch {
            val r = if (id == null) {
                c.api.post("api/recipes", body, RecipeDto.serializer())
            } else {
                c.api.put("api/recipes/$id", body, RecipeDto.serializer())
            }
            when (r) {
                is ApiResult.Ok -> {
                    message(R.string.edit_saved)
                    onSaved(r.value.id)
                }
                is ApiResult.NetworkError -> message(R.string.edit_offline)
                is ApiResult.HttpError -> message(R.string.edit_failed, r.detail ?: "HTTP ${r.code}")
            }
        }
    }
}

data class RecipeForm(
    val title: String = "",
    val description: String = "",
    val servings: String = "4",
    val prep: String = "",
    val cook: String = "",
    val ingredients: String = "",
    val method: String = "",
    val sourceUrl: String? = null,
    val sourceName: String? = null,
    val imageUrl: String? = null,
)

private fun RecipeDto.toForm() = RecipeForm(
    title, description.orEmpty(), servings.toString(), prepMin?.toString().orEmpty(), cookMin?.toString().orEmpty(),
    ingredients.joinToString("\n") { it.raw }, instructions.joinToString("\n\n"), sourceUrl, sourceName, imageUrl,
)

private fun RecipeDraftDto.toForm() = RecipeForm(
    title, description.orEmpty(), (servings ?: 4).toString(), prepMin?.toString().orEmpty(), cookMin?.toString().orEmpty(),
    ingredients.joinToString("\n"), instructions.joinToString("\n\n"), sourceUrl, sourceName, imageUrl,
)

@Composable
fun RecipeEditScreen(container: AppContainer, id: String?, snackbar: SnackbarHostState, onBack: () -> Unit, onSaved: (String) -> Unit) {
    val vm: RecipeEditViewModel = viewModel(
        key = "recipe-edit-${id ?: "new"}",
        factory = viewModelFactory { initializer { RecipeEditViewModel(container, id) } },
    )
    val load by vm.state.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    CollectMessages(vm.messages, snackbar)
    CollapsingScaffold(title = stringResource(if (id == null) R.string.recipe_new else R.string.recipe_edit), onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LoadBox(    load, onRetry = { vm.refresh(spinner = true) }) { existing ->
                var form by remember(existing, draft) {
                    mutableStateOf(draft?.toForm() ?: existing?.toForm() ?: RecipeForm())
                }
                var url by remember { mutableStateOf("") }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (id == null) {
                        SectionCard(stringResource(R.string.import_title)) {
                            OutlinedTextField(
                                value = url, onValueChange = { url = it }, singleLine = true,
                                label = { Text("https://…") }, modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(onClick = { vm.import(url) }, enabled = url.startsWith("http")) {
                                Text(stringResource(R.string.import_go))
                            }
                        }
                    }
                    OutlinedTextField(form.title, { form = form.copy(title = it) }, label = { Text(stringResource(R.string.f_title)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(form.description, { form = form.copy(description = it) }, label = { Text(stringResource(R.string.f_description)) }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(form.servings, { form = form.copy(servings = it) }, label = { Text(stringResource(R.string.f_servings)) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(form.prep, { form = form.copy(prep = it) }, label = { Text(stringResource(R.string.f_prep)) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(form.cook, { form = form.copy(cook = it) }, label = { Text(stringResource(R.string.f_cook)) }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(
                        form.ingredients, { form = form.copy(ingredients = it) },
                        label = { Text(stringResource(R.string.f_ingredients)) }, minLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        form.method, { form = form.copy(method = it) },
                        label = { Text(stringResource(R.string.f_method)) }, minLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = { vm.save(form, onSaved) }, enabled = form.title.isNotBlank()) {
                        Text(stringResource(R.string.save))
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** The ingredient line for [servings], scaled from the recipe's own [base] servings; unparsed lines stay as written. */
@Composable
private fun scaledLine(g: IngredientDto, base: Int, servings: Int): String {
    val q = g.quantity ?: return g.raw
    if (base <= 0 || base == servings) return g.raw
    val scaled = Math.round(q * servings / base * 100) / 100.0
    val unit = g.unit?.takeIf { it != "pcs" }?.let { unitLabel(it) }
    return listOfNotNull(QuantityMath.format(scaled), unit, g.name, g.note?.let { "($it)" })
        .filter { it.isNotBlank() }.joinToString(" ")
}
