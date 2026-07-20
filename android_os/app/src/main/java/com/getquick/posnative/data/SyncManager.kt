package com.getquick.posnative.data

import android.net.ConnectivityManager
import android.net.Network
import com.getquick.posnative.api.ApiClient
import com.squareup.moshi.JsonEncodingException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Foreground "what-changed" polling loop + connectivity signal.
 *
 * Every [INTERVAL_MS] it hits GET /sync/version, which returns cheap opaque
 * version tokens per data domain. When the catalog token changes we pull a fresh
 * catalog; the customers token is exposed for observers (e.g. TopUp) to react to.
 * Each tick also flushes any queued offline sales.
 *
 * It also derives [offline]: whether the POS backend is currently unreachable, so the
 * UI can warn staff and disable the server-only actions (charge, top-up, points). Two
 * inputs feed ONE derived flow — the result is never written from two places (that races):
 *   - [transportUp]     — is there any active network at all (OS callback). Its absence
 *                         hard-overrides, so a stale in-flight 200 can't paint us online.
 *   - [serverReachable] — did the last poll actually reach the server (null = unknown yet).
 *
 * Best-effort: every network unit is wrapped in runCatching so a failed poll (offline,
 * server hiccup) never kills the loop. Runs only while the app is in the foreground —
 * App wires start()/stop() to the process lifecycle.
 */
class SyncManager(
    private val scope: CoroutineScope,
    private val session: SessionStore,
    private val apiClient: ApiClient,
    private val catalogRepo: CatalogRepo,
    private val saleRepo: SaleRepo,
    private val accountRepo: AccountRepo,
    private val connectivity: ConnectivityManager,
) {
    companion object {
        const val INTERVAL_MS = 7_000L

        /** Consecutive failed polls before we call the server unreachable (rides out a single blip). */
        private const val FAIL_STREAK_OFFLINE = 2
    }

    private var job: Job? = null
    private var baseUrlJob: Job? = null

    /** Last catalog token we acted on. Null on start → first tick always refreshes. */
    private var lastCatalog: String? = null

    /** Last accounts token we acted on, plus whether we've loaded the count at least once. */
    private var lastAccounts: String? = null
    private var accountsLoaded = false

    /** Latest customers token, for observers (future/extensibility). */
    val customersVersion = MutableStateFlow<String?>(null)

    /** How many open tickets exist server-side (tags running a tab). Drives the POS badge. */
    val openTicketCount = MutableStateFlow(0)

    // ---------- Connectivity ----------

    /** Is there any active network transport right now? Seeded in start(), kept fresh by the callback. */
    private val transportUp = MutableStateFlow(true)

    /** Did the last poll reach the server? null = not determined yet (cold start / logged out). */
    private val serverReachable = MutableStateFlow<Boolean?>(null)
    private var failStreak = 0

    /**
     * True when the POS backend can't be reached — the signal the UI banner + action guards read.
     * Transport-absence hard-overrides the poll (`!up ||`); a live link never forces online (the
     * server can still be down → [serverReachable] decides). Optimistic default (false) means no
     * cold-start / login-screen flash: we only flip to true on positive evidence.
     */
    val offline: StateFlow<Boolean> =
        combine(transportUp, serverReachable) { up, reachable -> !up || reachable == false }
            .stateIn(scope, SharingStarted.Eagerly, false)

    /** Wake the poll loop immediately — network regained, or the banner's tap-to-retry. Coalesced. */
    private val poke = Channel<Unit>(Channel.CONFLATED)
    fun pokeNow() { poke.trySend(Unit) }

    private var netCallback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (job?.isActive == true) return

        // Seed transport synchronously so the first frame isn't a false "offline" gap before the
        // async callback replays; then react to changes. onAvailable pokes (don't assume the server
        // is reachable from transport alone — let the poll confirm); onLost flips us offline instantly.
        transportUp.value = connectivity.activeNetwork != null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                transportUp.value = true
                pokeNow()
            }
            override fun onLost(network: Network) {
                transportUp.value = false
            }
        }
        runCatching { connectivity.registerDefaultNetworkCallback(cb) }
        netCallback = cb

        // A base-URL change points us at a different server — the old verdict is meaningless.
        baseUrlJob = scope.launch {
            session.baseUrlFlow.distinctUntilChanged().drop(1).collect {
                serverReachable.value = null
                failStreak = 0
                pokeNow()
            }
        }

        job = scope.launch {
            while (isActive) {
                tick()
                // Sleep INTERVAL_MS, but wake early on a poke (network regained / retry tap).
                withTimeoutOrNull(INTERVAL_MS) { poke.receive() }
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        baseUrlJob?.cancel(); baseUrlJob = null
        netCallback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        netCallback = null
    }

    private suspend fun tick() {
        if (session.token().isNullOrBlank()) {
            // Logged out (login screen) → no meaningful backend verdict; reset to "unknown".
            serverReachable.value = null
            failStreak = 0
            return
        }

        // The reachability probe: classify the /sync/version outcome by a TOTAL rule so no
        // exception falls through. "Offline" means transport unreachable, full stop — a server
        // that ANSWERS (HttpException 401/500, or a body Moshi can't parse) is still reachable;
        // those are app-level problems the action's own error handles, not a connectivity outage.
        // (JsonEncodingException extends IOException, hence the explicit exclusion.)
        val versionResult = runCatching { apiClient.api().syncVersion() }
        versionResult.fold(
            onSuccess = {
                serverReachable.value = true
                failStreak = 0
            },
            onFailure = { t ->
                if (t is IOException && t !is JsonEncodingException) {
                    if (++failStreak >= FAIL_STREAK_OFFLINE) serverReachable.value = false
                } else {
                    serverReachable.value = true
                    failStreak = 0
                }
            },
        )

        // Data refresh — independent of the reachability verdict, and (like before) never allowed
        // to kill the loop: a failed catalog pull is swallowed by its own runCatching.
        versionResult.getOrNull()?.let { v ->
            runCatching {
                val cat = v.versions.catalog
                if (cat != null && cat != lastCatalog) {
                    catalogRepo.refreshFromServer()
                    lastCatalog = cat
                }
                customersVersion.value = v.versions.customers

                // The open-ticket badge is derived from account balances; the accounts token
                // moves whenever a charge/top-up/void changes one. Re-pull the count only then
                // (and once on first tick), so a stable tab doesn't hit the endpoint every 7 s.
                val acc = v.versions.accounts
                if (!accountsLoaded || acc != lastAccounts) {
                    refreshOpenTicketCount()
                    lastAccounts = acc
                    accountsLoaded = true
                }
            }
        }

        runCatching { saleRepo.syncAll() }            // flush queued offline sales
    }

    /** Pull the current open-ticket count. Safe to call ad-hoc (e.g. when POS resumes). */
    suspend fun refreshOpenTicketCount() {
        accountRepo.openTickets().onSuccess { openTicketCount.value = it.count }
    }
}
