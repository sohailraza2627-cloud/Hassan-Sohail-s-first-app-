package com.example

import android.app.Application
import com.example.data.local.AcademyDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.repository.AcademyRepository
import com.example.data.repository.AuthRepository
import com.example.data.sync.CloudSyncManager
import com.example.data.sync.FirebaseClientProvider
import com.example.data.sync.NetworkMonitor
import com.example.util.ImageStorage
import com.example.util.ReminderScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class AcademyManagerApp : Application() {
    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val graphLock = Any()
    private val startupSnapshotDeferred = CompletableDeferred<PreferencesRepository.StartupSnapshot>()

    private val _accessRevokedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val accessRevokedEvents: SharedFlow<Unit> = _accessRevokedEvents.asSharedFlow()

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(this)
    }

    val networkMonitor: NetworkMonitor by lazy {
        NetworkMonitor(this)
    }

    @Volatile
    private var _database: AcademyDatabase? = null
    val database: AcademyDatabase
        get() = _database ?: synchronized(graphLock) {
            _database ?: AcademyDatabase.getInstance(this).also { _database = it }
        }

    @Volatile
    private var _cloudSyncManager: CloudSyncManager? = null
    val cloudSyncManager: CloudSyncManager
        get() = _cloudSyncManager ?: synchronized(graphLock) {
            _cloudSyncManager ?: CloudSyncManager(
                context = this,
                db = database,
                prefs = preferencesRepository,
                networkMonitor = networkMonitor,
                onAccessRevoked = { _accessRevokedEvents.tryEmit(Unit) }
            ).also { _cloudSyncManager = it }
        }

    @Volatile
    private var _authRepository: AuthRepository? = null
    val authRepository: AuthRepository
        get() = _authRepository ?: synchronized(graphLock) {
            _authRepository ?: AuthRepository(
                context = this,
                db = database,
                prefs = preferencesRepository,
                syncManager = cloudSyncManager
            ).also { _authRepository = it }
        }

    @Volatile
    private var _repository: AcademyRepository? = null
    val repository: AcademyRepository
        get() = _repository ?: synchronized(graphLock) {
            _repository ?: AcademyRepository(
                db = database,
                prefs = preferencesRepository,
                onLocalMutation = { cloudSyncManager.requestPush() }
            ).also { _repository = it }
        }

    suspend fun awaitStartupSnapshot(): PreferencesRepository.StartupSnapshot {
        return try {
            startupSnapshotDeferred.await()
        } catch (_: Throwable) {
            preferencesRepository.readStartupSnapshot()
        }
    }

    fun rebindAfterDatabaseRestore() {
        synchronized(graphLock) {
            runCatching { _cloudSyncManager?.stopListeners() }
            ImageStorage.clearCache()
            val freshDb = AcademyDatabase.getInstance(this)
            val freshSync = CloudSyncManager(
                context = this,
                db = freshDb,
                prefs = preferencesRepository,
                networkMonitor = networkMonitor,
                onAccessRevoked = { _accessRevokedEvents.tryEmit(Unit) }
            )
            _database = freshDb
            _cloudSyncManager = freshSync
            _authRepository = AuthRepository(
                context = this,
                db = freshDb,
                prefs = preferencesRepository,
                syncManager = freshSync
            )
            _repository = AcademyRepository(
                db = freshDb,
                prefs = preferencesRepository,
                onLocalMutation = { freshSync.requestPush() }
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Pre-warm startup preferences, Room SQLite, NetworkMonitor, Firebase, and SyncManager off the main thread
        appInitScope.launch {
            try {
                val snapshot = preferencesRepository.readStartupSnapshot()
                startupSnapshotDeferred.complete(snapshot)
                database.openHelper.writableDatabase
                networkMonitor
                FirebaseClientProvider.isConfigured(this@AcademyManagerApp)
                cloudSyncManager
                if (snapshot.session.isAuthenticated && snapshot.remindersEnabled) {
                    ReminderScheduler.scheduleDailyReminder(this@AcademyManagerApp, snapshot.reminderHour)
                }
            } catch (t: Throwable) {
                if (!startupSnapshotDeferred.isCompleted) {
                    startupSnapshotDeferred.completeExceptionally(t)
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_MODERATE || level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            ImageStorage.clearCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ImageStorage.clearCache()
    }
}
