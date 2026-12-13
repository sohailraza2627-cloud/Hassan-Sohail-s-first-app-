package com.example.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.example.data.local.AcademyDatabase
import com.example.data.local.AppPreferencesBackup
import com.example.data.local.PreferencesRepository
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object DatabaseBackupHelper {

    private const val ZIP_DB_ENTRY = "academy_manager.db"
    private const val ZIP_PREFS_ENTRY = "academy_preferences.json"
    private const val MEDIA_DIR_PREFIX = "media/"
    private val ALLOWED_MEDIA_FOLDERS = setOf("student_photos", "academy_logo")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private const val MAX_PREFS_JSON_BYTES = 1024 * 1024 // 1 MB cap for preferences JSON
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val REQUIRED_TABLES = setOf(
        "academy_profile",
        "classes",
        "students",
        "subjects",
        "fee_charges"
    )

    fun exportDatabaseToUri(context: Context, destinationUri: Uri): Result<Unit> {
        return exportBackupArchiveToUri(context, destinationUri, prefsBackup = null)
    }

    fun exportBackupArchiveToUri(
        context: Context,
        destinationUri: Uri,
        prefsBackup: AppPreferencesBackup?
    ): Result<Unit> {
        return try {
            val db = AcademyDatabase.getInstance(context)
            db.checkpointWal()
            val dbFile = context.getDatabasePath(AcademyDatabase.DB_NAME)
            if (!dbFile.exists()) {
                return Result.failure(IllegalStateException("Database file not found"))
            }
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                ZipOutputStream(out).use { zos ->
                    zos.putNextEntry(ZipEntry(ZIP_DB_ENTRY))
                    FileInputStream(dbFile).use { input ->
                        input.copyTo(zos)
                    }
                    zos.closeEntry()

                    if (prefsBackup != null) {
                        zos.putNextEntry(ZipEntry(ZIP_PREFS_ENTRY))
                        zos.write(prefsBackup.toJson().toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }

                    // Include student photos and academy logo images
                    for (folder in ALLOWED_MEDIA_FOLDERS) {
                        val dir = File(context.filesDir, folder)
                        if (dir.exists() && dir.isDirectory) {
                            dir.listFiles()?.filter { it.isFile }?.forEach { mediaFile ->
                                val entryName = "$MEDIA_DIR_PREFIX$folder/${mediaFile.name}"
                                zos.putNextEntry(ZipEntry(entryName))
                                FileInputStream(mediaFile).use { input ->
                                    input.copyTo(zos)
                                }
                                zos.closeEntry()
                            }
                        }
                    }
                }
            } ?: return Result.failure(IllegalStateException("Cannot open destination"))
            Result.success(Unit)
        } catch (e: OutOfMemoryError) {
            ImageStorage.clearCache()
            Result.failure(IllegalStateException("Low memory during backup export", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreDatabaseFromUri(
        context: Context,
        sourceUri: Uri,
        prefsRepo: PreferencesRepository? = null
    ): Result<Unit> = restoreBackupArchive(context, sourceUri, prefsRepo).map { }

    suspend fun restoreBackupArchive(
        context: Context,
        sourceUri: Uri,
        prefsRepo: PreferencesRepository? = null
    ): Result<Long> {
        val tempRawFile = File(context.cacheDir, "restore_raw.tmp")
        val tempDbFile = File(context.cacheDir, "restore_verify.db")
        val tempMediaDir = File(context.cacheDir, "restore_media_tmp")
        return try {
            if (tempMediaDir.exists()) tempMediaDir.deleteRecursively()

            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempRawFile).use { out ->
                    input.copyTo(out)
                }
            } ?: return Result.failure(IllegalStateException("Cannot open backup file"))

            if (tempRawFile.length() < 16) {
                return Result.failure(IllegalArgumentException("Invalid backup file"))
            }

            val prefix = ByteArray(4)
            FileInputStream(tempRawFile).use { it.read(prefix) }

            var extractedPrefsJson: String? = null
            val restoredMediaFiles = mutableListOf<Pair<String, File>>()
            if (prefix.contentEquals(ZIP_MAGIC)) {
                var foundDb = false
                ZipInputStream(FileInputStream(tempRawFile)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val rawName = entry.name.replace('\\', '/')
                            if (!rawName.contains("..")) {
                                val leafName = rawName.substringAfterLast('/')
                                when {
                                    rawName == ZIP_DB_ENTRY || (!rawName.startsWith(MEDIA_DIR_PREFIX) && !foundDb && leafName.endsWith(".db", ignoreCase = true)) -> {
                                        FileOutputStream(tempDbFile).use { out -> zis.copyTo(out) }
                                        foundDb = true
                                    }
                                    rawName == ZIP_PREFS_ENTRY -> {
                                        val buf = ByteArray(8192)
                                        val out = java.io.ByteArrayOutputStream()
                                        var total = 0
                                        while (true) {
                                            val n = zis.read(buf)
                                            if (n <= 0) break
                                            total += n
                                            if (total > MAX_PREFS_JSON_BYTES) {
                                                throw IllegalArgumentException("Preferences backup entry too large")
                                            }
                                            out.write(buf, 0, n)
                                        }
                                        extractedPrefsJson = out.toByteArray().toString(Charsets.UTF_8)
                                    }
                                    rawName.startsWith(MEDIA_DIR_PREFIX) -> {
                                        val rel = rawName.removePrefix(MEDIA_DIR_PREFIX)
                                        val parts = rel.split('/')
                                        if (parts.size == 2 && parts[0] in ALLOWED_MEDIA_FOLDERS && parts[1].isNotBlank()) {
                                            val folder = parts[0]
                                            val fileName = parts[1]
                                            val stagingDir = File(tempMediaDir, folder).apply { mkdirs() }
                                            val stagedFile = File(stagingDir, fileName)
                                            if (stagedFile.canonicalPath.startsWith(stagingDir.canonicalPath)) {
                                                FileOutputStream(stagedFile).use { out -> zis.copyTo(out) }
                                                restoredMediaFiles.add(folder to stagedFile)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                if (!foundDb) {
                    return Result.failure(IllegalArgumentException("Backup archive missing database"))
                }
            } else {
                tempRawFile.copyTo(tempDbFile, overwrite = true)
            }

            if (tempDbFile.length() < 100) {
                return Result.failure(IllegalArgumentException("Invalid SQLite file"))
            }

            val header = ByteArray(16)
            FileInputStream(tempDbFile).use { it.read(header) }
            if (!header.contentEquals(SQLITE_MAGIC)) {
                return Result.failure(IllegalArgumentException("Invalid SQLite header"))
            }

            // Verify schema contains expected Academy tables before touching live database
            val foundTables = mutableSetOf<String>()
            val probeDb = SQLiteDatabase.openDatabase(
                tempDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            try {
                probeDb.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table'",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        foundTables.add(cursor.getString(0))
                    }
                }
            } finally {
                probeDb.close()
            }

            if (!foundTables.containsAll(REQUIRED_TABLES)) {
                return Result.failure(IllegalArgumentException("Backup file is missing Academy tables"))
            }

            AcademyDatabase.closeAndResetInstance()
            ImageStorage.clearCache()

            val dbFile = context.getDatabasePath(AcademyDatabase.DB_NAME)
            val walFile = File("${dbFile.absolutePath}-wal")
            val shmFile = File("${dbFile.absolutePath}-shm")
            if (walFile.exists()) walFile.delete()
            if (shmFile.exists()) shmFile.delete()

            dbFile.parentFile?.mkdirs()
            tempDbFile.copyTo(dbFile, overwrite = true)

            // Restore student photos and academy logo files from ZIP
            if (restoredMediaFiles.isNotEmpty()) {
                for ((folder, stagedFile) in restoredMediaFiles) {
                    val destDir = File(context.filesDir, folder).apply { mkdirs() }
                    val destFile = File(destDir, stagedFile.name)
                    stagedFile.copyTo(destFile, overwrite = true)
                }
            }

            // Re-open and force Room schema/migration verification immediately
            val freshDb = AcademyDatabase.getInstance(context)
            freshDb.openHelper.readableDatabase

            // Remap any photoPath / logoPath if restored onto a different device/user filesDir path
            if (restoredMediaFiles.isNotEmpty()) {
                remapRestoredMediaPaths(context, freshDb)
            }

            // Stamp restored rows with current timestamp + pendingSync = 1 so older cloud snapshots
            // do not overwrite a newly restored ZIP backup when cloud sync runs.
            val restoreNow = System.currentTimeMillis()
            val writableDb = freshDb.openHelper.writableDatabase
            writableDb.beginTransaction()
            try {
                val mutableTables = listOf(
                    "academy_profile",
                    "classes",
                    "subjects",
                    "timetable_entries",
                    "students",
                    "teachers",
                    "salary_payments",
                    "attendance_records",
                    "fee_charges",
                    "ledger_entries",
                    "exams",
                    "exam_marks"
                )
                for (table in mutableTables) {
                    writableDb.execSQL(
                        "UPDATE $table SET updatedAt = CASE WHEN updatedAt < ? THEN ? ELSE updatedAt END, pendingSync = 1",
                        arrayOf<Any>(restoreNow, restoreNow)
                    )
                }
                writableDb.execSQL("UPDATE fee_payments SET pendingSync = 1")
                writableDb.setTransactionSuccessful()
            } finally {
                writableDb.endTransaction()
            }

            if (extractedPrefsJson != null && prefsRepo != null) {
                AppPreferencesBackup.fromJson(extractedPrefsJson!!)?.let { backupPrefs ->
                    prefsRepo.restorePreferencesBackup(backupPrefs)
                }
            }

            Result.success(restoreNow)
        } catch (e: OutOfMemoryError) {
            ImageStorage.clearCache()
            Result.failure(IllegalStateException("Low memory during backup restore", e))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (tempRawFile.exists()) tempRawFile.delete()
            if (tempDbFile.exists()) tempDbFile.delete()
            if (tempMediaDir.exists()) tempMediaDir.deleteRecursively()
        }
    }

    private suspend fun remapRestoredMediaPaths(context: Context, db: AcademyDatabase) {
        runCatching {
            val profileDao = db.academyProfileDao()
            profileDao.getProfileOnce()?.let { profile ->
                val rawLogo = profile.logoPath
                if (!rawLogo.isNullOrBlank() && !File(rawLogo).exists()) {
                    val candidate = File(File(context.filesDir, "academy_logo"), File(rawLogo).name)
                    if (candidate.exists()) {
                        profileDao.upsert(profile.copy(logoPath = candidate.absolutePath))
                    }
                }
            }

            val studentDao = db.studentDao()
            val allStudents = studentDao.getAllIncludingDeletedOnce()
            val updated = allStudents.mapNotNull { st ->
                val rawPhoto = st.photoPath
                if (!rawPhoto.isNullOrBlank() && !File(rawPhoto).exists()) {
                    val candidate = File(File(context.filesDir, "student_photos"), File(rawPhoto).name)
                    if (candidate.exists()) st.copy(photoPath = candidate.absolutePath) else null
                } else {
                    null
                }
            }
            if (updated.isNotEmpty()) {
                studentDao.upsertAll(updated)
            }
        }
    }
}
