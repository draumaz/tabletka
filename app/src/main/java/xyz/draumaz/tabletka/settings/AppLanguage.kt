package xyz.draumaz.tabletka.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.*
import java.util.Locale

/** Android 13+ owns the preference, so changing it from the system settings works too. */
internal object AppLanguage {
    private const val TAG = "language"
    private fun preferences(context: Context) = context.getSharedPreferences("language", Context.MODE_PRIVATE)

    fun selected(context: Context): String = if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(LocaleManager::class.java).applicationLocales[0]?.language.orEmpty()
    } else {
        preferences(context).getString(TAG, "").orEmpty()
    }

    fun localized(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val language = selected(context).ifEmpty { return context }
        return context.createConfigurationContext(Configuration().apply {
            setLocale(Locale.forLanguageTag(language))
        })
    }

    fun migrate(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = preferences(context)
        val previous = prefs.getString(TAG, null) ?: return
        val manager = context.getSystemService(LocaleManager::class.java)
        if (manager.applicationLocales.isEmpty) manager.applicationLocales = LocaleList.forLanguageTags(previous)
        prefs.edit { remove(TAG) }
    }

    fun choose(activity: Activity, language: String) {
        if (selected(activity) == language) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language)
        } else {
            preferences(activity).edit { putString(TAG, language) }
            activity.recreate()
        }
    }
}

@Composable
internal fun LanguageRow() {
    val activity = LocalActivity.current ?: return
    val options = mapOf("" to stringResource(R.string.system), "en" to "English", "ru" to "Русский")
    val language = AppLanguage.selected(activity)
    val title = stringResource(R.string.language)
    var open by remember { mutableStateOf(false) }
    ActionRow(title, options[language], Icons.Rounded.Language, Tone.Secondary) { open = true }
    if (open) DetailSheet(title, { open = false }) {
        Column {
            ChoiceStrip(options.keys.toList(), language, { options.getValue(it) }) {
                open = false
                AppLanguage.choose(activity, it)
            }
        }
    }
}
