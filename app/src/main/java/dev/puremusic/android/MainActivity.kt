package dev.puremusic.android

import android.content.Intent
import android.net.Uri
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedUri = intent.data
    }
}
