@file:OptIn(ExperimentalMaterial3Api::class)

package dk.pantrynanny.app.ui.offers

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.OffersState
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.formatKr
import dk.pantrynanny.app.domain.offers.relativeAge
import dk.pantrynanny.app.domain.offers.text
import dk.pantrynanny.app.domain.offers.validity
import dk.pantrynanny.app.ui.PantryRadius
import dk.pantrynanny.app.ui.dealColor
import dk.pantrynanny.app.ui.design.EmptyState
import dk.pantrynanny.app.ui.design.Pill
import dk.pantrynanny.app.ui.favouriteColor
import java.time.Instant

/** Monitor hits (LifeHub's price monitors) plus the monitors themselves, switchable. */
@Composable
fun DealsTab(vm: OffersViewModel, state: OffersState, marks: OfferMarks, onOpen: (Offer) -> Unit) {
    val lang = offerLang()
    val byKey = remember(state.offers) { state.offers.filter { it.offerId != null }.associateBy { "${it.storeName}|${it.offerId}" } }
    val enabledIds = vm.monitors.filter { it.enabled }.map { it.id }.toSet()
    val deals = vm.deals.filter { vm.monitors.isEmpty() || it.monitorId in enabledIds }

    PullToRefreshBox(
        isRefreshing = vm.dealsLoading && vm.dealsLoaded,
        onRefresh = { vm.refreshDeals() },
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            vm.dealsUnconfigured -> ScrollableEmpty {
                EmptyState(
                    emoji = "🏷️",
                    title = stringResource(R.string.offers_unconfigured_title),
                    body = stringResource(R.string.offers_unconfigured_body),
                )
            }
            !vm.dealsLoaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            vm.dealsError != null && deals.isEmpty() && vm.monitors.isEmpty() -> ScrollableEmpty {
                EmptyState(
                    emoji = "📡",
                    title = stringResource(R.string.offers_error_title),
                    body = vm.dealsError,
                    action = { AssistChip(onClick = { vm.refreshDeals() }, label = { Text(stringResource(R.string.retry)) }) },
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "summary") {
                    Text(
                        if (deals.isEmpty()) stringResource(R.string.offers_deals_none) else stringResource(R.string.offers_deals_count, deals.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                items(deals, key = { "d-${it.id}-${it.monitorId}-${it.offerId}" }) { deal ->
                    val monitor = vm.monitors.firstOrNull { it.id == deal.monitorId }
                    val offer = deal.offerId?.let { byKey["${deal.storeName}|$it"] } ?: deal.asOffer()
                    var expanded by rememberSaveable(deal.id) { mutableStateOf(false) }
                    val fresh = deal.firstSeenAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
                        ?.let { System.currentTimeMillis() - it.toEpochMilli() < 24 * 3_600_000 } ?: false
                    OfferRow(offer = offer, logo = marks.logos[deal.storeName] ?: deal.logoUrl, onClick = { onOpen(offer) }) {
                        Column(Modifier.animateContentSize()) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    "${formatKr(deal.alertPrice, 2)} kr/${deal.unit ?: stringResource(R.string.offers_unit_item)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = dealColor(),
                                )
                                if (fresh) {
                                    Spacer(Modifier.width(6.dp))
                                    Pill(
                                        stringResource(R.string.offers_new_pill),
                                        container = MaterialTheme.colorScheme.tertiaryContainer,
                                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                            }
                            val limit = monitor?.maxPriceDkk
                            val price = deal.alertPrice
                            val name = deal.monitorName ?: monitor?.name.orEmpty()
                            if (limit != null && limit > 0 && price != null) {
                                LinearProgressIndicator(
                                    progress = { (price / limit).toFloat().coerceIn(0.06f, 1f) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(PantryRadius.pill)),
                                    color = dealColor(),
                                    drawStopIndicator = {},
                                )
                                val pct = percentUnder(price, limit) ?: 0
                                Text(
                                    if (pct > 0) stringResource(R.string.offers_under_limit, name, pct, formatKr(limit))
                                    else stringResource(R.string.offers_limit, name, formatKr(limit)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val found = relativeAge(deal.firstSeenAt)?.let { stringResource(R.string.offers_found, it.text(lang)) }
                            Text(
                                listOfNotNull(
                                    deal.rawPrice?.let { "${formatKr(it, 2)} kr" + (deal.quantity?.let { q -> " · $q" } ?: "") },
                                    offer.validity().label.text(lang).ifEmpty { null },
                                    found,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            deal.aiReason?.takeIf { it.isNotBlank() }?.let { reason ->
                                if (expanded) {
                                    Text(
                                        reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                                    Text(
                                        stringResource(if (expanded) R.string.offers_less else R.string.offers_why),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                    }
                }
                if (vm.monitors.isNotEmpty()) {
                    item(key = "monitors-title") {
                        SectionTitle(stringResource(R.string.offers_monitors), Modifier.padding(bottom = 4.dp))
                    }
                    items(vm.monitors, key = { "m-${it.id}" }) { m ->
                        ListItem(
                            headlineContent = { Text(m.name) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        m.maxPriceDkk?.let {
                                            stringResource(R.string.offers_monitor_limit, formatKr(it), m.targetUnit ?: stringResource(R.string.offers_unit_item))
                                        },
                                        m.canonicalTerms.takeIf { it.isNotEmpty() }?.joinToString(", "),
                                    ).joinToString(" · "),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = { Switch(checked = m.enabled, onCheckedChange = { vm.setMonitorEnabled(m, it) }) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = Modifier.clip(RoundedCornerShape(PantryRadius.info)),
                        )
                    }
                }
            }
        }
    }
}

/** Favourites on offer now, then the ones not on offer this week. */
@Composable
fun SavedTab(vm: OffersViewModel, state: OffersState, marks: OfferMarks, onOpen: (Offer) -> Unit) {
    val split = remember(state.indexed, state.actions) { splitSaved(state.indexed, state.actions) }
    PullToRefreshBox(
        isRefreshing = state.loading && state.offers.isNotEmpty(),
        onRefresh = { vm.refreshAll(force = true) },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(164.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (split.live.isEmpty() && split.offOffer.isEmpty()) {
                header {
                    EmptyState(
                        emoji = "♡",
                        title = stringResource(R.string.offers_saved_empty_title),
                        body = stringResource(R.string.offers_saved_empty_body),
                    )
                }
            } else {
                header {
                    Text(
                        stringResource(R.string.offers_saved_count, split.live.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            items(split.live, key = { it.offer.key }) { o ->
                val onList = vm.isOnList(o.offer, marks.onList)
                OfferCard(
                    offer = o.offer,
                    onList = onList,
                    favourite = true,
                    cheaper = vm.cheaper[o.offer.key],
                    logo = marks.logos[o.offer.storeName],
                    onOpen = { onOpen(o.offer) },
                    onToggleList = { vm.toggleList(o.offer, onList) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (split.offOffer.isNotEmpty()) {
                header { SectionTitle(stringResource(R.string.offers_not_on_offer)) }
                items(split.offOffer, key = { "off-${it.id}-${it.productName}-${it.storeName}" }, span = { GridItemSpan(maxLineSpan) }) { a ->
                    ListItem(
                        headlineContent = { Text(a.productName) },
                        supportingContent = a.storeName?.let { s -> { Text(s) } },
                        trailingContent = {
                            IconButton(onClick = { vm.removeFavourite(a) }) {
                                Icon(Icons.Filled.Favorite, stringResource(R.string.offers_saved_button), tint = favouriteColor())
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.clip(RoundedCornerShape(PantryRadius.info)),
                    )
                }
            }
        }
    }
}
