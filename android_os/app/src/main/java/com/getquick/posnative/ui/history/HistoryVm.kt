package com.getquick.posnative.ui.history

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.db.SaleLineEntity
import com.getquick.posnative.db.SalesTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class Period(val label: String) { TODAY("Today"), YESTERDAY("Yesterday"), WEEK("7 days"), ALL("All") }

data class HistoryUi(
    val sales: List<SaleEntity> = emptyList(),
    val totals: SalesTotals = SalesTotals(),
    val period: Period = Period.TODAY,
    val expandedId: String? = null,
    val expandedLines: List<SaleLineEntity> = emptyList(),
    val syncing: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(HistoryUi())
    val ui = _ui.asStateFlow()

    private val periodFlow = MutableStateFlow(Period.TODAY)

    init {
        viewModelScope.launch {
            periodFlow.flatMapLatest { p ->
                val since = sinceFor(p)
                if (since == null) sl.saleRepo.observeRecent(500)
                else sl.saleRepo.observeSince(since)
            }.collect { sales ->
                _ui.update { it.copy(sales = sales) }
            }
        }
        viewModelScope.launch {
            periodFlow.flatMapLatest { p ->
                sl.saleRepo.observeTotalsSince(sinceFor(p) ?: "1970-01-01T00:00:00Z")
            }.collect { totals ->
                _ui.update { it.copy(totals = totals) }
            }
        }
        viewModelScope.launch {
            periodFlow.collect { p -> _ui.update { it.copy(period = p) } }
        }
    }

    fun setPeriod(p: Period) { periodFlow.value = p }

    fun toggle(id: String) {
        viewModelScope.launch {
            if (_ui.value.expandedId == id) {
                _ui.update { it.copy(expandedId = null, expandedLines = emptyList()) }
            } else {
                val lines = sl.saleRepo.linesFor(id)
                _ui.update { it.copy(expandedId = id, expandedLines = lines) }
            }
        }
    }

    fun retrySync() {
        viewModelScope.launch {
            _ui.update { it.copy(syncing = true) }
            runCatching { sl.saleRepo.syncAll() }
            _ui.update { it.copy(syncing = false) }
        }
    }

    private fun sinceFor(period: Period): String? {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        when (period) {
            Period.ALL -> return null
            Period.TODAY -> {
                cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            }
            Period.YESTERDAY -> {
                cal.add(Calendar.DAY_OF_MONTH, -1)
                cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            }
            Period.WEEK -> cal.add(Calendar.DAY_OF_MONTH, -7)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(cal.time)
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HistoryVm(ctx.applicationContext, sl) as T
    }
}
