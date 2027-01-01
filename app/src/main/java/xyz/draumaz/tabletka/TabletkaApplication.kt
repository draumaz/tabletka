package xyz.draumaz.tabletka

import android.app.Application
import xyz.draumaz.tabletka.data.store.TabletkaRepository
import xyz.draumaz.tabletka.widget.ActiveNowWidget

/** Widgets and the activity use the same profile, catalog and serialized journal edits. */
class TabletkaApplication : Application() {
    val repository by lazy { TabletkaRepository(this) { ActiveNowWidget.refresh(this) } }
}
