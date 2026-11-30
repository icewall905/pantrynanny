package dk.pantrynanny.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import dk.pantrynanny.app.domain.ScanMode
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dk.pantrynanny.app.ui.InventoryScreen
import dk.pantrynanny.app.ui.LocalImages
import dk.pantrynanny.app.ui.LoginScreen
import dk.pantrynanny.app.ui.PantryTheme
import dk.pantrynanny.app.ui.ProductDetailScreen
import dk.pantrynanny.app.ui.ScannerScreen
import dk.pantrynanny.app.ui.ScannerViewModel
import dk.pantrynanny.app.ui.ActivityScreen
import dk.pantrynanny.app.ui.AssistantScreen
import dk.pantrynanny.app.ui.MoreScreen
import dk.pantrynanny.app.ui.OverviewScreen
import dk.pantrynanny.app.ui.CombinedMealScreen
import dk.pantrynanny.app.ui.PlanScreen
import dk.pantrynanny.app.ui.RecipeDetailScreen
import dk.pantrynanny.app.ui.RecipeEditScreen
import dk.pantrynanny.app.ui.RecipesScreen
import dk.pantrynanny.app.ui.SettingsScreen
import dk.pantrynanny.app.ui.ShoppingInbox
import dk.pantrynanny.app.ui.ShoppingScreen
import dk.pantrynanny.app.ui.design.NavItem
import dk.pantrynanny.app.ui.design.NavItems
import dk.pantrynanny.app.ui.isDark
import dk.pantrynanny.app.ui.offers.OffersScreen
import dk.pantrynanny.app.data.NavItemKeys

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PantryApp).container
        Shortcuts.publish(this)
        // After process death the system re-delivers the original intent: don't add shared text twice.
        handleLaunch(intent, restored = savedInstanceState != null)
        setContent {
            val settings by container.settings.flow.collectAsStateWithLifecycle(initialValue = null)
            // Nothing until the first settings emission (the window background shows meanwhile),
            // so the theme and the bottom bar never flash their defaults.
            val s = settings ?: return@setContent
            val dark = isDark(s.themeMode)
            // Status/navigation bar icons follow the chosen mode, not only the system one.
            DisposableEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            PantryTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                Surface {
                    PantryRoot(container, s.navItems)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunch(intent)
    }

    /** Launcher shortcuts: open the scanner in a mode, or the shopping list in the web app. */
    private fun handleLaunch(intent: Intent?, restored: Boolean = false) {
        val container = (application as PantryApp).container
        when (intent?.action) {
            Shortcuts.ACTION_SCAN_ADD -> container.requestedMode.value = ScanMode.ADD
            Shortcuts.ACTION_SCAN_REMOVE -> container.requestedMode.value = ScanMode.REMOVE
            Shortcuts.ACTION_SHOPPING -> container.requestedRoute.value = ROUTE_SHOPPING
            Shortcuts.ACTION_SHOPPING_ADD -> {
                ShoppingInbox.focusAdd.value = true
                container.requestedRoute.value = ROUTE_SHOPPING
            }
            // Shared text: each line goes on the shopping list.
            Intent.ACTION_SEND -> if (!restored && intent.type?.startsWith("text/") == true) {
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(10_000)?.takeIf { it.isNotBlank() }?.let {
                    ShoppingInbox.shared.value = it
                    container.requestedRoute.value = ROUTE_SHOPPING
                }
            }
        }
        // a shortcut is handled once; a later configuration change must not repeat it
        intent?.action = Intent.ACTION_MAIN
    }
}

// Bottom bar: 2-5 user-chosen NavItems (ui/design/NavItems.kt, default Scan · Lager · Indkøb · Tilbud · Mad)
// plus a fixed "Mere" last. The scanner stays the start destination. Detail screens keep their tab lit.
private const val ROUTE_SCAN = "scan"
private const val ROUTE_INVENTORY = "inventory?unknown={unknown}"
const val ROUTE_SHOPPING = "shopping"
private const val ROUTE_RECIPES = "recipes"
private const val ROUTE_PLAN = "plan"
private const val ROUTE_MORE = "more"
private const val ROUTE_PRODUCT = "product/{id}?register={register}"
private const val ROUTE_RECIPE = "recipe/{id}?servings={servings}&meal={meal}"
private const val ROUTE_RECIPE_EDIT = "recipe_edit?id={id}"
private const val ROUTE_OVERVIEW = "overview"
private const val ROUTE_ACTIVITY = "activity"
private const val ROUTE_ASSISTANT = "assistant"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_OFFERS = "offers"

@Composable
fun PantryRoot(container: AppContainer, navItems: List<String> = NavItemKeys.DEFAULT) {
    val loggedIn by container.tokens.loggedIn.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalImages provides container.images) {
        if (loggedIn) MainScaffold(container, navItems) else LoginScreen(container)
    }
}

@Composable
private fun NavIcon(item: NavItem, selected: Boolean) {
    Icon(if (selected) item.filled else item.outlined, contentDescription = null)
}

@Composable
private fun MainScaffold(container: AppContainer, navItems: List<String>) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val bar = remember(navItems) { NavItems.resolve(navItems) }
    val current = NavItems.tabOf(route, bar)

    /** The bottom of the back stack: the scanner, or the first bar item when the app started there. */
    // The start destination is chosen before the NavHost composes and is never popped, so it is the root.
    fun rootId(): Int = nav.graph.findStartDestination().id

    fun go(target: String) {
        nav.navigate(target) {
            popUpTo(rootId()) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Cold start opens the first bar item (the scanner by default) as the root, so Back from it leaves
    // the app. Decided before the NavHost composes, so the scanner (camera permission) never starts
    // underneath another tab. A launcher shortcut that is pending always starts on the scanner.
    val startRoute = remember {
        val first = bar.firstOrNull()?.route ?: ROUTE_SCAN
        when {
            container.requestedMode.value != null || container.requestedRoute.value != null -> ROUTE_SCAN
            first == "inventory" -> ROUTE_INVENTORY // the registered pattern carries the optional arg
            else -> first
        }
    }

    // Launcher shortcuts: "Scan in/out" open the scanner, "Shopping list" its tab.
    val requested by container.requestedMode.collectAsStateWithLifecycle()
    LaunchedEffect(requested) {
        if (requested != null && route != null && route != ROUTE_SCAN) go(ROUTE_SCAN)
    }
    val requestedRoute by container.requestedRoute.collectAsStateWithLifecycle()
    LaunchedEffect(requestedRoute) {
        requestedRoute?.let {
            container.requestedRoute.value = null
            go(it)
        }
    }

    val openProduct: (String) -> Unit = { id -> nav.navigate("product/$id") }
    fun openUnknown() {
        // No launchSingleTop: a fresh entry, so the unknown filter is read even when the
        // inventory is the root (Back then returns to the plain inventory).
        nav.navigate("inventory?unknown=true") {
            popUpTo(rootId())
        }
    }
    val back: () -> Unit = { nav.popBackStack() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                bar.forEach { item ->
                    val selected = current == item
                    NavigationBarItem(
                        selected = selected,
                        onClick = { go(item.route) },
                        icon = { NavIcon(item, selected) },
                        label = { BarLabel(stringResource(item.labelRes)) },
                        alwaysShowLabel = true,
                    )
                }
                NavigationBarItem(
                    selected = current == null,
                    onClick = { go(ROUTE_MORE) },
                    icon = { Icon(Icons.Filled.Menu, contentDescription = null) },
                    label = { BarLabel(stringResource(R.string.nav_more)) },
                    alwaysShowLabel = true,
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = startRoute, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable(ROUTE_SCAN) {
                val vm: ScannerViewModel = viewModel(factory = viewModelFactory { initializer { ScannerViewModel(container) } })
                ScannerScreen(vm, snackbar, onRegisterProduct = { id -> nav.navigate("product/$id?register=true") })
            }
            composable(
                ROUTE_INVENTORY,
                arguments = listOf(navArgument("unknown") { type = NavType.BoolType; defaultValue = false }),
            ) { backStack ->
                InventoryScreen(
                    container,
                    onOpenProduct = openProduct,
                    startUnknown = backStack.arguments?.getBoolean("unknown") ?: false,
                )
            }
            composable(
                ROUTE_PRODUCT,
                arguments = listOf(navArgument("register") { type = NavType.BoolType; defaultValue = false }),
            ) { backStack ->
                val id = backStack.arguments?.getString("id") ?: ""
                val register = backStack.arguments?.getBoolean("register") ?: false
                ProductDetailScreen(container, id, snackbar, register = register, onBack = back)
            }
            composable(ROUTE_SHOPPING) { ShoppingScreen(container, snackbar, onBack = back, onOpenOffers = { go(ROUTE_OFFERS) }) }
            composable(ROUTE_RECIPES) {
                RecipesScreen(
                    container, snackbar,
                    onOpen = { id -> nav.navigate("recipe/$id") },
                    onNew = { nav.navigate("recipe_edit") },
                    onPlan = { go(ROUTE_PLAN) },
                )
            }
            composable(ROUTE_PLAN) {
                PlanScreen(
                    container, snackbar,
                    onRecipes = { go(ROUTE_RECIPES) },
                    onOpenRecipe = { m ->
                        nav.navigate("recipe/${m.recipeId}?servings=${m.servings ?: ""}&meal=${m.id}")
                    },
                    onCombine = { d, slot -> nav.navigate("meal_combined/$d/$slot") },
                )
            }
            composable("meal_combined/{day}/{slot}") { backStack ->
                CombinedMealScreen(
                    container,
                    day = backStack.arguments?.getString("day").orEmpty(),
                    slot = backStack.arguments?.getString("slot").orEmpty(),
                    snackbar = snackbar,
                    onBack = back,
                )
            }
            composable(
                ROUTE_RECIPE,
                arguments = listOf(
                    navArgument("servings") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("meal") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { backStack ->
                val id = backStack.arguments?.getString("id") ?: ""
                RecipeDetailScreen(
                    container,
                    id = id,
                    servings = backStack.arguments?.getString("servings")?.toIntOrNull(),
                    mealId = backStack.arguments?.getString("meal")?.takeIf { it.isNotBlank() },
                    snackbar = snackbar,
                    onBack = back,
                    onEdit = { nav.navigate("recipe_edit?id=$id") },
                )
            }
            composable(
                ROUTE_RECIPE_EDIT,
                arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { backStack ->
                val id = backStack.arguments?.getString("id")
                RecipeEditScreen(container, id, snackbar, onBack = back, onSaved = { saved ->
                    nav.popBackStack()
                    if (id == null) nav.navigate("recipe/$saved")
                })
            }
            composable(ROUTE_MORE) {
                MoreScreen(
                    container,
                    items = NavItems.ALL - bar.toSet(),
                    // the scanner is the start destination: go back to it instead of stacking a second one
                    onOpen = { item -> if (item.route == ROUTE_SCAN) go(ROUTE_SCAN) else nav.navigate(item.route) },
                    onUnknown = { openUnknown() },
                    onSettings = { nav.navigate(ROUTE_SETTINGS) },
                )
            }
            composable(ROUTE_OFFERS) { OffersScreen(container, onOpenShopping = { go(ROUTE_SHOPPING) }) }
            composable(ROUTE_OVERVIEW) {
                OverviewScreen(
                    container, snackbar, onBack = back, onOpenProduct = openProduct,
                    onOpenUnknown = { openUnknown() },
                    onOpenShopping = { go(ROUTE_SHOPPING) },
                )
            }
            composable(ROUTE_ACTIVITY) { ActivityScreen(container, snackbar, onBack = back, onOpenProduct = openProduct) }
            composable(ROUTE_ASSISTANT) { AssistantScreen(container, snackbar) }
            composable(ROUTE_SETTINGS) { SettingsScreen(container, onBack = back) }
        }
    }
}

@Composable
private fun BarLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
