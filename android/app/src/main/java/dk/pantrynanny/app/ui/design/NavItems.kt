package dk.pantrynanny.app.ui.design

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.ui.graphics.vector.ImageVector
import dk.pantrynanny.app.R
import dk.pantrynanny.app.data.NavItemKeys

/**
 * A screen that can sit in the bottom bar (or under "Mere" when it does not).
 * [roots] are the first route segments that belong to it, so detail screens keep it lit.
 * [alsoLights] names an item that lights up instead when this one is not in the bar.
 */
data class NavItem(
    val key: String,
    val route: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
    val filled: ImageVector,
    val outlined: ImageVector,
    val roots: Set<String>,
    val alsoLights: String? = null,
)

object NavItems {
    val ALL: List<NavItem> = listOf(
        NavItem("scan", "scan", R.string.nav_scan, R.string.more_scan, Icons.Filled.QrCodeScanner, Icons.Outlined.QrCodeScanner, setOf("scan")),
        NavItem(
            "inventory", "inventory", R.string.nav_inventory, R.string.more_inventory,
            Icons.Filled.Inventory2, Icons.Outlined.Inventory2, setOf("inventory", "product"),
        ),
        NavItem("shopping", "shopping", R.string.nav_shopping, R.string.more_shopping, Icons.Filled.ShoppingCart, Icons.Outlined.ShoppingCart, setOf("shopping")),
        NavItem("offers", "offers", R.string.nav_offers, R.string.more_offers, Icons.Filled.LocalOffer, Icons.Outlined.LocalOffer, setOf("offers", "offer")),
        NavItem(
            "recipes", "recipes", R.string.tab_food, R.string.more_recipes,
            Icons.Filled.Restaurant, Icons.Outlined.Restaurant, setOf("recipes", "recipe", "recipe_edit"), alsoLights = "plan",
        ),
        NavItem(
            "plan", "plan", R.string.nav_plan, R.string.more_plan,
            Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth, setOf("plan", "meal_combined"), alsoLights = "recipes",
        ),
        NavItem("assistant", "assistant", R.string.nav_assistant, R.string.more_assistant, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, setOf("assistant")),
        NavItem("overview", "overview", R.string.nav_overview, R.string.more_overview, Icons.Filled.Dashboard, Icons.Outlined.Dashboard, setOf("overview")),
        NavItem("activity", "activity", R.string.nav_activity, R.string.more_activity, Icons.Filled.History, Icons.Outlined.History, setOf("activity")),
    )

    private val byKey = ALL.associateBy { it.key }

    init {
        check(ALL.map { it.key } == NavItemKeys.ALL) { "NavItems and NavItemKeys must list the same keys" }
    }

    fun byKey(key: String): NavItem? = byKey[key]

    /** Configured keys -> items (unknown keys dropped). */
    fun resolve(keys: List<String>): List<NavItem> = keys.mapNotNull { byKey[it] }

    /**
     * The bar item a route belongs to, or null for "Mere". A route whose own item is not in the
     * bar lights its [NavItem.alsoLights] partner when that one is (recipes <-> meal plan).
     * A null route (nothing on the back stack yet) is the start destination, the scanner.
     */
    fun tabOf(route: String?, bar: List<NavItem>): NavItem? {
        val root = route?.substringBefore('/')?.substringBefore('?') ?: "scan"
        val own = ALL.firstOrNull { root in it.roots } ?: return null
        if (own in bar) return own
        return own.alsoLights?.let { partner -> bar.firstOrNull { it.key == partner } }
    }
}
