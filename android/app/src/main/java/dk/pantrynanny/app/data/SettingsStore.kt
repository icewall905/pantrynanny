package dk.pantrynanny.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dk.pantrynanny.app.domain.ScanDeduplicator
import dk.pantrynanny.app.domain.ScanMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

const val DEFAULT_SERVER_URL = ""

/** Light / dark choice ("system", "light", "dark" in DataStore). */
enum class ThemeMode {
    System, Light, Dark;

    val key: String get() = name.lowercase()

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: System
    }
}

/** Bottom-bar items: keys of the UI's NavItem registry (MainActivity). "Mere" is always added last. */
object NavItemKeys {
    val ALL = listOf("scan", "inventory", "shopping", "offers", "recipes", "plan", "assistant", "overview", "activity")
    val DEFAULT = listOf("scan", "inventory", "shopping", "offers", "recipes")
    const val MIN = 2
    const val MAX = 5

    /** Known keys only, no duplicates, at most [MAX]; fewer than [MIN] falls back to [DEFAULT]. */
    fun sanitize(keys: List<String>): List<String> {
        val clean = keys.map { it.trim() }.filter { it in ALL }.distinct().take(MAX)
        return if (clean.size < MIN) DEFAULT else clean
    }

    fun parse(stored: String?): List<String> =
        if (stored == null) DEFAULT else sanitize(stored.split(','))
}

const val MAX_RECENT_SEARCHES = 8

data class AppSettings(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val deviceId: String? = null,
    val mode: ScanMode = ScanMode.ADD,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    /** Scan with the front (selfie) camera instead of the rear one. */
    val frontCamera: Boolean = false,
    val defaultLocationId: String? = null,
    /** Also decode CODE_128 / ITF etc. (more misreads); default off = retail EAN/UPC only. */
    val otherBarcodeTypes: Boolean = false,
    /** User override; null = use the household setting from the server. */
    val rearmMsOverride: Int? = null,
    val syncCursor: String? = null,
    val serverRearmMs: Int = ScanDeduplicator.DEFAULT_REARM_MS.toInt(),
    val serverRemoveTimeoutMin: Int = 10,
    val userLabel: String? = null,
    val lastPullAtMs: Long = 0L,
    /** "serverUrl|householdId" the local database belongs to. */
    val cacheOwner: String? = null,
    val themeMode: ThemeMode = ThemeMode.System,
    /** Material You (wallpaper) colours on Android 12+; off = PN green brand (opt-in). */
    val dynamicColor: Boolean = false,
    /** Bottom-bar item keys in order (see [NavItemKeys]). */
    val navItems: List<String> = NavItemKeys.DEFAULT,
    val offersAntiInflammatory: Boolean = false,
    val offersNonFood: Boolean = false,
    /** Newest first, at most [MAX_RECENT_SEARCHES]. */
    val offersRecentSearches: List<String> = emptyList(),
    val offersSelectedStores: Set<String> = emptySet(),
    /** Shopping list grouping: "Store", "Aisle" or "None". */
    val shoppingGroupBy: String = "Store",
    /** Shopping list order: "Aisle" (walking order), "Newest", "Az" or "Price". */
    val shoppingSort: String = "Aisle",
    /** "Shopping at" store; null = all stores. */
    val shoppingAtStore: String? = null,
    /** Inventory order: "storage", "category", "name", "expiry" or "low" (per device). */
    val inventorySort: String = "storage",
    /** Category ids hidden from the inventory list (per device). */
    val hiddenCategoryIds: Set<String> = emptySet(),
) {
    val effectiveRearmMs: Int
        get() = (rearmMsOverride ?: serverRearmMs)
            .coerceIn(ScanDeduplicator.MIN_REARM_MS.toInt(), ScanDeduplicator.MAX_REARM_MS.toInt())
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val deviceId = stringPreferencesKey("device_id")
        val mode = stringPreferencesKey("scan_mode")
        val sound = booleanPreferencesKey("sound")
        val vibrate = booleanPreferencesKey("vibrate")
        val frontCamera = booleanPreferencesKey("front_camera")
        val defaultLocation = stringPreferencesKey("default_location")
        val otherTypes = booleanPreferencesKey("other_barcode_types")
        val rearm = intPreferencesKey("rearm_ms")
        val cursor = stringPreferencesKey("sync_cursor")
        val serverRearm = intPreferencesKey("server_rearm_ms")
        val serverTimeout = intPreferencesKey("server_remove_timeout_min")
        val userLabel = stringPreferencesKey("user_label")
        val lastPull = longPreferencesKey("last_pull_at")
        val cacheOwner = stringPreferencesKey("cache_owner")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val navItems = stringPreferencesKey("nav_items")
        val offersAntiInflammatory = booleanPreferencesKey("offers_anti_inflammatory")
        val offersNonFood = booleanPreferencesKey("offers_non_food")
        val offersRecent = stringPreferencesKey("offers_recent_searches")
        val offersStores = stringSetPreferencesKey("offers_selected_stores")
        val shoppingGroupBy = stringPreferencesKey("shopping_group_by")
        val shoppingSort = stringPreferencesKey("shopping_sort")
        val shoppingAtStore = stringPreferencesKey("shopping_at_store")
        val inventorySort = stringPreferencesKey("inventory_sort")
        val hiddenCategories = stringSetPreferencesKey("inventory_hidden_categories")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            serverUrl = p[Keys.serverUrl] ?: DEFAULT_SERVER_URL,
            deviceId = p[Keys.deviceId],
            mode = ScanMode.fromKey(p[Keys.mode]),
            sound = p[Keys.sound] ?: true,
            vibrate = p[Keys.vibrate] ?: true,
            frontCamera = p[Keys.frontCamera] ?: false,
            defaultLocationId = p[Keys.defaultLocation],
            otherBarcodeTypes = p[Keys.otherTypes] ?: false,
            rearmMsOverride = p[Keys.rearm],
            syncCursor = p[Keys.cursor],
            serverRearmMs = p[Keys.serverRearm] ?: ScanDeduplicator.DEFAULT_REARM_MS.toInt(),
            serverRemoveTimeoutMin = p[Keys.serverTimeout] ?: 10,
            userLabel = p[Keys.userLabel],
            lastPullAtMs = p[Keys.lastPull] ?: 0L,
            cacheOwner = p[Keys.cacheOwner],
            themeMode = ThemeMode.fromKey(p[Keys.themeMode]),
            dynamicColor = p[Keys.dynamicColor] ?: false,
            navItems = NavItemKeys.parse(p[Keys.navItems]),
            offersAntiInflammatory = p[Keys.offersAntiInflammatory] ?: false,
            offersNonFood = p[Keys.offersNonFood] ?: false,
            offersRecentSearches = p[Keys.offersRecent]?.split('\n')?.filter { it.isNotBlank() }.orEmpty(),
            offersSelectedStores = p[Keys.offersStores].orEmpty(),
            shoppingGroupBy = p[Keys.shoppingGroupBy] ?: "Store",
            shoppingSort = p[Keys.shoppingSort] ?: "Aisle",
            shoppingAtStore = p[Keys.shoppingAtStore],
            inventorySort = p[Keys.inventorySort] ?: "storage",
            hiddenCategoryIds = p[Keys.hiddenCategories].orEmpty(),
        )
    }

    suspend fun current(): AppSettings = flow.first()

    /** Stable per-install device id (UUID), created on first use. */
    suspend fun ensureDeviceId(): String {
        current().deviceId?.let { return it }
        var result = ""
        context.dataStore.edit { p ->
            val existing = p[Keys.deviceId]
            if (existing != null) {
                result = existing
            } else {
                result = UUID.randomUUID().toString()
                p[Keys.deviceId] = result
            }
        }
        return result
    }

    suspend fun setServerUrl(url: String) = context.dataStore.edit { it[Keys.serverUrl] = url.trim().trimEnd('/') }
    suspend fun setMode(mode: ScanMode) = context.dataStore.edit { it[Keys.mode] = mode.name.lowercase() }
    suspend fun setSound(on: Boolean) = context.dataStore.edit { it[Keys.sound] = on }
    suspend fun setVibrate(on: Boolean) = context.dataStore.edit { it[Keys.vibrate] = on }
    suspend fun setOtherBarcodeTypes(on: Boolean) = context.dataStore.edit { it[Keys.otherTypes] = on }
    suspend fun setFrontCamera(on: Boolean) = context.dataStore.edit { it[Keys.frontCamera] = on }
    suspend fun setDefaultLocation(id: String?) = context.dataStore.edit {
        if (id == null) it.remove(Keys.defaultLocation) else it[Keys.defaultLocation] = id
    }

    suspend fun setRearmOverride(ms: Int?) = context.dataStore.edit {
        if (ms == null) it.remove(Keys.rearm) else it[Keys.rearm] = ms
    }

    suspend fun setCursor(cursor: String?) = context.dataStore.edit {
        if (cursor == null) it.remove(Keys.cursor) else it[Keys.cursor] = cursor
    }

    suspend fun setCacheOwner(owner: String?) = context.dataStore.edit {
        if (owner == null) it.remove(Keys.cacheOwner) else it[Keys.cacheOwner] = owner
    }

    suspend fun setLastPull(ms: Long) = context.dataStore.edit { it[Keys.lastPull] = ms }
    suspend fun setUserLabel(label: String?) = context.dataStore.edit {
        if (label == null) it.remove(Keys.userLabel) else it[Keys.userLabel] = label
    }

    suspend fun setServerSettings(rearmMs: Int, removeTimeoutMin: Int) = context.dataStore.edit {
        it[Keys.serverRearm] = rearmMs
        it[Keys.serverTimeout] = removeTimeoutMin
    }

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.themeMode] = mode.key }
    suspend fun setDynamicColor(on: Boolean) = context.dataStore.edit { it[Keys.dynamicColor] = on }

    /** Saves the bar items (sanitised); null resets to the default. */
    suspend fun setNavItems(keys: List<String>?) = context.dataStore.edit {
        if (keys == null) it.remove(Keys.navItems) else it[Keys.navItems] = NavItemKeys.sanitize(keys).joinToString(",")
    }

    suspend fun setOffersAntiInflammatory(on: Boolean) = context.dataStore.edit { it[Keys.offersAntiInflammatory] = on }
    suspend fun setOffersNonFood(on: Boolean) = context.dataStore.edit { it[Keys.offersNonFood] = on }

    suspend fun setOffersRecentSearches(searches: List<String>) = context.dataStore.edit {
        it[Keys.offersRecent] = searches.map { s -> s.replace('\n', ' ').trim() }
            .filter { s -> s.isNotEmpty() }
            .distinctBy { s -> s.lowercase() }
            .take(MAX_RECENT_SEARCHES)
            .joinToString("\n")
    }

    /** Puts [query] first in the recent searches (case-insensitive dedupe, max [MAX_RECENT_SEARCHES]). */
    suspend fun addOffersRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        setOffersRecentSearches(listOf(q) + current().offersRecentSearches)
    }

    suspend fun setOffersSelectedStores(stores: Set<String>) = context.dataStore.edit { it[Keys.offersStores] = stores }
    suspend fun setShoppingGroupBy(groupBy: String) = context.dataStore.edit { it[Keys.shoppingGroupBy] = groupBy }
    suspend fun setShoppingSort(sort: String) = context.dataStore.edit { it[Keys.shoppingSort] = sort }
    suspend fun setInventorySort(sort: String) = context.dataStore.edit { it[Keys.inventorySort] = sort }
    /** Read-modify-write inside one datastore transaction, so quick toggles never overwrite each other. */
    suspend fun updateHiddenCategoryIds(transform: (Set<String>) -> Set<String>) = context.dataStore.edit {
        it[Keys.hiddenCategories] = transform(it[Keys.hiddenCategories].orEmpty())
    }

    suspend fun setHiddenCategoryIds(ids: Set<String>) = context.dataStore.edit { it[Keys.hiddenCategories] = ids }
    suspend fun setShoppingAtStore(store: String?) = context.dataStore.edit {
        if (store.isNullOrBlank()) it.remove(Keys.shoppingAtStore) else it[Keys.shoppingAtStore] = store
    }
}
