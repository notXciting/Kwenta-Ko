package com.kwentako.app.ui.lock

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.domain.logic.AppLockPolicy
import com.kwentako.app.domain.logic.PinHasher
import com.kwentako.app.util.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UnlockResult {
    data object Unlocked : UnlockResult
    data class Wrong(val attemptsLeft: Int) : UnlockResult
    data class Wait(val seconds: Long) : UnlockResult
}

/**
 * App-wide lock state. Locked on a cold start and after [AppLockPolicy.RELOCK_AFTER_MS] in the
 * background, when a PIN is set. [locked] is null until settings are read, so the UI treats
 * "unknown" as locked and never flashes the store's data.
 */
@Singleton
class AppLock @Inject constructor(
    private val settings: SettingsRepository,
    private val clock: AppClock,
) : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _locked = MutableStateFlow<Boolean?>(null)
    val locked: StateFlow<Boolean?> = _locked

    @Volatile private var enabled = false
    private var backgroundedAt: Long? = null
    private var failures = 0
    private var lastFailure = 0L

    init {
        scope.launch {
            var first = true
            settings.settings.collect { s ->
                enabled = s.appLockEnabled && s.pinHash != null
                if (first) _locked.value = enabled
                else if (!enabled) _locked.value = false
                first = false
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) { backgroundedAt = clock.nowMillis() }

    override fun onStart(owner: LifecycleOwner) {
        if (enabled && AppLockPolicy.shouldRelock(backgroundedAt, clock.nowMillis())) _locked.value = true
        backgroundedAt = null
    }

    suspend fun unlock(pin: String): UnlockResult {
        val wait = AppLockPolicy.waitMs(failures, lastFailure, clock.nowMillis())
        if (wait > 0) return UnlockResult.Wait((wait + 999) / 1000)
        if (failures >= AppLockPolicy.MAX_ATTEMPTS) failures = 0 // waited out: fresh tries
        return if (checkPin(pin)) {
            failures = 0
            _locked.value = false
            UnlockResult.Unlocked
        } else {
            failures++
            lastFailure = clock.nowMillis()
            if (failures >= AppLockPolicy.MAX_ATTEMPTS) UnlockResult.Wait(AppLockPolicy.LOCKOUT_MS / 1000)
            else UnlockResult.Wrong(AppLockPolicy.MAX_ATTEMPTS - failures)
        }
    }

    /** Called after the fingerprint / phone screen-lock prompt succeeded. */
    fun unlockWithBiometric() {
        failures = 0
        _locked.value = false
    }

    suspend fun checkPin(pin: String): Boolean {
        val s = settings.current()
        val hash = s.pinHash ?: return false
        val salt = s.pinSalt ?: return false
        return withContext(Dispatchers.Default) { PinHasher.verify(pin, salt, hash) }
    }

    /** Sets (or changes) the PIN and turns the lock on. */
    suspend fun setPin(pin: String) {
        require(PinHasher.isValidPin(pin))
        val salt = PinHasher.newSalt()
        val hash = withContext(Dispatchers.Default) { PinHasher.hash(pin, salt) }
        settings.update { it.copy(pinHash = hash, pinSalt = salt, appLockEnabled = true) }
    }

    /** Turns the lock off after checking the current PIN. */
    suspend fun disable(pin: String): Boolean {
        if (!checkPin(pin)) return false
        settings.update { it.copy(appLockEnabled = false, pinHash = null, pinSalt = null, biometricUnlock = false) }
        return true
    }
}

/**
 * Fingerprint/face with the phone's own screen lock as fallback, which doubles as the way back in
 * if the PIN is forgotten.
 */
object Biometrics {
    private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun available(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    fun prompt(activity: FragmentActivity, title: String, subtitle: String, onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
        )
    }
}
