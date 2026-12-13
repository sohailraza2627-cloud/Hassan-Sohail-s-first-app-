package com.example

import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.AcademyRoot
import com.example.ui.theme.AcademyManagerTheme
import com.example.ui.viewmodel.AppLockViewModel

class MainActivity : AppCompatActivity() {
    private val appLockViewModel: AppLockViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableHighRefreshRate()
        setContent {
            val isDarkMode by appLockViewModel.isDarkMode.collectAsStateWithLifecycle()

            AcademyManagerTheme(darkTheme = isDarkMode) {
                AcademyRoot(appLockViewModel = appLockViewModel)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            appLockViewModel.onAppBackgrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        appLockViewModel.onAppResumed()
    }

    private fun enableHighRefreshRate() {
        runCatching {
            val activeDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display ?: @Suppress("DEPRECATION") windowManager.defaultDisplay
            } else {
                @Suppress("DEPRECATION") windowManager.defaultDisplay
            }
            val currentMode = activeDisplay?.mode ?: return
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return

            if (bestMode.modeId != window.attributes.preferredDisplayModeId &&
                bestMode.refreshRate > currentMode.refreshRate
            ) {
                val params = window.attributes
                params.preferredDisplayModeId = bestMode.modeId
                window.attributes = params
            }
        }
    }
}
