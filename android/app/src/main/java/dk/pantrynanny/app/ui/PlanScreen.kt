package dk.pantrynanny.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import dk.pantrynanny.app.data.remote.RecipeSummaryDto
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.data.remote.MealDto
import dk.pantrynanny.app.data.remote.ShoppingFromDto
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.DayOfWeek
import java.time.LocalDate

data class MealForm(
    val day: LocalDate,
    val slot: String = "dinner",
    val recipeId: String? = null,
    val recipeTitle: String? = null,
    val title: String = "",
    val servings: String = "",
    val note: String = "",
)

class PlanViewModel(c: AppContainer) : RemoteVm<List<MealDto>>(c) {
    var start: LocalDate = LocalDate.now().with(DayOfWeek.MONDAY)
        private set

    override suspend fun fetch(): ApiResult<List<MealDto>> =
        c.api.get("api/meal-plan", ListSerializer(MealDto.serializer()), mapOf("start" to start.toString(), "days" to "7"))

    init {
        refresh()
    }

    fun week(delta: Long) {
        start = start.plusWeeks(delta)
        refresh(spinner = true)
    }

    fun toggle(m: MealDto) = act(null) {
        c.api.patch("api/meal-plan/${m.id}", buildJsonObject { put("cooked", JsonPrimitive(m.cookedAt == null)) }, MealDto.serializer())
    }

    fun delete(m: MealDto) = act(null) { c.api.call("DELETE", "api/meal-plan/${m.id}") }

    /** Add a meal ([meal] null) or change one: day, meal, recipe or free text, servings, note. */
    fun save(meal: MealDto?, f: MealForm) = act(if (meal == null) R.string.planned else null) {
        val body = buildJsonObject {
            put("day", JsonPrimitive(f.day.toString()))
            put("slot", JsonPrimitive(f.slot))
            put("recipe_id", f.recipeId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("title", if (f.recipeId == null) JsonPrimitive(f.title.trim()) else JsonNull)
            put("servings", f.servings.toIntOrNull()?.takeIf { it > 0 }?.let { JsonPrimitive(it) } ?: JsonNull)
            put("note", f.note.trim().takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        if (meal == null) c.api.post("api/meal-plan", body, MealDto.serializer())
        else c.api.patch("api/meal-plan/${meal.id}", body, MealDto.serializer())
    }

    suspend fun findRecipes(q: String): List<RecipeSummaryDto> =
        (c.api.get("api/recipes", ListSerializer(RecipeSummaryDto.serializer()), if (q.isBlank()) emptyMap() else mapOf("q" to q.trim())) as? ApiResult.Ok)
            ?.value.orEmpty()

    fun shopWeek() = act(R.string.week_shopped) {
        c.api.post(
            "api/meal-plan/shopping",
            buildJsonObject {
                put("start", JsonPrimitive(start.toString()))
                put("days", JsonPrimitive(7))
            },
            ShoppingFromDto.serializer(),
        )
    }
}

/** Week planner. Planning never changes stock; "Lav den" on the recipe does, after confirming. */
@Composable
fun PlanScreen(
    container: AppContainer,
    snackbar: SnackbarHostState,
    onRecipes: () -> Unit,
    onOpenRecipe: (MealDto) -> Unit,
    onCombine: (day: LocalDate, slot: String) -> Unit = { _, _ -> },
) {
    val vm: PlanViewModel = viewModel(factory = viewModelFactory { initializer { PlanViewModel(container) } })
    val load by vm.state.collectAsStateWithLifecycle()
    CollectMessages(vm.messages, snackbar)
    LaunchedEffect(Unit) { vm.refresh() }
    var editing by remember { mutableStateOf<MealEdit?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.tab_food), subtitle = stringResource(R.string.plan_subtitle))
        FoodTabs(onRecipes = false, onSelectRecipes = onRecipes, onSelectPlan = {})
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.week(-1) }) { Text("‹") }
            Text(
                shortDate(vm.start.toString()) + " – " + shortDate(vm.start.plusDays(6).toString()),
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = { vm.week(1) }) { Text("›") }
            OutlinedButton(onClick = vm::shopWeek) { Text(stringResource(R.string.shop_week)) }
        }
        LoadBox(load, onRetry = { vm.refresh(spinner = true) }) { meals ->
            val days = (0L..6L).map { vm.start.plusDays(it) }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(days, key = { it.toString() }) { d ->
                    val today = d == LocalDate.now()
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                dayLabel(d),
                                fontWeight = FontWeight.SemiBold,
                                color = if (today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { editing = MealEdit(d, null) }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add)) }
                        }
                        val list = meals.filter { it.day == d.toString() }
                        if (list.isEmpty()) Text(stringResource(R.string.plan_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // only meals of the day with something planned take up room
                        SLOTS.filter { sl -> list.any { it.slot == sl } }.forEach { sl ->
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    slotLabel(sl).uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                // several recipes in one meal: one coordinated cooking plan (AI)
                                if (list.count { it.slot == sl && it.recipeId != null } >= 2) {
                                    TextButton(onClick = { onCombine(d, sl) }) { Text(stringResource(R.string.combine_button)) }
                                }
                            }
                            list.filter { it.slot == sl }.forEach { m ->
                                MealRow(
                                    m,
                                    onToggle = { vm.toggle(m) },
                                    onOpen = { onOpenRecipe(m) },
                                    onEdit = { editing = MealEdit(d, m) },
                                    onDelete = { vm.delete(m) },
                                )
                            }
                        }
                    }
                }
                item { Text(stringResource(R.string.plan_no_deduction), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp)) }
            }
        }
    }
    editing?.let { e ->
        MealDialog(vm, e, onDismiss = { editing = null }, onSave = { f ->
            editing = null
            vm.save(e.meal, f)
        })
    }
}

private data class MealEdit(val day: LocalDate, val meal: MealDto?)

@Composable
private fun MealRow(m: MealDto, onToggle: () -> Unit, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var showMissing by remember { mutableStateOf(false) }
    val missing = m.missing?.takeIf { it > 0 && m.cookedAt == null }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = m.cookedAt != null, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f).clickable(onClick = if (m.recipeId != null && m.cookedAt == null) onOpen else onEdit)) {
                Text(
                    m.recipeTitle ?: m.title ?: "",
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (m.cookedAt != null) TextDecoration.LineThrough else null,
                    color = if (m.recipeId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                val extra = listOfNotNull(m.servings?.let { stringResource(R.string.servings, it.toString()) }, m.note?.takeIf { it.isNotBlank() })
                if (extra.isNotEmpty()) Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            missing?.let {
                // tap to see which ingredients
                Box(Modifier.clickable(enabled = !m.missingItems.isNullOrEmpty()) { showMissing = !showMissing }) {
                    Pill(stringResource(R.string.missing_n, it.toString()), WarnColor)
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.edit)) }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete)) }
        }
        if (showMissing && missing != null) {
            Text(
                stringResource(R.string.plan_missing_list, m.missingItems.orEmpty().joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp, bottom = 4.dp),
            )
        }
    }
}

/** Add or change a meal: pick a recipe (search) or write free text, day, meal, servings, note. */
@Composable
private fun MealDialog(vm: PlanViewModel, e: MealEdit, onDismiss: () -> Unit, onSave: (MealForm) -> Unit) {
    var f by remember {
        mutableStateOf(
            e.meal?.let { m ->
                MealForm(LocalDate.parse(m.day), m.slot, m.recipeId, m.recipeTitle, m.title.orEmpty(), m.servings?.toString().orEmpty(), m.note.orEmpty())
            } ?: MealForm(e.day),
        )
    }
    var find by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RecipeSummaryDto>?>(null) }
    LaunchedEffect(find, f.recipeId) {
        if (f.recipeId != null) return@LaunchedEffect
        if (find.isNotBlank()) delay(300)
        results = vm.findRecipes(find)
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (e.meal == null) R.string.plan_add_title else R.string.plan_edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { f = f.copy(day = f.day.minusDays(1)) }) { Text("‹") }
                    Text(dayLabel(f.day), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { f = f.copy(day = f.day.plusDays(1)) }) { Text("›") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SLOTS.forEach { s ->
                        FilterChip(selected = f.slot == s, onClick = { f = f.copy(slot = s) }, label = { Text(slotLabel(s)) })
                    }
                }
                if (f.recipeId != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.recipeTitle.orEmpty(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { f = f.copy(recipeId = null, recipeTitle = null) }) { Text(stringResource(R.string.plan_change_recipe)) }
                    }
                } else {
                    OutlinedTextField(
                        value = find, onValueChange = { find = it }, singleLine = true,
                        label = { Text(stringResource(R.string.plan_find_recipe)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    results?.let { list ->
                        if (list.isEmpty()) Text(stringResource(R.string.plan_no_recipe_found), style = MaterialTheme.typography.bodySmall)
                        list.take(8).forEach { r ->
                            Row(
                                Modifier.fillMaxWidth().clickable { f = f.copy(recipeId = r.recipe.id, recipeTitle = r.recipe.title) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(r.recipe.title, modifier = Modifier.weight(1f))
                                Text(
                                    if (r.availability.missing > 0) stringResource(R.string.missing_n, r.availability.missing.toString()) else "✓",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = f.title, onValueChange = { f = f.copy(title = it) }, singleLine = true,
                        label = { Text(stringResource(R.string.plan_what)) },
                        supportingText = { Text(stringResource(R.string.plan_add_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = f.servings, onValueChange = { v -> f = f.copy(servings = v.filter(Char::isDigit).take(3)) }, singleLine = true,
                        label = { Text(stringResource(R.string.f_servings)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = f.note, onValueChange = { f = f.copy(note = it.take(500)) }, singleLine = true,
                        label = { Text(stringResource(R.string.plan_note)) },
                        modifier = Modifier.weight(2f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = f.recipeId != null || f.title.isNotBlank(), onClick = { onSave(f) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
