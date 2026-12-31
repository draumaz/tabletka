package xyz.draumaz.tabletka.settings

import android.content.Context
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import xyz.draumaz.tabletka.design.Mode
import xyz.draumaz.tabletka.design.Palette
import xyz.draumaz.tabletka.design.Preferences

/** Small UI preferences only. Reading once before composition avoids a flash of the wrong theme. */
class PreferenceStore(context: Context) {
    private val file = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var value by mutableStateOf(
        Preferences(
            mode = Mode.entries.find { it.name == file.getString("mode", null) } ?: Mode.System,
            palette = Palette.entries.find { it.name == file.getString("palette", null) } ?: Palette.Lilac,
            ambient = file.getBoolean("ambient", true),
            haptics = file.getBoolean("haptics", true),
        )
    )
        private set

    fun update(next: Preferences) {
        value = next
        file.edit {
            putString("mode", next.mode.name)
            putString("palette", next.palette.name)
            putBoolean("ambient", next.ambient)
            putBoolean("haptics", next.haptics)
        }
    }
}
