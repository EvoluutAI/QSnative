package com.getquick.posnative

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.getquick.posnative.api.ApiClient
import com.getquick.posnative.data.AccountRepo
import com.getquick.posnative.data.AuthRepo
import com.getquick.posnative.data.CatalogRepo
import com.getquick.posnative.data.SaleRepo
import com.getquick.posnative.data.SessionStore
import com.getquick.posnative.data.TicketRepo
import com.getquick.posnative.db.AppDb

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
    }
}

class ServiceLocator(ctx: Context) {

    val session: SessionStore = SessionStore(ctx)

    val db: AppDb = Room.databaseBuilder(
        ctx.applicationContext, AppDb::class.java, "getquick.db"
    ).fallbackToDestructiveMigration().build()

    val apiClient: ApiClient = ApiClient(session)

    val catalogRepo: CatalogRepo by lazy { CatalogRepo(db.catalogDao(), apiClient, session) }
    val saleRepo:    SaleRepo    by lazy { SaleRepo(db.saleDao(), apiClient, session) }
    val ticketRepo:  TicketRepo  by lazy { TicketRepo(db.ticketDao(), session) }
    val accountRepo: AccountRepo by lazy { AccountRepo(apiClient, session) }
    val authRepo:    AuthRepo    by lazy { AuthRepo(apiClient, session, saleRepo) }
}

/** Convenience accessor for composables / VMs. */
val Context.sl: ServiceLocator
    get() = (applicationContext as App).sl
