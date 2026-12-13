package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AcademyManagerApp
import com.example.data.local.*
import com.example.data.repository.StudentExamResult
import com.example.util.FormatUtils
import com.example.util.ImageStorage
import com.example.util.ParentMessageRequest
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface DataLoadState<out T> {
    data object Loading : DataLoadState<Nothing>
    data class Success<T>(val data: T) : DataLoadState<T>
    data class Error(val message: String) : DataLoadState<Nothing>
}

class AcademicsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AcademyManagerApp
    private val repo get() = app.repository

    val classes: StateFlow<List<AcademyClass>> = repo.classesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val subjects: StateFlow<List<Subject>> = repo.subjectsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val studentsState: StateFlow<DataLoadState<List<Student>>> = repo.studentsFlow
        .map<List<Student>, DataLoadState<List<Student>>> { DataLoadState.Success(it) }
        .catch { emit(DataLoadState.Error(it.message ?: "Failed to load students")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DataLoadState.Loading)

    val students: StateFlow<List<Student>> = repo.studentsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val teachersState: StateFlow<DataLoadState<List<Teacher>>> = repo.teachersFlow
        .map<List<Teacher>, DataLoadState<List<Teacher>>> { DataLoadState.Success(it) }
        .catch { emit(DataLoadState.Error(it.message ?: "Failed to load teachers")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DataLoadState.Loading)

    val teachers: StateFlow<List<Teacher>> = repo.teachersFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val salaryPayments: StateFlow<List<SalaryPayment>> = repo.salaryPaymentsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val attendanceRecords: StateFlow<List<AttendanceRecord>> = repo.attendanceFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val examsState: StateFlow<DataLoadState<List<Exam>>> = repo.examsFlow
        .map<List<Exam>, DataLoadState<List<Exam>>> { DataLoadState.Success(it) }
        .catch { emit(DataLoadState.Error(it.message ?: "Failed to load exams")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DataLoadState.Loading)

    val exams: StateFlow<List<Exam>> = repo.examsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val examMarks: StateFlow<List<ExamMark>> = repo.examMarksFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    // Trash / Recycle Bin Flows
    val deletedClasses: StateFlow<List<AcademyClass>> = repo.deletedClassesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val deletedStudents: StateFlow<List<Student>> = repo.deletedStudentsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val deletedTeachers: StateFlow<List<Teacher>> = repo.deletedTeachersFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val deletedSalaryPayments: StateFlow<List<SalaryPayment>> = repo.deletedSalaryPaymentsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )
    val deletedExams: StateFlow<List<Exam>> = repo.deletedExamsFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val totalTrashCount: StateFlow<Int> = combine(
        listOf(
            repo.deletedClassesFlow,
            repo.deletedStudentsFlow,
            repo.deletedTeachersFlow,
            repo.deletedSalaryPaymentsFlow,
            repo.deletedFeeChargesFlow,
            repo.deletedLedgerEntriesFlow,
            repo.deletedExamsFlow
        )
    ) { lists -> lists.sumOf { it.size } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Attendance Editor State
    private val _selectedAttendanceClassId = MutableStateFlow<String?>(null)
    val selectedAttendanceClassId: StateFlow<String?> = _selectedAttendanceClassId.asStateFlow()

    private val _selectedAttendanceDateKey = MutableStateFlow(FormatUtils.currentDateKey())
    val selectedAttendanceDateKey: StateFlow<String> = _selectedAttendanceDateKey.asStateFlow()

    private val _attendanceDraft = MutableStateFlow<List<Pair<Student, String>>>(emptyList())
    val attendanceDraft: StateFlow<List<Pair<Student, String>>> = _attendanceDraft.asStateFlow()

    private val _attendanceLoading = MutableStateFlow(false)
    val attendanceLoading: StateFlow<Boolean> = _attendanceLoading.asStateFlow()

    init {
        viewModelScope.launch {
            classes.collect { list ->
                if (_selectedAttendanceClassId.value == null && list.isNotEmpty()) {
                    selectAttendanceClass(list.first().id)
                }
            }
        }
    }

    fun selectAttendanceClass(classId: String) {
        _selectedAttendanceClassId.value = classId
        loadAttendanceDraft()
    }

    fun selectAttendanceDate(dateKey: String) {
        _selectedAttendanceDateKey.value = dateKey
        loadAttendanceDraft()
    }

    fun loadAttendanceDraft() {
        val classId = _selectedAttendanceClassId.value ?: return
        val dateKey = _selectedAttendanceDateKey.value
        viewModelScope.launch {
            _attendanceLoading.value = true
            _attendanceDraft.value = repo.getAttendanceDraftForClassAndDate(classId, dateKey)
            _attendanceLoading.value = false
        }
    }

    fun setStudentAttendanceStatus(studentId: String, status: String) {
        _attendanceDraft.value = _attendanceDraft.value.map { (student, current) ->
            if (student.id == studentId) student to status else student to current
        }
    }

    fun toggleStudentAttendanceStatus(studentId: String) {
        _attendanceDraft.value = _attendanceDraft.value.map { (student, current) ->
            if (student.id == studentId) {
                val next = when (current) {
                    AttendanceStatus.PRESENT -> AttendanceStatus.ABSENT
                    AttendanceStatus.ABSENT -> AttendanceStatus.LEAVE
                    else -> AttendanceStatus.PRESENT
                }
                student to next
            } else {
                student to current
            }
        }
    }

    fun markAllPresent() {
        _attendanceDraft.value = _attendanceDraft.value.map { (student, _) ->
            student to AttendanceStatus.PRESENT
        }
    }

    fun saveAttendance(onComplete: (String) -> Unit) {
        val classId = _selectedAttendanceClassId.value ?: return
        val dateKey = _selectedAttendanceDateKey.value
        val map = _attendanceDraft.value.associate { it.first.id to it.second }
        viewModelScope.launch {
            repo.saveClassAttendance(classId, dateKey, map)
            onComplete(FormatUtils.formatDateKey(dateKey))
        }
    }

    // Student operations
    fun observeStudent(studentId: String): Flow<Student?> = repo.observeStudent(studentId)
    fun observeStudentAttendance(studentId: String): Flow<List<AttendanceRecord>> = repo.observeStudentAttendance(studentId)
    fun observeStudentExamMarks(studentId: String): Flow<List<ExamMark>> = repo.observeStudentExamMarks(studentId)

    fun saveStudent(student: Student, onDone: () -> Unit) {
        viewModelScope.launch {
            repo.saveStudent(student)
            loadAttendanceDraft()
            onDone()
        }
    }

    fun setStudentStatus(student: Student, status: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setStudentStatus(student, status)
            loadAttendanceDraft()
            onDone()
        }
    }

    fun passOutStudentsBatch(studentIds: List<String>, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val count = repo.passOutStudentsBatch(studentIds)
            loadAttendanceDraft()
            onDone(count)
        }
    }

    fun promoteStudentsBatch(studentIds: List<String>, targetClassId: String, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val count = repo.promoteStudentsBatch(studentIds, targetClassId)
            loadAttendanceDraft()
            onDone(count)
        }
    }

    fun deleteStudent(student: Student, onDone: () -> Unit) {
        viewModelScope.launch {
            repo.deleteStudent(student)
            loadAttendanceDraft()
            onDone()
        }
    }

    // Class, Subject, Timetable operations
    fun observeSubjectsByClass(classId: String): Flow<List<Subject>> = repo.observeSubjectsByClass(classId)
    fun observeTimetableByClass(classId: String): Flow<List<TimetableEntry>> = repo.observeTimetableByClass(classId)

    fun saveClass(academyClass: AcademyClass, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveClass(academyClass)
            onDone()
        }
    }

    fun deleteClass(academyClass: AcademyClass, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            onResult(repo.deleteClass(academyClass))
        }
    }

    fun saveSubject(subject: Subject, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveSubject(subject)
            onDone()
        }
    }

    fun deleteSubject(subject: Subject) {
        viewModelScope.launch { repo.deleteSubject(subject) }
    }

    fun saveTimetableEntry(entry: TimetableEntry, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveTimetableEntry(entry)
            onDone()
        }
    }

    fun deleteTimetableEntry(entry: TimetableEntry) {
        viewModelScope.launch { repo.deleteTimetableEntry(entry) }
    }

    // Teacher & Salary operations
    fun observeTeacherSalaries(teacherId: String): Flow<List<SalaryPayment>> = repo.observeTeacherSalaries(teacherId)

    fun saveTeacher(teacher: Teacher, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveTeacher(teacher)
            onDone()
        }
    }

    fun deleteTeacher(teacher: Teacher, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteTeacher(teacher)
            onDone()
        }
    }

    fun recordSalaryPayment(
        teacher: Teacher,
        monthKey: String,
        amount: Long,
        paidDate: Long,
        notes: String,
        alsoRecordExpense: Boolean,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            repo.recordSalaryPayment(teacher, monthKey, amount, paidDate, notes, alsoRecordExpense)
            onDone()
        }
    }

    fun deleteSalaryPayment(payment: SalaryPayment) {
        viewModelScope.launch { repo.deleteSalaryPayment(payment) }
    }

    // Exam operations
    fun ensureClassSubjectsSynced(classId: String) {
        if (classId.isBlank()) return
        viewModelScope.launch {
            repo.ensureClassSubjectsSynced(classId)
        }
    }

    fun saveExam(exam: Exam, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveExam(exam)
            onDone()
        }
    }

    fun deleteExam(exam: Exam, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteExam(exam)
            onDone()
        }
    }

    fun updateSubjectTotalMarksForExam(
        examId: String,
        subject: Subject,
        newTotalMarks: Int,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repo.updateSubjectTotalMarksForExam(examId, subject, newTotalMarks)
            onDone()
        }
    }

    fun saveExamMarksForSubject(
        examId: String,
        subject: Subject,
        marksByStudent: Map<String, Double>,
        evaluatedStudentIds: List<String> = marksByStudent.keys.toList(),
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            repo.saveExamMarksForSubject(examId, subject, marksByStudent, evaluatedStudentIds)
            onDone()
        }
    }

    fun computeExamResults(
        classStudents: List<Student>,
        classSubjects: List<Subject>,
        marks: List<ExamMark>
    ): List<StudentExamResult> = repo.computeExamResults(classStudents, classSubjects, marks)

    fun buildLocalParentMessage(request: ParentMessageRequest): String =
        WhatsAppHelper.buildParentMessage(app, request)

    // --- Recycle Bin Restore & Permanent Purge ---

    fun restoreClass(cls: AcademyClass, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.restoreClass(cls)
            onDone()
        }
    }

    fun purgeClass(cls: AcademyClass, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.purgeClass(cls)
            onDone()
        }
    }

    fun restoreStudent(student: Student, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.restoreStudent(student)
            loadAttendanceDraft()
            onDone()
        }
    }

    fun purgeStudent(student: Student, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val (_, photoPath) = repo.purgeStudent(student)
            ImageStorage.deleteFileIfExists(photoPath)
            onDone()
        }
    }

    fun restoreTeacher(teacher: Teacher, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.restoreTeacher(teacher)
            onDone()
        }
    }

    fun purgeTeacher(teacher: Teacher, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.purgeTeacher(teacher)
            onDone()
        }
    }

    fun restoreSalaryPayment(payment: SalaryPayment, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.restoreSalaryPayment(payment)
            onDone()
        }
    }

    fun purgeSalaryPayment(payment: SalaryPayment, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.purgeSalaryPayment(payment)
            onDone()
        }
    }

    fun restoreExam(exam: Exam, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.restoreExam(exam)
            onDone()
        }
    }

    fun purgeExam(exam: Exam, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.purgeExam(exam)
            onDone()
        }
    }

    fun emptyAllTrash(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deletedFeeChargesFlow.first().forEach { repo.purgeFeeCharge(it) }
            repo.deletedLedgerEntriesFlow.first().forEach { repo.purgeLedgerEntry(it) }
            repo.deletedSalaryPaymentsFlow.first().forEach { repo.purgeSalaryPayment(it) }
            repo.deletedExamsFlow.first().forEach { repo.purgeExam(it) }
            repo.deletedStudentsFlow.first().forEach {
                val (_, photoPath) = repo.purgeStudent(it)
                ImageStorage.deleteFileIfExists(photoPath)
            }
            repo.deletedTeachersFlow.first().forEach { repo.purgeTeacher(it) }
            repo.deletedClassesFlow.first().forEach { repo.purgeClass(it) }
            onDone()
        }
    }
}
