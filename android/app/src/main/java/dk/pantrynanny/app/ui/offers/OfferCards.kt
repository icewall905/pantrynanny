@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dk.pantrynanny.app.ui.offers

import android.content.Intent
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material.icons.filled.ShoppingCartCheckout
import androidx.compose.material.icons.outlined.AddShoppingCart
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.pantrynanny.app.R
import dk.pantrynanny.app.domain.offers.CheaperElsewhere
import dk.pantrynanny.app.domain.offers.Offer
import dk.pantrynanny.app.domain.offers.OfferLang
import dk.pantrynanny.app.domain.offers.Tone
import dk.pantrynanny.app.domain.offers.Validity
import dk.pantrynanny.app.domain.offers.antiInflammatoryGroup
import dk.pantrynanny.app.domain.offers.bestUnitPrice
import dk.pantrynanny.app.domain.offers.formatKr
import dk.pantrynanny.app.domain.offers.isNewOffer
import dk.pantrynanny.app.domain.offers.label
import dk.pantrynanny.app.domain.offers.name
import dk.pantrynanny.app.domain.offers.rangeText
import dk.pantrynanny.app.domain.offers.short
import dk.pantrynanny.app.domain.offers.storeColor
import dk.pantrynanny.app.domain.offers.text
import dk.pantrynanny.app.domain.offers.validity
import dk.pantrynanny.app.domain.offers.why
import dk.pantrynanny.app.ui.PantryRadius
import dk.pantrynanny.app.ui.favouriteColor
import dk.pantrynanny.app.ui.dealColor
import dk.pantrynanny.app.ui.design.OfferImage
import dk.pantrynanny.app.ui.design.Pill
import dk.pantrynanny.app.ui.design.StoreBadge
import dk.pantrynanny.app.ui.urgentColor

/** Danish unless the app runs in English. */
@Composable
fun offerLang(): OfferLang = OfferLang.from(LocalConfiguration.current.locales[0])

@Composable
fun ValidityText(v: Validity, modifier: Modifier = Modifier) {
    val text = v.label.text(offerLang())
    if (text.isEmpty()) return
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = when (v.tone) {
            Tone.Urgent -> urgentColor()
            Tone.Upcoming -> MaterialTheme.colorScheme.tertiary
            Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        fontWeight = if (v.tone == Tone.Neutral) FontWeight.Normal else FontWeight.SemiBold,
        maxLines = 1,
    )
}

@Composable
fun OfferStoreBadge(store: String, logo: String?, size: androidx.compose.ui.unit.Dp = 16.dp, bold: Boolean = false) {
    StoreBadge(store, Color(storeColor(store)), logo = logo, size = size, bold = bold)
}

/** Picture-first grid card: tap opens details, the cart button adds/removes in one tap. */
@Composable
fun OfferCard(
    offer: Offer,
    onList: Boolean,
    favourite: Boolean,
    cheaper: CheaperElsewhere?,
    logo: String?,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = offerLang()
    val v = remember(offer) { offer.validity() }
    val isNew = remember(offer) { isNewOffer(offer) }
    val view = LocalView.current
    val top = RoundedCornerShape(topStart = PantryRadius.card, topEnd = PantryRadius.card)
    ElevatedCard(onClick = onOpen, modifier = modifier, shape = RoundedCornerShape(PantryRadius.card)) {
        Box {
            OfferImage(offer.imageUrl, Modifier.fillMaxWidth().aspectRatio(1f).clip(top), padding = 8.dp)
            Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isNew) Pill(stringResource(R.string.offers_new_pill), container = MaterialTheme.colorScheme.tertiaryContainer, content = MaterialTheme.colorScheme.onTertiaryContainer)
                if (v.upcoming) Pill(stringResource(R.string.offers_soon_pill))
            }
            if (favourite) {
                Icon(
                    Icons.Filled.Favorite, stringResource(R.string.offers_saved_button),
                    tint = favouriteColor(),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(20.dp),
                )
            }
            val bg by animateColorAsState(
                if (onList) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                label = "cart",
            )
            FilledTonalIconButton(
                onClick = {
                    view.performHapticFeedback(
                        if (!onList && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK,
                    )
                    onToggleList()
                },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = bg,
                    contentColor = if (onList) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
            ) {
                Icon(
                    if (onList) Icons.Filled.ShoppingCartCheckout else Icons.Outlined.AddShoppingCart,
                    contentDescription = stringResource(if (onList) R.string.offers_remove_from_list else R.string.offers_add_to_list),
                )
            }
        }
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            OfferStoreBadge(offer.storeName, logo ?: offer.logoUrl)
            Spacer(Modifier.height(4.dp))
            Text(
                offer.productName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${formatKr(offer.price)} kr", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.width(6.dp))
                bestUnitPrice(offer)?.let {
                    Text(
                        it.text(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                        maxLines = 1,
                    )
                }
            }
            ValidityText(v)
            cheaper?.let { c ->
                Text(
                    c.short(lang),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** What the offer is: picture, store, price, unit price, dates, description. Shared by the detail and "Buy here" sheets. */
@Composable
private fun ColumnScope.OfferFacts(offer: Offer, logo: String?, cheaper: CheaperElsewhere? = null) {
    val lang = offerLang()
    val v = remember(offer) { offer.validity() }
    val range = v.rangeText(lang)
    OfferImage(
        offer.imageUrl,
        Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(PantryRadius.sheet)),
        padding = 12.dp,
        zoomable = true,
    )
    Spacer(Modifier.height(16.dp))
    OfferStoreBadge(offer.storeName, logo ?: offer.logoUrl, size = 22.dp, bold = true)
    Spacer(Modifier.height(6.dp))
    Text(offer.productName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text("${formatKr(offer.price)} kr", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.width(10.dp))
        bestUnitPrice(offer)?.let {
            Text(
                it.text(),
                style = MaterialTheme.typography.titleMedium,
                color = dealColor(),
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
    cheaper?.let { c ->
        Spacer(Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = RoundedCornerShape(PantryRadius.info),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text("💸 ${c.label(lang)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(
                        R.string.offers_cheaper_saves,
                        c.offer.productName + c.offer.quantity?.let { " · $it" }.orEmpty(),
                        formatKr(c.offer.price),
                        formatKr(c.saving) + c.unit?.let { "/$it" }.orEmpty(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        offer.quantity?.takeIf { it.isNotBlank() && it != "1 pcs" }?.let { AssistChip(onClick = {}, label = { Text(it) }) }
        if (range.isNotEmpty()) AssistChip(onClick = {}, label = { Text(range) })
        if (v.label.text(lang).isNotEmpty()) AssistChip(onClick = {}, label = { ValidityText(v) })
    }
    offer.description?.takeIf { it.isNotBlank() }?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val anti = remember(offer) { offer.antiInflammatoryGroup() }
    if (anti != null) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(PantryRadius.info),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.offers_anti_label, "${anti.emoji} ${anti.name(lang)}"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(anti.why(lang), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Close-up of the offer hinted next to a shopping item; only "Buy here" links the item to it. */
@Composable
fun DealSheet(offer: Offer, logo: String?, onDismiss: () -> Unit, onBuy: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            // The facts scroll; the buttons stay in view.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { OfferFacts(offer, logo) }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = {
                        onBuy()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text(stringResource(R.string.shop_buy_here)) }
            }
        }
    }
}

/** Big detail sheet: price, unit price, dates, cheaper elsewhere, list / save / hide / share. */
@Composable
fun OfferDetailSheet(
    offer: Offer,
    onList: Boolean,
    favourite: Boolean,
    hidden: Boolean,
    cheaper: CheaperElsewhere?,
    logo: String?,
    onDismiss: () -> Unit,
    onToggleList: () -> Unit,
    onToggleFavourite: () -> Unit,
    onToggleHidden: () -> Unit,
    onOpenShopping: () -> Unit,
    canList: Boolean = true,
) {
    val context = LocalContext.current
    val lang = offerLang()
    val v = remember(offer) { offer.validity() }
    val range = v.rangeText(lang)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            OfferFacts(offer, logo, cheaper)
            Spacer(Modifier.height(20.dp))
            if (canList) Button(
                onClick = onToggleList,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = if (onList) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
            ) {
                Icon(if (onList) Icons.Filled.RemoveShoppingCart else Icons.Filled.AddShoppingCart, null)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(if (onList) R.string.offers_remove_from_list else R.string.offers_add_to_list),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (canList) Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onToggleFavourite, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(
                        if (favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null,
                        Modifier.size(18.dp),
                        tint = if (favourite) favouriteColor() else LocalContentColor.current,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (favourite) R.string.offers_saved_button else R.string.offers_save))
                }
                OutlinedButton(
                    onClick = {
                        onToggleHidden()
                        if (!hidden) onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (hidden) R.string.offers_unhide else R.string.offers_hide))
                }
                val shareText = stringResource(R.string.offers_share_text, offer.productName, formatKr(offer.price), offer.storeName) +
                    if (range.isNotEmpty()) " ($range)" else ""
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                        context.startActivity(Intent.createChooser(send, null))
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.offers_share)) }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { onDismiss(); onOpenShopping() }) { Text(stringResource(R.string.offers_open_list)) }
        }
    }
}

/** Compact list row (deals). */
@Composable
fun OfferRow(offer: Offer, logo: String?, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PantryRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            OfferImage(offer.imageUrl, Modifier.size(84.dp).clip(RoundedCornerShape(PantryRadius.icon)), padding = 4.dp, zoomable = true)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                OfferStoreBadge(offer.storeName, logo ?: offer.logoUrl)
                Spacer(Modifier.height(2.dp))
                Text(
                    offer.productName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                extra()
            }
        }
    }
}
