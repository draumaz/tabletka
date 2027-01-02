package xyz.draumaz.tabletka.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import xyz.draumaz.tabletka.TabletkaApplication

internal const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

internal fun Context.needsNetworkGrant() = Build.VERSION.SDK_INT >= 37 &&
    checkSelfPermission(LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

internal data class SyncStatus(
    val server: String?, val automatic: Boolean, val lastSuccess: Long, val conflicts: Int,
    val busy: Boolean = false, val issue: SyncIssue? = null, val tested: Boolean = false,
)

internal class SyncManager(private val app: TabletkaApplication) {
    private val account = SyncAccount(app)
    private val repository get() = app.repository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operations = Mutex()
    private var foreground: Job? = null
    private var debounce: Job? = null
    private fun status() = SyncStatus(account.url, account.automatic, account.lastSync, account.conflicts)
    private val current = MutableStateFlow(status())
    val state = current.asStateFlow()

    fun foreground(visible: Boolean) {
        foreground?.cancel()
        if (visible) foreground = scope.launch {
            while (isActive) {
                state.first { it.automatic && it.server != null }
                runAutomatic()
                delay(20_000)
            }
        }
    }

    @Synchronized fun journalChanged() {
        if (!account.automatic || account.url == null) return
        debounce?.cancel()
        debounce = scope.launch {
            delay(900)
            // A remote merge also updates the widget. Don't cancel an in-flight request.
            scope.launch { runAutomatic() }
        }
    }

    fun connect(url: String, token: String, automatic: Boolean, testOnly: Boolean) = scope.launch {
        operation(testOnly = testOnly) {
            check(account.url == null)
            val server = SyncEndpoint.parse(url)
            checkPermission(server)
            val client = SyncClient(server, token.trim())
            val remote = client.ping()
            if (testOnly) return@operation
            repository.withSyncStore { pair(remote.journal) }
            try {
                account.save(server, remote.journal, token.trim(), automatic)
            } catch (_: Exception) {
                throw SyncException(SyncIssue.KEY)
            }
            schedule()
            exchange(client, remote.journal, manual = true)
        }
    }

    fun disconnect() = scope.launch {
        operation {
            account.clear()
            schedule()
            repository.withSyncStore { unpair() }
        }
    }

    fun setAutomatic(value: Boolean) = scope.launch {
        operation {
            if (account.url == null) return@operation
            account.setAutomatic(value)
            schedule()
            if (value) sync(manual = false)
        }
    }

    fun acknowledgeConflicts() {
        account.conflicts(0)
        current.value = current.value.copy(conflicts = 0)
    }

    fun syncNow() = scope.launch { operation { sync(manual = true) } }

    suspend fun runAutomatic() {
        if (!account.automatic || account.url == null) return
        operation(automatic = true) {
            // A force stop can remove even a persisted job. Restore it on the next
            // launch without restarting the interval every time the app opens.
            if (app.getSystemService(JobScheduler::class.java).getPendingJob(JOB) == null) schedule()
            sync(manual = false)
        }
    }

    private suspend fun operation(
        automatic: Boolean = false, testOnly: Boolean = false, block: suspend () -> Unit,
    ) = operations.withLock {
        if (automatic && (!account.automatic || account.url == null)) return@withLock
        if (withTimeoutOrNull(30_000) { repository.state.first { it.catalogReady } } == null || !repository.canSync()) return@withLock
        current.value = status().copy(busy = true)
        var issue: SyncIssue? = null
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: SyncException) {
            issue = error.issue
        } catch (_: Exception) {
            issue = SyncIssue.STORAGE
        } finally {
            current.value = status().copy(issue = issue, tested = testOnly && issue == null)
        }
    }

    private fun checkPermission(server: SyncEndpoint) {
        if (server.local && app.needsNetworkGrant()) throw SyncException(SyncIssue.LOCAL_PERMISSION)
    }

    private suspend fun sync(manual: Boolean) {
        val url = account.url ?: return
        val journal = account.journal ?: return
        checkPermission(SyncEndpoint.parse(url))
        exchange(account.client(url, journal), journal, manual)
    }

    private suspend fun exchange(client: SyncClient, journal: String, manual: Boolean) {
        repeat(4) { attempt ->
            currentCoroutineContext().ensureActive()
            val since = repository.withSyncStore { revision(journal) }
            val remote = client.pull(journal, since)
            currentCoroutineContext().ensureActive()
            val batch = repository.mergeAndStage(remote)
            if (batch.conflicts != 0) account.conflicts(account.conflicts + batch.conflicts)
            val body = batch.upload(remote, System.currentTimeMillis(), manual)
            if (body != null) {
                currentCoroutineContext().ensureActive()
                if (!repository.canSync()) return
                val response = try {
                    client.push(body)
                } catch (error: SyncException) {
                    if (error.issue != SyncIssue.BUSY || attempt == 3) throw error
                    delay(150L * (attempt + 1))
                    return@repeat // someone else wrote first, pull and merge their changes
                }
                if (response.journal != journal) throw SyncException(SyncIssue.SERVER_CHANGED)
                if (batch.changes.isNotEmpty()) repository.withSyncStore {
                    acknowledge(journal, remote.revision, response.revision)
                }
            }
            account.recordSuccess(System.currentTimeMillis())
            return
        }
    }

    private fun schedule() {
        val scheduler = app.getSystemService(JobScheduler::class.java)
        if (account.automatic && account.url != null) {
            val job = JobInfo.Builder(JOB, ComponentName(app, SyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(15 * 60_000L)
                .build()
            check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
        } else scheduler.cancel(JOB)
    }

    private companion object { const val JOB = 41509 }
}

class SyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            (application as TabletkaApplication).sync.runAutomatic()
            if (isActive) jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}
