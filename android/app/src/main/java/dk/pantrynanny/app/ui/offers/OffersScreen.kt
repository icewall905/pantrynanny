@file:OptIn(ExperimentalMaterial3Api::class)

package dk.pantrynanny.app.ui.offers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.relativeAge
import dk.pantrynanny.app.domain.offers.text
import dk.pantrynanny.app.ui.design.CollapsingScaffold
import kotlinx.coroutines.delay

/** Offers tab: Gennemse · Deals · Gemt, with a detail sheet and Undo snackbars. */
@Composable
fun OffersScreen(container: AppContainer, onOpenShopping: () -> Unit) {
    val vm: OffersViewModel = viewModel(factory = viewModelFactory { initializer { OffersViewModel(container) } })
    val state by vm.repo.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val lang = offerLang()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Offer?>(null) }

    // Refresh the list marks whenever the tab is shown again (the shopping tab may have changed it).
    LaunchedEffect(Unit) { vm.refreshList() }

    LaunchedEffect(vm) {
        vm.messages.collect { m ->
            val undo = resources.getString(R.string.offers_undo)
            val text = if (m.arg != null) resources.getString(m.res, m.arg) else resources.getString(m.res)
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                text,
                actionLabel = if (m.undo != null) undo else null,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) m.undo?.invoke()
        }
    }

    // "Opdateret for 12 min. siden": re-evaluated every minute.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    val updated = remember(state.fetchedAt, state.freshness, now, lang) {
        relativeAge(state.fetchedAt ?: state.freshness.values.maxOrNull(), java.time.Instant.ofEpochMilli(now))?.text(lang)
    }

    val onListIds = remember(vm.listItems, state.indexed) { vm.onListIds(state.indexed) }
    val favourites = remember(state.actions) { favouriteKeys(state.actions) }
    val hidden = remember(state.actions) { hiddenKeys(state.actions) }
    val logos = remember(state.indexed) { storeLogos(state.indexed) }
    val marks = OfferMarks(onListIds, favourites, hidden, logos)

    CollapsingScaffold(
        title = stringResource(R.string.nav_offers),
        subtitle = updated?.let { stringResource(R.string.offers_updated, it) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val labels = listOf(R.string.offers_tab_browse, R.string.offers_tab_deals, R.string.offers_tab_saved)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                labels.forEachIndexed { i, res ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                    ) { Text(stringResource(res), maxLines = 1) }
                }
            }
            when (tab) {
                0 -> BrowseTab(vm, state, marks, onOpen = { detail = it })
                1 -> DealsTab(vm, state, marks, onOpen = { detail = it })
                else -> SavedTab(vm, state, marks, onOpen = { detail = it })
            }
        }
    }

    detail?.let { offer ->
        val onList = vm.isOnList(offer, onListIds)
        val fav = isFavourite(offer, favourites)
        val isHid = isHidden(offer, hidden)
        OfferDetailSheet(
            offer = offer,
            onList = onList,
            favourite = fav,
            hidden = isHid,
            cheaper = vm.cheaperFor(offer),
            logo = logos[offer.storeName],
            onDismiss = { detail = null },
            onToggleList = { vm.toggleList(offer, onList) },
            onToggleFavourite = { vm.toggleFavourite(offer, fav) },
            onToggleHidden = { vm.toggleHidden(offer, isHid) },
            onOpenShopping = onOpenShopping,
            canList = state.offers.any { it.id == offer.id },
        )
    }
}
