package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.*
import com.example.util.ImageStorage
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class SyncStatus {
    SYNCED,
    SYNCING,
    OFFLINE
}

object SyncCollections {
    const val USERS = "users"
    const val INVITES = "invites"
    const val ACADEMIES = "academies"
    const val MEMBERS = "members"
    const val CLASSES = "classes"
    const val SUBJECTS = "subjects"
    const val TIMETABLE = "timetable"
    const val STUDENTS = "students"
    const val TEACHERS = "teachers"
    const val SALARY_PAYMENTS = "salary_payments"
    const val ATTENDANCE = "attendance"
    const val FEE_CHARGES = "fee_charges"
    const val FEE_PAYMENTS = "fee_payments"
    const val EXAMS = "exams"
    const val MARKS = "marks"
    const val EXPENSES = "expenses"
}

class CloudSyncManager(
    private val context: Context,
    private val db: AcademyDatabase,
    private val prefs: PreferencesRepository,
    val networkMonitor: NetworkMonitor,
    private val onAccessRevoked: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pushMutex = Mutex()
    private val registrations = mutableListOf<ListenerRegistration>()
    private var activeAcademyId: String? = null
    private val accessRevokedNotified = AtomicBoolean(false)

    private val _isSyncing = MutableStateFlow(false)

    private val pendingCountFlow: Flow<Int> = combine(
        listOf(
            db.academyProfileDao().observePendingCount(),
            db.academyClassDao().observePendingCount(),
            db.subjectDao().observePendingCount(),
            db.timetableDao().observePendingCount(),
            db.studentDao().observePendingCount(),
            db.teacherDao().observePendingCount(),
            db.salaryPaymentDao().observePendingCount(),
            db.attendanceDao().observePendingCount(),
            db.feeChargeDao().observePendingCount(),
            db.feePaymentDao().observePendingCount(),
            db.ledgerEntryDao().observePendingCount(),
            db.examDao().observePendingCount(),
            db.examMarkDao().observePendingCount(),
            db.pendingRemoteDeleteDao().observeCount()
        )
    ) { counts -> counts.sum() }

    val syncStatus: StateFlow<SyncStatus> = combine(
        networkMonitor.isOnline,
        _isSyncing,
        pendingCountFlow,
        prefs.authSessionFlow
    ) { online, syncing, pendingCount, session ->
        when {
            !online || session.isOfflineLocalMode -> SyncStatus.OFFLINE
            syncing || pendingCount > 0 -> SyncStatus.SYNCING
            else -> SyncStatus.SYNCED
        }
    }.stateIn(scope, SharingStarted.Eagerly, SyncStatus.OFFLINE)

    init {
        // Automatically push pending local edits whenever internet reconnects
        scope.launch {
            var wasOnline = networkMonitor.isOnline.value
            networkMonitor.isOnline.collect { online ->
                if (online && !wasOnline) {
                    val session = prefs.getAuthSessionOnce()
                    if (session.academyId.isNotBlank() && !session.isOfflineLocalMode) {
                        requestPush()
                    }
                }
                wasOnline = online
            }
        }
    }

    fun startListeners(academyId: String) {
        if (academyId.isBlank()) return
        if (activeAcademyId == academyId && registrations.isNotEmpty()) return
        stopListeners()

        val firestore = FirebaseClientProvider.getFirestoreOrNull(context) ?: return
        val auth = FirebaseClientProvider.getAuthOrNull(context)
        if (auth?.currentUser == null) return

        activeAcademyId = academyId
        accessRevokedNotified.set(false)
        val academyRef = firestore.collection(SyncCollections.ACADEMIES).document(academyId)

        // Academy profile doc
        registrations += academyRef.addSnapshotListener { doc, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.GET, "${SyncCollections.ACADEMIES}/$academyId")
                if (err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    scope.launch { notifyTeacherRevokedIfNeeded(isPermissionDenied = true) }
                }
                return@addSnapshotListener
            }
            if (doc != null && doc.exists()) {
                scope.launch { mergeProfile(doc) }
            }
        }

        fun listenDelta(
            subCollection: String,
            onSnapshots: suspend (docs: List<DocumentSnapshot>, removedIds: List<String>) -> Unit
        ) {
            registrations += academyRef.collection(subCollection).addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(
                        err,
                        OperationType.LIST,
                        "${SyncCollections.ACADEMIES}/$academyId/$subCollection"
                    )
                    if (err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        scope.launch { notifyTeacherRevokedIfNeeded(isPermissionDenied = true) }
                    }
                    return@addSnapshotListener
                }
                if (snap != null) {
                    val changes = snap.documentChanges
                    if (changes.isEmpty()) return@addSnapshotListener
                    val changedDocs = ArrayList<DocumentSnapshot>(changes.size)
                    val removedIds = ArrayList<String>()
                    for (change in changes) {
                        if (change.type == DocumentChange.Type.REMOVED) {
                            removedIds.add(change.document.id)
                        } else {
                            changedDocs.add(change.document)
                        }
                    }
                    if (changedDocs.isNotEmpty() || removedIds.isNotEmpty()) {
                        val listenerAcademy = academyId
                        scope.launch {
                            if (activeAcademyId == listenerAcademy) {
                                onSnapshots(changedDocs, removedIds)
                            }
                        }
                    }
                }
            }
        }

        fun listenFullMembers(
            onSnapshots: suspend (docs: List<DocumentSnapshot>, removedIds: List<String>) -> Unit
        ) {
            registrations += academyRef.collection(SyncCollections.MEMBERS).addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(
                        err,
                        OperationType.LIST,
                        "${SyncCollections.ACADEMIES}/$academyId/${SyncCollections.MEMBERS}"
                    )
                    if (err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        scope.launch { notifyTeacherRevokedIfNeeded(isPermissionDenied = true) }
                    }
                    return@addSnapshotListener
                }
                if (snap != null) {
                    val removedIds = snap.documentChanges
                        .filter { it.type == DocumentChange.Type.REMOVED }
                        .map { it.document.id }
                    if (!snap.isEmpty || removedIds.isNotEmpty()) {
                        val listenerAcademy = academyId
                        scope.launch {
                            if (activeAcademyId == listenerAcademy) {
                                onSnapshots(snap.documents, removedIds)
                            }
                        }
                    }
                }
            }
        }

        listenDelta(SyncCollections.CLASSES) { docs, removedIds -> mergeClasses(docs, removedIds) }
        listenDelta(SyncCollections.SUBJECTS) { docs, removedIds -> mergeSubjects(docs, removedIds) }
        listenDelta(SyncCollections.TIMETABLE) { docs, removedIds -> mergeTimetable(docs, removedIds) }
        listenDelta(SyncCollections.STUDENTS) { docs, removedIds -> mergeStudents(docs, removedIds) }
        listenDelta(SyncCollections.TEACHERS) { docs, removedIds -> mergeTeachers(docs, removedIds) }
        listenDelta(SyncCollections.SALARY_PAYMENTS) { docs, removedIds -> mergeSalaryPayments(docs, removedIds) }
        listenDelta(SyncCollections.ATTENDANCE) { docs, removedIds -> mergeAttendance(docs, removedIds) }
        listenDelta(SyncCollections.FEE_CHARGES) { docs, removedIds -> mergeFeeCharges(docs, removedIds) }
        listenDelta(SyncCollections.FEE_PAYMENTS) { docs, _ -> mergeFeePaymentsAppendOnly(docs) }
        listenDelta(SyncCollections.EXAMS) { docs, removedIds -> mergeExams(docs, removedIds) }
        listenDelta(SyncCollections.MARKS) { docs, removedIds -> mergeExamMarks(docs, removedIds) }
        listenDelta(SyncCollections.EXPENSES) { docs, removedIds -> mergeLedgerEntries(docs, removedIds) }
        listenFullMembers { docs, removedIds -> mergeMembers(docs, removedIds) }
    }

    fun stopListeners() {
        registrations.forEach { runCatching { it.remove() } }
        registrations.clear()
        activeAcademyId = null
    }

    fun requestPush() {
        enqueueRetryWorker()
        if (networkMonitor.isOnline.value) {
            scope.launch {
                pushPendingChanges()
            }
        }
    }

    fun enqueueRetryWorker() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                SYNC_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enqueue SyncWorker", e)
        }
    }

    suspend fun pushPendingChanges(): Boolean {
        val session = prefs.getAuthSessionOnce()
        if (!session.isAuthenticated || session.isOfflineLocalMode || session.academyId.isBlank()) {
            return true
        }
        if (!networkMonitor.isOnline.value) return false

        val firestore = FirebaseClientProvider.getFirestoreOrNull(context) ?: return true
        val auth = FirebaseClientProvider.getAuthOrNull(context) ?: return true
        if (auth.currentUser == null) return false

        return pushMutex.withLock {
            withContext(Dispatchers.IO) {
                _isSyncing.value = true
                try {
                    val academyRef = firestore.collection(SyncCollections.ACADEMIES).document(session.academyId)
                    val isAdmin = session.role == UserRole.ADMIN
                    val perms = session.teacherPermissions

                    // Teachers can push attendance records and student exam marks when permitted by Admin
                    if (isAdmin || perms.markAttendance) {
                        pushCollectionBatched(
                            firestore = firestore,
                            items = db.attendanceDao().getPendingSync(),
                            docRefOf = { academyRef.collection(SyncCollections.ATTENDANCE).document(it.id) },
                            payloadOf = { it.toFirestoreMap() },
                            markSynced = { db.attendanceDao().markSynced(it.id, it.updatedAt) }
                        )
                    }

                    if (isAdmin || perms.editExamMarks) {
                        pushCollectionBatched(
                            firestore = firestore,
                            items = db.examMarkDao().getPendingSync(),
                            docRefOf = { academyRef.collection(SyncCollections.MARKS).document(it.id) },
                            payloadOf = { it.toFirestoreMap() },
                            markSynced = { db.examMarkDao().markSynced(it.id, it.updatedAt) }
                        )
                    }

                    if (!isAdmin) {
                        return@withContext true
                    }

                    // Academy profile
                    db.academyProfileDao().getPendingSync()?.let { prof ->
                        withTimeout(SYNC_TIMEOUT_MS) {
                            academyRef.set(prof.toFirestoreMap(), SetOptions.merge()).await()
                        }
                        db.academyProfileDao().markSynced(prof.updatedAt)
                    }

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.academyClassDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.CLASSES).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.academyClassDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.subjectDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.SUBJECTS).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.subjectDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.timetableDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.TIMETABLE).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.timetableDao().markSynced(it.id, it.updatedAt) }
                    )

                    // Smaller batch size for students because payloads may embed compressed Base64 photos
                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.studentDao().getPendingSync(),
                        batchSize = 50,
                        docRefOf = { academyRef.collection(SyncCollections.STUDENTS).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.studentDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.teacherDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.TEACHERS).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.teacherDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.salaryPaymentDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.SALARY_PAYMENTS).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.salaryPaymentDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.feeChargeDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.FEE_CHARGES).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.feeChargeDao().markSynced(it.id, it.updatedAt) }
                    )

                    // Append-only fee_payments: create once if not already present, never overwrite
                    pushFeePaymentsAppendOnly(academyRef, db.feePaymentDao().getPendingSync())

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.examDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.EXAMS).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.examDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushCollectionBatched(
                        firestore = firestore,
                        items = db.ledgerEntryDao().getPendingSync(),
                        docRefOf = { academyRef.collection(SyncCollections.EXPENSES).document(it.id) },
                        payloadOf = { it.toFirestoreMap() },
                        markSynced = { db.ledgerEntryDao().markSynced(it.id, it.updatedAt) }
                    )

                    pushPendingDeletes(firestore, academyRef)

                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(
                        e,
                        OperationType.WRITE,
                        "${SyncCollections.ACADEMIES}/${session.academyId}"
                    )
                    Log.w(TAG, "Push pending changes failed (will retry)", e)
                    false
                } finally {
                    _isSyncing.value = false
                }
            }
        }
    }

    private suspend fun <T> pushCollectionBatched(
        firestore: FirebaseFirestore,
        items: List<T>,
        batchSize: Int = 250,
        docRefOf: (T) -> DocumentReference,
        payloadOf: (T) -> Map<String, Any>,
        markSynced: suspend (T) -> Unit
    ) {
        if (items.isEmpty()) return
        for (chunk in items.chunked(batchSize)) {
            val batch = firestore.batch()
            for (item in chunk) {
                batch.set(docRefOf(item), payloadOf(item))
            }
            withTimeout(SYNC_TIMEOUT_MS) {
                batch.commit().await()
            }
            db.withTransaction {
                for (item in chunk) {
                    markSynced(item)
                }
            }
        }
    }

    private suspend fun pushFeePaymentsAppendOnly(
        academyRef: DocumentReference,
        payments: List<FeePayment>
    ) {
        if (payments.isEmpty()) return
        for (chunk in payments.chunked(10)) {
            coroutineScope {
                chunk.map { pay ->
                    async {
                        val docRef = academyRef.collection(SyncCollections.FEE_PAYMENTS).document(pay.id)
                        withTimeout(SYNC_TIMEOUT_MS) {
                            val existing = docRef.get().await()
                            if (!existing.exists()) {
                                docRef.set(pay.toFirestoreMap()).await()
                            }
                        }
                    }
                }.awaitAll()
            }
            db.withTransaction {
                for (pay in chunk) {
                    db.feePaymentDao().markSynced(pay.id)
                }
            }
        }
    }

    private suspend fun pushPendingDeletes(
        firestore: FirebaseFirestore,
        academyRef: DocumentReference
    ) {
        val pendingDeletes = db.pendingRemoteDeleteDao().getAllOnce()
        if (pendingDeletes.isEmpty()) return
        for (chunk in pendingDeletes.chunked(250)) {
            val batch = firestore.batch()
            var hasOps = false
            for (del in chunk) {
                if (del.subCollection.isNotBlank() && del.docId.isNotBlank()) {
                    batch.delete(academyRef.collection(del.subCollection).document(del.docId))
                    hasOps = true
                }
            }
            if (hasOps) {
                withTimeout(SYNC_TIMEOUT_MS) {
                    batch.commit().await()
                }
            }
            db.withTransaction {
                db.pendingRemoteDeleteDao().deleteByKeys(chunk.map { it.docKey })
            }
        }
    }

    // --- Merge Helpers (Last-Write-Wins by updatedAt; fee_payments append-only) ---

    private suspend fun mergeProfile(doc: DocumentSnapshot) {
        val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
        val name = doc.getString("academyName") ?: return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val local = db.academyProfileDao().getProfileOnce()
            if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                val encodedLogo = doc.getString("logoBase64")
                val resolvedLogoPath = when {
                    !encodedLogo.isNullOrBlank() -> {
                        val acadKey = activeAcademyId ?: doc.id
                        ImageStorage.saveBase64ToInternalStorage(
                            context, encodedLogo, "academy_logo", "academy_logo_$acadKey"
                        ) ?: local?.logoPath
                    }
                    encodedLogo == "" -> null
                    else -> local?.logoPath
                }
                db.academyProfileDao().upsert(
                    AcademyProfile(
                        id = AcademyProfile.PROFILE_ID,
                        academyName = name,
                        tagline = doc.getString("tagline") ?: "",
                        phone = doc.getString("phone") ?: "",
                        address = doc.getString("address") ?: "",
                        logoPath = resolvedLogoPath,
                        updatedAt = remoteUpdatedAt,
                        deleted = false,
                        pendingSync = false
                    )
                )
            }
        }
    }

    private suspend fun mergeClasses(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.academyClassDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        AcademyClass(
                            id = doc.id,
                            name = doc.getString("name") ?: "",
                            monthlyFee = doc.getLong("monthlyFee") ?: 0L,
                            additionalCompulsorySubject = doc.getString("additionalCompulsorySubject") ?: "Islamiyat",
                            customSubjects = doc.getString("customSubjects") ?: "",
                            createdAt = doc.getLong("createdAt") ?: remoteUpdatedAt,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeSubjects(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.subjectDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        Subject(
                            id = doc.id,
                            classId = doc.getString("classId") ?: "",
                            name = doc.getString("name") ?: "",
                            totalMarks = (doc.getLong("totalMarks") ?: 100L).toInt(),
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeTimetable(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.timetableDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        TimetableEntry(
                            id = doc.id,
                            classId = doc.getString("classId") ?: "",
                            dayOfWeek = (doc.getLong("dayOfWeek") ?: 1L).toInt(),
                            subjectName = doc.getString("subjectName") ?: "",
                            teacherName = doc.getString("teacherName") ?: "",
                            startTime = doc.getString("startTime") ?: "",
                            endTime = doc.getString("endTime") ?: "",
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeStudents(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        val photosToDelete = mutableListOf<String>()
        db.withTransaction {
            val dao = db.studentDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    val encodedPhoto = doc.getString("photoBase64")
                    val resolvedPhotoPath = when {
                        !encodedPhoto.isNullOrBlank() -> ImageStorage.saveBase64ToInternalStorage(
                            context, encodedPhoto, "student_photos", "student_${doc.id}"
                        ) ?: local?.photoPath
                        encodedPhoto == "" -> null
                        else -> local?.photoPath
                    }
                    dao.upsert(
                        Student(
                            id = doc.id,
                            name = doc.getString("name") ?: "",
                            fatherName = doc.getString("fatherName") ?: "",
                            phone = doc.getString("phone") ?: "",
                            address = doc.getString("address") ?: "",
                            classId = doc.getString("classId") ?: "",
                            rollNo = doc.getString("rollNo") ?: "",
                            admissionDate = doc.getLong("admissionDate") ?: remoteUpdatedAt,
                            photoPath = resolvedPhotoPath,
                            guardianWhatsapp = doc.getString("guardianWhatsapp") ?: "",
                            whatsappHistory = doc.getString("whatsappHistory") ?: "",
                            monthlyDiscount = doc.getLong("monthlyDiscount") ?: 0L,
                            status = doc.getString("status") ?: StudentStatus.ACTIVE,
                            leftDate = doc.getLong("leftDate"),
                            assignedSubjects = doc.getString("assignedSubjects") ?: "",
                            createdAt = doc.getLong("createdAt") ?: remoteUpdatedAt,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    local.photoPath?.takeIf { it.isNotBlank() }?.let { photosToDelete += it }
                    dao.hardDeleteById(removedId)
                }
            }
        }
        photosToDelete.forEach { ImageStorage.deleteFileIfExists(it) }
    }

    private suspend fun mergeTeachers(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.teacherDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        Teacher(
                            id = doc.id,
                            name = doc.getString("name") ?: "",
                            subject = doc.getString("subject") ?: "",
                            phone = doc.getString("phone") ?: "",
                            salary = doc.getLong("salary") ?: 0L,
                            joiningDate = doc.getLong("joiningDate") ?: remoteUpdatedAt,
                            createdAt = doc.getLong("createdAt") ?: remoteUpdatedAt,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeSalaryPayments(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.salaryPaymentDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        SalaryPayment(
                            id = doc.id,
                            teacherId = doc.getString("teacherId") ?: "",
                            monthKey = doc.getString("monthKey") ?: "",
                            amount = doc.getLong("amount") ?: 0L,
                            paidDate = doc.getLong("paidDate") ?: remoteUpdatedAt,
                            notes = doc.getString("notes") ?: "",
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeAttendance(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.attendanceDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val studentId = doc.getString("studentId") ?: continue
                val dateKey = doc.getString("dateKey") ?: continue
                val local = dao.getByIdIncludingDeleted(doc.id)
                    ?: dao.getByStudentAndDate(studentId, dateKey)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        AttendanceRecord(
                            id = local?.id ?: doc.id,
                            studentId = studentId,
                            classId = doc.getString("classId") ?: "",
                            dateKey = dateKey,
                            monthKey = doc.getString("monthKey") ?: dateKey.take(7),
                            status = doc.getString("status") ?: AttendanceStatus.PRESENT,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeFeeCharges(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.feeChargeDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        FeeCharge(
                            id = doc.id,
                            studentId = doc.getString("studentId") ?: "",
                            classId = doc.getString("classId") ?: "",
                            ledgerType = doc.getString("ledgerType") ?: FeeLedgerType.TUITION,
                            feeSubType = doc.getString("feeSubType") ?: "",
                            title = doc.getString("title") ?: "",
                            monthKey = doc.getString("monthKey"),
                            batchKey = doc.getString("batchKey"),
                            baseAmount = doc.getLong("baseAmount") ?: 0L,
                            discountAmount = doc.getLong("discountAmount") ?: 0L,
                            netAmount = doc.getLong("netAmount") ?: 0L,
                            paidAmount = doc.getLong("paidAmount") ?: 0L,
                            status = doc.getString("status") ?: FeeStatus.UNPAID,
                            dueDate = doc.getLong("dueDate") ?: remoteUpdatedAt,
                            createdAt = doc.getLong("createdAt") ?: remoteUpdatedAt,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    // Append-only: never overwrite existing local payment/receipt!
    private suspend fun mergeFeePaymentsAppendOnly(docs: List<DocumentSnapshot>) {
        if (docs.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.feePaymentDao()
            val toInsert = mutableListOf<FeePayment>()
            for (doc in docs) {
                if (dao.getById(doc.id) != null) continue
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis()
                if (restoreCutoffMs > 0L && remoteUpdatedAt <= restoreCutoffMs) continue
                toInsert += FeePayment(
                    id = doc.id,
                    chargeId = doc.getString("chargeId") ?: "",
                    studentId = doc.getString("studentId") ?: "",
                    ledgerType = doc.getString("ledgerType") ?: FeeLedgerType.TUITION,
                    receiptNumber = doc.getString("receiptNumber") ?: "",
                    amountPaid = doc.getLong("amountPaid") ?: 0L,
                    discountApplied = doc.getLong("discountApplied") ?: 0L,
                    paidDate = doc.getLong("paidDate") ?: System.currentTimeMillis(),
                    monthKey = doc.getString("monthKey") ?: "",
                    notes = doc.getString("notes") ?: "",
                    updatedAt = remoteUpdatedAt,
                    deleted = false,
                    pendingSync = false
                )
            }
            if (toInsert.isNotEmpty()) {
                dao.insertAllAppendOnly(toInsert)
            }
        }
    }

    private suspend fun mergeExams(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.examDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        Exam(
                            id = doc.id,
                            name = doc.getString("name") ?: "",
                            classId = doc.getString("classId") ?: "",
                            examDate = doc.getLong("examDate") ?: remoteUpdatedAt,
                            createdAt = doc.getLong("createdAt") ?: remoteUpdatedAt,
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeExamMarks(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.examMarkDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val examId = doc.getString("examId") ?: continue
                val studentId = doc.getString("studentId") ?: continue
                val subjectId = doc.getString("subjectId") ?: continue
                val local = dao.getByIdIncludingDeleted(doc.id)
                    ?: dao.findByKey(examId, studentId, subjectId)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        ExamMark(
                            id = local?.id ?: doc.id,
                            examId = examId,
                            studentId = studentId,
                            subjectId = subjectId,
                            marksObtained = doc.getDouble("marksObtained") ?: 0.0,
                            totalMarks = (doc.getLong("totalMarks") ?: 100L).toInt(),
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeLedgerEntries(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        if (docs.isEmpty() && removedIds.isEmpty()) return
        val restoreCutoffMs = prefs.getRestoreCutoffMs()
        db.withTransaction {
            val dao = db.ledgerEntryDao()
            for (doc in docs) {
                val remoteUpdatedAt = doc.getLong("updatedAt") ?: 0L
                val local = dao.getByIdIncludingDeleted(doc.id)
                if (shouldApplyRemote(local?.updatedAt, remoteUpdatedAt, restoreCutoffMs)) {
                    dao.upsert(
                        LedgerEntry(
                            id = doc.id,
                            type = doc.getString("type") ?: LedgerType.EXPENSE,
                            category = doc.getString("category") ?: "",
                            title = doc.getString("title") ?: "",
                            amount = doc.getLong("amount") ?: 0L,
                            date = doc.getLong("date") ?: remoteUpdatedAt,
                            monthKey = doc.getString("monthKey") ?: "",
                            notes = doc.getString("notes") ?: "",
                            linkedSalaryPaymentId = doc.getString("linkedSalaryPaymentId"),
                            updatedAt = remoteUpdatedAt,
                            deleted = doc.getBoolean("deleted") ?: false,
                            pendingSync = false
                        )
                    )
                }
            }
            for (removedId in removedIds) {
                val local = dao.getByIdIncludingDeleted(removedId)
                if (local != null && !local.pendingSync) {
                    dao.hardDeleteById(removedId)
                }
            }
        }
    }

    private suspend fun mergeMembers(docs: List<DocumentSnapshot>, removedIds: List<String> = emptyList()) {
        val members = docs.mapNotNull { doc ->
            val email = doc.getString("email") ?: return@mapNotNull null
            AcademyMember(
                uid = doc.id,
                email = email,
                name = doc.getString("name") ?: email,
                role = doc.getString("role") ?: UserRole.TEACHER,
                permissionsJson = doc.getString("permissions") ?: "",
                createdAt = doc.getLong("createdAt") ?: 0L
            )
        }
        val activeUids = members.map { it.uid }.toSet()
        db.withTransaction {
            val memberDao = db.academyMemberDao()
            for (removedId in removedIds) {
                memberDao.deleteByUid(removedId)
            }
            if (members.isNotEmpty()) {
                val existingLocal = memberDao.getAllOnce()
                for (local in existingLocal) {
                    if (!local.uid.startsWith("invite:") && local.uid !in activeUids) {
                        memberDao.deleteByUid(local.uid)
                    }
                }
                members.forEach { member ->
                    memberDao.deleteByUid("invite:${member.email.trim().lowercase()}")
                }
                memberDao.upsertAll(members)
            }
        }
        val currentSession = prefs.getAuthSessionOnce()
        if (currentSession.isAuthenticated && !currentSession.isOfflineLocalMode && !currentSession.isAdmin) {
            val selfMember = members.find { it.uid == currentSession.uid }
            if (selfMember != null && selfMember.permissionsJson != currentSession.permissionsJson) {
                prefs.updateAuthPermissions(selfMember.permissionsJson)
            }
        }
        notifyTeacherRevokedIfNeeded(
            activeMemberUids = activeUids,
            removedMemberIds = removedIds
        )
    }

    private suspend fun notifyTeacherRevokedIfNeeded(
        activeMemberUids: Set<String> = emptySet(),
        removedMemberIds: List<String> = emptyList(),
        isPermissionDenied: Boolean = false
    ) {
        val session = prefs.getAuthSessionOnce()
        if (shouldRevokeTeacherSession(session, activeMemberUids, removedMemberIds, isPermissionDenied)) {
            if (accessRevokedNotified.compareAndSet(false, true)) {
                stopListeners()
                onAccessRevoked()
            }
        }
    }

    companion object {
        private const val TAG = "CloudSyncManager"
        private const val SYNC_WORK_NAME = "academy_cloud_sync"
        private const val SYNC_TIMEOUT_MS = 15_000L

        fun shouldApplyRemote(localUpdatedAt: Long?, remoteUpdatedAt: Long): Boolean {
            return shouldApplyRemote(localUpdatedAt, remoteUpdatedAt, 0L)
        }

        fun shouldApplyRemote(
            localUpdatedAt: Long?,
            remoteUpdatedAt: Long,
            restoreCutoffMs: Long
        ): Boolean {
            if (localUpdatedAt == null && restoreCutoffMs > 0L && remoteUpdatedAt <= restoreCutoffMs) {
                return false
            }
            return localUpdatedAt == null || remoteUpdatedAt > localUpdatedAt
        }

        fun shouldRevokeTeacherSession(
            session: AuthSession,
            activeMemberUids: Set<String> = emptySet(),
            removedMemberIds: List<String> = emptyList(),
            isPermissionDenied: Boolean = false
        ): Boolean {
            if (!session.isAuthenticated || session.isOfflineLocalMode || session.isAdmin) return false
            if (session.uid.isBlank() || session.academyId.isBlank()) return false
            if (isPermissionDenied) return true
            if (session.uid in removedMemberIds) return true
            if (activeMemberUids.isNotEmpty() && session.uid !in activeMemberUids) return true
            return false
        }
    }
}

private fun AcademyProfile.toFirestoreMap(): Map<String, Any> = listOfNotNull(
    "academyName" to academyName,
    "tagline" to tagline,
    "phone" to phone,
    "address" to address,
    if (logoPath.isNullOrBlank()) {
        "logoBase64" to ""
    } else {
        ImageStorage.encodeFileToSmallBase64(logoPath)?.let { "logoBase64" to it }
    },
    "updatedAt" to updatedAt
).toMap()

private fun AcademyClass.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "name" to name,
    "monthlyFee" to monthlyFee,
    "additionalCompulsorySubject" to additionalCompulsorySubject,
    "customSubjects" to customSubjects,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun Subject.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "classId" to classId,
    "name" to name,
    "totalMarks" to totalMarks,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun TimetableEntry.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "classId" to classId,
    "dayOfWeek" to dayOfWeek,
    "subjectName" to subjectName,
    "teacherName" to teacherName,
    "startTime" to startTime,
    "endTime" to endTime,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun Student.toFirestoreMap(): Map<String, Any> = listOfNotNull(
    "id" to id,
    "name" to name,
    "fatherName" to fatherName,
    "phone" to phone,
    "address" to address,
    "classId" to classId,
    "rollNo" to rollNo,
    "admissionDate" to admissionDate,
    "guardianWhatsapp" to guardianWhatsapp,
    "whatsappHistory" to whatsappHistory,
    "monthlyDiscount" to monthlyDiscount,
    "status" to status,
    leftDate?.let { "leftDate" to it },
    "assignedSubjects" to assignedSubjects,
    if (photoPath.isNullOrBlank()) {
        "photoBase64" to ""
    } else {
        ImageStorage.encodeFileToSmallBase64(photoPath)?.let { "photoBase64" to it }
    },
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted
).toMap()

private fun Teacher.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "name" to name,
    "subject" to subject,
    "phone" to phone,
    "salary" to salary,
    "joiningDate" to joiningDate,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun SalaryPayment.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "teacherId" to teacherId,
    "monthKey" to monthKey,
    "amount" to amount,
    "paidDate" to paidDate,
    "notes" to notes,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun AttendanceRecord.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "studentId" to studentId,
    "classId" to classId,
    "dateKey" to dateKey,
    "monthKey" to monthKey,
    "status" to status,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun FeeCharge.toFirestoreMap(): Map<String, Any> = listOfNotNull(
    "id" to id,
    "studentId" to studentId,
    "classId" to classId,
    "ledgerType" to ledgerType,
    "feeSubType" to feeSubType,
    "title" to title,
    monthKey?.let { "monthKey" to it },
    batchKey?.let { "batchKey" to it },
    "baseAmount" to baseAmount,
    "discountAmount" to discountAmount,
    "netAmount" to netAmount,
    "paidAmount" to paidAmount,
    "status" to status,
    "dueDate" to dueDate,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted
).toMap()

private fun FeePayment.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "chargeId" to chargeId,
    "studentId" to studentId,
    "ledgerType" to ledgerType,
    "receiptNumber" to receiptNumber,
    "amountPaid" to amountPaid,
    "discountApplied" to discountApplied,
    "paidDate" to paidDate,
    "monthKey" to monthKey,
    "notes" to notes,
    "updatedAt" to updatedAt
)

private fun LedgerEntry.toFirestoreMap(): Map<String, Any> = listOfNotNull(
    "id" to id,
    "type" to type,
    "category" to category,
    "title" to title,
    "amount" to amount,
    "date" to date,
    "monthKey" to monthKey,
    "notes" to notes,
    linkedSalaryPaymentId?.let { "linkedSalaryPaymentId" to it },
    "updatedAt" to updatedAt,
    "deleted" to deleted
).toMap()

private fun Exam.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "name" to name,
    "classId" to classId,
    "examDate" to examDate,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)

private fun ExamMark.toFirestoreMap(): Map<String, Any> = mapOf(
    "id" to id,
    "examId" to examId,
    "studentId" to studentId,
    "subjectId" to subjectId,
    "marksObtained" to marksObtained,
    "totalMarks" to totalMarks,
    "updatedAt" to updatedAt,
    "deleted" to deleted
)
