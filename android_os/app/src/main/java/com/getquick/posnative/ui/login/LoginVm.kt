package com.getquick.posnative.ui.login

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUi(
    val pin: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val baseUrl: String = "",
)

class LoginVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUi())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.update { it.copy(baseUrl = sl.session.baseUrl()) }
        }
    }

    fun onKey(key: String) {
        _state.update { s ->
            val cur = s.pin
            val next = when (key) {
                "del" -> if (cur.isNotEmpty()) cur.dropLast(1) else cur
                "clr" -> ""
                else  -> if (cur.length < 8 && key.length == 1 && key[0].isDigit()) cur + key else cur
            }
            s.copy(pin = next, error = null)
        }
    }

    fun signIn(onSuccess: () -> Unit) {
        val pin = _state.value.pin
        if (pin.length < 4) {
            _state.update { it.copy(error = "PIN must be 4–8 digits.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            sl.authRepo.login(ctx, pin)
                .onSuccess {
                    _state.update { it.copy(loading = false) }
                    onSuccess()
                }
                .onFailure { t ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = t.message?.let { m -> "Sign in failed: $m" } ?: "Sign in failed",
                            pin = "",
                        )
                    }
                }
        }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LoginVm(ctx.applicationContext, sl) as T
        }
    }
}
