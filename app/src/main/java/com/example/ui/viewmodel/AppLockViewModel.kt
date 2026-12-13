package com.example.ui.viewmodel

import android.app.Application
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AcademyManagerApp
import com.example.R
import com.example.data.local.AcademyMember
import com.example.data.local.AcademyProfile
import com.example.data.local.AuthSession
import com.example.data.local.TeacherPermissions
import com.example.data.local.UserRole
import com.example.data.repository.GoogleSignInOutcome
import com.example.data.sync.FirebaseClientProvider
import com.example.data.sync.SyncStatus
import android.net.Uri
import com.example.util.AppLockSuppressor
import com.example.util.DatabaseBackupHelper
import com.example.util.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PinGateState {
    data object Loading : PinGateState
    data object NeedsAuth : PinGateState
    data object NeedsPinSetup : PinGateState
    data object Locked : PinGateState
    data object Unlocked : PinGateState
}

class AppLockViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AcademyManagerApp
    private val prefs = app.preferencesRepository
    private val authRepo get() = app.authRepository
    private val syncManager get() = app.cloudSyncManager
    private val repo get() = app.repository

    private val _pinUnlocked = MutableStateFlow(false)
    private val _initialized = MutableStateFlow(false)
    private val _pendingGoogleUser = MutableStateFlow<GoogleSignInOutcome.NeedsAcademySetup?>(null)
    val pendingGoogleUser: StateFlow<GoogleSignInOutcome.NeedsAcademySetup?> = _pendingGoogleUser.asStateFlow()

    private val _authNotice = MutableStateFlow<String?>(null)
    val authNotice: StateFlow<String?> = _authNotice.asStateFlow()

    fun clearAuthNotice() {
        _authNotice.value = null
    }

    val authSession: StateFlow<AuthSession> = prefs.authSessionFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AuthSession()
    )

    val syncStatus: StateFlow<SyncStatus> = flow {
        val mgr = withContext(Dispatchers.IO) { app.cloudSyncManager }
        emitAll(mgr.syncStatus)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SyncStatus.OFFLINE
    )

    val hasPinSet: StateFlow<Boolean> = prefs.hasPinSet.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = false
    )

    val devicePrefix: StateFlow<String> = prefs.devicePrefixFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "A"
    )

    val members: StateFlow<List<AcademyMember>> = repo.membersFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val gateState: StateFlow<PinGateState> = combine(
        _initialized,
        prefs.authSessionFlow,
        prefs.hasPinSet,
        _pinUnlocked
    ) { initialized, session, pinConfigured, unlocked ->
        when {
            !initialized -> PinGateState.Loading
            !session.isAuthenticated -> PinGateState.NeedsAuth
            pinConfigured && !unlocked -> PinGateState.Locked
            else -> PinGateState.Unlocked
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PinGateState.Loading)

    val isDarkMode: StateFlow<Boolean> = prefs.isDarkMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val remindersEnabled: StateFlow<Boolean> = prefs.remindersEnabledFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val reminderHour: StateFlow<Int> = prefs.reminderHourFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 17
    )

    val autoLockEnabled: StateFlow<Boolean> = prefs.autoLockEnabledFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = true
    )

    val academyProfile: StateFlow<AcademyProfile> = repo.profileFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AcademyProfile()
    )

    val isFirebaseConfigured: Boolean
        get() = FirebaseClientProvider.isConfigured(app)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = app.awaitStartupSnapshot()
            if (!snap.hasPinSet) {
                _pinUnlocked.value = true
            }
            _initialized.value = true

            if (snap.devicePrefix.isBlank()) {
                prefs.ensureDevicePrefix()
            }
            if (snap.session.isAuthenticated && snap.remindersEnabled) {
                ReminderScheduler.scheduleDailyReminder(app, snap.reminderHour)
            }
            if (snap.session.isAuthenticated && !snap.session.isOfflineLocalMode && snap.session.academyId.isNotBlank()) {
                // Allow first Compose frame to render uncontended before starting Firestore snapshot listeners
                delay(220)
                syncManager.startListeners(snap.session.academyId)
                syncManager.requestPush()
            }
        }

        viewModelScope.launch {
            app.accessRevokedEvents.collect {
                val session = prefs.getAuthSessionOnce()
                if (session.isAuthenticated && !session.isOfflineLocalMode && !session.isAdmin) {
                    _pendingGoogleUser.value = null
                    ReminderScheduler.cancelDailyReminder(app)
                    ReminderScheduler.cancelNotification(app)
                    authRepo.signOut()
                    _pinUnlocked.value = false
                    _authNotice.value = app.getString(R.string.teacher_access_revoked_error)
                }
            }
        }
    }

    suspend fun signInWithGoogleIdToken(idToken: String): Result<GoogleSignInOutcome> {
        _authNotice.value = null
        val res = authRepo.signInWithGoogleIdToken(idToken)
        res.onSuccess { outcome ->
            when (outcome) {
                is GoogleSignInOutcome.SignedIn -> {
                    _pendingGoogleUser.value = null
                    if (!prefs.hasPinSet.first()) {
                        _pinUnlocked.value = true
                    }
                }
                is GoogleSignInOutcome.NeedsAcademySetup -> {
                    _pendingGoogleUser.value = outcome
                }
            }
        }
        return res
    }

    suspend fun completeAdminAcademyCreation(
        academyName: String,
        adminName: String
    ): Result<AuthSession> {
        val res = authRepo.completeAdminAcademyCreation(academyName, adminName)
        if (res.isSuccess) {
            _pendingGoogleUser.value = null
            if (!prefs.hasPinSet.first()) {
                _pinUnlocked.value = true
            }
        }
        return res
    }

    fun cancelPendingGoogleSetup(credentialManager: CredentialManager) {
        viewModelScope.launch {
            _pendingGoogleUser.value = null
            authRepo.signOut(credentialManager)
        }
    }

    suspend fun continueOfflineLocalMode(academyName: String): Result<AuthSession> {
        _authNotice.value = null
        val res = authRepo.continueOfflineLocalMode(academyName)
        if (res.isSuccess) {
            _pendingGoogleUser.value = null
            _pinUnlocked.value = true
        }
        return res
    }

    suspend fun inviteTeacherByEmail(
        name: String,
        email: String,
        permissions: TeacherPermissions = TeacherPermissions.ALL
    ): Result<AcademyMember> = authRepo.inviteTeacherByEmail(name, email, permissions)

    suspend fun updateTeacherPermissions(
        member: AcademyMember,
        permissions: TeacherPermissions
    ): Result<Unit> = authRepo.updateTeacherPermissions(member, permissions)

    suspend fun removeTeacherMember(member: AcademyMember): Result<Unit> =
        authRepo.removeTeacherOrInvite(member)

    fun signOut(credentialManager: CredentialManager? = null) {
        viewModelScope.launch {
            _authNotice.value = null
            _pendingGoogleUser.value = null
            ReminderScheduler.cancelDailyReminder(app)
            ReminderScheduler.cancelNotification(app)
            authRepo.signOut(credentialManager)
            _pinUnlocked.value = false
        }
    }

    fun resetPinAndSignOut(credentialManager: CredentialManager? = null) {
        viewModelScope.launch {
            _pendingGoogleUser.value = null
            ReminderScheduler.cancelDailyReminder(app)
            ReminderScheduler.cancelNotification(app)
            prefs.clearPin()
            authRepo.signOut(credentialManager)
            _pinUnlocked.value = false
        }
    }

    fun lockNow() {
        if (hasPinSet.value && authSession.value.isAuthenticated) {
            _pinUnlocked.value = false
        }
    }

    fun onAppBackgrounded() {
        if (!autoLockEnabled.value || !hasPinSet.value || !authSession.value.isAuthenticated) {
            return
        }
        if (AppLockSuppressor.consumeSuppression()) {
            return
        }
        _pinUnlocked.value = false
    }

    fun onAppResumed() {
        AppLockSuppressor.clear()
    }

    fun triggerManualSync() {
        syncManager.requestPush()
    }

    suspend fun createInitialPin(pin: String) {
        prefs.saveNewPin(pin)
        _pinUnlocked.value = true
    }

    suspend fun verifyAndUnlock(pin: String): Boolean {
        val ok = prefs.verifyPin(pin)
        if (ok) {
            _pinUnlocked.value = true
        }
        return ok
    }

    suspend fun setOrChangePin(currentPin: String, newPin: String): Boolean {
        val pinConfigured = prefs.hasPinSet.first()
        if (pinConfigured) {
            val ok = prefs.verifyPin(currentPin)
            if (!ok) return false
        }
        prefs.saveNewPin(newPin)
        return true
    }

    fun setAutoLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setAutoLockEnabled(enabled)
        }
    }

    fun setDevicePrefix(prefix: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            prefs.setDevicePrefix(prefix)
            onDone()
        }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setDarkMode(enabled)
        }
    }

    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setRemindersEnabled(enabled)
            if (enabled) {
                val hour = prefs.reminderHourFlow.first()
                ReminderScheduler.scheduleDailyReminder(app, hour)
            } else {
                ReminderScheduler.cancelDailyReminder(app)
            }
        }
    }

    fun setReminderHour(hour: Int) {
        viewModelScope.launch {
            prefs.setReminderHour(hour)
            if (prefs.remindersEnabledFlow.first()) {
                ReminderScheduler.scheduleDailyReminder(app, hour)
            }
        }
    }

    suspend fun exportBackupArchive(destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val prefsBackup = prefs.exportPreferencesBackup()
        DatabaseBackupHelper.exportBackupArchiveToUri(app, destinationUri, prefsBackup)
    }

    suspend fun restoreBackupArchive(
        sourceUri: Uri,
        pauseCloudSync: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val res = DatabaseBackupHelper.restoreBackupArchive(app, sourceUri, prefs)
        res.onSuccess { restoreNow ->
            val currentSession = prefs.getAuthSessionOnce()
            if (pauseCloudSync && !currentSession.isOfflineLocalMode) {
                runCatching { FirebaseClientProvider.getAuthOrNull(app)?.signOut() }
                prefs.setRestoreCutoffMs(0L)
                prefs.setLastCloudAcademyId("")
                prefs.saveAuthSession(
                    uid = "local_admin",
                    email = "",
                    name = currentSession.name.ifBlank { "Admin" },
                    academyId = "local_academy",
                    role = UserRole.ADMIN,
                    isOfflineLocalMode = true
                )
            } else {
                prefs.setRestoreCutoffMs(restoreNow)
            }
            app.rebindAfterDatabaseRestore()
            if (prefs.remindersEnabledFlow.first()) {
                ReminderScheduler.scheduleDailyReminder(app, prefs.reminderHourFlow.first())
            } else {
                ReminderScheduler.cancelDailyReminder(app)
                ReminderScheduler.cancelNotification(app)
            }
        }
        res.map { }
    }

    fun saveProfile(
        academyName: String,
        tagline: String,
        phone: String,
        address: String,
        logoPath: String?,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            repo.saveProfile(academyName, tagline, phone, address, logoPath)
            onSaved()
        }
    }
}
