package xyz.draumaz.tabletka

import android.content.res.Configuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview
import xyz.draumaz.tabletka.design.DraumazTheme
import xyz.draumaz.tabletka.design.Preferences

// Deliberately use the real entry point. Interactive Preview can exercise the pill and
// settings without an Activity, disk writes, or a connected phone.
@Preview(name = "Phone", widthDp = 393, heightDp = 852, showSystemUi = true)
@Preview(name = "Night", widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Small · large text", widthDp = 320, heightDp = 640, fontScale = 1.6f)
@Preview(name = "Two panes", widthDp = 960, heightDp = 720)
@Composable
private fun AppPreview() {
    var prefs by remember { mutableStateOf(Preferences(ambient = false)) }
    DraumazTheme(prefs) {
        App(prefs, remember { SnackbarHostState() }, update = { prefs = it })
    }
}
