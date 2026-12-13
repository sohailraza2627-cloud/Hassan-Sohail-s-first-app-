package com.example.ui.screens.exams

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Grading
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AcademyClass
import com.example.data.local.Exam
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import com.example.data.local.Subject
import com.example.ui.components.*
import com.example.ui.screens.classes.ClassFormDialog
import com.example.ui.viewmodel.DataLoadState
import com.example.util.FormatUtils
import com.example.util.SubjectCatalog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamsScreen(
    examsState: DataLoadState<List<Exam>>,
    classes: List<AcademyClass>,
    subjects: List<Subject> = emptyList(),
    students: List<Student> = emptyList(),
    isAdmin: Boolean = true,
    initialShowCreate: Boolean = false,
    onBack: () -> Unit,
    onExamClick: (String) -> Unit,
    onSaveExam: (Exam) -> Unit,
    onSaveClass: ((AcademyClass) -> Unit)? = null,
    onDeleteExam: (Exam) -> Unit
) {
    var showExamForm by rememberSaveable(initialShowCreate) { mutableStateOf(initialShowCreate) }
    var editingExamId by rememberSaveable { mutableStateOf<String?>(null) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }
    var deleteExamId by rememberSaveable { mutableStateOf<String?>(null) }

    val classMap = remember(classes) { classes.associateBy { it.id } }
    val allExams = (examsState as? DataLoadState.Success)?.data ?: emptyList()
    val editingExam = remember(editingExamId, allExams) { allExams.find { it.id == editingExamId } }
    val deleteExam = remember(deleteExamId, allExams) { allExams.find { it.id == deleteExamId } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.exams_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        },
        floatingActionButton = {
            if (isAdmin) {
                FloatingActionButton(
                    onClick = {
                        editingExamId = null
                        showExamForm = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("create_exam_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_exam))
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (examsState) {
                is DataLoadState.Loading -> LoadingStateView()
                is DataLoadState.Error -> ErrorStateView(examsState.message)
                is DataLoadState.Success -> {
                    if (examsState.data.isEmpty()) {
                        val noClasses = classes.isEmpty()
                        EmptyStateView(
                            title = if (noClasses) stringResource(R.string.classes_empty_title) else stringResource(R.string.exams_empty),
                            subtitle = if (noClasses) stringResource(R.string.no_classes_prompt) else null,
                            icon = Icons.AutoMirrored.Filled.Grading,
                            actionLabel = when {
                                !isAdmin -> null
                                noClasses -> stringResource(R.string.create_class_btn)
                                else -> stringResource(R.string.create_exam)
                            },
                            onActionClick = {
                                if (noClasses && onSaveClass != null) {
                                    showInlineCreateClass = true
                                } else {
                                    editingExamId = null
                                    showExamForm = true
                                }
                            }
                        )
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                            LazyVerticalGrid(
                                columns = gridCols,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(examsState.data, key = { it.id }) { exam ->
                                    GoogleCard(
                                        onClick = { onExamClick(exam.id) },
                                        contentPadding = PaddingValues(14.dp),
                                        modifier = Modifier.testTag("exam_card_${exam.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(exam.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "${classMap[exam.classId]?.name ?: ""} · ${FormatUtils.formatDate(exam.examDate)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (isAdmin) {
                                                Row {
                                                    IconButton(
                                                        onClick = {
                                                            editingExamId = exam.id
                                                            showExamForm = true
                                                        }
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Edit,
                                                            contentDescription = stringResource(R.string.edit_exam)
                                                        )
                                                    }
                                                    IconButton(onClick = { deleteExamId = exam.id }) {
                                                        Icon(
                                                            Icons.Default.DeleteOutline,
                                                            contentDescription = stringResource(R.string.delete),
                                                            tint = MaterialTheme.colorScheme.error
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

    if (showExamForm) {
        ExamFormDialog(
            initial = editingExam,
            classes = classes,
            subjects = subjects,
            students = students,
            onCreateClass = onSaveClass,
            onDismiss = { showExamForm = false },
            onSave = {
                onSaveExam(it)
                showExamForm = false
            }
        )
    }

    if (showInlineCreateClass) {
        ClassFormDialog(
            initial = null,
            onDismiss = { showInlineCreateClass = false },
            onSave = { newClass ->
                onSaveClass?.invoke(newClass)
                showInlineCreateClass = false
                editingExamId = null
                showExamForm = true
            }
        )
    }

    if (deleteExam != null) {
        AlertDialog(
            onDismissRequest = { deleteExamId = null },
            title = { Text(stringResource(R.string.delete_exam_title)) },
            text = { Text(stringResource(R.string.delete_exam_warning, deleteExam.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteExam(deleteExam)
                        deleteExamId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteExamId = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamFormDialog(
    initial: Exam?,
    classes: List<AcademyClass>,
    subjects: List<Subject>,
    students: List<Student>,
    onCreateClass: ((AcademyClass) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (Exam) -> Unit
) {
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var classId by rememberSaveable(initial?.id) { mutableStateOf(initial?.classId ?: classes.firstOrNull()?.id ?: "") }
    var examDate by rememberSaveable(initial?.id) { mutableStateOf(initial?.examDate ?: System.currentTimeMillis()) }
    var classExpanded by remember { mutableStateOf(false) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }
    var nameErr by rememberSaveable { mutableStateOf<String?>(null) }

    val requiredMsg = stringResource(R.string.field_required)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.create_exam else R.string.edit_exam)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (classes.isEmpty()) {
                    Text(stringResource(R.string.no_classes_prompt), color = MaterialTheme.colorScheme.error)
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; nameErr = null },
                        label = { Text(stringResource(R.string.exam_name)) },
                        isError = nameErr != null,
                        supportingText = nameErr?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val selectedClass = classes.find { it.id == classId }
                    val classSubjectsList = remember(selectedClass, subjects) {
                        subjects.filter { it.classId == selectedClass?.id }
                    }
                    val classActiveStudents = remember(selectedClass, students) {
                        students.filter { it.classId == selectedClass?.id && it.status == StudentStatus.ACTIVE }
                    }
                    val configuredPreview = remember(selectedClass, classActiveStudents, classSubjectsList) {
                        SubjectCatalog.allSubjectsNeededForClassAndStudents(
                            academyClass = selectedClass,
                            classStudents = classActiveStudents,
                            existingSubjects = classSubjectsList
                        ).joinToString(", ")
                    }

                    ExposedDropdownMenuBox(
                        expanded = classExpanded,
                        onExpandedChange = { if (initial == null) classExpanded = !classExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedClass?.name ?: "",
                            onValueChange = {},
                            readOnly = true,
                            enabled = initial == null,
                            label = { Text(stringResource(R.string.select_class)) },
                            trailingIcon = {
                                if (initial == null) {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = classExpanded)
                                }
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = classExpanded,
                            onDismissRequest = { classExpanded = false }
                        ) {
                            classes.forEach { cls ->
                                DropdownMenuItem(
                                    text = { Text(cls.name) },
                                    onClick = {
                                        classId = cls.id
                                        classExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (configuredPreview.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.exam_class_subjects_preview, configuredPreview),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    DatePickerField(
                        label = stringResource(R.string.exam_date),
                        dateMillis = examDate,
                        onDateSelected = { examDate = it }
                    )
                }
            }
        },
        confirmButton = {
            if (classes.isEmpty() && onCreateClass != null) {
                Button(onClick = { showInlineCreateClass = true }) {
                    Text(stringResource(R.string.create_class_btn))
                }
            } else if (classes.isNotEmpty()) {
                Button(
                    onClick = {
                        if (name.isBlank()) {
                            nameErr = requiredMsg
                        } else if (classId.isNotBlank()) {
                            onSave(
                                if (initial != null) {
                                    initial.copy(name = name.trim(), examDate = examDate)
                                } else {
                                    Exam(name = name.trim(), classId = classId, examDate = examDate)
                                }
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )

    if (showInlineCreateClass) {
        ClassFormDialog(
            initial = null,
            onDismiss = { showInlineCreateClass = false },
            onSave = { newClass ->
                onCreateClass?.invoke(newClass)
                classId = newClass.id
                showInlineCreateClass = false
            }
        )
    }
}
