package com.example

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.firebase.configureAppCheck
import com.example.service.SapnaWakeWordService
import com.example.ui.SapnaScreen
import com.example.ui.theme.SapnaTheme
import com.example.viewmodel.SapnaViewModel

class MainActivity : ComponentActivity() {

    private val sapnaViewModel: SapnaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or ViewModel operations.
        configureAppCheck(this, intent)
        handleWakeLaunchIntent(intent)

        enableEdgeToEdge()
        setContent {
            val preferences by sapnaViewModel.preferences.collectAsStateWithLifecycle()
            SapnaTheme(themeStyle = preferences.themeStyle) {
                SapnaScreen(viewModel = sapnaViewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        sapnaViewModel.onAppForegroundChanged(true)
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            sapnaViewModel.onAppForegroundChanged(false)
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        handleWakeLaunchIntent(intent)
    }

    private fun handleWakeLaunchIntent(launchIntent: Intent?) {
        val isWakeLaunch = launchIntent?.getBooleanExtra(
            SapnaWakeWordService.EXTRA_WAKE_ACTIVATED,
            false,
        ) == true
        if (!isWakeLaunch) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val keyguard = getSystemService(KeyguardManager::class.java)
            keyguard?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        val autoFind = launchIntent.getBooleanExtra(
            SapnaWakeWordService.EXTRA_AUTO_FIND_MODE,
            false,
        )
        sapnaViewModel.onWakeActivatedFromIntent(findMode = autoFind)
    }
}
