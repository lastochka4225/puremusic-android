package dev.puremusic.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.puremusic.android.ui.AppRoot
import dev.puremusic.android.ui.PureMusicTheme

class MainActivity : ComponentActivity() {
    private var sharedUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighestRefreshRate()
        enableEdgeToEdge()
        sharedUri = intent?.data
        setContent {
            val vm: AppViewModel = viewModel()
            PureMusicTheme {
                LaunchedEffect(sharedUri) {
                    sharedUri?.let { uri ->
                        vm.importUris(listOf(uri))
                        sharedUri = null
                    }
                }
                AppRoot(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestHighestRefreshRate()
    }

    /**
     * Просит у системы максимальную частоту обновления экрана (120 Гц и выше), чтобы
     * Compose-анимации и пролистывания шли на каждом кадре vsync, а не на 60/90 Гц по умолчанию.
     * На Android 11+ выставляется `preferredRefreshRate` (по документации эквивалент
     * `Surface.setFrameRate(rate, Default, OnlyIfSeamless)`), ниже — `preferredDisplayModeId`
     * с режимом наибольшей частоты при текущем разрешении.
     */
    private fun requestHighestRefreshRate() {
        val window = window ?: return
        val modes = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display?.supportedModes?.toList()
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.supportedModes?.toList()
            }
        }.getOrNull().orEmpty()
        val peak = modes.maxOfOrNull { it.refreshRate }?.takeIf { it > 0f } ?: DEFAULT_REFRESH_RATE
        val attrs = window.attributes
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            attrs.preferredRefreshRate = peak
        } else {
            @Suppress("DEPRECATION")
            val current = windowManager.defaultDisplay.mode
            val best = modes
                .filter {
                    it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: modes.maxByOrNull { it.refreshRate }
            if (best != null) attrs.preferredDisplayModeId = best.modeId
            if (best != null) attrs.preferredRefreshRate = best.refreshRate
        }
        window.attributes = attrs
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedUri = intent.data
    }

    private companion object {
        const val DEFAULT_REFRESH_RATE = 120f
    }
}
