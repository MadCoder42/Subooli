package com.subooli.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subooli.app.model.AppLanguage
import com.subooli.app.model.ThemeMode
import com.subooli.app.ui.StudioScreen
import com.subooli.app.ui.theme.SubooliTheme
import com.subooli.app.viewmodel.SubooliViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            val viewModel: SubooliViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsState()

            val isDark = uiState.theme == ThemeMode.DARK
            val isRtl = uiState.language == AppLanguage.FA

            // Sync system bar icon contrast and immersive fullscreen mode
            LaunchedEffect(isDark, uiState.isFullscreen) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (uiState.isFullscreen) {
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.isAppearanceLightStatusBars = !isDark
                    controller.isAppearanceLightNavigationBars = !isDark
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            BackHandler(enabled = uiState.isFullscreen) {
                viewModel.setFullscreen(false)
            }

            SubooliTheme(darkTheme = isDark, isRtl = isRtl) {
                StudioScreen(viewModel = viewModel)
            }
        }
    }
}
