package com.example.ui.screens.trash

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.ui.components.BadgeTone
import com.example.ui.components.EmptyStateView
import com.example.ui.components.GoogleCard
import com.example.ui.components.StatusBadge
import com.example.util.FormatUtils

private enum class TrashFilter {
    ALL,
    STUDENTS,
    FINANCE,
    ACADEMICS
}

private sealed interface TrashEntry {
    val key: String
    val typeLabelRes: Int
    val badgeTone: BadgeTone
    val title: String
    val subtitle: String
    val deletedAt: Long
    val filterCategory: TrashFilter

    data class DeletedStudent(val item: Student, val className: String) : TrashEntry {
        override val key = "student_${item.id}"
        override val typeLabelRes = R.string.trash_type_student
        override val badgeTone = BadgeTone.BLUE
        override val title = item.name
        override val subtitle = listOfNotNull(
            className.takeIf { it.isNotBlank() },
            item.rollNo.takeIf { it.isNotBlank() }?.let { "#$it" }
        ).joinToString(" · ")
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.STUDENTS
    }

    data class DeletedClass(val item: AcademyClass) : TrashEntry {
        override val key = "class_${item.id}"
        override val typeLabelRes = R.string.trash_type_class
        override val badgeTone = BadgeTone.NEUTRAL
        override val title = item.name
        override val subtitle = FormatUtils.formatCurrency(item.monthlyFee)
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.ACADEMICS
    }

    data class DeletedTeacher(val item: Teacher) : TrashEntry {
        override val key = "teacher_${item.id}"
        override val typeLabelRes = R.string.trash_type_teacher
        override val badgeTone = BadgeTone.NEUTRAL
        override val title = item.name
        override val subtitle = listOfNotNull(
            item.subject.takeIf { it.isNotBlank() },
            FormatUtils.formatCurrency(item.salary)
        ).joinToString(" · ")
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.ACADEMICS
    }

    data class DeletedExam(val item: Exam, val className: String) : TrashEntry {
        override val key = "exam_${item.id}"
        override val typeLabelRes = R.string.trash_type_exam
        override val badgeTone = BadgeTone.NEUTRAL
        override val title = item.name
        override val subtitle = listOfNotNull(
            className.takeIf { it.isNotBlank() },
            FormatUtils.formatDate(item.examDate)
        ).joinToString(" · ")
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.ACADEMICS
    }

    data class DeletedFeeCharge(val item: FeeCharge, val studentName: String) : TrashEntry {
        override val key = "fee_${item.id}"
        override val typeLabelRes = R.string.trash_type_fee
        override val badgeTone = BadgeTone.AMBER
        override val title = item.title.ifBlank { item.ledgerType }
        override val subtitle = listOfNotNull(
            studentName.takeIf { it.isNotBlank() },
            FormatUtils.formatCurrency(item.netAmount)
        ).joinToString(" · ")
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.FINANCE
    }

    data class DeletedSalaryPayment(val item: SalaryPayment, val teacherName: String) : TrashEntry {
        override val key = "salary_${item.id}"
        override val typeLabelRes = R.string.trash_type_salary
        override val badgeTone = BadgeTone.AMBER
        override val title = listOfNotNull(
            teacherName.takeIf { it.isNotBlank() },
            FormatUtils.formatMonthKey(item.monthKey)
        ).joinToString(" · ")
        override val subtitle = FormatUtils.formatCurrency(item.amount)
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.FINANCE
    }

    data class DeletedLedgerEntry(val item: LedgerEntry) : TrashEntry {
        override val key = "ledger_${item.id}"
        override val typeLabelRes = R.string.trash_type_ledger
        override val badgeTone = BadgeTone.AMBER
        override val title = item.title
        override val subtitle = listOfNotNull(
            item.category.takeIf { it.isNotBlank() },
            FormatUtils.formatCurrency(item.amount)
        ).joinToString(" · ")
        override val deletedAt = item.updatedAt
        override val filterCategory = TrashFilter.FINANCE
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    deletedStudents: List<Student>,
    deletedClasses: List<AcademyClass>,
    deletedTeachers: List<Teacher>,
    deletedExams: List<Exam>,
    deletedFeeCharges: List<FeeCharge>,
    deletedSalaryPayments: List<SalaryPayment>,
    deletedLedgerEntries: List<LedgerEntry>,
    activeStudents: List<Student>,
    activeClasses: List<AcademyClass>,
    activeTeachers: List<Teacher>,
    onRestoreStudent: (Student) -> Unit,
    onPurgeStudent: (Student) -> Unit,
    onRestoreClass: (AcademyClass) -> Unit,
    onPurgeClass: (AcademyClass) -> Unit,
    onRestoreTeacher: (Teacher) -> Unit,
    onPurgeTeacher: (Teacher) -> Unit,
    onRestoreExam: (Exam) -> Unit,
    onPurgeExam: (Exam) -> Unit,
    onRestoreFeeCharge: (FeeCharge) -> Unit,
    onPurgeFeeCharge: (FeeCharge) -> Unit,
    onRestoreSalaryPayment: (SalaryPayment) -> Unit,
    onPurgeSalaryPayment: (SalaryPayment) -> Unit,
    onRestoreLedgerEntry: (LedgerEntry) -> Unit,
    onPurgeLedgerEntry: (LedgerEntry) -> Unit,
    onEmptyTrash: () -> Unit,
    onBack: () -> Unit
) {
    var selectedFilter by rememberSaveable { mutableStateOf(TrashFilter.ALL) }
    var pendingPurgeEntry by remember { mutableStateOf<TrashEntry?>(null) }
    var showEmptyConfirm by rememberSaveable { mutableStateOf(false) }

    val classNames = remember(activeClasses, deletedClasses) {
        (deletedClasses + activeClasses).associate { it.id to it.name }
    }
    val studentNames = remember(activeStudents, deletedStudents) {
        (deletedStudents + activeStudents).associate { it.id to it.name }
    }
    val teacherNames = remember(activeTeachers, deletedTeachers) {
        (deletedTeachers + activeTeachers).associate { it.id to it.name }
    }

    val allEntries = remember(
        deletedStudents,
        deletedClasses,
        deletedTeachers,
        deletedExams,
        deletedFeeCharges,
        deletedSalaryPayments,
        deletedLedgerEntries,
        classNames,
        studentNames,
        teacherNames
    ) {
        buildList {
            deletedStudents.forEach {
                add(TrashEntry.DeletedStudent(it, classNames[it.classId].orEmpty()))
            }
            deletedClasses.forEach { add(TrashEntry.DeletedClass(it)) }
            deletedTeachers.forEach { add(TrashEntry.DeletedTeacher(it)) }
            deletedExams.forEach {
                add(TrashEntry.DeletedExam(it, classNames[it.classId].orEmpty()))
            }
            deletedFeeCharges.forEach {
                add(TrashEntry.DeletedFeeCharge(it, studentNames[it.studentId].orEmpty()))
            }
            deletedSalaryPayments.forEach {
                add(TrashEntry.DeletedSalaryPayment(it, teacherNames[it.teacherId].orEmpty()))
            }
            deletedLedgerEntries.forEach { add(TrashEntry.DeletedLedgerEntry(it)) }
        }.sortedByDescending { it.deletedAt }
    }

    val filteredEntries = remember(allEntries, selectedFilter) {
        if (selectedFilter == TrashFilter.ALL) {
            allEntries
        } else {
            allEntries.filter { it.filterCategory == selectedFilter }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                actions = {
                    if (allEntries.isNotEmpty()) {
                        TextButton(
                            onClick = { showEmptyConfirm = true },
                            modifier = Modifier.testTag("trash_empty_all_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.trash_empty_all),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("trash_screen")
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedFilter == TrashFilter.ALL,
                        onClick = { selectedFilter = TrashFilter.ALL },
                        label = { Text(stringResource(R.string.trash_filter_all)) },
                        modifier = Modifier.testTag("trash_filter_all")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == TrashFilter.STUDENTS,
                        onClick = { selectedFilter = TrashFilter.STUDENTS },
                        label = { Text(stringResource(R.string.trash_filter_students)) },
                        modifier = Modifier.testTag("trash_filter_students")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == TrashFilter.FINANCE,
                        onClick = { selectedFilter = TrashFilter.FINANCE },
                        label = { Text(stringResource(R.string.trash_filter_finance)) },
                        modifier = Modifier.testTag("trash_filter_finance")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == TrashFilter.ACADEMICS,
                        onClick = { selectedFilter = TrashFilter.ACADEMICS },
                        label = { Text(stringResource(R.string.trash_filter_academics)) },
                        modifier = Modifier.testTag("trash_filter_academics")
                    )
                }
            }

            if (filteredEntries.isEmpty()) {
                EmptyStateView(
                    title = stringResource(R.string.trash_empty_title),
                    subtitle = stringResource(R.string.trash_empty_subtitle),
                    icon = Icons.Default.DeleteOutline,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                    LazyVerticalGrid(
                        columns = gridCols,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredEntries, key = { it.key }) { entry ->
                            GoogleCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusBadge(
                                        text = stringResource(entry.typeLabelRes),
                                        tone = entry.badgeTone
                                    )
                                    Text(
                                        text = FormatUtils.formatDate(entry.deletedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (entry.subtitle.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = entry.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val stackButtons = maxWidth < 330.dp
                                    val purgeBtn: @Composable (Modifier) -> Unit = { btnModifier ->
                                        OutlinedButton(
                                            onClick = { pendingPurgeEntry = entry },
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            modifier = btnModifier
                                                .heightIn(min = 48.dp)
                                                .testTag("trash_purge_${entry.key}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteForever,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.trash_delete_forever), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    val restoreBtn: @Composable (Modifier) -> Unit = { btnModifier ->
                                        Button(
                                            onClick = {
                                                when (entry) {
                                                    is TrashEntry.DeletedStudent -> onRestoreStudent(entry.item)
                                                    is TrashEntry.DeletedClass -> onRestoreClass(entry.item)
                                                    is TrashEntry.DeletedTeacher -> onRestoreTeacher(entry.item)
                                                    is TrashEntry.DeletedExam -> onRestoreExam(entry.item)
                                                    is TrashEntry.DeletedFeeCharge -> onRestoreFeeCharge(entry.item)
                                                    is TrashEntry.DeletedSalaryPayment -> onRestoreSalaryPayment(entry.item)
                                                    is TrashEntry.DeletedLedgerEntry -> onRestoreLedgerEntry(entry.item)
                                                }
                                            },
                                            modifier = btnModifier
                                                .heightIn(min = 48.dp)
                                                .testTag("trash_restore_${entry.key}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.RestoreFromTrash,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.trash_restore), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    if (stackButtons) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            restoreBtn(Modifier.fillMaxWidth())
                                            purgeBtn(Modifier.fillMaxWidth())
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            purgeBtn(Modifier.weight(1f))
                                            restoreBtn(Modifier.weight(1f))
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

    pendingPurgeEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingPurgeEntry = null },
            title = { Text(stringResource(R.string.trash_purge_confirm_title)) },
            text = { Text(stringResource(R.string.trash_purge_confirm_msg, entry.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPurgeEntry = null
                        when (entry) {
                            is TrashEntry.DeletedStudent -> onPurgeStudent(entry.item)
                            is TrashEntry.DeletedClass -> onPurgeClass(entry.item)
                            is TrashEntry.DeletedTeacher -> onPurgeTeacher(entry.item)
                            is TrashEntry.DeletedExam -> onPurgeExam(entry.item)
                            is TrashEntry.DeletedFeeCharge -> onPurgeFeeCharge(entry.item)
                            is TrashEntry.DeletedSalaryPayment -> onPurgeSalaryPayment(entry.item)
                            is TrashEntry.DeletedLedgerEntry -> onPurgeLedgerEntry(entry.item)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.trash_delete_forever))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPurgeEntry = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            title = { Text(stringResource(R.string.trash_empty_confirm_title)) },
            text = { Text(stringResource(R.string.trash_empty_confirm_msg, allEntries.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyConfirm = false
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.trash_empty_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
