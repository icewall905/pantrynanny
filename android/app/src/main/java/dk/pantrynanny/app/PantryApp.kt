package dk.pantrynanny.app

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dk.pantrynanny.app.data.local.Migrations
import dk.pantrynanny.app.domain.LastCountedGuard
import android.app.Application
import androidx.room.Room
import dk.pantrynanny.app.data.BarcodeLookup
import dk.pantrynanny.app.data.CacheWriter
import dk.pantrynanny.app.data.ImageRepository
import dk.pantrynanny.app.data.InventoryRepository
import dk.pantrynanny.app.data.NetworkMonitor
import dk.pantrynanny.app.data.ScanRepository
import dk.pantrynanny.app.data.SettingsStore
import dk.pantrynanny.app.data.Snapshots
import dk.pantrynanny.app.data.ShoppingRepository
import dk.pantrynanny.app.data.SyncRepository
import dk.pantrynanny.app.data.TokenStore
import dk.pantrynanny.app.data.local.AppDatabase
import dk.pantrynanny.app.data.remote.ApiClient
import dk.pantrynanny.app.domain.ScanMode
import dk.pantrynanny.app.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dk.pantrynanny.app.ui.design.pantryImageLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PantryApp : Application(), SingletonImageLoader.Factory {
    /** Lazy + thread-safe: WorkManager workers may touch it before/while onCreate runs. */
    val container: AppContainer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { AppContainer(this) }

    /** Server URL for Coil's server-relative image URLs; kept current from settings. */
    @Volatile private var imageServerUrl: String = ""

    override fun onCreate() {
        super.onCreate()
        container.start()
        container.appScope.launch {
            container.settings.flow.map { it.serverUrl }.distinctUntilChanged().collect { imageServerUrl = it }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = pantryImageLoader(context) { imageServerUrl }
}

/** Manual dependency injection: one instance of everything, created in [PantryApp]. */
class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val db: AppDatabase = Room.databaseBuilder(app, AppDatabase::class.java, "pantrynanny.db")
        .addMigrations(Migrations.MIGRATION_1_2, Migrations.MIGRATION_2_3)
        .build()
    val settings = SettingsStore(app)
    val tokens = TokenStore(app)
    val api = ApiClient(settings, tokens, imageCacheDir = java.io.File(app.cacheDir, "images"))
    val images = ImageRepository(api)
    val cache = CacheWriter(db)
    val shoppingRepository = ShoppingRepository(api, java.io.File(app.filesDir, "shopping.json"))
    val offersRepository = dk.pantrynanny.app.data.OffersRepository(api, app.filesDir, appScope)
    val recipeSuggestCache = dk.pantrynanny.app.data.RecipeSuggestCache(java.io.File(app.filesDir, "recipe_suggest"))
    val syncRepository = SyncRepository(db, api, settings, tokens, cache, shoppingRepository)
    val scanRepository = ScanRepository(db)
    val barcodeLookup = BarcodeLookup(api, cache, scanRepository)

    /** "Never count the same item twice in succession" state, shared by scanner and detail screen. */
    val scanGuard = LastCountedGuard { SystemClock.elapsedRealtime() }
    val inventoryRepository = InventoryRepository(api, cache)
    val network = NetworkMonitor(app)
    val scheduler = SyncScheduler(app)
    val snapshots = Snapshots(app, db, api, cache)

    /** Scanner mode asked for by a launcher shortcut; the scanner consumes it (sets back to null). */
    val requestedMode = MutableStateFlow<ScanMode?>(null)

    /** A tab a launcher shortcut asked for ("Indkøbsliste"); consumed by the navigation. */
    val requestedRoute = MutableStateFlow<String?>(null)

    private val syncTrigger = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        // Debounced foreground sync: a burst of scans is uploaded as one batch ~1.5 s after the last scan.
        appScope.launch {
            for (ignored in syncTrigger) {
                delay(1500)
                syncTrigger.tryReceive() // collapse triggers that arrived during the delay
                syncRepository.syncNow()
                snapshots.flush() // photos of unknown scans whose placeholder now exists
            }
        }
        // App-wide foreground/background (not tied to the scanner screen being composed).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = scanGuard.onBackgrounded()
            override fun onStart(owner: LifecycleOwner) {
                scanGuard.onForegrounded()
                requestSync()
            }
        })
        scheduler.schedulePeriodic()
        network.start { if (tokens.token() != null) requestSync() }
        if (tokens.token() != null) requestSync()
    }

    /** Called after every scan / edit / connectivity change. Never blocks the caller. */
    fun requestSync() {
        if (tokens.token() == null) return
        scheduler.enqueueOneTime()
        syncTrigger.trySend(Unit)
    }

    fun syncNowManually() {
        appScope.launch { syncRepository.syncNow(forcePull = true) }
    }

    /** First sync after login: always starts from a fresh snapshot. */
    fun onLoggedIn() {
        appScope.launch {
            settings.setCursor(null)
            scheduler.schedulePeriodic()
            syncRepository.syncNow(forcePull = true)
        }
    }

    /** Revokes the token (best effort), clears every local table - including queued ops. */
    suspend fun logout() {
        api.logout()
        tokens.clear()
        scheduler.cancelAll()
        wipeLocalData()
        settings.setUserLabel(null)
    }

    /** Clears the cache, queued ops and history. Waits for any running sync first (sync mutex). */
    suspend fun wipeLocalData() {
        syncRepository.exclusive {
            settings.setCursor(null)
            settings.setCacheOwner(null)
            shoppingRepository.clear()
            offersRepository.reset()
            withContext(Dispatchers.IO) {
                recipeSuggestCache.clear()
                db.clearAllTables()
            }
        }
    }

    val isDebuggable: Boolean
        get() = (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
