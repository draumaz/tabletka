package xyz.draumaz.tabletka

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import xyz.draumaz.tabletka.data.store.TabletkaRepository
import xyz.draumaz.tabletka.design.DraumazTheme
import xyz.draumaz.tabletka.settings.PreferenceStore

class MainActivity : ComponentActivity() {
    private lateinit var repository: TabletkaRepository
    private var deepLinkUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        val prefs = PreferenceStore(applicationContext)
        repository = TabletkaRepository(applicationContext)
        deepLinkUrl = intent?.dataString

        setContent {
            DraumazTheme(prefs.value) {
                val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                App(
                    prefs = prefs.value,
                    messages = remember { SnackbarHostState() },
                    update = prefs::update,
                    repository = repository,
                    pendingDeepLink = deepLinkUrl,
                    onConsumeDeepLink = { deepLinkUrl = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { deepLinkUrl = it }
    }
}
