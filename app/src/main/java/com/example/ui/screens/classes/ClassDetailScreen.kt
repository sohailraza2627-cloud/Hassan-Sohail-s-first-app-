package com.example.ui.screens.classes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.data.repository.StudentExamResult
import com.example.ui.components.AcademySummaryCard
import com.example.ui.components.BadgeTone
import com.example.ui.components.ColoredInitialAvatar
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GoogleCard
import com.example.ui.components.StatusBadge
import com.example.util.FormatUtils
import com.example.util.SubjectCatalog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassDetailScreen(
    academyClass: AcademyClass?,
    subjects: List<Subject>,
    timetable: List<TimetableEntry>,
    classStudents: List<Student> = emptyList(),
    attendanceRecords: List<AttendanceRecord> = emptyList(),
    feeCharges: List<FeeCharge> = emptyList(),
    exams: List<Exam> = emptyList(),
    examMarks: List<ExamMark> = emptyList(),
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult> = { _, _, _ -> emptyList() },
    allClasses: List<AcademyClass> = emptyList(),
    onPassOutBatch: (List<String>) -> Unit = {},
    onPromoteBatch: (List<String>, String) -> Unit = { _, _ -> },
    onStudentClick: (String) -> Unit = {},
    isAdmin: Boolean = true,
    canViewStudents: Boolean = true,
    canViewAttendance: Boolean = true,
    canViewFees: Boolean = true,
    canViewExams: Boolean = true,
    onEnsureClassSubjectsSynced: (String) -> Unit = {},
    onBack: () -> Unit,
    onSaveSubject: (Subject) -> Unit,
    onDeleteSubject: (Subject) -> Unit,
    onSaveTimetable: (TimetableEntry) -> Unit,
    onDeleteTimetable: (TimetableEntry) -> Unit
) {
    val showStudents = isAdmin || canViewStudents
    val showAttendance = isAdmin || canViewAttendance
    val showFees = isAdmin || canViewFees
    val showExams = isAdmin || canViewExams
    val context = LocalContext.current
    LaunchedEffect(academyClass?.id) {
        academyClass?.id?.let { onEnsureClassSubjectsSynced(it) }
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableIntStateOf(1) } // 1=Mon..6=Sat
    var showSubjectForm by rememberSaveable { mutableStateOf(false) }
    var editingSubjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var showTimetableForm by rememberSaveable { mutableStateOf(false) }
    var editingTimetableId by rememberSaveable { mutableStateOf<String?>(null) }
    var showPassOutDialog by rememberSaveable { mutableStateOf(false) }
    var showPromoteDialog by rememberSaveable { mutableStateOf(false) }
    var showAlumniArchive by rememberSaveable { mutableStateOf(false) }

    val editingSubject = remember(editingSubjectId, subjects) {
        subjects.find { it.id == editingSubjectId }
    }
    val editingTimetable = remember(editingTimetableId, timetable) {
        timetable.find { it.id == editingTimetableId }
    }

    val dayLabels = listOf(
        1 to stringResource(R.string.day_mon),
        2 to stringResource(R.string.day_tue),
        3 to stringResource(R.string.day_wed),
        4 to stringResource(R.string.day_thu),
        5 to stringResource(R.string.day_fri),
        6 to stringResource(R.string.day_sat)
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(academyClass?.name ?: stringResource(R.string.classes_title))
                        if (academyClass != null && showFees) {
                            Text(
                                stringResource(R.string.class_fee_subtitle, FormatUtils.formatCurrency(academyClass.monthlyFee)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        },
        floatingActionButton = {
            if (isAdmin && academyClass != null) {
                FloatingActionButton(
                    onClick = {
                        if (selectedTab == 0) {
                            editingSubjectId = null
                            showSubjectForm = true
                        } else {
                            editingTimetableId = null
                            showTimetableForm = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add))
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.tab_subjects)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.tab_timetable)) }
                )
            }

            val activeStudents = remember(classStudents) {
                classStudents.filter { it.status == StudentStatus.ACTIVE }.sortedBy { it.rollNo }
            }
            val passedOutStudents = remember(classStudents) {
                classStudents.filter { it.status == StudentStatus.PASSED_OUT }
                    .sortedByDescending { it.leftDate ?: it.createdAt }
            }
            val otherClasses = remember(allClasses, academyClass?.id) {
                allClasses.filter { it.id != academyClass?.id }
            }

            if (selectedTab == 0) {
                val activeCount = activeStudents.size
                val passedOutCount = passedOutStudents.size
                val leftCount = remember(classStudents) { classStudents.count { it.status == StudentStatus.LEFT } }
                val thirtyDaysAgo = remember { System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L }
                val cutoffKey = remember(thirtyDaysAgo) { FormatUtils.toDateKey(thirtyDaysAgo) }
                val recentAtt = remember(attendanceRecords, cutoffKey) {
                    attendanceRecords.filter { it.dateKey >= cutoffKey }
                }
                val latestExam = remember(exams) { exams.maxByOrNull { it.examDate } }
                val latestAvg = remember(latestExam, classStudents, subjects, examMarks) {
                    if (latestExam == null) null
                    else {
                        val marks = examMarks.filter { it.examId == latestExam.id }
                        val ranked = computeExamResults(classStudents, subjects, marks)
                        if (ranked.isEmpty()) null else ranked.map { it.percentage }.average()
                    }
                }
                val overviewText = remember(
                    context, academyClass, activeCount, passedOutCount, leftCount, recentAtt, feeCharges, latestExam, latestAvg,
                    showStudents, showAttendance, showFees, showExams
                ) {
                    formatClassOverview(
                        context = context,
                        activeStudentsCount = activeCount,
                        passedOutStudentsCount = passedOutCount,
                        leftStudentsCount = leftCount,
                        presentCountLast30Days = recentAtt.count { it.status == AttendanceStatus.PRESENT },
                        absentCountLast30Days = recentAtt.count { it.status == AttendanceStatus.ABSENT },
                        leaveCountLast30Days = recentAtt.count { it.status == AttendanceStatus.LEAVE },
                        tuitionPendingTotal = feeCharges.filter { it.ledgerType == FeeLedgerType.TUITION }.sumOf { it.remainingAmount },
                        paperFeePendingTotal = feeCharges.filter { it.ledgerType == FeeLedgerType.PAPER_FEE }.sumOf { it.remainingAmount },
                        latestExamTitle = latestExam?.name,
                        latestExamAvgPercent = latestAvg,
                        includeStudents = showStudents,
                        includeAttendance = showAttendance,
                        includeFees = showFees,
                        includeExams = showExams
                    )
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val gridColumns = if (maxWidth >= 640.dp) {
                        GridCells.Adaptive(minSize = 310.dp)
                    } else {
                        GridCells.Fixed(1)
                    }
                    LazyVerticalGrid(
                        columns = gridColumns,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (academyClass != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                val compulsoryText = SubjectCatalog.compulsorySubjectsForClass(academyClass).joinToString(", ")
                                val customText = SubjectCatalog.customSubjectsForClass(academyClass).joinToString(", ")
                                GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.class_compulsory_auto_label),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = compulsoryText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (customText.isNotBlank()) {
                                            Text(
                                                text = "${stringResource(R.string.class_custom_subjects_label)}: $customText",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (academyClass != null && classStudents.isNotEmpty() && overviewText.isNotBlank()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                AcademySummaryCard(
                                    title = stringResource(R.string.class_overview_title),
                                    summaryText = overviewText
                                )
                            }
                        }
                        if (isAdmin && academyClass != null && activeStudents.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                        val stackBatchButtons = maxWidth < 310.dp
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(
                                                text = stringResource(R.string.batch_management_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (stackBatchButtons) {
                                                FilledTonalButton(
                                                    onClick = { showPassOutDialog = true },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                        .testTag("pass_out_batch_btn")
                                                ) {
                                                    Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.pass_out_batch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                OutlinedButton(
                                                    onClick = { showPromoteDialog = true },
                                                    enabled = otherClasses.isNotEmpty(),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                        .testTag("promote_batch_btn")
                                                ) {
                                                    Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.promote_batch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            } else {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    FilledTonalButton(
                                                        onClick = { showPassOutDialog = true },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("pass_out_batch_btn")
                                                    ) {
                                                        Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(stringResource(R.string.pass_out_batch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    OutlinedButton(
                                                        onClick = { showPromoteDialog = true },
                                                        enabled = otherClasses.isNotEmpty(),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("promote_batch_btn")
                                                    ) {
                                                        Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(stringResource(R.string.promote_batch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (showStudents && passedOutStudents.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                            GoogleCard(
                                onClick = { showAlumniArchive = !showAlumniArchive },
                                contentPadding = PaddingValues(14.dp),
                                modifier = Modifier.testTag("class_alumni_archive_card")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.School,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.class_alumni_archive_title, passedOutStudents.size),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Icon(
                                        imageVector = if (showAlumniArchive) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AnimatedVisibility(visible = showAlumniArchive) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        HorizontalDivider()
                                        passedOutStudents.forEach { alumni ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onStudentClick(alumni.id) }
                                                    .padding(vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                ColoredInitialAvatar(alumni.name, alumni.photoPath, size = 34.dp)
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = alumni.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    val leftLabel = alumni.leftDate?.let { FormatUtils.formatDate(it) } ?: ""
                                                    Text(
                                                        text = listOfNotNull(
                                                            stringResource(R.string.roll_prefix, alumni.rollNo),
                                                            leftLabel.takeIf { it.isNotBlank() }?.let { "${stringResource(R.string.passed_out)}: $it" }
                                                        ).joinToString(" · "),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                StatusBadge(text = stringResource(R.string.passed_out), tone = BadgeTone.BLUE)
                                                Icon(
                                                    imageVector = Icons.Default.ChevronRight,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (subjects.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyStateView(
                                title = stringResource(R.string.subjects_empty),
                                icon = Icons.Default.Book,
                                actionLabel = if (isAdmin) stringResource(R.string.add_subject) else null,
                                onActionClick = {
                                    editingSubjectId = null
                                    showSubjectForm = true
                                }
                            )
                        }
                    } else {
                        gridItems(subjects, key = { it.id }) { subject ->
                            GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(subject.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            stringResource(R.string.subject_total_marks, subject.totalMarks),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (isAdmin) {
                                        Row {
                                            IconButton(
                                                onClick = {
                                                    editingSubjectId = subject.id
                                                    showSubjectForm = true
                                                }
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_subject))
                                            }
                                            IconButton(onClick = { onDeleteSubject(subject) }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(dayLabels, key = { it.first }) { (dayInt, label) ->
                        FilterChip(
                            selected = selectedDay == dayInt,
                            onClick = { selectedDay = dayInt },
                            label = { Text(label) }
                        )
                    }
                }

                val dayEntries = remember(timetable, selectedDay) {
                    timetable.filter { it.dayOfWeek == selectedDay }
                }
                if (dayEntries.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.timetable_empty),
                        icon = Icons.Default.Schedule,
                        actionLabel = if (isAdmin) stringResource(R.string.add_timetable_slot) else null,
                        onActionClick = {
                            editingTimetableId = null
                            showTimetableForm = true
                        }
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val columns = if (maxWidth >= 640.dp) {
                            GridCells.Adaptive(minSize = 310.dp)
                        } else {
                            GridCells.Fixed(1)
                        }
                        LazyVerticalGrid(
                            columns = columns,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            gridItems(dayEntries, key = { it.id }) { entry ->
                                GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${entry.startTime} – ${entry.endTime}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(entry.subjectName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                            if (entry.teacherName.isNotBlank()) {
                                                Text(
                                                    entry.teacherName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (isAdmin) {
                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        editingTimetableId = entry.id
                                                        showTimetableForm = true
                                                    }
                                                ) {
                                                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_timetable_slot))
                                                }
                                                IconButton(onClick = { onDeleteTimetable(entry) }) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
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
        }
    }

    if (showSubjectForm && academyClass != null) {
        SubjectFormDialog(
            classId = academyClass.id,
            initial = editingSubject,
            onDismiss = { showSubjectForm = false },
            onSave = {
                onSaveSubject(it)
                showSubjectForm = false
            }
        )
    }

    if (showTimetableForm && academyClass != null) {
        TimetableSlotDialog(
            classId = academyClass.id,
            dayOfWeek = editingTimetable?.dayOfWeek ?: selectedDay,
            initial = editingTimetable,
            subjects = subjects,
            onDismiss = { showTimetableForm = false },
            onSave = {
                onSaveTimetable(it)
                showTimetableForm = false
            }
        )
    }

    if (showPassOutDialog && academyClass != null) {
        val activeForBatch = remember(classStudents) {
            classStudents.filter { it.status == StudentStatus.ACTIVE }.sortedBy { it.rollNo }
        }
        PassOutBatchDialog(
            className = academyClass.name,
            activeStudents = activeForBatch,
            onDismiss = { showPassOutDialog = false },
            onConfirm = { selectedIds ->
                onPassOutBatch(selectedIds)
                showPassOutDialog = false
            }
        )
    }

    if (showPromoteDialog && academyClass != null) {
        val activeForBatch = remember(classStudents) {
            classStudents.filter { it.status == StudentStatus.ACTIVE }.sortedBy { it.rollNo }
        }
        val targets = remember(allClasses, academyClass.id) {
            allClasses.filter { it.id != academyClass.id }
        }
        PromoteBatchDialog(
            sourceClassName = academyClass.name,
            activeStudents = activeForBatch,
            targetClasses = targets,
            onDismiss = { showPromoteDialog = false },
            onConfirm = { selectedIds, targetId ->
                onPromoteBatch(selectedIds, targetId)
                showPromoteDialog = false
            }
        )
    }
}

@Composable
private fun SubjectFormDialog(
    classId: String,
    initial: Subject?,
    onDismiss: () -> Unit,
    onSave: (Subject) -> Unit
) {
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var marksStr by rememberSaveable(initial?.id) { mutableStateOf(initial?.totalMarks?.toString() ?: "100") }
    var nameErr by rememberSaveable { mutableStateOf<String?>(null) }
    var marksErr by rememberSaveable { mutableStateOf<String?>(null) }

    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.add_subject else R.string.edit_subject)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameErr = null },
                    label = { Text(stringResource(R.string.subject_name)) },
                    isError = nameErr != null,
                    supportingText = nameErr?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = marksStr,
                    onValueChange = { marksStr = it; marksErr = null },
                    label = { Text(stringResource(R.string.total_marks)) },
                    isError = marksErr != null,
                    supportingText = marksErr?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    var valid = true
                    if (name.isBlank()) { nameErr = requiredMsg; valid = false }
                    val marks = marksStr.trim().toIntOrNull()
                    if (marks == null || marks <= 0) { marksErr = invalidAmountMsg; valid = false }
                    if (valid && marks != null) {
                        onSave(
                            if (initial != null) {
                                initial.copy(name = name.trim(), totalMarks = marks)
                            } else {
                                Subject(classId = classId, name = name.trim(), totalMarks = marks)
                            }
                        )
                    }
                }
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun TimetableSlotDialog(
    classId: String,
    dayOfWeek: Int,
    initial: TimetableEntry?,
    subjects: List<Subject>,
    onDismiss: () -> Unit,
    onSave: (TimetableEntry) -> Unit
) {
    var subjectName by rememberSaveable(initial?.id) {
        mutableStateOf(initial?.subjectName ?: subjects.firstOrNull()?.name ?: "")
    }
    var teacherName by rememberSaveable(initial?.id) { mutableStateOf(initial?.teacherName ?: "") }
    var startTime by rememberSaveable(initial?.id) { mutableStateOf(initial?.startTime ?: "09:00 AM") }
    var endTime by rememberSaveable(initial?.id) { mutableStateOf(initial?.endTime ?: "09:45 AM") }
    var subjectErr by rememberSaveable { mutableStateOf<String?>(null) }

    val requiredMsg = stringResource(R.string.field_required)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.add_timetable_slot else R.string.edit_timetable_slot)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (subjects.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(subjects, key = { it.id }) { sub ->
                            AssistChip(
                                onClick = { subjectName = sub.name; subjectErr = null },
                                label = { Text(sub.name) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = subjectName,
                    onValueChange = { subjectName = it; subjectErr = null },
                    label = { Text(stringResource(R.string.subject_name)) },
                    isError = subjectErr != null,
                    supportingText = subjectErr?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = teacherName,
                    onValueChange = { teacherName = it },
                    label = { Text(stringResource(R.string.teacher_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { startTime = it },
                        label = { Text(stringResource(R.string.start_time)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { endTime = it },
                        label = { Text(stringResource(R.string.end_time)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (subjectName.isBlank() || startTime.isBlank() || endTime.isBlank()) {
                        subjectErr = requiredMsg
                    } else {
                        onSave(
                            if (initial != null) {
                                initial.copy(
                                    dayOfWeek = dayOfWeek,
                                    subjectName = subjectName.trim(),
                                    teacherName = teacherName.trim(),
                                    startTime = startTime.trim(),
                                    endTime = endTime.trim()
                                )
                            } else {
                                TimetableEntry(
                                    classId = classId,
                                    dayOfWeek = dayOfWeek,
                                    subjectName = subjectName.trim(),
                                    teacherName = teacherName.trim(),
                                    startTime = startTime.trim(),
                                    endTime = endTime.trim()
                                )
                            }
                        )
                    }
                }
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun PassOutBatchDialog(
    className: String,
    activeStudents: List<Student>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val selectedIds = remember(activeStudents) {
        mutableStateListOf<String>().apply { addAll(activeStudents.map { it.id }) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pass_out_batch_title, className)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.pass_out_batch_desc, className),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = {
                            selectedIds.clear()
                            selectedIds.addAll(activeStudents.map { it.id })
                        }
                    ) { Text(stringResource(R.string.all)) }
                    TextButton(onClick = { selectedIds.clear() }) { Text(stringResource(R.string.cancel)) }
                }
                activeStudents.forEach { st ->
                    val checked = st.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedIds.remove(st.id) else selectedIds.add(st.id)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                if (isChecked && st.id !in selectedIds) selectedIds.add(st.id)
                                else if (!isChecked) selectedIds.remove(st.id)
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.roll_prefix, st.rollNo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedIds.toList()) },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier.testTag("confirm_pass_out_batch_btn")
            ) {
                Text(stringResource(R.string.confirm_pass_out_count, selectedIds.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromoteBatchDialog(
    sourceClassName: String,
    activeStudents: List<Student>,
    targetClasses: List<AcademyClass>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>, String) -> Unit
) {
    var targetClassId by rememberSaveable { mutableStateOf(targetClasses.firstOrNull()?.id ?: "") }
    var dropdownExpanded by remember { mutableStateOf(false) }
    val selectedIds = remember(activeStudents) {
        mutableStateListOf<String>().apply { addAll(activeStudents.map { it.id }) }
    }
    val selectedTargetName = targetClasses.find { it.id == targetClassId }?.name ?: ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.promote_batch_title, sourceClassName)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedTargetName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.promote_target_class)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        targetClasses.forEach { cls ->
                            DropdownMenuItem(
                                text = { Text(cls.name) },
                                onClick = {
                                    targetClassId = cls.id
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
                activeStudents.forEach { st ->
                    val checked = st.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedIds.remove(st.id) else selectedIds.add(st.id)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                if (isChecked && st.id !in selectedIds) selectedIds.add(st.id)
                                else if (!isChecked) selectedIds.remove(st.id)
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.roll_prefix, st.rollNo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedIds.toList(), targetClassId) },
                enabled = selectedIds.isNotEmpty() && targetClassId.isNotBlank(),
                modifier = Modifier.testTag("confirm_promote_batch_btn")
            ) {
                Text(stringResource(R.string.confirm_promote_count, selectedIds.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun formatClassOverview(
    context: android.content.Context,
    activeStudentsCount: Int,
    passedOutStudentsCount: Int,
    leftStudentsCount: Int,
    presentCountLast30Days: Int,
    absentCountLast30Days: Int,
    leaveCountLast30Days: Int,
    tuitionPendingTotal: Long,
    paperFeePendingTotal: Long,
    latestExamTitle: String?,
    latestExamAvgPercent: Double?,
    includeStudents: Boolean = true,
    includeAttendance: Boolean = true,
    includeFees: Boolean = true,
    includeExams: Boolean = true
): String {
    val lines = mutableListOf<String>()

    if (includeStudents) {
        val parts = mutableListOf(context.getString(R.string.class_overview_active_part, activeStudentsCount))
        if (passedOutStudentsCount > 0) {
            parts.add(context.getString(R.string.class_overview_passed_out_part, passedOutStudentsCount))
        }
        if (leftStudentsCount > 0) {
            parts.add(context.getString(R.string.class_overview_left_part, leftStudentsCount))
        }
        lines.add(context.getString(R.string.class_overview_enrollment, parts.joinToString(", ")))
    }

    if (includeAttendance) {
        val attTotal = presentCountLast30Days + absentCountLast30Days + leaveCountLast30Days
        val attPct = if (attTotal > 0) (presentCountLast30Days * 100.0 / attTotal).toInt() else null
        val attLine = if (attPct == null) {
            context.getString(R.string.class_overview_att_empty)
        } else {
            context.getString(
                R.string.class_overview_att_line,
                attPct,
                presentCountLast30Days,
                absentCountLast30Days,
                leaveCountLast30Days
            )
        }
        lines.add(attLine)
    }

    if (includeExams) {
        val examLine = if (latestExamTitle != null && latestExamAvgPercent != null) {
            context.getString(
                R.string.class_overview_exam_line,
                latestExamTitle,
                FormatUtils.formatPercent(latestExamAvgPercent)
            )
        } else {
            context.getString(R.string.class_overview_exam_empty)
        }
        lines.add(examLine)
    }

    if (includeFees) {
        val totalPending = tuitionPendingTotal + paperFeePendingTotal
        val feeLine = if (totalPending == 0L) {
            context.getString(R.string.class_overview_fee_cleared)
        } else {
            context.getString(
                R.string.class_overview_fee_pending,
                FormatUtils.formatCurrency(totalPending),
                FormatUtils.formatCurrency(tuitionPendingTotal),
                FormatUtils.formatCurrency(paperFeePendingTotal)
            )
        }
        lines.add(feeLine)
    }

    return lines.joinToString("\n")
}
