package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.Executors

@Database(
    entities = [
        AcademyProfile::class,
        AcademyClass::class,
        Subject::class,
        TimetableEntry::class,
        Student::class,
        Teacher::class,
        SalaryPayment::class,
        AttendanceRecord::class,
        FeeCharge::class,
        FeePayment::class,
        LedgerEntry::class,
        Exam::class,
        ExamMark::class,
        AcademyMember::class,
        PendingRemoteDelete::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AcademyDatabase : RoomDatabase() {
    abstract fun academyProfileDao(): AcademyProfileDao
    abstract fun academyClassDao(): AcademyClassDao
    abstract fun subjectDao(): SubjectDao
    abstract fun timetableDao(): TimetableDao
    abstract fun studentDao(): StudentDao
    abstract fun teacherDao(): TeacherDao
    abstract fun salaryPaymentDao(): SalaryPaymentDao
    abstract fun attendanceDao(): AttendanceDao
    abstract fun feeChargeDao(): FeeChargeDao
    abstract fun feePaymentDao(): FeePaymentDao
    abstract fun ledgerEntryDao(): LedgerEntryDao
    abstract fun examDao(): ExamDao
    abstract fun examMarkDao(): ExamMarkDao
    abstract fun academyMemberDao(): AcademyMemberDao
    abstract fun pendingRemoteDeleteDao(): PendingRemoteDeleteDao

    fun checkpointWal() {
        openHelper.writableDatabase.query(SimpleSQLiteQuery("PRAGMA wal_checkpoint(TRUNCATE)")).use {
            while (it.moveToNext()) { /* consume */ }
        }
    }

    companion object {
        const val DB_NAME = "academy_manager.db"

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE students ADD COLUMN guardianWhatsapp TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE students ADD COLUMN whatsappHistory TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE classes ADD COLUMN additionalCompulsorySubject TEXT NOT NULL DEFAULT 'Islamiyat'")
                db.execSQL("ALTER TABLE classes ADD COLUMN customSubjects TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE students ADD COLUMN assignedSubjects TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_remote_deletes` (`docKey` TEXT NOT NULL, `subCollection` TEXT NOT NULL, `docId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`docKey`))"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE academy_members ADD COLUMN permissionsJson TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        @Volatile
        private var INSTANCE: AcademyDatabase? = null

        fun getInstance(context: Context): AcademyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun closeAndResetInstance() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }

        private fun buildDatabase(appContext: Context): AcademyDatabase {
            return Room.databaseBuilder(
                appContext,
                AcademyDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .setQueryExecutor(Executors.newFixedThreadPool(4))
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
