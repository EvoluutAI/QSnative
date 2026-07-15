package com.getquick.posnative.ui.enroll

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.ApiException
import com.getquick.posnative.api.CustomerDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class EnrollStep { DETAILS, PHOTO, CONFIRM }

data class EnrollUi(
    val keyfob: String = "",
    val step: EnrollStep = EnrollStep.DETAILS,
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val contactable: Boolean = true,    // opted in to event updates (staff asks the guest)
    val photo: File? = null,
    val submitting: Boolean = false,
    val error: String? = null,
    val created: CustomerDto? = null,   // non-null once enrollment succeeds
) {
    val nameOk: Boolean get() = name.trim().isNotEmpty()
    val canSubmit: Boolean get() = nameOk && photo != null && !submitting
}

class EnrollVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
    keyfob: String,
) : ViewModel() {

    private val _ui = MutableStateFlow(EnrollUi(keyfob = keyfob))
    val ui = _ui.asStateFlow()

    fun setName(s: String)  = _ui.update { it.copy(name = s, error = null) }
    fun setEmail(s: String) = _ui.update { it.copy(email = s, error = null) }
    fun setPhone(s: String) = _ui.update { it.copy(phone = s, error = null) }
    fun setContactable(v: Boolean) = _ui.update { it.copy(contactable = v) }

    fun toPhoto() {
        if (!_ui.value.nameOk) {
            _ui.update { it.copy(error = "Enter the customer's name first.") }
            return
        }
        _ui.update { it.copy(step = EnrollStep.PHOTO, error = null) }
    }

    fun toDetails() = _ui.update { it.copy(step = EnrollStep.DETAILS, error = null) }

    fun onPhotoCaptured(file: File) = _ui.update {
        it.discardPhoto()
        it.copy(photo = file, step = EnrollStep.CONFIRM, error = null)
    }

    /** Back to the viewfinder; the rejected shot is deleted rather than left in the cache. */
    fun retakePhoto() = _ui.update {
        it.discardPhoto()
        it.copy(photo = null, step = EnrollStep.PHOTO, error = null)
    }

    fun submit() {
        val s = _ui.value
        val photo = s.photo
        if (!s.nameOk) { _ui.update { it.copy(error = "Enter the customer's name.") }; return }
        if (photo == null) { _ui.update { it.copy(error = "Take a photo of the customer.") }; return }

        viewModelScope.launch {
            _ui.update { it.copy(submitting = true, error = null) }
            sl.accountRepo.enroll(
                keyfob = s.keyfob,
                name   = s.name.trim(),
                email  = s.email.trim(),
                phone  = s.phone.trim(),
                contactable = s.contactable,
                photo  = photo,
            ).onSuccess { resp ->
                photo.delete()
                _ui.update { it.copy(submitting = false, created = resp.customer, photo = null) }
            }.onFailure { t ->
                _ui.update { it.copy(submitting = false, error = messageFor(t)) }
            }
        }
    }

    private fun messageFor(t: Throwable): String = when {
        t !is ApiException -> "Couldn't reach the server. Check the connection and try again."
        t.error == "already_enrolled"  -> "That keyfob already belongs to a customer."
        t.error == "photo_rejected"    -> "The photo was rejected: ${t.detail ?: "unsupported image"}"
        t.error == "photo_required"    -> "A photo is required."
        t.error == "invalid_email"     -> "That email address doesn't look right."
        t.error == "name_required"     -> "Enter the customer's name."
        t.error == "invalid_keyfob"    -> "That keyfob id isn't valid."
        t.error == "unauthorized"      -> "Your session expired. Sign in again."
        else -> "Enrollment failed (${t.error ?: "http ${t.status}"})."
    }

    /** Cache-dir shots pile up otherwise — the OS only clears them under storage pressure. */
    private fun EnrollUi.discardPhoto() { photo?.delete() }

    override fun onCleared() {
        _ui.value.photo?.delete()
        super.onCleared()
    }

    class Factory(
        private val ctx: Context,
        private val sl: ServiceLocator,
        private val keyfob: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EnrollVm(ctx.applicationContext, sl, keyfob) as T
    }
}
