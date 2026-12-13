package com.example.ui.screens.reports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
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
import com.example.data.repository.StudentExamResult
import com.example.ui.components.*
import com.example.util.FormatUtils
import com.example.util.PdfAndCsvExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ReportKind(
    val legacyIndex: Int,
    val titleRes: Int,
    val testTag: String
) {
    ATTENDANCE(0, R.string.report_attendance, "report_chip_0"),
    TUITION(1, R.string.report_tuition, "report_chip_1"),
    PAPER_FEE(2, R.string.report_paper_fee, "report_chip_2"),
    DEFAULTERS(3, R.string.report_defaulters, "report_chip_3"),
    RESULTS(4, R.string.report_results, "report_chip_4"),
    LEDGER(5, R.string.report_ledger, "report_chip_5"),
    SALARIES(6, R.string.report_salaries, "report_chip_6")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    profile: AcademyProfile,
    isAdmin: Boolean = true,
    permissions: TeacherPermissions = TeacherPermissions.ALL,
    classes: List<AcademyClass>,
    subjects: List<Subject>,
    students: List<Student>,
    attendanceRecords: List<AttendanceRecord>,
    feeCharges: List<FeeCharge>,
    feePayments: List<FeePayment>,
    ledgerEntries: List<LedgerEntry>,
    exams: List<Exam>,
    examMarks: List<ExamMark>,
    teachers: List<Teacher> = emptyList(),
    salaryPayments: List<SalaryPayment> = emptyList(),
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult>,
    onBack: () -> Unit,
    onShowError: (String) -> Unit
) {
    val effectivePerms = remember(isAdmin, permissions) {
        if (isAdmin) TeacherPermissions.ALL else permissions.normalized()
    }
    val visibleReports = remember(effectivePerms) {
        buildList {
            if (effectivePerms.viewAttendance) add(ReportKind.ATTENDANCE)
            if (effectivePerms.viewFees) {
                add(ReportKind.TUITION)
                add(ReportKind.PAPER_FEE)
                add(ReportKind.DEFAULTERS)
            }
            if (effectivePerms.viewExams) add(ReportKind.RESULTS)
            if (effectivePerms.viewLedger) add(ReportKind.LEDGER)
            if (effectivePerms.viewTeachers && effectivePerms.viewTeacherSalaries) add(ReportKind.SALARIES)
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var selectedReportLegacyIndex by rememberSaveable { mutableIntStateOf(0) }
    var monthKey by rememberSaveable { mutableStateOf(FormatUtils.currentMonthKey()) }
    var selectedClassId by rememberSaveable { mutableStateOf(classes.firstOrNull()?.id ?: "") }
    var selectedFeeClassId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedExamId by rememberSaveable { mutableStateOf(exams.firstOrNull()?.id ?: "") }
    var selectedSalaryTeacherId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(classes) {
        if (selectedClassId.isBlank() && classes.isNotEmpty()) selectedClassId = classes.first().id
    }
    LaunchedEffect(exams) {
        if (selectedExamId.isBlank() && exams.isNotEmpty()) selectedExamId = exams.first().id
    }
    LaunchedEffect(visibleReports) {
        if (visibleReports.isNotEmpty() && visibleReports.none { it.legacyIndex == selectedReportLegacyIndex }) {
            selectedReportLegacyIndex = visibleReports.first().legacyIndex
        }
    }

    val selectedReport = remember(visibleReports, selectedReportLegacyIndex) {
        visibleReports.find { it.legacyIndex == selectedReportLegacyIndex } ?: visibleReports.firstOrNull()
    }

    val studentMap = remember(students) { students.associateBy { it.id } }
    val classMap = remember(classes) { classes.associateBy { it.id } }
    val teacherMap = remember(teachers) { teachers.associateBy { it.id } }

    // Compute table data for selected report
    val reportData = remember(
        context, selectedReport, monthKey, selectedClassId, selectedFeeClassId, selectedExamId,
        selectedSalaryTeacherId, students, classes, subjects, attendanceRecords, feeCharges,
        feePayments, ledgerEntries, exams, examMarks, teachers, salaryPayments
    ) {
        if (selectedReport == null) {
            ReportPayload("", emptyList(), emptyList(), emptyList(), "Report")
        } else {
            buildReportPayload(
                context = context,
                reportIndex = selectedReport.legacyIndex,
                monthKey = monthKey,
                selectedClassId = selectedClassId,
                selectedFeeClassId = selectedFeeClassId,
                selectedExamId = selectedExamId,
                selectedSalaryTeacherId = selectedSalaryTeacherId,
                studentMap = studentMap,
                classMap = classMap,
                teacherMap = teacherMap,
                students = students,
                subjects = subjects,
                attendanceRecords = attendanceRecords,
                feeCharges = feeCharges,
                feePayments = feePayments,
                ledgerEntries = ledgerEntries,
                exams = exams,
                examMarks = examMarks,
                salaryPayments = salaryPayments,
                computeExamResults = computeExamResults
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.reports_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { innerPadding ->
        if (selectedReport == null) {
            EmptyStateView(
                title = stringResource(R.string.teacher_no_reports_enabled),
                modifier = Modifier.padding(innerPadding)
            )
            return@Scaffold
        }

        val selectedTitle = stringResource(selectedReport.titleRes)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visibleReports, key = { it.legacyIndex }) { kind ->
                    FilterChip(
                        selected = selectedReport == kind,
                        onClick = { selectedReportLegacyIndex = kind.legacyIndex },
                        label = { Text(stringResource(kind.titleRes)) },
                        modifier = Modifier.testTag(kind.testTag)
                    )
                }
            }

            // Contextual Filters
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedReport in listOf(ReportKind.ATTENDANCE, ReportKind.TUITION, ReportKind.LEDGER, ReportKind.SALARIES)) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MonthSwitcher(monthKey = monthKey, onMonthChange = { monthKey = it })
                    }
                }
                if (selectedReport == ReportKind.ATTENDANCE && classes.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(classes, key = { it.id }) { cls ->
                            FilterChip(
                                selected = selectedClassId == cls.id,
                                onClick = { selectedClassId = cls.id },
                                label = { Text(cls.name) }
                            )
                        }
                    }
                }
                if (selectedReport in listOf(ReportKind.TUITION, ReportKind.PAPER_FEE, ReportKind.DEFAULTERS) && classes.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedFeeClassId == null,
                                onClick = { selectedFeeClassId = null },
                                label = { Text(stringResource(R.string.filter_all_classes)) }
                            )
                        }
                        items(classes, key = { it.id }) { cls ->
                            FilterChip(
                                selected = selectedFeeClassId == cls.id,
                                onClick = {
                                    selectedFeeClassId = if (selectedFeeClassId == cls.id) null else cls.id
                                },
                                label = { Text(cls.name) }
                            )
                        }
                    }
                }
                if (selectedReport == ReportKind.RESULTS && exams.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(exams, key = { it.id }) { ex ->
                            FilterChip(
                                selected = selectedExamId == ex.id,
                                onClick = { selectedExamId = ex.id },
                                label = { Text("${ex.name} (${classMap[ex.classId]?.name ?: ""})") }
                            )
                        }
                    }
                }
                if (selectedReport == ReportKind.SALARIES && teachers.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedSalaryTeacherId == null,
                                onClick = { selectedSalaryTeacherId = null },
                                label = { Text(stringResource(R.string.filter_all_teachers)) }
                            )
                        }
                        items(teachers, key = { it.id }) { teacher ->
                            FilterChip(
                                selected = selectedSalaryTeacherId == teacher.id,
                                onClick = {
                                    selectedSalaryTeacherId = if (selectedSalaryTeacherId == teacher.id) null else teacher.id
                                },
                                label = { Text(teacher.name) }
                            )
                        }
                    }
                }

                // Export Buttons
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackExportButtons = maxWidth < 340.dp
                    val exportPdfBtn: @Composable (Modifier) -> Unit = { btnModifier ->
                        Button(
                            onClick = {
                                if (!isExporting) {
                                    isExporting = true
                                    scope.launch {
                                        try {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    PdfAndCsvExporter.generateTableReportPdf(
                                                        context = context,
                                                        profile = profile,
                                                        reportTitle = selectedTitle,
                                                        subtitle = reportData.subtitle,
                                                        headers = reportData.headers,
                                                        rows = reportData.rows,
                                                        summaryLines = reportData.summaryLines,
                                                        fileNamePrefix = reportData.filePrefix
                                                    )
                                                }
                                            }
                                            result.onSuccess { file ->
                                                val shared = PdfAndCsvExporter.shareFile(context, file, "application/pdf", selectedTitle)
                                                if (!shared) {
                                                    onShowError(context.getString(R.string.export_failed))
                                                }
                                            }.onFailure {
                                                onShowError(context.getString(R.string.export_failed))
                                            }
                                        } finally {
                                            isExporting = false
                                        }
                                    }
                                }
                            },
                            enabled = reportData.rows.isNotEmpty() && !isExporting,
                            modifier = btnModifier
                                .heightIn(min = 48.dp)
                                .testTag("export_pdf_btn")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.export_pdf),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val exportCsvBtn: @Composable (Modifier) -> Unit = { btnModifier ->
                        OutlinedButton(
                            onClick = {
                                if (!isExporting) {
                                    isExporting = true
                                    scope.launch {
                                        try {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    PdfAndCsvExporter.generateCsvFile(
                                                        context = context,
                                                        headers = reportData.headers,
                                                        rows = reportData.rows,
                                                        fileNamePrefix = reportData.filePrefix
                                                    )
                                                }
                                            }
                                            result.onSuccess { file ->
                                                val shared = PdfAndCsvExporter.shareFile(context, file, "text/csv", selectedTitle)
                                                if (!shared) {
                                                    onShowError(context.getString(R.string.export_failed))
                                                }
                                            }.onFailure {
                                                onShowError(context.getString(R.string.export_failed))
                                            }
                                        } finally {
                                            isExporting = false
                                        }
                                    }
                                }
                            },
                            enabled = reportData.rows.isNotEmpty() && !isExporting,
                            modifier = btnModifier
                                .heightIn(min = 48.dp)
                                .testTag("export_csv_btn")
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.export_csv),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (stackExportButtons) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            exportPdfBtn(Modifier.fillMaxWidth())
                            exportCsvBtn(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            exportPdfBtn(Modifier.weight(1f))
                            exportCsvBtn(Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (reportData.rows.isEmpty()) {
                EmptyStateView(title = stringResource(R.string.no_data))
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val gridCols = if (maxWidth >= 660.dp) GridCells.Adaptive(minSize = 320.dp) else GridCells.Fixed(1)
                    LazyVerticalGrid(
                        columns = gridCols,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (reportData.summaryLines.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                    reportData.summaryLines.forEach { line ->
                                        Text(line, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }

                        items(reportData.rows) { row ->
                            GoogleCard(contentPadding = PaddingValues(12.dp)) {
                                row.forEachIndexed { idx, cell ->
                                    val header = reportData.headers.getOrElse(idx) { "" }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = header,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(0.45f)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = cell,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(0.55f)
                                        )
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

private data class ReportPayload(
    val subtitle: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val summaryLines: List<String>,
    val filePrefix: String
)

private fun buildReportPayload(
    context: android.content.Context,
    reportIndex: Int,
    monthKey: String,
    selectedClassId: String,
    selectedFeeClassId: String?,
    selectedExamId: String,
    selectedSalaryTeacherId: String?,
    studentMap: Map<String, Student>,
    classMap: Map<String, AcademyClass>,
    teacherMap: Map<String, Teacher>,
    students: List<Student>,
    subjects: List<Subject>,
    attendanceRecords: List<AttendanceRecord>,
    feeCharges: List<FeeCharge>,
    feePayments: List<FeePayment>,
    ledgerEntries: List<LedgerEntry>,
    exams: List<Exam>,
    examMarks: List<ExamMark>,
    salaryPayments: List<SalaryPayment>,
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult>
): ReportPayload {
    val feeClassLabel = selectedFeeClassId?.let { classMap[it]?.name }
    val studentFallback = context.getString(R.string.report_col_student)
    return when (reportIndex) {
        0 -> {
            // Attendance
            val clsName = classMap[selectedClassId]?.name ?: ""
            val monthRecords = attendanceRecords
                .filter { it.classId == selectedClassId && it.monthKey == monthKey }
            val monthStudentIds = monthRecords.map { it.studentId }.toSet()
            val classStudents = students.filter {
                it.classId == selectedClassId &&
                    (it.status == StudentStatus.ACTIVE || it.id in monthStudentIds)
            }
            val byStudent = monthRecords.groupBy { it.studentId }
            val rows = classStudents.map { st ->
                val recs = byStudent[st.id].orEmpty()
                val p = recs.count { it.status == AttendanceStatus.PRESENT }
                val a = recs.count { it.status == AttendanceStatus.ABSENT }
                val l = recs.count { it.status == AttendanceStatus.LEAVE }
                val pct = if (recs.isEmpty()) "0%" else "${(p * 100.0 / recs.size).toInt()}%"
                listOf(st.rollNo, st.name, p.toString(), a.toString(), l.toString(), pct)
            }
            ReportPayload(
                subtitle = "$clsName · ${FormatUtils.formatMonthKey(monthKey)}",
                headers = listOf(
                    context.getString(R.string.report_col_roll),
                    studentFallback,
                    context.getString(R.string.report_col_present),
                    context.getString(R.string.report_col_absent),
                    context.getString(R.string.report_col_leave),
                    "%"
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(R.string.report_summary_attendance, clsName, FormatUtils.formatMonthKey(monthKey))
                ),
                filePrefix = "Attendance_${monthKey}"
            )
        }
        1 -> {
            // Tuition Fees
            val charges = feeCharges.filter {
                it.ledgerType == FeeLedgerType.TUITION &&
                    it.monthKey == monthKey &&
                    (selectedFeeClassId == null || it.classId == selectedFeeClassId)
            }
            val rows = charges.map { c ->
                val st = studentMap[c.studentId]
                val localizedStatus = when (c.status) {
                    FeeStatus.PAID -> context.getString(R.string.status_paid)
                    FeeStatus.PARTIAL -> context.getString(R.string.status_partial)
                    else -> context.getString(R.string.status_unpaid)
                }
                listOf(
                    st?.name ?: studentFallback,
                    classMap[c.classId]?.name ?: "",
                    FormatUtils.formatCurrency(c.netAmount),
                    FormatUtils.formatCurrency(c.paidAmount),
                    FormatUtils.formatCurrency(c.remainingAmount),
                    localizedStatus
                )
            }
            val billed = charges.sumOf { it.netAmount }
            val collected = charges.sumOf { it.paidAmount }
            val pending = charges.sumOf { it.remainingAmount }
            ReportPayload(
                subtitle = listOfNotNull(feeClassLabel, FormatUtils.formatMonthKey(monthKey)).joinToString(" · "),
                headers = listOf(
                    studentFallback,
                    context.getString(R.string.report_col_class),
                    context.getString(R.string.report_col_net),
                    context.getString(R.string.report_col_paid),
                    context.getString(R.string.report_col_due),
                    context.getString(R.string.report_col_status)
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(
                        R.string.report_summary_tuition,
                        FormatUtils.formatCurrency(billed),
                        FormatUtils.formatCurrency(collected),
                        FormatUtils.formatCurrency(pending)
                    )
                ),
                filePrefix = "Tuition_Report_${monthKey}"
            )
        }
        2 -> {
            // Paper Fees (Separate!)
            val charges = feeCharges.filter {
                it.ledgerType == FeeLedgerType.PAPER_FEE &&
                    (selectedFeeClassId == null || it.classId == selectedFeeClassId)
            }
            val rows = charges.map { c ->
                val st = studentMap[c.studentId]
                listOf(
                    st?.name ?: studentFallback,
                    classMap[c.classId]?.name ?: "",
                    c.title,
                    FormatUtils.formatCurrency(c.netAmount),
                    FormatUtils.formatCurrency(c.paidAmount),
                    FormatUtils.formatCurrency(c.remainingAmount)
                )
            }
            val billed = charges.sumOf { it.netAmount }
            val collected = charges.sumOf { it.paidAmount }
            val pending = charges.sumOf { it.remainingAmount }
            val paperLedgerTitle = context.getString(R.string.report_paper_ledger_title)
            ReportPayload(
                subtitle = feeClassLabel?.let { "$it · $paperLedgerTitle" } ?: paperLedgerTitle,
                headers = listOf(
                    studentFallback,
                    context.getString(R.string.report_col_class),
                    context.getString(R.string.report_col_paper_exam),
                    context.getString(R.string.report_col_fee),
                    context.getString(R.string.report_col_paid),
                    context.getString(R.string.report_col_due)
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(
                        R.string.report_summary_paper,
                        FormatUtils.formatCurrency(billed),
                        FormatUtils.formatCurrency(collected),
                        FormatUtils.formatCurrency(pending)
                    )
                ),
                filePrefix = "Paper_Fee_Report"
            )
        }
        3 -> {
            // Defaulters (Tuition & Paper separate rows)
            val unpaid = feeCharges.filter {
                it.remainingAmount > 0L &&
                    (selectedFeeClassId == null || it.classId == selectedFeeClassId)
            }
            val rows = unpaid.map { c ->
                val st = studentMap[c.studentId]
                val ledgerLabel = when (c.ledgerType) {
                    FeeLedgerType.PAPER_FEE -> context.getString(R.string.tab_paper_fee)
                    FeeLedgerType.TUITION -> context.getString(R.string.tab_tuition)
                    else -> context.getString(R.string.report_ledger_other)
                }
                listOf(
                    st?.name ?: studentFallback,
                    st?.phone ?: "",
                    ledgerLabel,
                    c.title,
                    FormatUtils.formatCurrency(c.remainingAmount)
                )
            }
            val tuitionDue = unpaid.filter { it.ledgerType == FeeLedgerType.TUITION }.sumOf { it.remainingAmount }
            val paperDue = unpaid.filter { it.ledgerType == FeeLedgerType.PAPER_FEE }.sumOf { it.remainingAmount }
            val otherDue = unpaid.filter { it.ledgerType == FeeLedgerType.OTHER }.sumOf { it.remainingAmount }
            val unpaidDuesTitle = context.getString(R.string.report_unpaid_dues_title)
            ReportPayload(
                subtitle = feeClassLabel?.let { "$it · $unpaidDuesTitle" }
                    ?: context.getString(R.string.report_all_unpaid_dues),
                headers = listOf(
                    studentFallback,
                    context.getString(R.string.report_col_phone),
                    context.getString(R.string.report_col_ledger),
                    context.getString(R.string.report_col_title),
                    context.getString(R.string.report_col_due)
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(
                        R.string.report_summary_defaulters,
                        FormatUtils.formatCurrency(tuitionDue),
                        FormatUtils.formatCurrency(paperDue),
                        FormatUtils.formatCurrency(otherDue)
                    )
                ),
                filePrefix = "Defaulters_Report"
            )
        }
        4 -> {
            // Exam Results
            val exam = exams.find { it.id == selectedExamId }
            if (exam == null) {
                ReportPayload(
                    context.getString(R.string.report_no_exam),
                    emptyList(),
                    emptyList(),
                    emptyList(),
                    "Results"
                )
            } else {
                val clsStudents = students.filter { it.classId == exam.classId }
                val clsSubjects = subjects.filter { it.classId == exam.classId }
                val marks = examMarks.filter { it.examId == exam.id }
                val results = computeExamResults(clsStudents, clsSubjects, marks)
                val rows = results.map { r ->
                    listOf(
                        "#${r.rank}",
                        r.student.rollNo,
                        r.student.name,
                        "${FormatUtils.formatMarks(r.obtainedTotal)}/${r.maxTotal}",
                        FormatUtils.formatPercent(r.percentage),
                        r.grade
                    )
                }
                ReportPayload(
                    subtitle = "${exam.name} (${classMap[exam.classId]?.name ?: ""})",
                    headers = listOf(
                        context.getString(R.string.report_col_rank),
                        context.getString(R.string.report_col_roll),
                        studentFallback,
                        context.getString(R.string.report_col_marks),
                        "%",
                        context.getString(R.string.report_col_grade)
                    ),
                    rows = rows,
                    summaryLines = listOf(
                        context.getString(R.string.report_summary_results, exam.name, results.size)
                    ),
                    filePrefix = "Exam_Results_${exam.id}"
                )
            }
        }
        5 -> {
            // Income & Expense Ledger
            val monthEntries = ledgerEntries.filter { it.monthKey == monthKey }
            val tuitionAndOther = feePayments.filter { it.monthKey == monthKey && it.ledgerType != FeeLedgerType.PAPER_FEE }.sumOf { it.amountPaid }
            val paperFee = feePayments.filter { it.monthKey == monthKey && it.ledgerType == FeeLedgerType.PAPER_FEE }.sumOf { it.amountPaid }
            val manualIncome = monthEntries.filter { it.type == LedgerType.INCOME }.sumOf { it.amount }
            val totalExp = monthEntries.filter { it.type == LedgerType.EXPENSE }.sumOf { it.amount }
            val incomeTypeLabel = context.getString(R.string.income)
            val expenseTypeLabel = context.getString(R.string.expense)
            val rows = mutableListOf<List<String>>()
            if (tuitionAndOther > 0L) {
                rows.add(
                    listOf(
                        FormatUtils.formatMonthKey(monthKey),
                        incomeTypeLabel,
                        context.getString(R.string.report_tuition_other_income),
                        FormatUtils.formatCurrency(tuitionAndOther)
                    )
                )
            }
            if (paperFee > 0L) {
                rows.add(
                    listOf(
                        FormatUtils.formatMonthKey(monthKey),
                        incomeTypeLabel,
                        context.getString(R.string.report_paper_income_row),
                        FormatUtils.formatCurrency(paperFee)
                    )
                )
            }
            monthEntries.forEach { e ->
                val localizedType = if (e.type == LedgerType.INCOME) incomeTypeLabel else expenseTypeLabel
                val localizedCat = when (e.category) {
                    "Rent" -> context.getString(R.string.cat_rent)
                    "Salaries" -> context.getString(R.string.cat_salaries)
                    "Electricity & Bills" -> context.getString(R.string.cat_bills)
                    "Supplies" -> context.getString(R.string.cat_supplies)
                    "Maintenance" -> context.getString(R.string.cat_maintenance)
                    "Other" -> context.getString(R.string.cat_other)
                    "Other Income" -> context.getString(R.string.cat_other_income)
                    "Books & Notes" -> context.getString(R.string.cat_books)
                    "Donation" -> context.getString(R.string.cat_donation)
                    "Misc" -> context.getString(R.string.cat_misc)
                    else -> e.category
                }
                rows.add(listOf(FormatUtils.formatDate(e.date), localizedType, "$localizedCat: ${e.title}", FormatUtils.formatCurrency(e.amount)))
            }
            val totalIn = tuitionAndOther + paperFee + manualIncome
            ReportPayload(
                subtitle = FormatUtils.formatMonthKey(monthKey),
                headers = listOf(
                    context.getString(R.string.report_col_date),
                    context.getString(R.string.report_col_type),
                    context.getString(R.string.report_col_description),
                    context.getString(R.string.report_col_amount)
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(
                        R.string.report_summary_ledger,
                        FormatUtils.formatCurrency(totalIn),
                        FormatUtils.formatCurrency(totalExp),
                        FormatUtils.formatCurrency(totalIn - totalExp)
                    )
                ),
                filePrefix = "Ledger_${monthKey}"
            )
        }
        else -> {
            // Teacher Salaries
            val teacherFallback = context.getString(R.string.report_col_teacher)
            val filtered = salaryPayments.filter {
                it.monthKey == monthKey &&
                    (selectedSalaryTeacherId == null || it.teacherId == selectedSalaryTeacherId)
            }
            val rows = filtered.map { sp ->
                val t = teacherMap[sp.teacherId]
                listOf(
                    t?.name ?: teacherFallback,
                    t?.subject.orEmpty().ifBlank { "-" },
                    FormatUtils.formatDate(sp.paidDate),
                    FormatUtils.formatCurrency(sp.amount),
                    sp.notes.ifBlank { "-" }
                )
            }
            val totalPaid = filtered.sumOf { it.amount }
            val teacherLabel = selectedSalaryTeacherId?.let { teacherMap[it]?.name }
            ReportPayload(
                subtitle = listOfNotNull(teacherLabel, FormatUtils.formatMonthKey(monthKey)).joinToString(" · "),
                headers = listOf(
                    teacherFallback,
                    context.getString(R.string.report_col_subject),
                    context.getString(R.string.report_col_date),
                    context.getString(R.string.report_col_amount),
                    context.getString(R.string.report_col_notes)
                ),
                rows = rows,
                summaryLines = listOf(
                    context.getString(
                        R.string.report_summary_salaries,
                        FormatUtils.formatCurrency(totalPaid),
                        filtered.size
                    )
                ),
                filePrefix = "Salaries_${monthKey}"
            )
        }
    }
}
