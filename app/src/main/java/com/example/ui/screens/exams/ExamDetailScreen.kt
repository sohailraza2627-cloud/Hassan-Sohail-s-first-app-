package com.example.ui.screens.exams

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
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
import com.example.ui.components.*
import com.example.util.FormatUtils
import com.example.util.PdfAndCsvExporter
import com.example.util.SubjectCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExamDetailScreen(
    exam: Exam?,
    academyClass: AcademyClass?,
    classStudents: List<Student>,
    classSubjects: List<Subject>,
    examMarks: List<ExamMark>,
    profile: AcademyProfile,
    isAdmin: Boolean = true,
    canEditMarks: Boolean = true,
    onEnsureClassSubjectsSynced: (String) -> Unit = {},
    onAddStudentClick: () -> Unit = {},
    onUpdateSubjectTotalMarks: (examId: String, subject: Subject, newTotal: Int) -> Unit = { _, _, _ -> },
    computeExamResults: (List<Student>, List<Subject>, List<ExamMark>) -> List<StudentExamResult>,
    onBack: () -> Unit,
    onSaveMarks: (examId: String, subject: Subject, marksByStudent: Map<String, Double>, evaluatedStudentIds: List<String>) -> Unit,
    onSendExamWhatsApp: (Student, Exam, String, StudentExamResult) -> Unit = { _, _, _, _ -> }
) {
    val allowEditMarks = isAdmin || canEditMarks
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedSubjectId by rememberSaveable { mutableStateOf(classSubjects.firstOrNull()?.id ?: "") }
    var subjectExpanded by remember { mutableStateOf(false) }
    var showEditMaxMarks by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(exam?.classId) {
        exam?.classId?.let(onEnsureClassSubjectsSynced)
    }

    val activeClassStudents = remember(classStudents) {
        classStudents.filter { it.status == StudentStatus.ACTIVE }
    }

    val enrolledCountsBySubject = remember(classSubjects, activeClassStudents) {
        classSubjects.associate { sub ->
            sub.id to SubjectCatalog.filterStudentsForSubject(activeClassStudents, sub.name).size
        }
    }

    LaunchedEffect(classSubjects, enrolledCountsBySubject) {
        val currentExists = classSubjects.any { it.id == selectedSubjectId }
        if ((!currentExists || selectedSubjectId.isBlank()) && classSubjects.isNotEmpty()) {
            selectedSubjectId = classSubjects.firstOrNull { (enrolledCountsBySubject[it.id] ?: 0) > 0 }?.id
                ?: classSubjects.first().id
        }
    }

    val selectedSubject = remember(classSubjects, selectedSubjectId) {
        classSubjects.find { it.id == selectedSubjectId } ?: classSubjects.firstOrNull()
    }

    val subjectStudents = remember(activeClassStudents, selectedSubject?.name) {
        selectedSubject?.let { sub ->
            SubjectCatalog.filterStudentsForSubject(activeClassStudents, sub.name)
        } ?: emptyList()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(exam?.name ?: stringResource(R.string.exams_title))
                        if (academyClass != null && exam != null) {
                            Text(
                                "${academyClass.name} · ${FormatUtils.formatDate(exam.examDate)}",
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
        }
    ) { innerPadding ->
        if (exam == null) {
            LoadingStateView(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.enter_marks)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.results_and_ranks)) }
                )
            }

            if (selectedTab == 0) {
                if (classSubjects.isEmpty()) {
                    var syncTimeoutReached by remember(exam.classId) { mutableStateOf(false) }
                    LaunchedEffect(exam.classId) {
                        kotlinx.coroutines.delay(900)
                        syncTimeoutReached = true
                    }
                    if (!syncTimeoutReached) {
                        LoadingStateView()
                    } else {
                        EmptyStateView(title = stringResource(R.string.no_subjects_for_exam))
                    }
                } else if (activeClassStudents.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.attendance_empty_students),
                        actionLabel = if (isAdmin) stringResource(R.string.add_student) else null,
                        onActionClick = onAddStudentClick
                    )
                } else if (selectedSubject != null) {
                    val existingMap = remember(examMarks, selectedSubject.id) {
                        examMarks.filter { it.subjectId == selectedSubject.id }
                            .associate { it.studentId to FormatUtils.formatMarks(it.marksObtained) }
                    }
                    val draftInputs = remember(selectedSubject.id, existingMap, subjectStudents) {
                        mutableStateMapOf<String, String>().apply {
                            subjectStudents.forEach { st ->
                                put(st.id, existingMap[st.id] ?: "")
                            }
                        }
                    }

                    val hasInvalidInputs = subjectStudents.any { st ->
                        val raw = draftInputs[st.id]?.trim().orEmpty()
                        if (raw.isEmpty()) false
                        else {
                            val parsed = raw.toDoubleOrNull()
                            parsed == null || parsed < 0.0 || parsed > selectedSubject.totalMarks.toDouble()
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExposedDropdownMenuBox(
                                expanded = subjectExpanded,
                                onExpandedChange = { subjectExpanded = !subjectExpanded },
                                modifier = Modifier.weight(1f)
                            ) {
                                OutlinedTextField(
                                    value = stringResource(R.string.exam_subject_max_label, selectedSubject.name, selectedSubject.totalMarks),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(stringResource(R.string.select_subject)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = subjectExpanded) },
                                    modifier = Modifier
                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                        .fillMaxWidth()
                                )
                                ExposedDropdownMenu(
                                    expanded = subjectExpanded,
                                    onDismissRequest = { subjectExpanded = false }
                                ) {
                                    classSubjects.forEach { sub ->
                                        val enrolledCount = enrolledCountsBySubject[sub.id] ?: 0
                                        DropdownMenuItem(
                                            text = { Text("${sub.name} (${sub.totalMarks} · $enrolledCount)") },
                                            onClick = {
                                                selectedSubjectId = sub.id
                                                subjectExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                            if (isAdmin) {
                                FilledTonalIconButton(
                                    onClick = { showEditMaxMarks = true },
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("edit_subject_max_marks_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.edit_max_marks)
                                    )
                                }
                            }
                        }

                        val enteredCount = subjectStudents.count { st ->
                            val v = draftInputs[st.id]?.trim()?.toDoubleOrNull()
                            v != null && v in 0.0..selectedSubject.totalMarks.toDouble()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.exam_enrolled_students_hint, selectedSubject.name),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            StatusBadge(
                                text = stringResource(R.string.exam_marks_entered_count, enteredCount, subjectStudents.size),
                                tone = if (enteredCount == subjectStudents.size && subjectStudents.isNotEmpty()) BadgeTone.GREEN else BadgeTone.BLUE
                            )
                        }

                        if (subjectStudents.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                EmptyStateView(
                                    title = stringResource(
                                        R.string.exam_no_enrolled_students_for_subject,
                                        selectedSubject.name
                                    )
                                )
                            }
                        } else {
                            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                                val fieldWidth = if (maxWidth < 360.dp) 88.dp else 112.dp
                                LazyVerticalGrid(
                                    columns = gridCols,
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(subjectStudents, key = { it.id }) { student ->
                                        val txt = draftInputs[student.id] ?: ""
                                        val parsed = txt.trim().toDoubleOrNull()
                                        val invalid = txt.isNotBlank() && (parsed == null || parsed < 0.0 || parsed > selectedSubject.totalMarks.toDouble())
                                        GoogleCard(contentPadding = PaddingValues(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                ColoredInitialAvatar(student.name, student.photoPath, size = 38.dp)
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = student.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.roll_prefix, student.rollNo),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                OutlinedTextField(
                                                    value = txt,
                                                    onValueChange = { if (allowEditMarks) draftInputs[student.id] = it },
                                                    readOnly = !allowEditMarks,
                                                    label = { Text("/ ${selectedSubject.totalMarks}", maxLines = 1) },
                                                    isError = invalid,
                                                    supportingText = if (invalid) {
                                                        { Text(stringResource(R.string.marks_range_error, selectedSubject.totalMarks)) }
                                                    } else null,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    singleLine = true,
                                                    modifier = Modifier
                                                        .width(fieldWidth)
                                                        .testTag("marks_input_${student.id}")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (hasInvalidInputs) {
                            Text(
                                text = stringResource(R.string.marks_fix_invalid_error, selectedSubject.totalMarks),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (!isAdmin) {
                            Text(
                                text = stringResource(
                                    if (allowEditMarks) R.string.teacher_marks_edit_notice
                                    else R.string.teacher_marks_view_only_notice
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("exam_marks_notice")
                            )
                        }

                        if (allowEditMarks && subjectStudents.isNotEmpty()) {
                            Button(
                                onClick = {
                                    val validMap = mutableMapOf<String, Double>()
                                    val evaluatedIds = subjectStudents.map { it.id }
                                    subjectStudents.forEach { st ->
                                        val value = draftInputs[st.id]?.trim()?.toDoubleOrNull()
                                        if (value != null && value in 0.0..selectedSubject.totalMarks.toDouble()) {
                                            validMap[st.id] = value
                                        }
                                    }
                                    onSaveMarks(exam.id, selectedSubject, validMap, evaluatedIds)
                                },
                                enabled = !hasInvalidInputs,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("save_marks_btn")
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.save))
                            }
                        }
                    }
                }
            } else {
                // Results & Ranks
                val results = remember(classStudents, classSubjects, examMarks) {
                    computeExamResults(classStudents, classSubjects, examMarks)
                }
                var expandedStudentId by rememberSaveable { mutableStateOf<String?>(null) }

                if (results.isEmpty()) {
                    EmptyStateView(title = stringResource(R.string.no_data))
                } else {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val compactCard = maxWidth < 360.dp
                        val gridCols = if (maxWidth >= 660.dp) GridCells.Adaptive(minSize = 320.dp) else GridCells.Fixed(1)
                        LazyVerticalGrid(
                            columns = gridCols,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(results, key = { it.student.id }) { res ->
                                val isExpanded = expandedStudentId == res.student.id
                                GoogleCard(
                                    onClick = {
                                        expandedStudentId = if (isExpanded) null else res.student.id
                                    },
                                    contentPadding = PaddingValues(14.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            ColoredInitialAvatar(res.student.name, res.student.photoPath, size = if (compactCard) 38.dp else 42.dp)
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = res.student.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    StatusBadge(
                                                        text = stringResource(R.string.rank_label, res.rank),
                                                        tone = BadgeTone.BLUE
                                                    )
                                                    StatusBadge(
                                                        text = res.grade,
                                                        tone = if (res.grade == "F") BadgeTone.RED else BadgeTone.GREEN
                                                    )
                                                }
                                                Text(
                                                    stringResource(
                                                        R.string.exam_result_marks_line,
                                                        FormatUtils.formatMarks(res.obtainedTotal),
                                                        res.maxTotal,
                                                        FormatUtils.formatPercent(res.percentage)
                                                    ),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (!compactCard) {
                                                IconButton(
                                                    onClick = {
                                                        onSendExamWhatsApp(
                                                            res.student,
                                                            exam,
                                                            academyClass?.name ?: "",
                                                            res
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("exam_wa_${res.student.id}")
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.Chat,
                                                        contentDescription = stringResource(R.string.wa_send_result),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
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
                                                                                className = academyClass?.name ?: "",
                                                                                result = res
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
                                                    },
                                                    enabled = !isExporting
                                                ) {
                                                    Icon(
                                                        Icons.Default.PictureAsPdf,
                                                        contentDescription = stringResource(R.string.export_result_card),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = stringResource(R.string.subject_breakdown),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (compactCard) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                                horizontalArrangement = Arrangement.End,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(
                                                    onClick = {
                                                        onSendExamWhatsApp(
                                                            res.student,
                                                            exam,
                                                            academyClass?.name ?: "",
                                                            res
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("exam_wa_${res.student.id}")
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.Chat,
                                                        contentDescription = stringResource(R.string.wa_send_result),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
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
                                                                                className = academyClass?.name ?: "",
                                                                                result = res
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
                                                    },
                                                    enabled = !isExporting
                                                ) {
                                                    Icon(
                                                        Icons.Default.PictureAsPdf,
                                                        contentDescription = stringResource(R.string.export_result_card),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                        AnimatedVisibility(visible = isExpanded) {
                                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                                HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    res.subjectMarks.forEach { sm ->
                                                        val obtText = sm.obtained?.let { FormatUtils.formatMarks(it) } ?: "—"
                                                        Surface(
                                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                            shape = MaterialTheme.shapes.small
                                                        ) {
                                                            Text(
                                                                text = "${sm.subject.name}: $obtText / ${sm.total}",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
                }
            }
        }
    }

    if (showEditMaxMarks && exam != null && selectedSubject != null) {
        EditSubjectMaxMarksDialog(
            subject = selectedSubject,
            onDismiss = { showEditMaxMarks = false },
            onConfirm = { newMax ->
                onUpdateSubjectTotalMarks(exam.id, selectedSubject, newMax)
                showEditMaxMarks = false
            }
        )
    }
}

@Composable
private fun EditSubjectMaxMarksDialog(
    subject: Subject,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var marksStr by rememberSaveable(subject.id, subject.totalMarks) {
        mutableStateOf(subject.totalMarks.toString())
    }
    var errMsg by rememberSaveable { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.invalid_amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.edit_max_marks)} · ${subject.name}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(25, 50, 75, 85, 100)) { preset ->
                        FilterChip(
                            selected = marksStr.trim() == preset.toString(),
                            onClick = { marksStr = preset.toString(); errMsg = null },
                            label = { Text(preset.toString()) }
                        )
                    }
                }
                OutlinedTextField(
                    value = marksStr,
                    onValueChange = { marksStr = it; errMsg = null },
                    label = { Text(stringResource(R.string.total_marks)) },
                    isError = errMsg != null,
                    supportingText = errMsg?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = marksStr.trim().toIntOrNull()
                    if (parsed == null || parsed <= 0) {
                        errMsg = invalidMsg
                    } else {
                        onConfirm(parsed)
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
