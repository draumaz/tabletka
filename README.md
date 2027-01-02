<img src="docs/tabletka.svg" width="96" alt="Tabletka’s lilac capsule icon">

# Tabletka

Tabletka is a private dose journal for Android. Keep track of medications, supplements and other
substances, see when you last took something and leave a note about how you felt.

Your journal and the built-in reference library work offline. There’s no account to set up.
Tabletka checks GitHub for [app updates](#app-updates) by default. Your journal stays local
unless you connect [your own sync server](#use-tabletka-on-more-than-one-device) or export it.

<p align="center">
  <img src="docs/images/tabletka.png" width="31%" alt="Tabletka home screen with the Log dose button">
  <img src="docs/images/entry-time.png" width="31%" alt="Choosing 8:15 AM with the entry time picker">
  <img src="docs/images/journal.png" width="31%" alt="The 8:15 entry in the journal with a caffeine estimate and session graph">
</p>

<p align="center"><sub>From the first tap to a saved entry. Screenshots use fictional data.</sub></p>

> **Not medical advice.** The charts show estimates. The interaction checker can miss combinations.
> Neither can tell you what’s safe for you to take.

## Your first entry

Tabletka runs on **Android 11 or later**. You can [build an APK from source](docs/development.md#build-an-apk).

1. Choose **Standard** for the full library or **Medical** for a shorter list of medicines and
   supplements. Tap **Start journaling**. You can change this later in **Settings**.
2. Tap **Log dose** on the Tabletka tab. Search by name, brand, alias or saved routine.
3. Check the amount and unit. If you’re unsure, mark the amount as approximate or unknown.
4. Under **When**, leave **Now** selected or tap **Exact date and time**. If you remember at
   lunch that you took something at 8:15 this morning, you can put it in the right place.
5. Tap **Save entry**. To record several items together, add them before saving.

Logging something again? **Recently logged** shows your last five distinct items below the search
box. Tap one to reuse its amount, unit and route. Review the details and time, then tap **Save entry**.

Already have a journal? Choose **Import existing journal** on the welcome screen. Tabletka can
read Tabletka and Piru backups, PsychonautWiki Journal, DrugsPRO, psylogs and CSV files.

## Find what you need

- **When did I last take it?** Open **Timeline** to see individual entries or **Grouped** to
  find the latest entry for each substance. **Sessions** brings nearby entries and notes together.
- **What’s active now?** Each substance in **Active now** shows the estimated phase of its
  latest active dose. **Amount only** means the estimated phases have ended but the model
  still shows some amount in your body. The graph previews the session with your latest
  active entry. The dots mark the current time and the right edge shows the projected end.
  Symbols along the curve mark phase starts for that entry. The filled symbol shows its current phase.
  Tap the graph to open that session. In **Sessions**, look for the **Active now** badge,
  the dotted line for now and phase symbols for the latest active dose.
- **When does each phase start?** In a session, choose **Effect**. Tap a symbol on the curve
  or its time below to jump to **Onset**, **Come-up**, **Peak**, **Offset**, or **Aftereffects**
  when available. These are estimated start times. If you logged several doses, swipe the
  row of names and times to choose one. As you drag, the cursor snaps to nearby phase
  starts for that dose. Keep sliding to read times in between. Clear the marker to see
  the current phase again.
- **How did the estimates change?** Slide a finger across the session chart to see the local time
  and each substance’s estimated level. **Effect** shows a percentage of each curve’s peak.
  Switch to **Amount in body** to see estimated amounts at the same time. Its timeline can
  extend past the effect curve. If only the amount estimate is still active, the preview opens
  in that view. In both views, the card below the chart shows modeled mood, focus, body and
  heart rate shift at that moment.
  Tap a dose or note marker for its exact time. A **+1** means the next day.
  Lift your finger to keep the reading. Tap **×** to return to **Peaks**, where each value
  can come from a different time in the session.
- **Do two sessions belong together?** Open the newer one and tap **Combine with previous
  session**. The option appears when the two sessions span less than 24 hours.
- **Logged something twice?** Long-press a dose in a session, then tap any others you want to
  remove. Tap the trash icon and confirm. Back clears the selection without deleting anything.
- **What’s coming up?** In **Tools → My meds**, add a routine and turn on **Remind**. Allow
  notifications for Tabletka in Android settings. **Insights → Adherence calendar** shows what
  you logged each day, without streaks.
- **How much is left?** Set a starting quantity in **Tools → Inventory** and record refills.
  Tabletka uses your journal to estimate the remaining supply.
- **What’s in the library?** Browse 1,213 substances by class, look up an alias or star a
  favorite. Tap **+** in **Tools → Substance library** to add your own item.
- **What changed over time?** Look through **Insights** for patterns, notes and estimated
  timelines. **Clinical reports** lets you export a PDF, Markdown file or CSV.

## Caffeine from Sustenance

With both apps installed, save a caffeinated food in Sustenance and choose **Log caffeine**.
Tabletka records an oral dose under **Caffeine** in the active journal at the meal time.
The entry details show the food name and a Sustenance tag. Estimates remain marked as approximate. Imports skip
inventory and are disabled in a decoy journal.

For hands-free logging, enable **Settings → Logging → Always log caffeine in Tabletka**
in Sustenance. Allow Android notifications for Tabletka to see a brief confirmation.
Tabletka respects the notification master switch, privacy preferences and app lock.

The connection works locally between matching debug or release builds signed with the
same certificate. Tabletka verifies the calling app and its signature on every request.
The apps can update together or in either order. Updating Tabletka alone also fixes
the connection for an existing Sustenance installation. Each food log has its own ID,
so repeat delivery leaves the dose intact.

## Active now widget

Long-press an empty spot on your home screen, open **Widgets** and choose **Tabletka → Active now**.
Tap the graph to open the current session or **+** to start a new entry. Resize the widget to
show more rows. Android can delay updates while your phone is idle. Tap the refresh arrow to
recalculate the estimates.

Anyone who can see your home screen can see these estimates. Setting a Tabletka passcode hides
the graph and journal details on the widget, even while the app is unlocked.

## Use Tabletka on more than one device

Want to log a dose on your phone and see it on your tablet or laptop? [Start your own server
with Docker Compose](docs/sync.md), then open **Settings → Journal sync** on each phone or
tablet. Use the same server address and sync token. Entries, edits, notes and deletions
sync both ways. You can keep logging offline.

Visit the same address in a browser with the read-only token to see **Active now**, open
a session or search your history. Only your Personal journal syncs. Other profiles,
device preferences and reminders stay local. [Preview the dashboard](docs/images/web-dashboard.png).

## Language

You can choose **System**, **English** or **Русский** under **Settings → Language**.
The language is set separately on each device. Your notes, product names and original
reference material stay as written.

## App updates

When you open Tabletka, it checks for the latest stable
[GitHub release](https://github.com/draumaz/tabletka/releases) at most once every six hours.
Open **Settings → App updates** to turn off **Automatic checks** or tap **Check now** at any time.
Checks send no journal entries or profile details to GitHub.

When an update is available, read the release notes and tap **Download**. Tabletka verifies
the APK and its signing key. If Android asks for permission, tap **Open Android settings**,
enable **Allow from this source** for Tabletka and return to the app. Tap **Install update**
and confirm in Android. You can turn that permission off again afterward.

## Privacy and backups

In **Settings → Privacy, lock & profiles**, set a passcode or keep separate journals on one
device. In **Settings → Notifications**, hide names or all details from reminders.

Before switching phones or uninstalling, go to **Settings → Backup, import & cleanup →
Encrypted backup**. Save the file somewhere you can reach from the new phone and keep the
passphrase. On the new phone, choose **Import existing journal** and select that file.

Regular JSON, CSV, Markdown and PDF exports are readable by anyone with the file.

## Behind the app

Tabletka is built with Kotlin, Jetpack Compose and Material 3 Expressive.
[Build and test](docs/development.md) · [Catalog sources](app/src/main/assets/DATA-LICENSES.txt) ·
[Kestrel navigation](app/src/main/assets/MIT-Kestrel.txt) · [Google Sans Flex](app/src/main/assets/OFL-GoogleSans.txt)
