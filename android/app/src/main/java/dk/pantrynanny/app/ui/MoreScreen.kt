package dk.pantrynanny.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dk.pantrynanny.app.AppContainer
import dk.pantrynanny.app.R
import dk.pantrynanny.app.ui.design.CollapsingScaffold
import dk.pantrynanny.app.ui.design.NavItem
import kotlinx.coroutines.launch
import dk.pantrynanny.app.ui.design.SectionCard as DsSectionCard

/** Every screen that is not in the bottom bar ([items]), plus unknown products, settings and the web app. */
@Composable
fun MoreScreen(
    container: AppContainer,
    items: List<NavItem>,
    onOpen: (NavItem) -> Unit,
    onUnknown: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    CollapsingScaffold(title = stringResource(R.string.nav_more)) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                MoreItem(item.outlined, stringResource(item.labelRes), stringResource(item.descriptionRes)) { onOpen(item) }
            }
            MoreItem(Icons.AutoMirrored.Outlined.HelpOutline, stringResource(R.string.tab_unknown), stringResource(R.string.more_unknown), onUnknown)
            MoreItem(Icons.Outlined.Settings, stringResource(R.string.nav_settings), stringResource(R.string.more_settings), onSettings)
            MoreItem(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_web), stringResource(R.string.more_web)) {
                scope.launch {
                    val base = container.settings.current().serverUrl.trimEnd('/')
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, base.toUri())) }
                }
            }
        }
    }
}

@Composable
private fun MoreItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    DsSectionCard(onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(subtitle) },
            leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
