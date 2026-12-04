package com.kwentako.app

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.kwentako.app.ui.lock.AppLock
import com.kwentako.app.ui.lock.Biometrics
import com.kwentako.app.ui.lock.LockScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kwentako.app.data.repository.SettingsRepository
import com.kwentako.app.data.repository.ThemeMode
import com.kwentako.app.ui.components.LocalCurrency
import com.kwentako.app.ui.components.UserMessenger
import com.kwentako.app.ui.navigation.KwentaKoRoot
import com.kwentako.app.ui.navigation.Routes
import com.kwentako.app.ui.theme.KwentaKoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var messenger: UserMessenger
    @Inject lateinit var appLock: AppLock

    /** Screen requested by a tapped notification, consumed once navigation has happened. */
    private var pendingRoute by mutableStateOf<String?>(null)

    /** Shows the app in the language chosen in Settings. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.kwentako.app.util.AppLocale.wrap(newBase))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pendingRoute = intent.getStringExtra(EXTRA_ROUTE)
        enableEdgeToEdge()
        setContent {
            // null until DataStore has been read once, so we never flash the wrong first screen
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
            val current = settings ?: return@setContent
            val dark = when (current.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status/navigation bar icons follow the app's light/dark choice, not only the phone's.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                )
            }
            val start = remember { if (current.onboardingDone) Routes.HOME else Routes.ONBOARDING }
            val lockState by appLock.locked.collectAsStateWithLifecycle()
            // Unknown (null) counts as locked, so data never flashes before the lock appears.
            val showLock = current.appLockEnabled && current.pinHash != null && lockState != false
            KwentaKoTheme(darkTheme = dark, largeText = current.largeText, colorTheme = current.colorTheme) {
                CompositionLocalProvider(LocalCurrency provides current.currencySymbol) {
                    Surface {
                        Box(Modifier.fillMaxSize()) {
                            Box(if (showLock) Modifier.clearAndSetSemantics { } else Modifier) {
                                KwentaKoRoot(
                                    messenger, start,
                                    pendingRoute = pendingRoute.takeIf { current.onboardingDone && !showLock },
                                    onRouteHandled = { pendingRoute = null },
                                )
                            }
                            if (showLock) {
                                val title = stringResource(R.string.lock_prompt_title)
                                val subtitle = stringResource(R.string.lock_prompt_subtitle)
                                LockScreen(
                                    businessName = current.businessName,
                                    biometricEnabled = current.biometricUnlock && Biometrics.available(this@MainActivity),
                                    onPin = { appLock.unlock(it) },
                                    onBiometric = { Biometrics.prompt(this@MainActivity, title, subtitle) { appLock.unlockWithBiometric() } },
                                    onBack = { moveTaskToBack(true) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** Intent extra with a navigation route, set by notifications. */
        const val EXTRA_ROUTE = "com.kwentako.app.ROUTE"
    }
}
