package io.github.ttvclient.app.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.api.DevicePoll
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.TwitchIdClient
import io.github.ttvclient.api.TwitchSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface LoginState {
    data object Loading : LoginState
    data class Code(val userCode: String, val verificationUri: String, val expiresAtMs: Long) : LoginState
    data class Error(val message: String) : LoginState
    data object Done : LoginState
}

/**
 * Device Code Grant: shows a code, polls until the user approves it on another device,
 * and asks for a fresh code when one expires. [TwitchSession.account] then becomes non-null.
 */
class LoginViewModel(private val id: TwitchIdClient, private val session: TwitchSession) : ViewModel() {

    private val _state = MutableStateFlow<LoginState>(LoginState.Loading)
    val state: StateFlow<LoginState> = _state.asStateFlow()

    private var job: Job? = null

    init { start() }

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                while (!signInWithNewCode()) Unit
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LoginState.Error(e.message ?: e.toString())
            }
        }
    }

    /** True when signed in; false when the code expired or was denied and a new one is needed. */
    private suspend fun signInWithNewCode(): Boolean {
        _state.value = LoginState.Loading
        val code = id.requestDeviceCode(HelixClient.SCOPES)
        val expiresAt = System.currentTimeMillis() + code.expiresInSec * 1000L
        _state.value = LoginState.Code(code.userCode, code.verificationUri, expiresAt)
        var intervalMs = code.intervalSec * 1000L
        while (System.currentTimeMillis() < expiresAt) {
            delay(intervalMs)
            val poll = try {
                id.pollDeviceToken(code.deviceCode, HelixClient.SCOPES)
            } catch (e: IOException) {
                DevicePoll.Pending // a network blip shouldn't throw away a code the user may be typing
            }
            when (poll) {
                DevicePoll.Pending -> Unit
                DevicePoll.SlowDown -> intervalMs += 5_000
                is DevicePoll.Failed -> return false
                is DevicePoll.Authorized -> {
                    session.signIn(poll.tokens)
                    _state.value = LoginState.Done
                    return true
                }
            }
        }
        return false
    }
}
