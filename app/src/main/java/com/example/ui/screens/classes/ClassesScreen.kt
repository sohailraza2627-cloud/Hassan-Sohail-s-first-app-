package com.example.ui.screens.classes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Class
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AcademyClass
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import com.example.data.local.Subject
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GoogleCard
import com.example.util.FormatUtils
import com.example.util.SubjectCatalog
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassesScreen(
    classes: List<AcademyClass>,
    students: List<Student>,
    subjects: List<Subject>,
    isAdmin: Boolean = true,
    initialShowCreate: Boolean = false,
    onBack: () -> Unit,
    onClassClick: (String) -> Unit,
    onSaveClass: (AcademyClass) -> Unit,
    onDeleteClass: (AcademyClass) -> Unit
) {
    var showForm by rememberSaveable(initialShowCreate) { mutableStateOf(initialShowCreate) }
    var editingClassId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteClassId by rememberSaveable { mutableStateOf<String?>(null) }

    val editingClass = remember(editingClassId, classes) { classes.find { it.id == editingClassId } }
    val deleteClass = remember(deleteClassId, classes) { classes.find { it.id == deleteClassId } }

    val studentCountByClass = remember(students) {
        students.filter { it.status == StudentStatus.ACTIVE }.groupingBy { it.classId }.eachCount()
    }
    val passedOutCountByClass = remember(students) {
        students.filter { it.status == StudentStatus.PASSED_OUT }.groupingBy { it.classId }.eachCount()
    }
    val subjectCountByClass = remember(subjects) {
        subjects.groupingBy { it.classId }.eachCount()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.classes_title)) },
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
                        editingClassId = null
                        showForm = true
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_class_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_class))
                }
            }
        }
    ) { innerPadding ->
        if (classes.isEmpty()) {
            EmptyStateView(
                title = stringResource(R.string.classes_empty_title),
                subtitle = stringResource(R.string.classes_empty_subtitle),
                icon = Icons.Default.Class,
                modifier = Modifier.padding(innerPadding),
                actionLabel = if (isAdmin) stringResource(R.string.create_class_btn) else null,
                onActionClick = {
                    editingClassId = null
                    showForm = true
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
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = innerPadding.calculateTopPadding() + 12.dp,
                        bottom = innerPadding.calculateBottomPadding() + 88.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(classes, key = { it.id }) { cls ->
                    val studentCount = studentCountByClass[cls.id] ?: 0
                    val alumniCount = passedOutCountByClass[cls.id] ?: 0
                    val subjectCount = maxOf(
                        subjectCountByClass[cls.id] ?: 0,
                        SubjectCatalog.classConfiguredSubjects(cls).size
                    )
                    val compulsoryLabel = remember(cls) {
                        SubjectCatalog.compulsorySubjectsForClass(cls).joinToString(", ")
                    }
                    val statsSuffix = if (alumniCount > 0) {
                        stringResource(R.string.classes_stats_with_alumni, studentCount, alumniCount, subjectCount)
                    } else {
                        stringResource(R.string.classes_stats_no_alumni, studentCount, subjectCount)
                    }
                    GoogleCard(
                        onClick = { onClassClick(cls.id) },
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.testTag("class_card_${cls.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cls.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(
                                        R.string.classes_card_subtitle,
                                        FormatUtils.formatCurrency(cls.monthlyFee),
                                        statsSuffix
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.class_subjects_preview, compulsoryLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (isAdmin) {
                                Row {
                                    IconButton(
                                        onClick = {
                                            editingClassId = cls.id
                                            showForm = true
                                        },
                                        modifier = Modifier.testTag("edit_class_${cls.id}")
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_class))
                                    }
                                    IconButton(onClick = { deleteClassId = cls.id }) {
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

    if (showForm) {
        ClassFormDialog(
            initial = editingClass,
            onDismiss = { showForm = false },
            onSave = {
                onSaveClass(it)
                showForm = false
            }
        )
    }

    if (deleteClass != null) {
        AlertDialog(
            onDismissRequest = { deleteClassId = null },
            title = { Text(stringResource(R.string.delete_class_title)) },
            text = { Text(stringResource(R.string.delete_class_warning)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteClass(deleteClass)
                        deleteClassId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteClassId = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassFormDialog(
    initial: AcademyClass?,
    onDismiss: () -> Unit,
    onSave: (AcademyClass) -> Unit
) {
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var feeStr by rememberSaveable(initial?.id) { mutableStateOf(initial?.monthlyFee?.toString() ?: "") }
    var additionalCompulsory by rememberSaveable(initial?.id) {
        mutableStateOf(
            SubjectCatalog.normalizeAdditionalCompulsory(initial?.additionalCompulsorySubject)
        )
    }
    var customInput by rememberSaveable(initial?.id) { mutableStateOf("") }
    val customSubjects = remember(initial?.id) {
        mutableStateListOf<String>().apply {
            addAll(SubjectCatalog.customSubjectsForClass(initial))
        }
    }

    var nameErr by rememberSaveable { mutableStateOf<String?>(null) }
    var feeErr by rememberSaveable { mutableStateOf<String?>(null) }
    var customErr by rememberSaveable { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)

    val currentCompulsory = remember(additionalCompulsory) {
        SubjectCatalog.COMPULSORY_BASE + SubjectCatalog.normalizeAdditionalCompulsory(additionalCompulsory)
    }

    fun addCustomSubjectIfValid() {
        val parsedEntries = SubjectCatalog.parseSubjects(customInput)
        if (parsedEntries.isEmpty()) return
        var skippedDuplicate: String? = null
        parsedEntries.forEach { entry ->
            val alreadyCompulsory = currentCompulsory.any { it.equals(entry, ignoreCase = true) }
            val alreadyCustom = customSubjects.any { it.equals(entry, ignoreCase = true) }
            if (alreadyCompulsory || alreadyCustom) {
                if (skippedDuplicate == null) skippedDuplicate = entry
            } else {
                customSubjects.add(entry)
            }
        }
        customErr = if (parsedEntries.size == 1 && skippedDuplicate != null) {
            context.getString(R.string.class_custom_subject_duplicate, skippedDuplicate)
        } else {
            null
        }
        customInput = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.add_class else R.string.edit_class)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameErr = null },
                    label = { Text(stringResource(R.string.class_name)) },
                    isError = nameErr != null,
                    supportingText = nameErr?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_name_input")
                )
                OutlinedTextField(
                    value = feeStr,
                    onValueChange = { feeStr = it; feeErr = null },
                    label = { Text(stringResource(R.string.class_monthly_fee)) },
                    isError = feeErr != null,
                    supportingText = feeErr?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_fee_input")
                )

                HorizontalDivider()

                // Auto-included Compulsory Subjects
                Text(
                    text = stringResource(R.string.class_compulsory_auto_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SubjectCatalog.COMPULSORY_BASE.forEach { subject ->
                        AssistChip(
                            onClick = {},
                            enabled = false,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(subject) }
                        )
                    }
                }

                // Explicit Additional Compulsory Selection: Islamiyat OR Pak Studies
                Text(
                    text = stringResource(R.string.class_additional_compulsory_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SubjectCatalog.ADDITIONAL_COMPULSORY_OPTIONS.forEach { option ->
                        val selected = additionalCompulsory.equals(option, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                additionalCompulsory = option
                                customSubjects.removeAll { it.equals(option, ignoreCase = true) }
                                customErr = null
                            },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            label = { Text(option, maxLines = 1) },
                            modifier = Modifier.testTag("class_compulsory_${option.lowercase().replace(" ", "_")}")
                        )
                    }
                }

                // Optional Extra / Elective Subjects (Unlimited)
                Text(
                    text = stringResource(R.string.class_custom_subjects_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it; customErr = null },
                        placeholder = { Text(stringResource(R.string.class_custom_subject_hint)) },
                        isError = customErr != null,
                        supportingText = customErr?.let { { Text(it) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addCustomSubjectIfValid() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("class_custom_subject_input")
                    )
                    FilledTonalIconButton(
                        onClick = { addCustomSubjectIfValid() },
                        enabled = customInput.isNotBlank(),
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .testTag("add_custom_subject_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_subject))
                    }
                }

                // Quick-add chips for common elective subjects (toggleable, unlimited)
                Text(
                    text = stringResource(R.string.class_quick_add_electives),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SubjectCatalog.ALL_ELECTIVES.forEach { preset ->
                        val added = customSubjects.any { it.equals(preset, ignoreCase = true) }
                        FilterChip(
                            selected = added,
                            onClick = {
                                customErr = null
                                if (added) {
                                    customSubjects.removeAll { it.equals(preset, ignoreCase = true) }
                                } else {
                                    customSubjects.add(preset)
                                }
                            },
                            leadingIcon = if (added) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            label = { Text(preset) },
                            modifier = Modifier.testTag("quick_subject_${preset.lowercase().replace(" ", "_")}")
                        )
                    }
                }

                val extraCustomOnly = customSubjects.filterNot { sub ->
                    SubjectCatalog.ALL_ELECTIVES.any { it.equals(sub, ignoreCase = true) }
                }
                if (extraCustomOnly.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        extraCustomOnly.forEach { sub ->
                            InputChip(
                                selected = true,
                                onClick = { customSubjects.remove(sub) },
                                label = { Text(sub) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.delete),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    addCustomSubjectIfValid()
                    var valid = true
                    if (name.isBlank()) { nameErr = requiredMsg; valid = false }
                    val fee = feeStr.trim().toLongOrNull()
                    if (fee == null || fee < 0L) { feeErr = invalidAmountMsg; valid = false }
                    if (valid && fee != null) {
                        onSave(
                            AcademyClass(
                                id = initial?.id ?: UUID.randomUUID().toString(),
                                name = name.trim(),
                                monthlyFee = fee,
                                additionalCompulsorySubject = additionalCompulsory,
                                customSubjects = SubjectCatalog.serializeSubjects(customSubjects),
                                createdAt = initial?.createdAt ?: System.currentTimeMillis()
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("save_class_btn")
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
