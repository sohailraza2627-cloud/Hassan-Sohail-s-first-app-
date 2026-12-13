package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.util.FormatUtils
import com.example.util.PinHasher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "academy_prefs")

data class AuthSession(
    val uid: String = "",
    val email: String = "",
    val name: String = "",
    val academyId: String = "",
    val role: String = UserRole.ADMIN,
    val isOfflineLocalMode: Boolean = false,
    val permissionsJson: String = ""
) {
    val isAuthenticated: Boolean
        get() = (uid.isNotBlank() && academyId.isNotBlank()) || isOfflineLocalMode

    val isAdmin: Boolean
        get() = role == UserRole.ADMIN

    val teacherPermissions: TeacherPermissions
        get() = if (isAdmin) TeacherPermissions.ALL else TeacherPermissions.fromJson(permissionsJson)
}

data class AppPreferencesBackup(
    val devicePrefix: String = "A",
    val nextTuitionSeq: Int = 1,
    val nextPaperSeq: Int = 1,
    val darkMode: Boolean = false,
    val remindersEnabled: Boolean = false,
    val reminderHour: Int = 17,
    val pinHash: String? = null,
    val autoLockEnabled: Boolean = true
) {
    fun toJson(): String {
        val normalizedPrefix = FormatUtils.normalizeDevicePrefix(devicePrefix)
        val pinJson = if (!pinHash.isNullOrBlank()) "\"${escapeJson(pinHash)}\"" else "null"
        return buildString {
            append("{\n")
            append("  \"version\": 1,\n")
            append("  \"devicePrefix\": \"${escapeJson(normalizedPrefix)}\",\n")
            append("  \"nextTuitionSeq\": ${nextTuitionSeq.coerceAtLeast(1)},\n")
            append("  \"nextPaperSeq\": ${nextPaperSeq.coerceAtLeast(1)},\n")
            append("  \"darkMode\": $darkMode,\n")
            append("  \"remindersEnabled\": $remindersEnabled,\n")
            append("  \"reminderHour\": ${reminderHour.coerceIn(0, 23)},\n")
            append("  \"pinHash\": $pinJson,\n")
            append("  \"autoLockEnabled\": $autoLockEnabled\n")
            append("}")
        }
    }

    companion object {
        private fun escapeJson(value: String): String = buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

        private fun unescapeJson(value: String): String = buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val ch = value[i]
                if (ch == '\\' && i + 1 < value.length) {
                    when (val next = value[i + 1]) {
                        '\\' -> append('\\')
                        '"' -> append('"')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(next)
                    }
                    i += 2
                } else {
                    append(ch)
                    i++
                }
            }
        }

        private fun extractString(json: String, key: String): String? {
            val regex = Regex(""""${Regex.escape(key)}"\s*:\s*(null|"((?:[^"\\]|\\.)*)")""")
            val match = regex.find(json) ?: return null
            val fullToken = match.groupValues[1]
            return if (fullToken == "null") null else unescapeJson(match.groupValues[2])
        }

        private fun extractInt(json: String, key: String, defaultValue: Int): Int {
            val regex = Regex(""""${Regex.escape(key)}"\s*:\s*(-?\d+)""")
            return regex.find(json)?.groupValues?.get(1)?.toIntOrNull() ?: defaultValue
        }

        private fun extractBoolean(json: String, key: String, defaultValue: Boolean): Boolean {
            val regex = Regex(""""${Regex.escape(key)}"\s*:\s*(true|false)""")
            return when (regex.find(json)?.groupValues?.get(1)) {
                "true" -> true
                "false" -> false
                else -> defaultValue
            }
        }

        fun fromJson(json: String): AppPreferencesBackup? {
            val trimmed = json.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
            if (!trimmed.contains("\"devicePrefix\"") && !trimmed.contains("\"nextTuitionSeq\"")) {
                return null
            }
            return runCatching {
                val rawPin = extractString(trimmed, "pinHash")?.takeIf { it.isNotBlank() }
                AppPreferencesBackup(
                    devicePrefix = FormatUtils.normalizeDevicePrefix(extractString(trimmed, "devicePrefix") ?: "A"),
                    nextTuitionSeq = extractInt(trimmed, "nextTuitionSeq", 1).coerceAtLeast(1),
                    nextPaperSeq = extractInt(trimmed, "nextPaperSeq", 1).coerceAtLeast(1),
                    darkMode = extractBoolean(trimmed, "darkMode", false),
                    remindersEnabled = extractBoolean(trimmed, "remindersEnabled", false),
                    reminderHour = extractInt(trimmed, "reminderHour", 17).coerceIn(0, 23),
                    pinHash = rawPin,
                    autoLockEnabled = extractBoolean(trimmed, "autoLockEnabled", true)
                )
            }.getOrNull()
        }
    }
}

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val DEVICE_PREFIX = stringPreferencesKey("device_prefix")
        val NEXT_TUITION_SEQ = intPreferencesKey("next_tuition_seq")
        val NEXT_PAPER_SEQ = intPreferencesKey("next_paper_seq")
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val AUTO_LOCK_ENABLED = booleanPreferencesKey("auto_lock_enabled")
        val LAST_CLOUD_ACADEMY_ID = stringPreferencesKey("last_cloud_academy_id")
        val RESTORE_CUTOFF_MS = longPreferencesKey("restore_cutoff_ms")

        val AUTH_UID = stringPreferencesKey("auth_uid")
        val AUTH_EMAIL = stringPreferencesKey("auth_email")
        val AUTH_NAME = stringPreferencesKey("auth_name")
        val ACADEMY_ID = stringPreferencesKey("academy_id")
        val USER_ROLE = stringPreferencesKey("user_role")
        val OFFLINE_LOCAL_MODE = booleanPreferencesKey("offline_local_mode")
        val TEACHER_PERMISSIONS_JSON = stringPreferencesKey("teacher_permissions_json")
    }

    val hasPinSet: Flow<Boolean> = context.dataStore.data.map { prefs ->
        !prefs[Keys.PIN_HASH].isNullOrBlank()
    }

    val isDarkMode: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.DARK_MODE] ?: false
    }

    val devicePrefixFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.DEVICE_PREFIX] ?: "A"
    }

    val remindersEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.REMINDERS_ENABLED] ?: false
    }

    val reminderHourFlow: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[Keys.REMINDER_HOUR] ?: 17
    }

    val autoLockEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.AUTO_LOCK_ENABLED] ?: true
    }

    val authSessionFlow: Flow<AuthSession> = context.dataStore.data.map { prefs ->
        AuthSession(
            uid = prefs[Keys.AUTH_UID] ?: "",
            email = prefs[Keys.AUTH_EMAIL] ?: "",
            name = prefs[Keys.AUTH_NAME] ?: "",
            academyId = prefs[Keys.ACADEMY_ID] ?: "",
            role = prefs[Keys.USER_ROLE] ?: UserRole.ADMIN,
            isOfflineLocalMode = prefs[Keys.OFFLINE_LOCAL_MODE] ?: false,
            permissionsJson = prefs[Keys.TEACHER_PERMISSIONS_JSON] ?: ""
        )
    }

    data class StartupSnapshot(
        val session: AuthSession,
        val hasPinSet: Boolean,
        val devicePrefix: String,
        val remindersEnabled: Boolean,
        val reminderHour: Int,
        val autoLockEnabled: Boolean = true
    )

    suspend fun readStartupSnapshot(): StartupSnapshot = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        val session = AuthSession(
            uid = prefs[Keys.AUTH_UID] ?: "",
            email = prefs[Keys.AUTH_EMAIL] ?: "",
            name = prefs[Keys.AUTH_NAME] ?: "",
            academyId = prefs[Keys.ACADEMY_ID] ?: "",
            role = prefs[Keys.USER_ROLE] ?: UserRole.ADMIN,
            isOfflineLocalMode = prefs[Keys.OFFLINE_LOCAL_MODE] ?: false,
            permissionsJson = prefs[Keys.TEACHER_PERMISSIONS_JSON] ?: ""
        )
        StartupSnapshot(
            session = session,
            hasPinSet = !prefs[Keys.PIN_HASH].isNullOrBlank(),
            devicePrefix = prefs[Keys.DEVICE_PREFIX] ?: "",
            remindersEnabled = prefs[Keys.REMINDERS_ENABLED] ?: false,
            reminderHour = prefs[Keys.REMINDER_HOUR] ?: 17,
            autoLockEnabled = prefs[Keys.AUTO_LOCK_ENABLED] ?: true
        )
    }

    suspend fun getAuthSessionOnce(): AuthSession = authSessionFlow.first()

    suspend fun saveAuthSession(
        uid: String,
        email: String,
        name: String,
        academyId: String,
        role: String,
        isOfflineLocalMode: Boolean = false,
        permissionsJson: String = ""
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTH_UID] = uid
            prefs[Keys.AUTH_EMAIL] = email
            prefs[Keys.AUTH_NAME] = name
            prefs[Keys.ACADEMY_ID] = academyId
            prefs[Keys.USER_ROLE] = role
            prefs[Keys.OFFLINE_LOCAL_MODE] = isOfflineLocalMode
            prefs[Keys.TEACHER_PERMISSIONS_JSON] = permissionsJson
        }
    }

    suspend fun updateAuthPermissions(permissionsJson: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TEACHER_PERMISSIONS_JSON] = permissionsJson
        }
    }

    suspend fun clearAuthSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.AUTH_UID)
            prefs.remove(Keys.AUTH_EMAIL)
            prefs.remove(Keys.AUTH_NAME)
            prefs.remove(Keys.ACADEMY_ID)
            prefs.remove(Keys.USER_ROLE)
            prefs.remove(Keys.OFFLINE_LOCAL_MODE)
            prefs.remove(Keys.TEACHER_PERMISSIONS_JSON)
        }
    }

    suspend fun ensureDevicePrefix(): String {
        val existing = context.dataStore.data.first()[Keys.DEVICE_PREFIX]
        if (!existing.isNullOrBlank()) return existing
        val generated = "${('A'..'Z').random()}${('1'..'9').random()}"
        context.dataStore.edit { prefs ->
            if (prefs[Keys.DEVICE_PREFIX].isNullOrBlank()) {
                prefs[Keys.DEVICE_PREFIX] = generated
            }
        }
        return context.dataStore.data.first()[Keys.DEVICE_PREFIX] ?: generated
    }

    suspend fun setDevicePrefix(prefix: String) {
        val normalized = FormatUtils.normalizeDevicePrefix(prefix)
        context.dataStore.edit { prefs ->
            prefs[Keys.DEVICE_PREFIX] = normalized
        }
    }

    suspend fun allocateNextReceiptNumber(isPaperFee: Boolean): String {
        val devPrefix = ensureDevicePrefix()
        var seq = 1
        context.dataStore.edit { prefs ->
            val key = if (isPaperFee) Keys.NEXT_PAPER_SEQ else Keys.NEXT_TUITION_SEQ
            seq = prefs[key] ?: 1
            prefs[key] = seq + 1
        }
        val ledgerPrefix = if (isPaperFee) "PF" else "R"
        return FormatUtils.formatReceiptNumber(ledgerPrefix, devPrefix, seq)
    }

    suspend fun saveNewPin(pin: String) {
        val hash = PinHasher.hashPin(pin)
        context.dataStore.edit { prefs ->
            prefs[Keys.PIN_HASH] = hash
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        val stored = context.dataStore.data.first()[Keys.PIN_HASH] ?: return false
        return PinHasher.verifyPin(pin, stored)
    }

    suspend fun clearPin() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.PIN_HASH)
        }
    }

    suspend fun setAutoLockEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_ENABLED] = enabled
        }
    }

    suspend fun getLastCloudAcademyId(): String {
        return context.dataStore.data.first()[Keys.LAST_CLOUD_ACADEMY_ID] ?: ""
    }

    suspend fun setLastCloudAcademyId(academyId: String) {
        context.dataStore.edit { prefs ->
            if (academyId.isBlank()) {
                prefs.remove(Keys.LAST_CLOUD_ACADEMY_ID)
            } else {
                prefs[Keys.LAST_CLOUD_ACADEMY_ID] = academyId
            }
        }
    }

    suspend fun getRestoreCutoffMs(): Long {
        return context.dataStore.data.first()[Keys.RESTORE_CUTOFF_MS] ?: 0L
    }

    suspend fun setRestoreCutoffMs(cutoffMs: Long) {
        context.dataStore.edit { prefs ->
            if (cutoffMs <= 0L) {
                prefs.remove(Keys.RESTORE_CUTOFF_MS)
            } else {
                prefs[Keys.RESTORE_CUTOFF_MS] = cutoffMs
            }
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_MODE] = enabled
        }
    }

    suspend fun setRemindersEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.REMINDERS_ENABLED] = enabled
        }
    }

    suspend fun setReminderHour(hour: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.REMINDER_HOUR] = hour.coerceIn(0, 23)
        }
    }

    suspend fun exportPreferencesBackup(): AppPreferencesBackup = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        AppPreferencesBackup(
            devicePrefix = prefs[Keys.DEVICE_PREFIX] ?: "A",
            nextTuitionSeq = prefs[Keys.NEXT_TUITION_SEQ] ?: 1,
            nextPaperSeq = prefs[Keys.NEXT_PAPER_SEQ] ?: 1,
            darkMode = prefs[Keys.DARK_MODE] ?: false,
            remindersEnabled = prefs[Keys.REMINDERS_ENABLED] ?: false,
            reminderHour = prefs[Keys.REMINDER_HOUR] ?: 17,
            pinHash = prefs[Keys.PIN_HASH],
            autoLockEnabled = prefs[Keys.AUTO_LOCK_ENABLED] ?: true
        )
    }

    suspend fun restorePreferencesBackup(backup: AppPreferencesBackup) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEVICE_PREFIX] = FormatUtils.normalizeDevicePrefix(backup.devicePrefix)
            prefs[Keys.NEXT_TUITION_SEQ] = backup.nextTuitionSeq.coerceAtLeast(1)
            prefs[Keys.NEXT_PAPER_SEQ] = backup.nextPaperSeq.coerceAtLeast(1)
            prefs[Keys.DARK_MODE] = backup.darkMode
            prefs[Keys.REMINDERS_ENABLED] = backup.remindersEnabled
            prefs[Keys.REMINDER_HOUR] = backup.reminderHour.coerceIn(0, 23)
            prefs[Keys.AUTO_LOCK_ENABLED] = backup.autoLockEnabled
            if (!backup.pinHash.isNullOrBlank()) {
                prefs[Keys.PIN_HASH] = backup.pinHash
            } else {
                prefs.remove(Keys.PIN_HASH)
            }
        }
    }
}
