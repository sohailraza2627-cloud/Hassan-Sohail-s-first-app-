package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.*
import com.example.data.sync.SyncCollections
import com.example.util.FormatUtils
import com.example.util.SubjectCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class ReceiptResult(
    val receiptNumber: String,
    val studentName: String,
    val fatherName: String,
    val rollNo: String,
    val className: String,
    val ledgerType: String,
    val title: String,
    val amountPaid: Long,
    val discountApplied: Long,
    val remainingBalance: Long,
    val paidDate: Long
)

data class StudentExamResult(
    val student: Student,
    val subjectMarks: List<SubjectMarkItem>,
    val obtainedTotal: Double,
    val maxTotal: Int,
    val percentage: Double,
    val grade: String,
    val rank: Int
)

data class SubjectMarkItem(
    val subject: Subject,
    val obtained: Double?,
    val total: Int
)

class AcademyRepository(
    private val db: AcademyDatabase,
    private val prefs: PreferencesRepository,
    private val onLocalMutation: () -> Unit = {}
) {

    private val profileDao = db.academyProfileDao()
    private val classDao = db.academyClassDao()
    private val subjectDao = db.subjectDao()
    private val timetableDao = db.timetableDao()
    private val studentDao = db.studentDao()
    private val teacherDao = db.teacherDao()
    private val salaryPaymentDao = db.salaryPaymentDao()
    private val attendanceDao = db.attendanceDao()
    private val feeChargeDao = db.feeChargeDao()
    private val feePaymentDao = db.feePaymentDao()
    private val ledgerEntryDao = db.ledgerEntryDao()
    private val examDao = db.examDao()
    private val examMarkDao = db.examMarkDao()
    private val memberDao = db.academyMemberDao()
    private val pendingRemoteDeleteDao = db.pendingRemoteDeleteDao()

    // Observable Flows (active deleted=0 records)
    val profileFlow: Flow<AcademyProfile> = profileDao.observeProfile().map { it ?: AcademyProfile() }
    val classesFlow: Flow<List<AcademyClass>> = classDao.observeAll()
    val subjectsFlow: Flow<List<Subject>> = subjectDao.observeAll()
    val studentsFlow: Flow<List<Student>> = studentDao.observeAll()
    val teachersFlow: Flow<List<Teacher>> = teacherDao.observeAll()
    val salaryPaymentsFlow: Flow<List<SalaryPayment>> = salaryPaymentDao.observeAll()
    val attendanceFlow: Flow<List<AttendanceRecord>> = attendanceDao.observeAll()
    val feeChargesFlow: Flow<List<FeeCharge>> = feeChargeDao.observeAll()
    val feePaymentsFlow: Flow<List<FeePayment>> = feePaymentDao.observeAll()
    val ledgerEntriesFlow: Flow<List<LedgerEntry>> = ledgerEntryDao.observeAll()
    val examsFlow: Flow<List<Exam>> = examDao.observeAll()
    val examMarksFlow: Flow<List<ExamMark>> = examMarkDao.observeAll()
    val membersFlow: Flow<List<AcademyMember>> = memberDao.observeAll()

    // Soft-deleted records for Recycle Bin / Trash
    val deletedClassesFlow: Flow<List<AcademyClass>> = classDao.observeDeleted()
    val deletedStudentsFlow: Flow<List<Student>> = studentDao.observeDeleted()
    val deletedTeachersFlow: Flow<List<Teacher>> = teacherDao.observeDeleted()
    val deletedSalaryPaymentsFlow: Flow<List<SalaryPayment>> = salaryPaymentDao.observeDeleted()
    val deletedFeeChargesFlow: Flow<List<FeeCharge>> = feeChargeDao.observeDeleted()
    val deletedLedgerEntriesFlow: Flow<List<LedgerEntry>> = ledgerEntryDao.observeDeleted()
    val deletedExamsFlow: Flow<List<Exam>> = examDao.observeDeleted()

    fun observeStudent(studentId: String): Flow<Student?> = studentDao.observeById(studentId)
    fun observeSubjectsByClass(classId: String): Flow<List<Subject>> = subjectDao.observeByClass(classId)
    fun observeTimetableByClass(classId: String): Flow<List<TimetableEntry>> = timetableDao.observeByClass(classId)
    fun observeStudentAttendance(studentId: String): Flow<List<AttendanceRecord>> = attendanceDao.observeByStudent(studentId)
    fun observeStudentFeeCharges(studentId: String): Flow<List<FeeCharge>> = feeChargeDao.observeByStudent(studentId)
    fun observeStudentFeePayments(studentId: String): Flow<List<FeePayment>> = feePaymentDao.observeByStudent(studentId)
    fun observeStudentExamMarks(studentId: String): Flow<List<ExamMark>> = examMarkDao.observeByStudent(studentId)
    fun observeExamMarks(examId: String): Flow<List<ExamMark>> = examMarkDao.observeByExam(examId)
    fun observeTeacherSalaries(teacherId: String): Flow<List<SalaryPayment>> = salaryPaymentDao.observeByTeacher(teacherId)

    // Profile
    suspend fun getOrCreateProfile(): AcademyProfile {
        return profileDao.getProfileOnce() ?: AcademyProfile(pendingSync = false).also { profileDao.upsert(it) }
    }

    suspend fun saveProfile(
        academyName: String,
        tagline: String,
        phone: String,
        address: String,
        logoPath: String?
    ) {
        val current = getOrCreateProfile()
        profileDao.upsert(
            current.copy(
                academyName = academyName.trim(),
                tagline = tagline.trim(),
                phone = phone.trim(),
                address = address.trim(),
                logoPath = logoPath,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    // Classes, Subjects, Timetable
    suspend fun saveClass(academyClass: AcademyClass): String {
        val id = academyClass.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        val normalizedAdditional = SubjectCatalog.normalizeAdditionalCompulsory(
            academyClass.additionalCompulsorySubject
        )
        val normalizedCustom = SubjectCatalog.serializeSubjects(
            SubjectCatalog.parseSubjects(academyClass.customSubjects)
                .filterNot { SubjectCatalog.isStandardSubject(it) }
        )
        val normalizedClass = academyClass.copy(
            id = id,
            name = academyClass.name.trim(),
            additionalCompulsorySubject = normalizedAdditional,
            customSubjects = normalizedCustom,
            updatedAt = now,
            deleted = false,
            pendingSync = true
        )

        db.withTransaction {
            val previousClass = classDao.getById(id)
            classDao.upsert(normalizedClass)

            // If sir switched class compulsory (Islamiyat <-> Pak Studies) and no student/mark uses the old one, retire it cleanly
            if (previousClass != null) {
                val oldAdd = SubjectCatalog.normalizeAdditionalCompulsory(previousClass.additionalCompulsorySubject)
                if (!oldAdd.equals(normalizedAdditional, ignoreCase = true)) {
                    val existingSubjects = subjectDao.getByClassOnce(id)
                    val oldSubject = existingSubjects.find { it.name.equals(oldAdd, ignoreCase = true) }
                    if (oldSubject != null) {
                        val classStudents = studentDao.getAllByClassOnce(id)
                        val usedByStudent = classStudents.any { st ->
                            SubjectCatalog.hasExplicitSubjects(st) &&
                                SubjectCatalog.isStudentEnrolledInSubject(st, oldAdd)
                        }
                        val usedInMarks = examMarkDao.countBySubject(oldSubject.id) > 0
                        if (!usedByStudent && !usedInMarks) {
                            subjectDao.upsert(
                                oldSubject.copy(
                                    deleted = true,
                                    updatedAt = now,
                                    pendingSync = true
                                )
                            )
                        }
                    }
                }
            }

            ensureSubjectsForClassInternal(normalizedClass, now)
        }
        onLocalMutation()
        return id
    }

    suspend fun ensureClassSubjectsSynced(classId: String) {
        if (classId.isBlank()) return
        val cls = classDao.getById(classId) ?: return
        var addedAny = false
        db.withTransaction {
            addedAny = ensureSubjectsForClassInternal(cls, System.currentTimeMillis())
        }
        if (addedAny) {
            onLocalMutation()
        }
    }

    private suspend fun ensureSubjectsForClassInternal(
        academyClass: AcademyClass,
        now: Long
    ): Boolean {
        val existingSubjects = subjectDao.getByClassOnce(academyClass.id)
        val classStudents = studentDao.getAllByClassOnce(academyClass.id)
        val neededNames = SubjectCatalog.allSubjectsNeededForClassAndStudents(
            academyClass = academyClass,
            classStudents = classStudents,
            existingSubjects = existingSubjects
        )
        var added = false
        for (subjectName in neededNames) {
            if (existingSubjects.none { it.name.equals(subjectName, ignoreCase = true) }) {
                subjectDao.upsert(
                    Subject(
                        id = UUID.randomUUID().toString(),
                        classId = academyClass.id,
                        name = subjectName,
                        totalMarks = 100,
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
                added = true
            }
        }
        return added
    }

    suspend fun deleteClass(academyClass: AcademyClass): Result<Unit> {
        val count = studentDao.countByClass(academyClass.id)
        if (count > 0) {
            return Result.failure(IllegalStateException("Class has $count student(s)"))
        }
        val now = System.currentTimeMillis()
        db.withTransaction {
            subjectDao.softDeleteByClass(academyClass.id, now)
            timetableDao.softDeleteByClass(academyClass.id, now)
            classDao.upsert(
                academyClass.copy(
                    deleted = true,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
        return Result.success(Unit)
    }

    suspend fun saveSubject(subject: Subject): String {
        val id = subject.id.ifBlank { UUID.randomUUID().toString() }
        subjectDao.upsert(
            subject.copy(
                id = id,
                updatedAt = System.currentTimeMillis(),
                deleted = false,
                pendingSync = true
            )
        )
        onLocalMutation()
        return id
    }

    suspend fun deleteSubject(subject: Subject) {
        subjectDao.upsert(
            subject.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    suspend fun saveTimetableEntry(entry: TimetableEntry): String {
        val id = entry.id.ifBlank { UUID.randomUUID().toString() }
        timetableDao.upsert(
            entry.copy(
                id = id,
                updatedAt = System.currentTimeMillis(),
                deleted = false,
                pendingSync = true
            )
        )
        onLocalMutation()
        return id
    }

    suspend fun deleteTimetableEntry(entry: TimetableEntry) {
        timetableDao.upsert(
            entry.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    // Students
    suspend fun saveStudent(student: Student): String {
        val id = student.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        val normalizedSubjects = SubjectCatalog.serializeSubjects(
            SubjectCatalog.parseSubjects(student.assignedSubjects)
        )
        db.withTransaction {
            studentDao.upsert(
                student.copy(
                    id = id,
                    assignedSubjects = normalizedSubjects,
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            )
            classDao.getById(student.classId)?.let { cls ->
                ensureSubjectsForClassInternal(cls, now)
            }
        }
        onLocalMutation()
        return id
    }

    suspend fun setStudentStatus(student: Student, status: String) {
        val now = System.currentTimeMillis()
        studentDao.upsert(
            student.copy(
                status = status,
                leftDate = if (status == StudentStatus.ACTIVE) null else (student.leftDate ?: now),
                updatedAt = now,
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    suspend fun passOutStudentsBatch(studentIds: List<String>): Int {
        if (studentIds.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var updatedCount = 0
        db.withTransaction {
            for (id in studentIds) {
                val student = studentDao.getById(id) ?: continue
                if (student.status != StudentStatus.PASSED_OUT) {
                    studentDao.upsert(
                        student.copy(
                            status = StudentStatus.PASSED_OUT,
                            leftDate = student.leftDate ?: now,
                            updatedAt = now,
                            pendingSync = true
                        )
                    )
                    updatedCount++
                }
            }
        }
        if (updatedCount > 0) onLocalMutation()
        return updatedCount
    }

    suspend fun promoteStudentsBatch(studentIds: List<String>, targetClassId: String): Int {
        if (studentIds.isEmpty() || targetClassId.isBlank()) return 0
        val now = System.currentTimeMillis()
        var promotedCount = 0
        db.withTransaction {
            val targetClass = classDao.getById(targetClassId) ?: return@withTransaction
            val existingActiveRolls = studentDao.getActiveByClass(targetClassId)
                .map { it.rollNo.trim() }
                .toMutableList()
            for (id in studentIds) {
                val student = studentDao.getById(id) ?: continue
                if (student.classId == targetClassId && student.status == StudentStatus.ACTIVE) continue
                val cleanCurrentRoll = student.rollNo.trim()
                val assignedRoll = if (cleanCurrentRoll.isNotBlank() && existingActiveRolls.none { it.equals(cleanCurrentRoll, ignoreCase = true) }) {
                    cleanCurrentRoll
                } else {
                    FormatUtils.suggestNextRollNo(existingActiveRolls)
                }
                existingActiveRolls.add(assignedRoll)
                studentDao.upsert(
                    student.copy(
                        classId = targetClassId,
                        rollNo = assignedRoll,
                        status = StudentStatus.ACTIVE,
                        leftDate = null,
                        updatedAt = now,
                        pendingSync = true
                    )
                )
                promotedCount++
            }
            if (promotedCount > 0) {
                ensureSubjectsForClassInternal(targetClass, now)
            }
        }
        if (promotedCount > 0) onLocalMutation()
        return promotedCount
    }

    suspend fun deleteStudent(student: Student) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            // Soft delete student and associated attendance, unpaid/billed charges, and exam marks.
            // Append-only fee_payments are intentionally preserved.
            attendanceDao.softDeleteByStudent(student.id, now)
            feeChargeDao.softDeleteByStudent(student.id, now)
            examMarkDao.softDeleteByStudent(student.id, now)
            studentDao.upsert(
                student.copy(
                    deleted = true,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    // Teachers & Salaries
    suspend fun saveTeacher(teacher: Teacher): String {
        val id = teacher.id.ifBlank { UUID.randomUUID().toString() }
        teacherDao.upsert(
            teacher.copy(
                id = id,
                updatedAt = System.currentTimeMillis(),
                deleted = false,
                pendingSync = true
            )
        )
        onLocalMutation()
        return id
    }

    suspend fun deleteTeacher(teacher: Teacher) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            salaryPaymentDao.softDeleteByTeacher(teacher.id, now)
            teacherDao.upsert(
                teacher.copy(
                    deleted = true,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun recordSalaryPayment(
        teacher: Teacher,
        monthKey: String,
        amount: Long,
        paidDate: Long,
        notes: String,
        alsoRecordExpense: Boolean
    ) {
        val now = System.currentTimeMillis()
        val paymentId = UUID.randomUUID().toString()
        db.withTransaction {
            salaryPaymentDao.upsert(
                SalaryPayment(
                    id = paymentId,
                    teacherId = teacher.id,
                    monthKey = monthKey,
                    amount = amount,
                    paidDate = paidDate,
                    notes = notes.trim(),
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            )
            if (alsoRecordExpense) {
                ledgerEntryDao.upsert(
                    LedgerEntry(
                        id = UUID.randomUUID().toString(),
                        type = LedgerType.EXPENSE,
                        category = "Salaries",
                        title = "Salary: ${teacher.name} (${FormatUtils.formatMonthKey(monthKey)})",
                        amount = amount,
                        date = paidDate,
                        monthKey = FormatUtils.toMonthKey(paidDate),
                        notes = notes.trim(),
                        linkedSalaryPaymentId = paymentId,
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
            }
        }
        onLocalMutation()
    }

    suspend fun deleteSalaryPayment(payment: SalaryPayment) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            ledgerEntryDao.softDeleteBySalaryPaymentId(payment.id, now)
            salaryPaymentDao.upsert(
                payment.copy(
                    deleted = true,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    // Attendance
    suspend fun getAttendanceDraftForClassAndDate(
        classId: String,
        dateKey: String
    ): List<Pair<Student, String>> {
        val activeStudents = studentDao.getActiveByClass(classId)
        val existing = attendanceDao.getByClassAndDate(classId, dateKey).associateBy { it.studentId }
        return activeStudents.map { student ->
            val status = existing[student.id]?.status ?: AttendanceStatus.PRESENT
            student to status
        }
    }

    suspend fun saveClassAttendance(
        classId: String,
        dateKey: String,
        statuses: Map<String, String>
    ) {
        val monthKey = dateKey.take(7)
        val now = System.currentTimeMillis()
        db.withTransaction {
            val records = statuses.map { (studentId, status) ->
                val existing = attendanceDao.getByStudentAndDate(studentId, dateKey)
                AttendanceRecord(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    studentId = studentId,
                    classId = classId,
                    dateKey = dateKey,
                    monthKey = monthKey,
                    status = status,
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            }
            if (records.isNotEmpty()) {
                attendanceDao.upsertAll(records)
            }
        }
        onLocalMutation()
    }

    // Fees: Monthly Tuition Generation (Never duplicates)
    suspend fun generateMonthlyTuitionFees(
        monthKey: String,
        classIdFilter: String? = null
    ): Pair<Int, Int> {
        var created = 0
        var skipped = 0
        val now = System.currentTimeMillis()
        db.withTransaction {
            val classes = classDao.getAllOnce().associateBy { it.id }
            val students = if (classIdFilter == null) {
                studentDao.getAllActive()
            } else {
                studentDao.getActiveByClass(classIdFilter)
            }
            val (_, monthEnd) = FormatUtils.monthRangeMillis(monthKey)
            val newCharges = mutableListOf<FeeCharge>()
            for (student in students) {
                val existing = feeChargeDao.findTuitionCharge(student.id, FeeLedgerType.TUITION, monthKey)
                if (existing != null) {
                    skipped++
                    continue
                }
                val cls = classes[student.classId] ?: continue
                val discount = student.monthlyDiscount.coerceIn(0L, cls.monthlyFee)
                val net = (cls.monthlyFee - discount).coerceAtLeast(0L)
                val status = if (net == 0L) FeeStatus.PAID else FeeStatus.UNPAID
                newCharges.add(
                    FeeCharge(
                        id = UUID.randomUUID().toString(),
                        studentId = student.id,
                        classId = student.classId,
                        ledgerType = FeeLedgerType.TUITION,
                        feeSubType = "Monthly Tuition",
                        title = "Tuition - ${FormatUtils.formatMonthKey(monthKey)}",
                        monthKey = monthKey,
                        baseAmount = cls.monthlyFee,
                        discountAmount = discount,
                        netAmount = net,
                        paidAmount = 0L,
                        status = status,
                        dueDate = monthEnd,
                        createdAt = now,
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
                created++
            }
            if (newCharges.isNotEmpty()) {
                feeChargeDao.upsertAll(newCharges)
            }
        }
        if (created > 0) onLocalMutation()
        return created to skipped
    }

    // Fees: Paper Fee Batch Creation (Strictly Separate Ledger)
    suspend fun createPaperFeeCharges(
        classId: String,
        paperTitle: String,
        amountPerStudent: Long,
        dueDate: Long
    ): Pair<Int, Int> {
        val cleanTitle = paperTitle.trim()
        val batchKey = "${classId}::${cleanTitle.lowercase()}"
        var created = 0
        var skipped = 0
        val now = System.currentTimeMillis()
        db.withTransaction {
            val students = studentDao.getActiveByClass(classId)
            val newCharges = mutableListOf<FeeCharge>()
            for (student in students) {
                val existing = feeChargeDao.findPaperFeeCharge(student.id, batchKey)
                if (existing != null) {
                    skipped++
                    continue
                }
                newCharges.add(
                    FeeCharge(
                        id = UUID.randomUUID().toString(),
                        studentId = student.id,
                        classId = classId,
                        ledgerType = FeeLedgerType.PAPER_FEE,
                        feeSubType = cleanTitle,
                        title = cleanTitle,
                        monthKey = FormatUtils.toMonthKey(dueDate),
                        batchKey = batchKey,
                        baseAmount = amountPerStudent,
                        discountAmount = 0L,
                        netAmount = amountPerStudent,
                        paidAmount = 0L,
                        status = if (amountPerStudent == 0L) FeeStatus.PAID else FeeStatus.UNPAID,
                        dueDate = dueDate,
                        createdAt = now,
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
                created++
            }
            if (newCharges.isNotEmpty()) {
                feeChargeDao.upsertAll(newCharges)
            }
        }
        if (created > 0) onLocalMutation()
        return created to skipped
    }

    // Fees: Admission / Other Custom Fee
    suspend fun createOtherFeeCharge(
        studentId: String,
        feeSubType: String,
        title: String,
        amount: Long,
        discount: Long,
        dueDate: Long
    ): String {
        val student = studentDao.getById(studentId) ?: throw IllegalArgumentException("Student not found")
        val clampedDiscount = discount.coerceIn(0L, amount)
        val net = (amount - clampedDiscount).coerceAtLeast(0L)
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        feeChargeDao.upsert(
            FeeCharge(
                id = id,
                studentId = student.id,
                classId = student.classId,
                ledgerType = FeeLedgerType.OTHER,
                feeSubType = feeSubType.trim(),
                title = title.trim(),
                monthKey = FormatUtils.toMonthKey(dueDate),
                baseAmount = amount,
                discountAmount = clampedDiscount,
                netAmount = net,
                paidAmount = 0L,
                status = if (net == 0L) FeeStatus.PAID else FeeStatus.UNPAID,
                dueDate = dueDate,
                createdAt = now,
                updatedAt = now,
                deleted = false,
                pendingSync = true
            )
        )
        onLocalMutation()
        return id
    }

    // Fees: Collect Single Charge Payment (Append-Only FeePayment with device-prefixed receipt)
    suspend fun collectSingleChargePayment(
        chargeId: String,
        amountPaying: Long,
        discountAdded: Long,
        paidDate: Long,
        notes: String
    ): ReceiptResult {
        require(amountPaying > 0L) { "Payment amount must be positive" }
        require(discountAdded >= 0L) { "Discount cannot be negative" }

        val result = db.withTransaction {
            val charge = feeChargeDao.getById(chargeId) ?: throw IllegalStateException("Fee charge not found")
            val student = studentDao.getById(charge.studentId) ?: throw IllegalStateException("Student not found")
            val cls = classDao.getById(student.classId)

            val currentRemaining = charge.remainingAmount
            require(discountAdded <= currentRemaining) { "Discount cannot exceed remaining charge" }

            val newDiscount = charge.discountAmount + discountAdded
            val newNet = (charge.baseAmount - newDiscount).coerceAtLeast(0L)
            val remainingAfterDiscount = (newNet - charge.paidAmount).coerceAtLeast(0L)
            require(amountPaying <= remainingAfterDiscount) { "Overpayment not allowed" }

            val receiptNumber = prefs.allocateNextReceiptNumber(
                isPaperFee = charge.ledgerType == FeeLedgerType.PAPER_FEE
            )
            val now = System.currentTimeMillis()

            val newPaid = charge.paidAmount + amountPaying
            val newStatus = when {
                newPaid >= newNet -> FeeStatus.PAID
                newPaid > 0L -> FeeStatus.PARTIAL
                else -> FeeStatus.UNPAID
            }
            feeChargeDao.upsert(
                charge.copy(
                    discountAmount = newDiscount,
                    netAmount = newNet,
                    paidAmount = newPaid,
                    status = newStatus,
                    updatedAt = now,
                    pendingSync = true
                )
            )

            feePaymentDao.insertAppendOnly(
                FeePayment(
                    id = UUID.randomUUID().toString(),
                    chargeId = charge.id,
                    studentId = student.id,
                    ledgerType = charge.ledgerType,
                    receiptNumber = receiptNumber,
                    amountPaid = amountPaying,
                    discountApplied = discountAdded,
                    paidDate = paidDate,
                    monthKey = FormatUtils.toMonthKey(paidDate),
                    notes = notes.trim(),
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            )

            ReceiptResult(
                receiptNumber = receiptNumber,
                studentName = student.name,
                fatherName = student.fatherName,
                rollNo = student.rollNo,
                className = cls?.name ?: "",
                ledgerType = charge.ledgerType,
                title = charge.title,
                amountPaid = amountPaying,
                discountApplied = discountAdded,
                remainingBalance = (newNet - newPaid).coerceAtLeast(0L),
                paidDate = paidDate
            )
        }
        onLocalMutation()
        return result
    }

    // Fees: Collect Monthly Tuition with FIFO Arrears Settlement (Append-Only FeePayments)
    suspend fun collectTuitionPaymentFifo(
        studentId: String,
        targetChargeId: String?,
        amountPaying: Long,
        discountOnTarget: Long,
        paidDate: Long,
        notes: String
    ): ReceiptResult {
        require(amountPaying > 0L) { "Payment amount must be positive" }
        require(discountOnTarget >= 0L) { "Discount cannot be negative" }

        val result = db.withTransaction {
            val student = studentDao.getById(studentId) ?: throw IllegalStateException("Student not found")
            val cls = classDao.getById(student.classId)
            val unpaidCharges = feeChargeDao.getUnpaidTuitionCharges(studentId).toMutableList()
            require(unpaidCharges.isNotEmpty()) { "No unpaid tuition dues" }
            val now = System.currentTimeMillis()

            var appliedDiscountTargetId: String? = null
            if (discountOnTarget > 0L) {
                val idx = if (targetChargeId != null) {
                    unpaidCharges.indexOfFirst { it.id == targetChargeId }
                } else {
                    unpaidCharges.lastIndex
                }
                val targetIdx = if (idx >= 0) idx else unpaidCharges.lastIndex
                val target = unpaidCharges[targetIdx]
                require(discountOnTarget <= target.remainingAmount) { "Discount cannot exceed remaining charge" }
                val newDiscount = target.discountAmount + discountOnTarget
                val newNet = (target.baseAmount - newDiscount).coerceAtLeast(0L)
                val newStatus = if (target.paidAmount >= newNet) FeeStatus.PAID else if (target.paidAmount > 0L) FeeStatus.PARTIAL else FeeStatus.UNPAID
                val updated = target.copy(
                    discountAmount = newDiscount,
                    netAmount = newNet,
                    status = newStatus,
                    updatedAt = now,
                    pendingSync = true
                )
                feeChargeDao.upsert(updated)
                unpaidCharges[targetIdx] = updated
                appliedDiscountTargetId = target.id
            }

            val totalDue = unpaidCharges.sumOf { it.remainingAmount }
            require(amountPaying <= totalDue) { "Overpayment not allowed" }

            val receiptNumber = prefs.allocateNextReceiptNumber(isPaperFee = false)

            var remainingToAllocate = amountPaying
            val coveredTitles = mutableListOf<String>()
            val paymentMonthKey = FormatUtils.toMonthKey(paidDate)
            val paymentsToInsert = mutableListOf<FeePayment>()

            for (charge in unpaidCharges) {
                if (remainingToAllocate <= 0L) break
                val rem = charge.remainingAmount
                if (rem <= 0L) continue
                val payForThis = minOf(remainingToAllocate, rem)
                val newPaid = charge.paidAmount + payForThis
                val newStatus = if (newPaid >= charge.netAmount) FeeStatus.PAID else FeeStatus.PARTIAL
                feeChargeDao.upsert(
                    charge.copy(
                        paidAmount = newPaid,
                        status = newStatus,
                        updatedAt = now,
                        pendingSync = true
                    )
                )
                paymentsToInsert.add(
                    FeePayment(
                        id = UUID.randomUUID().toString(),
                        chargeId = charge.id,
                        studentId = studentId,
                        ledgerType = FeeLedgerType.TUITION,
                        receiptNumber = receiptNumber,
                        amountPaid = payForThis,
                        discountApplied = if (charge.id == appliedDiscountTargetId) discountOnTarget else 0L,
                        paidDate = paidDate,
                        monthKey = paymentMonthKey,
                        notes = notes.trim(),
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
                coveredTitles.add(charge.title)
                remainingToAllocate -= payForThis
            }

            if (discountOnTarget > 0L &&
                paymentsToInsert.isNotEmpty() &&
                paymentsToInsert.none { it.discountApplied > 0L }
            ) {
                paymentsToInsert[0] = paymentsToInsert[0].copy(discountApplied = discountOnTarget)
            }

            feePaymentDao.insertAllAppendOnly(paymentsToInsert)

            ReceiptResult(
                receiptNumber = receiptNumber,
                studentName = student.name,
                fatherName = student.fatherName,
                rollNo = student.rollNo,
                className = cls?.name ?: "",
                ledgerType = FeeLedgerType.TUITION,
                title = coveredTitles.joinToString(", "),
                amountPaid = amountPaying,
                discountApplied = discountOnTarget,
                remainingBalance = (totalDue - amountPaying).coerceAtLeast(0L),
                paidDate = paidDate
            )
        }
        onLocalMutation()
        return result
    }

    suspend fun deleteFeeCharge(charge: FeeCharge) {
        feeChargeDao.upsert(
            charge.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    // Ledger Entries
    suspend fun saveLedgerEntry(entry: LedgerEntry): String {
        val id = entry.id.ifBlank { UUID.randomUUID().toString() }
        ledgerEntryDao.upsert(
            entry.copy(
                id = id,
                updatedAt = System.currentTimeMillis(),
                deleted = false,
                pendingSync = true
            )
        )
        onLocalMutation()
        return id
    }

    suspend fun deleteLedgerEntry(entry: LedgerEntry) {
        ledgerEntryDao.upsert(
            entry.copy(
                deleted = true,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
        )
        onLocalMutation()
    }

    // Exams & Marks
    suspend fun saveExam(exam: Exam): String {
        val id = exam.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        db.withTransaction {
            examDao.upsert(
                exam.copy(
                    id = id,
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            )
            classDao.getById(exam.classId)?.let { cls ->
                ensureSubjectsForClassInternal(cls, now)
            }
        }
        onLocalMutation()
        return id
    }

    suspend fun deleteExam(exam: Exam) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            examMarkDao.softDeleteByExam(exam.id, now)
            examDao.upsert(
                exam.copy(
                    deleted = true,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun updateSubjectTotalMarksForExam(
        examId: String,
        subject: Subject,
        newTotalMarks: Int
    ) {
        val validTotal = newTotalMarks.coerceAtLeast(1)
        val now = System.currentTimeMillis()
        db.withTransaction {
            subjectDao.upsert(
                subject.copy(
                    totalMarks = validTotal,
                    updatedAt = now,
                    deleted = false,
                    pendingSync = true
                )
            )
            val existingMarks = examMarkDao.getByExamAndSubject(examId, subject.id)
            if (existingMarks.isNotEmpty()) {
                examMarkDao.upsertAll(
                    existingMarks.map { mark ->
                        mark.copy(
                            marksObtained = mark.marksObtained.coerceIn(0.0, validTotal.toDouble()),
                            totalMarks = validTotal,
                            updatedAt = now,
                            pendingSync = true
                        )
                    }
                )
            }
        }
        onLocalMutation()
    }

    suspend fun saveExamMarksForSubject(
        examId: String,
        subject: Subject,
        marksByStudent: Map<String, Double>,
        evaluatedStudentIds: List<String> = marksByStudent.keys.toList()
    ) {
        val now = System.currentTimeMillis()
        var changed = false
        db.withTransaction {
            val records = mutableListOf<ExamMark>()
            marksByStudent.forEach { (studentId, marks) ->
                val existing = examMarkDao.findByKey(examId, studentId, subject.id)
                records.add(
                    ExamMark(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        examId = examId,
                        studentId = studentId,
                        subjectId = subject.id,
                        marksObtained = marks.coerceIn(0.0, subject.totalMarks.toDouble()),
                        totalMarks = subject.totalMarks,
                        updatedAt = now,
                        deleted = false,
                        pendingSync = true
                    )
                )
            }
            evaluatedStudentIds.forEach { studentId ->
                if (!marksByStudent.containsKey(studentId)) {
                    val existing = examMarkDao.findByKey(examId, studentId, subject.id)
                    if (existing != null && !existing.deleted) {
                        records.add(
                            existing.copy(
                                deleted = true,
                                updatedAt = now,
                                pendingSync = true
                            )
                        )
                    }
                }
            }
            if (records.isNotEmpty()) {
                examMarkDao.upsertAll(records)
                changed = true
            }
        }
        if (changed) {
            onLocalMutation()
        }
    }

    fun computeExamResults(
        students: List<Student>,
        subjects: List<Subject>,
        marks: List<ExamMark>
    ): List<StudentExamResult> {
        if (students.isEmpty() || subjects.isEmpty()) return emptyList()
        val markLookup = marks.associateBy { it.studentId to it.subjectId }

        val raw = students.mapNotNull { student ->
            val enrolledSubjects = SubjectCatalog.filterSubjectsForStudent(student, subjects)
            if (enrolledSubjects.isEmpty()) return@mapNotNull null

            val subjectItems = enrolledSubjects.map { subject ->
                val m = markLookup[student.id to subject.id]
                SubjectMarkItem(
                    subject = subject,
                    obtained = m?.marksObtained,
                    total = m?.totalMarks ?: subject.totalMarks
                )
            }
            val anyEntered = subjectItems.any { it.obtained != null }
            if (!anyEntered) null
            else {
                val obtainedSum = subjectItems.sumOf { it.obtained ?: 0.0 }
                val totalSum = subjectItems.sumOf { it.total }
                val pct = if (totalSum > 0) (obtainedSum / totalSum) * 100.0 else 0.0
                StudentExamResult(
                    student = student,
                    subjectMarks = subjectItems,
                    obtainedTotal = obtainedSum,
                    maxTotal = totalSum,
                    percentage = pct,
                    grade = FormatUtils.computeGrade(pct),
                    rank = 1
                )
            }
        }.sortedByDescending { it.obtainedTotal }

        var currentRank = 1
        return raw.mapIndexed { index, item ->
            if (index > 0 && item.obtainedTotal < raw[index - 1].obtainedTotal) {
                currentRank = index + 1
            }
            item.copy(rank = currentRank)
        }
    }

    // --- Recycle Bin (Trash) Restore & Permanent Purge ---

    private suspend fun restoreClassInternal(cls: AcademyClass, now: Long) {
        val minDeletedAt = (cls.updatedAt - 5_000L).coerceAtLeast(0L)
        subjectDao.restoreByClass(cls.id, minDeletedAt, now)
        timetableDao.restoreByClass(cls.id, minDeletedAt, now)
        classDao.upsert(
            cls.copy(
                deleted = false,
                updatedAt = now,
                pendingSync = true
            )
        )
    }

    suspend fun restoreClass(academyClass: AcademyClass) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            restoreClassInternal(academyClass, now)
        }
        onLocalMutation()
    }

    private suspend fun queueRemoteDeletesInternal(
        refs: List<Pair<String, String>>,
        now: Long = System.currentTimeMillis()
    ) {
        if (refs.isEmpty()) return
        pendingRemoteDeleteDao.upsertAll(
            refs.map { (col, docId) ->
                PendingRemoteDelete(
                    docKey = PendingRemoteDelete.keyOf(col, docId),
                    subCollection = col,
                    docId = docId,
                    createdAt = now
                )
            }
        )
    }

    suspend fun purgeClass(academyClass: AcademyClass): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val remoteRefs = db.withTransaction {
            val refs = mutableListOf<Pair<String, String>>()
            subjectDao.getDeletedByClassOnce(academyClass.id).forEach {
                refs += SyncCollections.SUBJECTS to it.id
            }
            timetableDao.getDeletedByClassOnce(academyClass.id).forEach {
                refs += SyncCollections.TIMETABLE to it.id
            }
            subjectDao.hardDeleteDeletedByClass(academyClass.id)
            timetableDao.hardDeleteDeletedByClass(academyClass.id)
            classDao.hardDeleteById(academyClass.id)
            refs += SyncCollections.CLASSES to academyClass.id
            queueRemoteDeletesInternal(refs, now)
            refs
        }
        onLocalMutation()
        return remoteRefs
    }

    suspend fun restoreStudent(student: Student) {
        val now = System.currentTimeMillis()
        val minDeletedAt = (student.updatedAt - 5_000L).coerceAtLeast(0L)
        db.withTransaction {
            val cls = classDao.getByIdIncludingDeleted(student.classId)
            if (cls != null && cls.deleted) {
                restoreClassInternal(cls, now)
            }
            attendanceDao.restoreByStudent(student.id, minDeletedAt, now)
            feeChargeDao.restoreByStudent(student.id, minDeletedAt, now)
            examMarkDao.restoreByStudent(student.id, minDeletedAt, now)
            studentDao.upsert(
                student.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeStudent(student: Student): Pair<List<Pair<String, String>>, String?> {
        val now = System.currentTimeMillis()
        val remoteRefs = db.withTransaction {
            val refs = mutableListOf<Pair<String, String>>()
            attendanceDao.getDeletedByStudentOnce(student.id).forEach {
                refs += SyncCollections.ATTENDANCE to it.id
            }
            feeChargeDao.getDeletedByStudentOnce(student.id).forEach {
                refs += SyncCollections.FEE_CHARGES to it.id
            }
            examMarkDao.getDeletedByStudentOnce(student.id).forEach {
                refs += SyncCollections.MARKS to it.id
            }
            attendanceDao.hardDeleteDeletedByStudent(student.id)
            feeChargeDao.hardDeleteDeletedByStudent(student.id)
            examMarkDao.hardDeleteDeletedByStudent(student.id)
            studentDao.hardDeleteById(student.id)
            refs += SyncCollections.STUDENTS to student.id
            queueRemoteDeletesInternal(refs, now)
            refs
        }
        onLocalMutation()
        return remoteRefs to student.photoPath
    }

    suspend fun restoreTeacher(teacher: Teacher) {
        val now = System.currentTimeMillis()
        val minDeletedAt = (teacher.updatedAt - 5_000L).coerceAtLeast(0L)
        db.withTransaction {
            salaryPaymentDao.restoreByTeacher(teacher.id, minDeletedAt, now)
            teacherDao.upsert(
                teacher.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeTeacher(teacher: Teacher): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val remoteRefs = db.withTransaction {
            val refs = mutableListOf<Pair<String, String>>()
            val deletedSalaries = salaryPaymentDao.getDeletedByTeacherOnce(teacher.id)
            for (sp in deletedSalaries) {
                ledgerEntryDao.getDeletedBySalaryPaymentIdOnce(sp.id).forEach { entry ->
                    refs += SyncCollections.EXPENSES to entry.id
                }
                ledgerEntryDao.hardDeleteDeletedBySalaryPaymentId(sp.id)
                refs += SyncCollections.SALARY_PAYMENTS to sp.id
            }
            salaryPaymentDao.hardDeleteDeletedByTeacher(teacher.id)
            teacherDao.hardDeleteById(teacher.id)
            refs += SyncCollections.TEACHERS to teacher.id
            queueRemoteDeletesInternal(refs, now)
            refs
        }
        onLocalMutation()
        return remoteRefs
    }

    suspend fun restoreSalaryPayment(payment: SalaryPayment) {
        val now = System.currentTimeMillis()
        val minDeletedAt = (payment.updatedAt - 5_000L).coerceAtLeast(0L)
        db.withTransaction {
            val teacher = teacherDao.getByIdIncludingDeleted(payment.teacherId)
            if (teacher != null && teacher.deleted) {
                teacherDao.upsert(
                    teacher.copy(
                        deleted = false,
                        updatedAt = now,
                        pendingSync = true
                    )
                )
            }
            ledgerEntryDao.restoreBySalaryPaymentId(payment.id, minDeletedAt, now)
            salaryPaymentDao.upsert(
                payment.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeSalaryPayment(payment: SalaryPayment): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val remoteRefs = db.withTransaction {
            val refs = mutableListOf<Pair<String, String>>()
            ledgerEntryDao.getDeletedBySalaryPaymentIdOnce(payment.id).forEach { entry ->
                refs += SyncCollections.EXPENSES to entry.id
            }
            ledgerEntryDao.hardDeleteDeletedBySalaryPaymentId(payment.id)
            salaryPaymentDao.hardDeleteById(payment.id)
            refs += SyncCollections.SALARY_PAYMENTS to payment.id
            queueRemoteDeletesInternal(refs, now)
            refs
        }
        onLocalMutation()
        return remoteRefs
    }

    suspend fun restoreFeeCharge(charge: FeeCharge) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cls = classDao.getByIdIncludingDeleted(charge.classId)
            if (cls != null && cls.deleted) {
                restoreClassInternal(cls, now)
            }
            val student = studentDao.getByIdIncludingDeleted(charge.studentId)
            if (student != null && student.deleted) {
                studentDao.upsert(
                    student.copy(
                        deleted = false,
                        updatedAt = now,
                        pendingSync = true
                    )
                )
            }
            feeChargeDao.upsert(
                charge.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeFeeCharge(charge: FeeCharge): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val refs = listOf(SyncCollections.FEE_CHARGES to charge.id)
        db.withTransaction {
            feeChargeDao.hardDeleteById(charge.id)
            queueRemoteDeletesInternal(refs, now)
        }
        onLocalMutation()
        return refs
    }

    suspend fun restoreLedgerEntry(entry: LedgerEntry) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val linkedId = entry.linkedSalaryPaymentId
            if (!linkedId.isNullOrBlank()) {
                val payment = salaryPaymentDao.getByIdIncludingDeleted(linkedId)
                if (payment != null && payment.deleted) {
                    val teacher = teacherDao.getByIdIncludingDeleted(payment.teacherId)
                    if (teacher != null && teacher.deleted) {
                        teacherDao.upsert(
                            teacher.copy(
                                deleted = false,
                                updatedAt = now,
                                pendingSync = true
                            )
                        )
                    }
                    salaryPaymentDao.upsert(
                        payment.copy(
                            deleted = false,
                            updatedAt = now,
                            pendingSync = true
                        )
                    )
                }
            }
            ledgerEntryDao.upsert(
                entry.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeLedgerEntry(entry: LedgerEntry): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val refs = listOf(SyncCollections.EXPENSES to entry.id)
        db.withTransaction {
            ledgerEntryDao.hardDeleteById(entry.id)
            queueRemoteDeletesInternal(refs, now)
        }
        onLocalMutation()
        return refs
    }

    suspend fun restoreExam(exam: Exam) {
        val now = System.currentTimeMillis()
        val minDeletedAt = (exam.updatedAt - 5_000L).coerceAtLeast(0L)
        db.withTransaction {
            val cls = classDao.getByIdIncludingDeleted(exam.classId)
            if (cls != null && cls.deleted) {
                restoreClassInternal(cls, now)
            }
            examMarkDao.restoreByExam(exam.id, minDeletedAt, now)
            examDao.upsert(
                exam.copy(
                    deleted = false,
                    updatedAt = now,
                    pendingSync = true
                )
            )
        }
        onLocalMutation()
    }

    suspend fun purgeExam(exam: Exam): List<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val remoteRefs = db.withTransaction {
            val refs = mutableListOf<Pair<String, String>>()
            examMarkDao.getDeletedByExamOnce(exam.id).forEach { mark ->
                refs += SyncCollections.MARKS to mark.id
            }
            examMarkDao.hardDeleteDeletedByExam(exam.id)
            examDao.hardDeleteById(exam.id)
            refs += SyncCollections.EXAMS to exam.id
            queueRemoteDeletesInternal(refs, now)
            refs
        }
        onLocalMutation()
        return remoteRefs
    }
}
