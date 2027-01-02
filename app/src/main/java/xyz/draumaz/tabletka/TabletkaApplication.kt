package xyz.draumaz.tabletka

import android.app.Application
import xyz.draumaz.tabletka.data.store.TabletkaRepository
import xyz.draumaz.tabletka.settings.AppLanguage
import xyz.draumaz.tabletka.sync.SyncManager
import xyz.draumaz.tabletka.widget.ActiveNowWidget

/** Widgets and the activity use the same profile, catalog and serialized journal edits. */
class TabletkaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguage.migrate(this)
    }

    internal val sync by lazy { SyncManager(this) }
    val repository by lazy {
        TabletkaRepository(this) {
            ActiveNowWidget.refresh(this)
            sync.journalChanged()
        }
    }
}
