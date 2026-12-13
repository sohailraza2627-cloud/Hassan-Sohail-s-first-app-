package com.example.ui.screens.students

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.data.repository.ReceiptResult
import com.example.data.repository.StudentExamResult
import com.example.ui.components.*
import com.example.util.AppLockSuppressor
import com.example.util.FormatUtils
import com.example.util.ParentMessageRequest
import com.example.util.PdfAndCsvExporter
import com.example.util.SubjectCatalog
import com.example.util.WhatsAppHelper
import com.example.util.WhatsAppMessageType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudentDetailTab(val labelRes: Int) {
    PROFILE(R.string.tab_profile),
    ATTENDANCE(R.string.tab_attendance),
    FEES(R.string.tab_fees),
    RESULTS(R.string.tab_results)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudentDetailScreen(
    student: Student?,
    classes: List<AcademyClass>,
    subjects: List<Subject>,
    allStudents: List<Student>,
    exams: List<Exam>,
    allExamMarks: List<ExamMark>,
    attendanceRecords: List<AttendanceRecord>,
    feeCharges: List<FeeCharge>,
    feePayments: List<FeePayment>,
    profile: AcademyProfile,
    isAdmin: Boolean = true,
    canViewAttendance: Boolean = true,
    canViewFees: Boolean = true,
    canViewExams: Boolean = true,
    onSendWhatsAppRequest: (Student, ParentMessageRequest) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onSaveStudent: (Student) -> Unit,
    onSetStatus: (Student, String) -> Unit,
    onDeleteStudent: (Student) -> Unit,
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult>
) {
    val showAttendance = isAdmin || canViewAttendance
    val showFees = isAdmin || canViewFees
    val showExams = isAdmin || canViewExams
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showEditDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var selectedMonthKey by rememberSaveable { mutableStateOf(FormatUtils.currentMonthKey()) }

    val classObj = remember(student, classes) { classes.find { it.id == student?.classId } }
    val className = classObj?.name ?: ""

    val (tuitionPending, paperPending, otherPending) = remember(feeCharges) {
        var t = 0L
        var p = 0L
        var o = 0L
        for (c in feeCharges) {
            when (c.ledgerType) {
                FeeLedgerType.TUITION -> t += c.remainingAmount
                FeeLedgerType.PAPER_FEE -> p += c.remainingAmount
                else -> o += c.remainingAmount
            }
        }
        Triple(t, p, o)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(student?.name ?: stringResource(R.string.students_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("student_detail_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (student != null && isAdmin) {
                        IconButton(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.testTag("student_detail_edit")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_student))
                        }
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("student_detail_delete")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.delete_student),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (student == null) {
            LoadingStateView(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        val triggerFeeReminder = {
            onSendWhatsAppRequest(
                student,
                ParentMessageRequest(
                    type = WhatsAppMessageType.FEE_REMINDER,
                    academyName = profile.academyName,
                    studentName = student.name,
                    className = className,
                    tuitionPending = tuitionPending,
                    paperFeePending = paperPending,
                    otherFeePending = otherPending
                )
            )
        }

        val visibleTabs = remember(showAttendance, showFees, showExams) {
            buildList {
                add(StudentDetailTab.PROFILE)
                if (showAttendance) add(StudentDetailTab.ATTENDANCE)
                if (showFees) add(StudentDetailTab.FEES)
                if (showExams) add(StudentDetailTab.RESULTS)
            }
        }
        val activeTabIndex = selectedTab.coerceIn(0, visibleTabs.lastIndex)
        val activeTab = visibleTabs[activeTabIndex]

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
        ) {
            TabRow(selectedTabIndex = activeTabIndex) {
                visibleTabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = activeTabIndex == index,
                        onClick = { selectedTab = index },
                        text = { Text(stringResource(tab.labelRes), maxLines = 1) },
                        modifier = Modifier.testTag("student_tab_${tab.name.lowercase()}")
                    )
                }
            }

            when (activeTab) {
                StudentDetailTab.PROFILE -> {
                    val classSubjects = remember(subjects, student.classId) {
                        subjects.filter { it.classId == student.classId }
                    }
                    val classStudents = remember(allStudents, student.classId) {
                        allStudents.filter { it.classId == student.classId }
                    }
                    val recentExams = remember(exams, allExamMarks, classStudents, classSubjects, student.id, showExams) {
                        if (!showExams) {
                            emptyList()
                        } else {
                            val classExams = exams.filter { it.classId == student.classId }
                                .sortedByDescending { it.examDate }
                            if (classExams.isEmpty()) {
                                emptyList()
                            } else {
                                val marksByExam = allExamMarks.groupBy { it.examId }
                                classExams.mapNotNull { exam ->
                                    val marks = marksByExam[exam.id].orEmpty()
                                    val mine = computeExamResults(classStudents, classSubjects, marks)
                                        .find { it.student.id == student.id }
                                    mine?.let {
                                        "${exam.name}: ${FormatUtils.formatMarks(it.obtainedTotal)}/${it.maxTotal} (${FormatUtils.formatPercent(it.percentage)})"
                                    }
                                }
                            }
                        }
                    }
                    val snapshotText = remember(
                        context, student, className, attendanceRecords, recentExams,
                        tuitionPending, paperPending, otherPending, showAttendance, showExams, showFees
                    ) {
                        var presentDays = 0
                        var absentDays = 0
                        var leaveDays = 0
                        for (rec in attendanceRecords) {
                            when (rec.status) {
                                AttendanceStatus.PRESENT -> presentDays++
                                AttendanceStatus.ABSENT -> absentDays++
                                AttendanceStatus.LEAVE -> leaveDays++
                            }
                        }
                        formatStudentSnapshot(
                            context = context,
                            className = className,
                            status = student.status,
                            presentDays = presentDays,
                            absentDays = absentDays,
                            leaveDays = leaveDays,
                            recentExamsSummary = recentExams,
                            tuitionPending = tuitionPending,
                            paperFeePending = paperPending,
                            otherFeePending = otherPending,
                            includeAttendance = showAttendance,
                            includeExams = showExams,
                            includeFees = showFees
                        )
                    }
                    ProfileTab(
                        student = student,
                        academyClass = classObj,
                        className = className,
                        monthlyClassFee = classObj?.monthlyFee ?: 0L,
                        tuitionPending = tuitionPending,
                        paperPending = paperPending,
                        otherPending = otherPending,
                        snapshotText = snapshotText,
                        onSendFeeReminder = triggerFeeReminder,
                        isAdmin = isAdmin,
                        showFees = showFees,
                        onEditSubjects = { showEditDialog = true },
                        onSetStatus = { nextStatus ->
                            onSetStatus(student, nextStatus)
                        },
                        onDeleteClick = { showDeleteConfirm = true }
                    )
                }

                StudentDetailTab.ATTENDANCE -> AttendanceTab(
                    records = attendanceRecords,
                    monthKey = selectedMonthKey,
                    onMonthChange = { selectedMonthKey = it }
                )

                StudentDetailTab.FEES -> FeesTab(
                    student = student,
                    className = className,
                    charges = feeCharges,
                    payments = feePayments,
                    tuitionPending = tuitionPending,
                    paperPending = paperPending,
                    otherPending = otherPending,
                    onSendFeeReminder = triggerFeeReminder,
                    onShareReceipt = { receipt ->
                        if (!isExporting) {
                            isExporting = true
                            scope.launch {
                                try {
                                    val result = runCatching {
                                        val pdf = withContext(Dispatchers.IO) {
                                            PdfAndCsvExporter.generateReceiptPdf(context, profile, receipt)
                                        }
                                        PdfAndCsvExporter.shareFile(
                                            context,
                                            pdf,
                                            "application/pdf",
                                            context.getString(R.string.share_pdf_receipt)
                                        )
                                    }
                                    if (result.getOrDefault(false) != true) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.export_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } finally {
                                    isExporting = false
                                }
                            }
                        }
                    }
                )

                StudentDetailTab.RESULTS -> ResultsTab(
                    student = student,
                    className = className,
                    exams = exams.filter { it.classId == student.classId },
                    allStudents = allStudents,
                    subjects = subjects,
                    allExamMarks = allExamMarks,
                    computeExamResults = computeExamResults,
                    onSendWhatsAppResult = { exam, result ->
                        onSendWhatsAppRequest(
                            student,
                            ParentMessageRequest(
                                type = WhatsAppMessageType.EXAM_RESULT,
                                academyName = profile.academyName,
                                studentName = student.name,
                                className = className,
                                subjectOrExamTitle = exam.name,
                                dateLabel = FormatUtils.formatDate(exam.examDate),
                                obtainedMarks = FormatUtils.formatMarks(result.obtainedTotal),
                                totalMarks = result.maxTotal.toString(),
                                percentageLabel = FormatUtils.formatPercent(result.percentage),
                                grade = result.grade
                            )
                        )
                    },
                    onExportPdf = { exam, result ->
                        if (!isExporting) {
                            isExporting = true
                            scope.launch {
                                try {
                                    val shareResult = runCatching {
                                        val pdf = withContext(Dispatchers.IO) {
                                            PdfAndCsvExporter.generateResultCardPdf(
                                                context = context,
                                                profile = profile,
                                                examName = exam.name,
                                                examDate = exam.examDate,
                                                className = className,
                                                result = result
                                            )
                                        }
                                        PdfAndCsvExporter.shareFile(
                                            context,
                                            pdf,
                                            "application/pdf",
                                            context.getString(R.string.export_result_card)
                                        )
                                    }
                                    if (shareResult.getOrDefault(false) != true) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.export_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } finally {
                                    isExporting = false
                                }
                            }
                        }
                    }
                )
            }
        }
        }
    }

    if (showEditDialog && student != null) {
        StudentFormDialog(
            initialStudent = student,
            classes = classes,
            existingStudents = allStudents,
            allSubjects = subjects,
            onDismiss = { showEditDialog = false },
            onSave = { updated ->
                onSaveStudent(updated)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm && student != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.delete_student_title)) },
            text = { Text(stringResource(R.string.delete_student_warning, student.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteStudent(student)
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileTab(
    student: Student,
    academyClass: AcademyClass?,
    className: String,
    monthlyClassFee: Long,
    tuitionPending: Long,
    paperPending: Long,
    otherPending: Long,
    snapshotText: String,
    onSendFeeReminder: () -> Unit,
    isAdmin: Boolean,
    showFees: Boolean,
    onEditSubjects: () -> Unit,
    onSetStatus: (String) -> Unit,
    onDeleteClick: () -> Unit
) {
    val historyEntries = remember(student.whatsappHistory) {
        WhatsAppHelper.parseHistoryEntries(student.whatsappHistory)
    }
    val totalPending = tuitionPending + paperPending + otherPending

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            GoogleCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ColoredInitialAvatar(
                        name = student.name,
                        photoPath = student.photoPath,
                        size = 68.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = student.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${stringResource(R.string.roll_prefix, student.rollNo)} · $className",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        val (statusLabelRes, statusTone) = when (student.status) {
                            StudentStatus.ACTIVE -> R.string.active to BadgeTone.GREEN
                            StudentStatus.PASSED_OUT -> R.string.passed_out to BadgeTone.BLUE
                            else -> R.string.left to BadgeTone.RED
                        }
                        StatusBadge(
                            text = stringResource(statusLabelRes),
                            tone = statusTone
                        )
                    }
                }
            }
        }

        item {
            GoogleCard {
                DetailRow(stringResource(R.string.father_name_plain), student.fatherName)
                DetailRow(stringResource(R.string.phone_plain), student.phone)
                DetailRow(
                    stringResource(R.string.guardian_whatsapp_short),
                    student.guardianWhatsapp.ifBlank { "—" }
                )
                if (historyEntries.isNotEmpty()) {
                    DetailRow(
                        stringResource(R.string.whatsapp_previous_numbers),
                        historyEntries.joinToString("\n")
                    )
                }
                DetailRow(stringResource(R.string.address_plain), student.address.ifBlank { "—" })
                DetailRow(stringResource(R.string.admission_date), FormatUtils.formatDate(student.admissionDate))
                if (showFees) {
                    DetailRow(stringResource(R.string.monthly_class_fee), FormatUtils.formatCurrency(monthlyClassFee))
                    DetailRow(stringResource(R.string.monthly_discount_plain), FormatUtils.formatCurrency(student.monthlyDiscount))
                    DetailRow(
                        stringResource(R.string.net_monthly_tuition),
                        FormatUtils.formatCurrency((monthlyClassFee - student.monthlyDiscount).coerceAtLeast(0L))
                    )
                }
                if (student.leftDate != null) {
                    val dateLabel = stringResource(
                        if (student.status == StudentStatus.PASSED_OUT) R.string.passed_out_date_label
                        else R.string.left_date_label
                    )
                    DetailRow(dateLabel, FormatUtils.formatDate(student.leftDate))
                }
            }
        }

        item {
            val explicitSubjects = remember(student.assignedSubjects) {
                SubjectCatalog.parseSubjects(student.assignedSubjects)
            }
            val displaySubjects = remember(explicitSubjects, academyClass) {
                explicitSubjects.ifEmpty { SubjectCatalog.classConfiguredSubjects(academyClass) }
            }
            GoogleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.student_subjects_section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (isAdmin) {
                        TextButton(
                            onClick = onEditSubjects,
                            modifier = Modifier.testTag("profile_edit_subjects_btn")
                        ) {
                            Text(stringResource(R.string.edit_subjects))
                        }
                    }
                }
                if (explicitSubjects.isEmpty()) {
                    Text(
                        text = stringResource(R.string.student_subjects_using_default),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    displaySubjects.forEach { subjectName ->
                        SuggestionChip(
                            onClick = { if (isAdmin) onEditSubjects() },
                            label = { Text(subjectName) }
                        )
                    }
                }
            }
        }

        if (showFees || student.phone.isNotBlank()) {
            item {
                val profileContext = LocalContext.current
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showFees) {
                        FilledTonalButton(
                            onClick = onSendFeeReminder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("profile_whatsapp_fee_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (totalPending > 0L) {
                                    stringResource(R.string.wa_send_fee_reminder_amount, FormatUtils.formatCurrency(totalPending))
                                } else {
                                    stringResource(R.string.wa_send_fee_reminder)
                                }
                            )
                        }
                    }
                    if (student.phone.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    AppLockSuppressor.suppressNextLock()
                                    profileContext.startActivity(
                                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:${student.phone.trim()}"))
                                    )
                                }.onFailure {
                                    AppLockSuppressor.clear()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("profile_call_guardian_btn")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${stringResource(R.string.call_guardian)} (${student.phone})")
                        }
                    }
                }
            }
        }

        item {
            AcademySummaryCard(
                title = stringResource(R.string.student_snapshot_title),
                summaryText = snapshotText
            )
        }

        if (isAdmin) {
            item {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackButtons = maxWidth < 320.dp
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (student.status == StudentStatus.ACTIVE) {
                            if (stackButtons) {
                                OutlinedButton(
                                    onClick = { onSetStatus(StudentStatus.PASSED_OUT) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("mark_student_passed_out_btn")
                                ) {
                                    Text(stringResource(R.string.passed_out), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onSetStatus(StudentStatus.LEFT) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("toggle_student_left_btn")
                                ) {
                                    Text(stringResource(R.string.mark_as_left), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onSetStatus(StudentStatus.PASSED_OUT) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("mark_student_passed_out_btn")
                                    ) {
                                        Text(stringResource(R.string.passed_out), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = { onSetStatus(StudentStatus.LEFT) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("toggle_student_left_btn")
                                    ) {
                                        Text(stringResource(R.string.mark_as_left), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onDeleteClick,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.delete_student))
                            }
                        } else {
                            if (stackButtons) {
                                OutlinedButton(
                                    onClick = { onSetStatus(StudentStatus.ACTIVE) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("toggle_student_left_btn")
                                ) {
                                    Text(stringResource(R.string.reactivate_student), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onDeleteClick,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text(stringResource(R.string.delete_student))
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onSetStatus(StudentStatus.ACTIVE) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("toggle_student_left_btn")
                                    ) {
                                        Text(stringResource(R.string.reactivate_student), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = onDeleteClick,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.delete_student))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttendanceTab(
    records: List<AttendanceRecord>,
    monthKey: String,
    onMonthChange: (String) -> Unit
) {
    val monthRecords = remember(records, monthKey) {
        records.filter { it.monthKey == monthKey }.sortedByDescending { it.dateKey }
    }
    val presentCount = monthRecords.count { it.status == AttendanceStatus.PRESENT }
    val absentCount = monthRecords.count { it.status == AttendanceStatus.ABSENT }
    val leaveCount = monthRecords.count { it.status == AttendanceStatus.LEAVE }
    val pct = if (monthRecords.isEmpty()) 0 else (presentCount * 100.0 / monthRecords.size).toInt()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MonthSwitcher(monthKey = monthKey, onMonthChange = onMonthChange)
                StatusBadge(text = "$pct%", tone = if (pct >= 75) BadgeTone.GREEN else BadgeTone.AMBER)
            }
        }
        item {
            GoogleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(presentCount.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.present), style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(absentCount.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.absent), style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(leaveCount.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.leave), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (monthRecords.isEmpty()) {
            item { EmptyStateView(title = stringResource(R.string.no_data)) }
        } else {
            items(monthRecords, key = { it.id }) { rec ->
                GoogleCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(FormatUtils.formatDateKey(rec.dateKey), style = MaterialTheme.typography.bodyMedium)
                        val (label, tone) = when (rec.status) {
                            AttendanceStatus.PRESENT -> stringResource(R.string.present) to BadgeTone.GREEN
                            AttendanceStatus.ABSENT -> stringResource(R.string.absent) to BadgeTone.RED
                            else -> stringResource(R.string.leave) to BadgeTone.AMBER
                        }
                        StatusBadge(text = label, tone = tone)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeesTab(
    student: Student,
    className: String,
    charges: List<FeeCharge>,
    payments: List<FeePayment>,
    tuitionPending: Long,
    paperPending: Long,
    otherPending: Long,
    onSendFeeReminder: () -> Unit,
    onShareReceipt: (ReceiptResult) -> Unit
) {
    val tuitionCharges = remember(charges) { charges.filter { it.ledgerType == FeeLedgerType.TUITION } }
    val paperCharges = remember(charges) { charges.filter { it.ledgerType == FeeLedgerType.PAPER_FEE } }
    val otherCharges = remember(charges) { charges.filter { it.ledgerType == FeeLedgerType.OTHER } }
    val chargeMap = remember(charges) { charges.associateBy { it.id } }

    val groupedReceipts = remember(payments) {
        payments.groupBy { it.receiptNumber }.values.toList()
    }
    val totalPending = tuitionPending + paperPending + otherPending

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FilledTonalButton(
                onClick = onSendFeeReminder,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("fees_tab_whatsapp_btn")
            ) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (totalPending > 0L) {
                        stringResource(R.string.wa_send_fee_reminder_amount, FormatUtils.formatCurrency(totalPending))
                    } else {
                        stringResource(R.string.wa_send_fee_reminder)
                    }
                )
            }
        }

        item {
            SectionHeader(title = stringResource(R.string.tab_tuition))
            if (tuitionCharges.isEmpty()) {
                Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(tuitionCharges, key = { it.id }) { c -> StudentFeeChargeCard(c) }

        item {
            SectionHeader(title = stringResource(R.string.tab_paper_fee))
            if (paperCharges.isEmpty()) {
                Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(paperCharges, key = { it.id }) { c -> StudentFeeChargeCard(c) }

        item {
            SectionHeader(title = stringResource(R.string.tab_other_fees))
            if (otherCharges.isEmpty()) {
                Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(otherCharges, key = { it.id }) { c -> StudentFeeChargeCard(c) }

        item {
            SectionHeader(title = stringResource(R.string.receipt_history))
            if (groupedReceipts.isEmpty()) {
                Text(stringResource(R.string.no_receipts), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(groupedReceipts, key = { it.first().receiptNumber }) { lines ->
            val first = lines.first()
            val totalPaid = lines.sumOf { it.amountPaid }
            val totalDiscount = lines.sumOf { it.discountApplied }
            val titles = lines.mapNotNull { chargeMap[it.chargeId]?.title }.distinct().joinToString(", ")
            val ledgerRemaining = charges
                .filter { it.ledgerType == first.ledgerType }
                .sumOf { it.remainingAmount }

            GoogleCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${first.receiptNumber} · ${FormatUtils.formatCurrency(totalPaid)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$titles · ${FormatUtils.formatDate(first.paidDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            onShareReceipt(
                                ReceiptResult(
                                    receiptNumber = first.receiptNumber,
                                    studentName = student.name,
                                    fatherName = student.fatherName,
                                    rollNo = student.rollNo,
                                    className = className,
                                    ledgerType = first.ledgerType,
                                    title = titles.ifBlank { first.ledgerType },
                                    amountPaid = totalPaid,
                                    discountApplied = totalDiscount,
                                    remainingBalance = ledgerRemaining,
                                    paidDate = first.paidDate
                                )
                            )
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share_pdf_receipt))
                    }
                }
            }
        }
    }
}

@Composable
private fun StudentFeeChargeCard(charge: FeeCharge) {
    val tone = when (charge.status) {
        FeeStatus.PAID -> BadgeTone.GREEN
        FeeStatus.PARTIAL -> BadgeTone.AMBER
        else -> BadgeTone.RED
    }
    val statusText = when (charge.status) {
        FeeStatus.PAID -> stringResource(R.string.status_paid)
        FeeStatus.PARTIAL -> stringResource(R.string.status_partial)
        else -> stringResource(R.string.status_unpaid)
    }
    GoogleCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(charge.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(
                    stringResource(
                        R.string.fee_charge_summary_line,
                        FormatUtils.formatCurrency(charge.netAmount),
                        FormatUtils.formatCurrency(charge.paidAmount),
                        FormatUtils.formatCurrency(charge.remainingAmount)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusBadge(text = statusText, tone = tone)
        }
    }
}

@Composable
private fun ResultsTab(
    student: Student,
    className: String,
    exams: List<Exam>,
    allStudents: List<Student>,
    subjects: List<Subject>,
    allExamMarks: List<ExamMark>,
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult>,
    onSendWhatsAppResult: (Exam, StudentExamResult) -> Unit,
    onExportPdf: (Exam, StudentExamResult) -> Unit
) {
    val classSubjects = remember(subjects, student.classId) {
        subjects.filter { it.classId == student.classId }
    }
    val classStudents = remember(allStudents, student.classId) {
        allStudents.filter { it.classId == student.classId }
    }

    val examItems = remember(exams, allExamMarks, classStudents, classSubjects, student.id) {
        if (exams.isEmpty()) {
            emptyList()
        } else {
            val marksByExam = allExamMarks.groupBy { it.examId }
            exams.mapNotNull { exam ->
                val marks = marksByExam[exam.id].orEmpty()
                val ranked = computeExamResults(classStudents, classSubjects, marks)
                val mine = ranked.find { it.student.id == student.id }
                mine?.let { exam to it }
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (examItems.isEmpty()) {
            item { EmptyStateView(title = stringResource(R.string.no_data)) }
        } else {
            items(examItems, key = { it.first.id }) { (exam, result) ->
                GoogleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(exam.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${FormatUtils.formatDate(exam.examDate)} · $className",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadge(
                            text = "${stringResource(R.string.grade_label, result.grade)} · ${stringResource(R.string.rank_label, result.rank)}",
                            tone = if (result.grade == "F") BadgeTone.RED else BadgeTone.BLUE
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(
                            R.string.exam_result_total_line,
                            FormatUtils.formatMarks(result.obtainedTotal),
                            result.maxTotal,
                            FormatUtils.formatPercent(result.percentage)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(10.dp))
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        if (maxWidth < 310.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onExportPdf(exam, result) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = { onSendWhatsAppResult(exam, result) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("result_whatsapp_${exam.id}")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.wa_short_label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onExportPdf(exam, result) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = { onSendWhatsAppResult(exam, result) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("result_whatsapp_${exam.id}")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.wa_short_label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.55f)
        )
    }
}

private fun formatStudentSnapshot(
    context: Context,
    className: String,
    status: String,
    presentDays: Int,
    absentDays: Int,
    leaveDays: Int,
    recentExamsSummary: List<String>,
    tuitionPending: Long,
    paperFeePending: Long,
    otherFeePending: Long,
    includeAttendance: Boolean = true,
    includeExams: Boolean = true,
    includeFees: Boolean = true
): String {
    val localizedStatus = when (status) {
        StudentStatus.ACTIVE -> context.getString(R.string.active)
        StudentStatus.PASSED_OUT -> context.getString(R.string.passed_out)
        else -> context.getString(R.string.left)
    }
    val statusLine = context.getString(
        R.string.snapshot_status_line,
        localizedStatus,
        className.ifBlank { context.getString(R.string.snapshot_assigned_class) }
    )
    val lines = mutableListOf(statusLine)

    if (includeAttendance) {
        val totalDays = presentDays + absentDays + leaveDays
        val attPct = if (totalDays > 0) (presentDays * 100.0 / totalDays).toInt() else 0
        val attLine = if (totalDays == 0) {
            context.getString(R.string.snapshot_attendance_empty)
        } else {
            context.getString(R.string.snapshot_attendance_line, attPct, presentDays, absentDays, leaveDays, totalDays)
        }
        lines.add(attLine)
    }

    if (includeExams) {
        val testLine = if (recentExamsSummary.isEmpty()) {
            context.getString(R.string.snapshot_test_empty)
        } else {
            context.getString(R.string.snapshot_test_line, recentExamsSummary.take(3).joinToString("; "))
        }
        lines.add(testLine)
    }

    if (includeFees) {
        val totalPending = (tuitionPending + paperFeePending + otherFeePending).coerceAtLeast(0L)
        val feeLine = if (totalPending == 0L) {
            context.getString(R.string.snapshot_fee_cleared)
        } else {
            context.getString(
                R.string.snapshot_fee_pending,
                FormatUtils.formatCurrency(totalPending),
                FormatUtils.formatCurrency(tuitionPending),
                FormatUtils.formatCurrency(paperFeePending)
            )
        }
        lines.add(feeLine)
    }

    return lines.joinToString("\n")
}
