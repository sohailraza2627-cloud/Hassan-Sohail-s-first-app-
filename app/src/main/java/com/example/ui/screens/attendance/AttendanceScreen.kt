package com.example.ui.screens.attendance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.ui.components.*
import com.example.ui.screens.classes.ClassFormDialog
import com.example.ui.theme.*
import com.example.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(
    classes: List<AcademyClass>,
    students: List<Student>,
    allAttendanceRecords: List<AttendanceRecord>,
    selectedClassId: String?,
    selectedDateKey: String,
    draftList: List<Pair<Student, String>>,
    isLoading: Boolean,
    isAdmin: Boolean = true,
    canMarkAttendance: Boolean = true,
    onSelectClass: (String) -> Unit,
    onSelectDate: (String) -> Unit,
    onSetStatus: (String, String) -> Unit,
    onToggleStatus: (String) -> Unit,
    onMarkAllPresent: () -> Unit,
    onSaveAttendance: () -> Unit,
    onSaveClass: ((AcademyClass) -> Unit)? = null,
    onAddStudentClick: () -> Unit = {},
    onSendAttendanceWhatsApp: (Student, String, String, String) -> Unit = { _, _, _, _ -> }
) {
    val allowMarking = isAdmin || canMarkAttendance
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var reportMonthKey by rememberSaveable { mutableStateOf(FormatUtils.currentMonthKey()) }
    var classDropdownExpanded by remember { mutableStateOf(false) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }
    var statusFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, PRESENT, ABSENT, LEAVE

    val selectedClass = remember(classes, selectedClassId) {
        classes.find { it.id == selectedClassId } ?: classes.firstOrNull()
    }
    val todayKey = remember { FormatUtils.currentDateKey() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("attendance_screen")
    ) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.tab_daily_mark)) },
                modifier = Modifier.testTag("att_tab_daily")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.tab_monthly_report)) },
                modifier = Modifier.testTag("att_tab_monthly")
            )
        }

        if (classes.isEmpty()) {
            EmptyStateView(
                title = stringResource(R.string.classes_empty_title),
                subtitle = stringResource(R.string.no_classes_prompt),
                icon = Icons.Default.EventAvailable,
                modifier = Modifier.padding(bottom = LocalFloatingBarBottomPadding.current),
                actionLabel = if (isAdmin && onSaveClass != null) stringResource(R.string.create_class_btn) else null,
                onActionClick = { showInlineCreateClass = true }
            )
            if (showInlineCreateClass) {
                ClassFormDialog(
                    initial = null,
                    onDismiss = { showInlineCreateClass = false },
                    onSave = { newClass ->
                        onSaveClass?.invoke(newClass)
                        onSelectClass(newClass.id)
                        showInlineCreateClass = false
                    }
                )
            }
            return
        }

        // Class selector common to both tabs
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = classDropdownExpanded,
                onExpandedChange = { classDropdownExpanded = !classDropdownExpanded }
            ) {
                OutlinedTextField(
                    value = selectedClass?.name ?: "",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.select_class)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classDropdownExpanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("att_class_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = classDropdownExpanded,
                    onDismissRequest = { classDropdownExpanded = false }
                ) {
                    classes.forEach { cls ->
                        DropdownMenuItem(
                            text = { Text(cls.name) },
                            onClick = {
                                onSelectClass(cls.id)
                                classDropdownExpanded = false
                            }
                        )
                    }
                }
            }
        }

        if (selectedTab == 0) {
            // Daily Marking
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val compactControls = maxWidth < 360.dp
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = { onSelectDate(FormatUtils.shiftDateKey(selectedDateKey, -1)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.attendance_prev_day)
                                )
                            }
                            val selectedDateMillis = remember(selectedDateKey) { FormatUtils.fromDateKey(selectedDateKey) }
                            DatePickerField(
                                label = stringResource(R.string.select_date),
                                dateMillis = selectedDateMillis,
                                onDateSelected = { millis -> onSelectDate(FormatUtils.toDateKey(millis)) },
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalIconButton(
                                onClick = { onSelectDate(FormatUtils.shiftDateKey(selectedDateKey, 1)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.attendance_next_day)
                                )
                            }
                            if (!compactControls && selectedDateKey != todayKey) {
                                AssistChip(
                                    onClick = { onSelectDate(todayKey) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.attendance_today_chip),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }

                        if (compactControls && selectedDateKey != todayKey) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                AssistChip(
                                    onClick = { onSelectDate(todayKey) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.attendance_today_chip),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                val (presentCount, absentCount, leaveCount) = remember(draftList) {
                    var p = 0
                    var a = 0
                    var l = 0
                    for (entry in draftList) {
                        when (entry.second) {
                            AttendanceStatus.PRESENT -> p++
                            AttendanceStatus.ABSENT -> a++
                            AttendanceStatus.LEAVE -> l++
                        }
                    }
                    Triple(p, a, l)
                }
                val displayedDrafts = remember(draftList, statusFilter) {
                    if (statusFilter == "ALL") draftList
                    else draftList.filter { it.second == statusFilter }
                }

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackMarkAll = maxWidth < 380.dp && allowMarking
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                item {
                                    FilterChip(
                                        selected = statusFilter == "ALL",
                                        onClick = { statusFilter = "ALL" },
                                        label = { Text(stringResource(R.string.attendance_filter_all, draftList.size)) }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = statusFilter == AttendanceStatus.PRESENT,
                                        onClick = {
                                            statusFilter = if (statusFilter == AttendanceStatus.PRESENT) "ALL" else AttendanceStatus.PRESENT
                                        },
                                        label = { Text(stringResource(R.string.attendance_chip_present, presentCount)) }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = statusFilter == AttendanceStatus.ABSENT,
                                        onClick = {
                                            statusFilter = if (statusFilter == AttendanceStatus.ABSENT) "ALL" else AttendanceStatus.ABSENT
                                        },
                                        label = { Text(stringResource(R.string.attendance_chip_absent, absentCount)) }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = statusFilter == AttendanceStatus.LEAVE,
                                        onClick = {
                                            statusFilter = if (statusFilter == AttendanceStatus.LEAVE) "ALL" else AttendanceStatus.LEAVE
                                        },
                                        label = { Text(stringResource(R.string.attendance_chip_leave, leaveCount)) }
                                    )
                                }
                            }
                            if (allowMarking && !stackMarkAll) {
                                TextButton(
                                    onClick = onMarkAllPresent,
                                    enabled = draftList.isNotEmpty(),
                                    modifier = Modifier.testTag("mark_all_present_btn")
                                ) {
                                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.mark_all_present), maxLines = 1)
                                }
                            }
                        }
                        if (allowMarking && stackMarkAll) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = onMarkAllPresent,
                                    enabled = draftList.isNotEmpty(),
                                    modifier = Modifier.testTag("mark_all_present_btn")
                                ) {
                                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.mark_all_present), maxLines = 1)
                                }
                            }
                        }
                    }
                }

                if (!allowMarking) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("attendance_view_only_banner")
                    ) {
                        Text(
                            text = stringResource(R.string.teacher_attendance_view_only_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (isLoading) {
                    LoadingStateView(modifier = Modifier.weight(1f))
                } else if (draftList.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.attendance_empty_students),
                        icon = Icons.Default.EventAvailable,
                        modifier = Modifier.weight(1f),
                        actionLabel = if (isAdmin) stringResource(R.string.add_student) else null,
                        onActionClick = onAddStudentClick
                    )
                } else if (displayedDrafts.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.no_data),
                        icon = Icons.Default.EventAvailable,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                        LazyVerticalGrid(
                            columns = gridCols,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(
                                bottom = if (allowMarking) 12.dp else 16.dp + LocalFloatingBarBottomPadding.current
                            )
                        ) {
                            items(displayedDrafts, key = { it.first.id }) { (student, status) ->
                                AttendanceStudentRow(
                                    student = student,
                                    status = status,
                                    enabled = allowMarking,
                                    onToggle = { if (allowMarking) onToggleStatus(student.id) },
                                    onSelectStatus = { if (allowMarking) onSetStatus(student.id, it) },
                                    onWhatsAppClick = {
                                        onSendAttendanceWhatsApp(
                                            student,
                                            selectedClass?.name ?: "",
                                            FormatUtils.formatDateKey(selectedDateKey),
                                            status
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (allowMarking) {
                        Button(
                            onClick = onSaveAttendance,
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp + LocalFloatingBarBottomPadding.current)
                                .heightIn(min = 52.dp)
                                .testTag("save_attendance_btn")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.save_attendance))
                        }
                    }
                }
            }
        } else {
            // Monthly Report
            val activeClassStudents = remember(students, selectedClass) {
                students.filter { it.classId == selectedClass?.id && it.status == StudentStatus.ACTIVE }
                    .sortedBy { it.rollNo }
            }
            val classMonthRecords = remember(allAttendanceRecords, selectedClass, reportMonthKey) {
                allAttendanceRecords.filter {
                    it.classId == selectedClass?.id && it.monthKey == reportMonthKey
                }.groupBy { it.studentId }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MonthSwitcher(
                    monthKey = reportMonthKey,
                    onMonthChange = { reportMonthKey = it },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                if (activeClassStudents.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.attendance_empty_students),
                        actionLabel = if (isAdmin) stringResource(R.string.add_student) else null,
                        onActionClick = onAddStudentClick
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                        LazyVerticalGrid(
                            columns = gridCols,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 24.dp + LocalFloatingBarBottomPadding.current)
                        ) {
                            items(activeClassStudents, key = { it.id }) { student ->
                                val recs = classMonthRecords[student.id].orEmpty()
                                val (p, a, l) = remember(recs) {
                                    var pr = 0
                                    var ab = 0
                                    var lv = 0
                                    for (r in recs) {
                                        when (r.status) {
                                            AttendanceStatus.PRESENT -> pr++
                                            AttendanceStatus.ABSENT -> ab++
                                            AttendanceStatus.LEAVE -> lv++
                                        }
                                    }
                                    Triple(pr, ab, lv)
                                }
                                val total = recs.size
                                val pct = if (total == 0) 0 else (p * 100.0 / total).toInt()

                                GoogleCard(contentPadding = PaddingValues(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        ColoredInitialAvatar(
                                            name = student.name,
                                            photoPath = student.photoPath,
                                            size = 40.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = student.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.attendance_monthly_summary_line,
                                                    p,
                                                    a,
                                                    l,
                                                    stringResource(R.string.working_days, total)
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        StatusBadge(
                                            text = if (total == 0) "—" else "$pct%",
                                            tone = when {
                                                total == 0 -> BadgeTone.NEUTRAL
                                                pct >= 75 -> BadgeTone.GREEN
                                                pct >= 50 -> BadgeTone.AMBER
                                                else -> BadgeTone.RED
                                            }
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

@Composable
private fun AttendanceStudentRow(
    student: Student,
    status: String,
    enabled: Boolean = true,
    onToggle: () -> Unit,
    onSelectStatus: (String) -> Unit,
    onWhatsAppClick: () -> Unit
) {
    GoogleCard(
        onClick = if (enabled) onToggle else null,
        border = if (status == AttendanceStatus.ABSENT) {
            BorderStroke(1.2.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
        } else null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = Modifier.testTag("att_row_${student.id}")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ColoredInitialAvatar(
                    name = student.name,
                    photoPath = student.photoPath,
                    size = 40.dp
                )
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onWhatsAppClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("att_wa_${student.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = stringResource(R.string.wa_send_attendance_alert),
                        tint = when (status) {
                            AttendanceStatus.ABSENT -> MaterialTheme.colorScheme.error
                            AttendanceStatus.LEAVE -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AttendancePillButton(
                    label = stringResource(R.string.present_short),
                    selected = status == AttendanceStatus.PRESENT,
                    tone = BadgeTone.GREEN,
                    enabled = enabled,
                    onClick = { onSelectStatus(AttendanceStatus.PRESENT) },
                    testTag = "att_p_${student.id}",
                    modifier = Modifier.weight(1f)
                )
                AttendancePillButton(
                    label = stringResource(R.string.absent_short),
                    selected = status == AttendanceStatus.ABSENT,
                    tone = BadgeTone.RED,
                    enabled = enabled,
                    onClick = { onSelectStatus(AttendanceStatus.ABSENT) },
                    testTag = "att_a_${student.id}",
                    modifier = Modifier.weight(1f)
                )
                AttendancePillButton(
                    label = stringResource(R.string.leave_short),
                    selected = status == AttendanceStatus.LEAVE,
                    tone = BadgeTone.AMBER,
                    enabled = enabled,
                    onClick = { onSelectStatus(AttendanceStatus.LEAVE) },
                    testTag = "att_l_${student.id}",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AttendancePillButton(
    label: String,
    selected: Boolean,
    tone: BadgeTone,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (bg, fg) = if (selected) {
        when (tone) {
            BadgeTone.GREEN -> if (isDark) StatusGreenDarkBg to StatusGreenDarkText else StatusGreenBg to StatusGreenText
            BadgeTone.RED -> if (isDark) StatusRedDarkBg to StatusRedDarkText else StatusRedBg to StatusRedText
            BadgeTone.AMBER -> if (isDark) StatusAmberDarkBg to StatusAmberDarkText else StatusAmberBg to StatusAmberText
            else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        }
    } else {
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = if (selected) BorderStroke(1.dp, fg.copy(alpha = 0.5f)) else null,
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg
            )
        }
    }
}
