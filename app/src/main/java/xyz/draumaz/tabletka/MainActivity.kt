package xyz.draumaz.tabletka

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import xyz.draumaz.tabletka.design.DraumazTheme
import xyz.draumaz.tabletka.settings.AppLanguage
import xyz.draumaz.tabletka.settings.PreferenceStore
import xyz.draumaz.tabletka.updates.UpdateModel
import xyz.draumaz.tabletka.widget.ActiveNowWidget

class MainActivity : ComponentActivity() {
    private val updater by viewModels<UpdateModel>()
    private var deepLinkUrl by mutableStateOf<String?>(null)

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.localized(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        val prefs = PreferenceStore(applicationContext)
        val repository = (application as TabletkaApplication).repository
        repository.reminders.ensureChannels()
        ActiveNowWidget.refresh(applicationContext)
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
                    update = { prefs.update(it); ActiveNowWidget.refresh(applicationContext) },
                    repository = repository,
                    updater = updater,
                    pendingDeepLink = deepLinkUrl,
                    onConsumeDeepLink = {
                        deepLinkUrl = null
                        intent.data = null
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as TabletkaApplication).sync.foreground(true)
    }

    override fun onStop() {
        (application as TabletkaApplication).sync.foreground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.let { deepLinkUrl = it }
    }
}
