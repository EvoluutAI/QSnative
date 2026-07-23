package com.getquick.posnative

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.Room
import com.getquick.posnative.api.ApiClient
import com.getquick.posnative.data.AccountRepo
import com.getquick.posnative.data.AuthRepo
import com.getquick.posnative.data.CatalogRepo
import com.getquick.posnative.data.SaleRepo
import com.getquick.posnative.data.SessionStore
import com.getquick.posnative.data.SyncManager
import com.getquick.posnative.db.AppDb
import com.getquick.posnative.db.MIGRATION_7_8
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Application + manual ServiceLocator. Keeps the dependency graph trivial and
 * easy to follow without bringing in Hilt/Dagger for an MVP.
 */
class App : Application() {

    lateinit var sl: ServiceLocator
        private set

    override fun onCreate() {
        super.onCreate()
        sl = ServiceLocator(this)

        // Poll the "what-changed" endpoint only while the app is foreground.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { sl.syncManager.start() }
            override fun onStop(owner: LifecycleOwner) { sl.syncManager.stop() }
        })
    }
}

class ServiceLocator(ctx: Context) {

    /** App-scoped scope for background work that outlives any single screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val session: SessionStore = SessionStore(ctx)

    // Every schema change needs a migration here: the fallback wipes the device's Room data,
    // and unsynced sales in that queue exist nowhere else yet.
    val db: AppDb = Room.databaseBuilder(
        ctx.applicationContext, AppDb::class.java, "getquick.db"
    ).addMigrations(MIGRATION_7_8).fallbackToDestructiveMigration().build()

    val apiClient: ApiClient = ApiClient(session)

    private val connectivity: ConnectivityManager =
        ctx.getSystemService(ConnectivityManager::class.java)

    val catalogRepo: CatalogRepo by lazy { CatalogRepo(db.catalogDao(), apiClient, session) }
    val saleRepo:    SaleRepo    by lazy { SaleRepo(db.saleDao(), apiClient, session) }
    val accountRepo: AccountRepo by lazy { AccountRepo(apiClient, session) }
    val authRepo:    AuthRepo    by lazy { AuthRepo(apiClient, session, saleRepo) }

    val syncManager by lazy {
        SyncManager(appScope, session, apiClient, catalogRepo, saleRepo, accountRepo, connectivity)
    }
}

/** Convenience accessor for composables / VMs. */
val Context.sl: ServiceLocator
    get() = (applicationContext as App).sl
