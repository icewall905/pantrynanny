package dk.pantrynanny.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.remote.ApiResult
import dk.pantrynanny.app.data.remote.CombinedStepDto
import dk.pantrynanny.app.data.remote.MealCombinedDto
import dk.pantrynanny.app.domain.QuantityMath
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate

/** Asks the server (AI) for one cooking plan for every recipe planned in [slot] on [day]. */
class CombinedMealViewModel(c: AppContainer, private val day: String, private val slot: String) :
    RemoteVm<MealCombinedDto>(c) {
    private var force = false

    override suspend fun fetch(): ApiResult<MealCombinedDto> {
        val body = buildJsonObject {
            put("day", JsonPrimitive(day))
            put("slot", JsonPrimitive(slot))
            put("refresh", JsonPrimitive(force))
            put("locale", JsonPrimitive(if (java.util.Locale.getDefault().language == "en") "en" else "da"))
        }
        force = false
        return c.api.post("api/meal-plan/combine", body, MealCombinedDto.serializer(), slow = true)
    }

    init {
        refresh()
    }

    fun regenerate() {
        force = true
        refresh(spinner = true)
    }
}

/** "Komplet opskrift": merged ingredients per dish, one shared timeline and tips. */
@Composable
fun CombinedMealScreen(container: AppContainer, day: String, slot: String, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val vm: CombinedMealViewModel = viewModel(
        key = "combined-$day-$slot",
        factory = viewModelFactory { initializer { CombinedMealViewModel(container, day, slot) } },
    )
    val load by vm.state.collectAsStateWithLifecycle()
    CollectMessages(vm.messages, snackbar)
    val date = runCatching { LocalDate.parse(day) }.getOrNull()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            (load as? Load.Ok)?.value?.title ?: stringResource(R.string.combine_button),
            onBack = onBack,
            subtitle = listOfNotNull(date?.let { dayLabel(it) }, slotLabel(slot)).joinToString(" · "),
        ) {
            TextButton(onClick = vm::regenerate, enabled = load !is Load.Loading) {
                Text(stringResource(R.string.combine_regenerate))
            }
        }
        if (load is Load.Loading) {
            Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    stringResource(R.string.combine_loading),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LoadBox(load, onRetry = { vm.refresh(spinner = true) }) { plan -> CombinedMealContent(plan) }
        }
    }
}

@Composable
private fun CombinedMealContent(plan: MealCombinedDto) {
    val all = stringResource(R.string.combine_all_dishes)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.combine_total, plan.totalMinutes.toString(), plan.dishes.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SectionCard(title = stringResource(R.string.combine_ingredients)) {
            val groups = plan.ingredients.groupBy { it.dish }
            (plan.dishes.filter { it in groups } + groups.keys.filter { it !in plan.dishes }).forEach { dish ->
                Text(
                    if (dish == "all") all else dish,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                groups[dish].orEmpty().forEach { i ->
                    val amount = listOfNotNull(i.amount?.let { QuantityMath.format(it) }, i.unit).joinToString(" ")
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(amount, modifier = Modifier.width(88.dp), fontWeight = FontWeight.SemiBold)
                        Text(i.name, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        SectionCard(title = stringResource(R.string.combine_timeline)) {
            plan.timeline.forEach { s -> TimelineRow(s, all) }
        }
        if (plan.tips.isNotEmpty()) {
            SectionCard(title = stringResource(R.string.combine_tips)) {
                plan.tips.forEach { Text("• $it", modifier = Modifier.padding(vertical = 2.dp)) }
            }
        }
        Text(
            plan.model.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun TimelineRow(s: CombinedStepDto, all: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(
            stringResource(R.string.combine_min_at, s.atMin.toString()),
            modifier = Modifier.width(64.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(s.step)
            Text(
                listOfNotNull(
                    if (s.dish == "all") all else s.dish,
                    s.durationMin.takeIf { it > 0 }?.let { stringResource(R.string.combine_takes, it.toString()) },
                ).joinToString(" "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
