package com.example.ui.screens.fees

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.data.repository.ReceiptResult
import com.example.ui.components.*
import com.example.ui.screens.classes.ClassFormDialog
import com.example.ui.theme.StatusGreenDarkText
import com.example.ui.theme.StatusGreenText
import com.example.ui.theme.StatusRedDarkText
import com.example.ui.theme.StatusRedText
import com.example.ui.viewmodel.DataLoadState
import com.example.util.FormatUtils

private sealed interface ActiveCollectTarget {
    data class Tuition(
        val student: Student,
        val currentCharge: FeeCharge,
        val arrears: Long
    ) : ActiveCollectTarget

    data class SingleCharge(
        val student: Student,
        val charge: FeeCharge
    ) : ActiveCollectTarget
}

@Composable
fun FeesScreen(
    initialTab: Int = 0,
    requestedTabVersion: Int = 0,
    onConsumeRequestedTab: () -> Unit = {},
    isAdmin: Boolean = true,
    feeChargesState: DataLoadState<List<FeeCharge>>,
    students: List<Student>,
    classes: List<AcademyClass>,
    exams: List<Exam>,
    profile: AcademyProfile,
    onGenerateMonthlyTuition: (monthKey: String, classId: String?, onDone: (Int, Int) -> Unit) -> Unit,
    onCreatePaperFeeBatch: (classId: String, title: String, amount: Long, dueDate: Long, onDone: (Int, Int) -> Unit) -> Unit,
    onCreateOtherFee: (studentId: String, subType: String, title: String, amount: Long, discount: Long, dueDate: Long) -> Unit,
    onCollectTuitionFifo: (studentId: String, targetChargeId: String?, amount: Long, discount: Long, paidDate: Long, notes: String, onSuccess: (ReceiptResult) -> Unit, onError: (String) -> Unit) -> Unit,
    onCollectSingleCharge: (chargeId: String, amount: Long, discount: Long, paidDate: Long, notes: String, onSuccess: (ReceiptResult) -> Unit, onError: (String) -> Unit) -> Unit,
    onDeleteCharge: (FeeCharge) -> Unit,
    onSaveClass: ((AcademyClass) -> Unit)? = null,
    onAddStudentClick: () -> Unit = {},
    onShowMessage: (String) -> Unit,
    onSendFeeWhatsApp: (student: Student, tuitionPending: Long, paperPending: Long, otherPending: Long) -> Unit = { _, _, _, _ -> }
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab) }
    LaunchedEffect(requestedTabVersion) {
        if (requestedTabVersion > 0) {
            selectedTab = initialTab
            onConsumeRequestedTab()
        }
    }
    var selectedMonthKey by rememberSaveable { mutableStateOf(FormatUtils.currentMonthKey()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedClassId by rememberSaveable { mutableStateOf<String?>(null) }
    var tuitionStatusFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, PENDING, PAID
    var paperPendingOnly by rememberSaveable { mutableStateOf(true) }
    var defaulterLedgerTab by rememberSaveable { mutableIntStateOf(0) } // 0 Tuition, 1 Paper, 2 Other

    var showPaperFeeCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showOtherFeeCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteCharge by remember { mutableStateOf<FeeCharge?>(null) }
    var activeCollectTarget by remember { mutableStateOf<ActiveCollectTarget?>(null) }
    var latestReceipt by remember { mutableStateOf<ReceiptResult?>(null) }

    val studentMap = remember(students) { students.associateBy { it.id } }
    val classMap = remember(classes) { classes.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("fees_screen")
    ) {
        val tabs = listOf(
            stringResource(R.string.tab_tuition),
            stringResource(R.string.tab_paper_fee),
            stringResource(R.string.tab_other_fees),
            stringResource(R.string.tab_defaulters)
        )
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 8.dp
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("fees_tab_$idx")
                )
            }
        }

        when (feeChargesState) {
            is DataLoadState.Loading -> LoadingStateView()
            is DataLoadState.Error -> ErrorStateView(feeChargesState.message)
            is DataLoadState.Success -> {
                val allCharges = feeChargesState.data

                fun triggerWhatsAppForStudent(student: Student) {
                    val stCharges = allCharges.filter { it.studentId == student.id }
                    val tDue = stCharges.filter { it.ledgerType == FeeLedgerType.TUITION }.sumOf { it.remainingAmount }
                    val pDue = stCharges.filter { it.ledgerType == FeeLedgerType.PAPER_FEE }.sumOf { it.remainingAmount }
                    val oDue = stCharges.filter { it.ledgerType == FeeLedgerType.OTHER }.sumOf { it.remainingAmount }
                    onSendFeeWhatsApp(student, tDue, pDue, oDue)
                }

                when (selectedTab) {
                    0 -> TuitionLedgerTab(
                        isAdmin = isAdmin,
                        allCharges = allCharges,
                        students = students,
                        studentMap = studentMap,
                        classes = classes,
                        classMap = classMap,
                        monthKey = selectedMonthKey,
                        searchQuery = searchQuery,
                        selectedClassId = selectedClassId,
                        statusFilter = tuitionStatusFilter,
                        onMonthChange = { selectedMonthKey = it },
                        onSearchChange = { searchQuery = it },
                        onClassFilterChange = { selectedClassId = it },
                        onStatusFilterChange = { tuitionStatusFilter = it },
                        onGenerateMonthlyFees = {
                            onGenerateMonthlyTuition(selectedMonthKey, selectedClassId) { _, _ -> }
                        },
                        onCreateClassClick = { showInlineCreateClass = true },
                        onAddStudentClick = onAddStudentClick,
                        onCollectClick = { student, charge, arrears ->
                            activeCollectTarget = ActiveCollectTarget.Tuition(student, charge, arrears)
                        },
                        onDeleteCharge = { pendingDeleteCharge = it },
                        onWhatsAppClick = ::triggerWhatsAppForStudent
                    )

                    1 -> PaperFeeLedgerTab(
                        isAdmin = isAdmin,
                        allCharges = allCharges,
                        hasStudents = students.isNotEmpty(),
                        studentMap = studentMap,
                        classes = classes,
                        classMap = classMap,
                        searchQuery = searchQuery,
                        selectedClassId = selectedClassId,
                        pendingOnly = paperPendingOnly,
                        onSearchChange = { searchQuery = it },
                        onClassFilterChange = { selectedClassId = it },
                        onPendingToggle = { paperPendingOnly = !paperPendingOnly },
                        onCreatePaperFeesClick = { showPaperFeeCreateDialog = true },
                        onCreateClassClick = { showInlineCreateClass = true },
                        onAddStudentClick = onAddStudentClick,
                        onCollectClick = { student, charge ->
                            activeCollectTarget = ActiveCollectTarget.SingleCharge(student, charge)
                        },
                        onDeleteCharge = { pendingDeleteCharge = it },
                        onWhatsAppClick = ::triggerWhatsAppForStudent
                    )

                    2 -> OtherFeesLedgerTab(
                        isAdmin = isAdmin,
                        allCharges = allCharges,
                        studentMap = studentMap,
                        classMap = classMap,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        onAddOtherFeeClick = { showOtherFeeCreateDialog = true },
                        onCollectClick = { student, charge ->
                            activeCollectTarget = ActiveCollectTarget.SingleCharge(student, charge)
                        },
                        onDeleteCharge = { pendingDeleteCharge = it },
                        onWhatsAppClick = ::triggerWhatsAppForStudent
                    )

                    3 -> DefaultersTab(
                        isAdmin = isAdmin,
                        allCharges = allCharges,
                        studentMap = studentMap,
                        classMap = classMap,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        ledgerSegment = defaulterLedgerTab,
                        onSegmentChange = { defaulterLedgerTab = it },
                        onCollectTuition = { student, latestCharge, arrears ->
                            activeCollectTarget = ActiveCollectTarget.Tuition(student, latestCharge, arrears)
                        },
                        onCollectSingle = { student, charge ->
                            activeCollectTarget = ActiveCollectTarget.SingleCharge(student, charge)
                        },
                        onWhatsAppClick = ::triggerWhatsAppForStudent
                    )
                }
            }
        }
    }

    if (showPaperFeeCreateDialog) {
        CreatePaperFeeDialog(
            classes = classes,
            exams = exams,
            onCreateClass = onSaveClass,
            onDismiss = { showPaperFeeCreateDialog = false },
            onCreate = { classId, title, amount, dueDate ->
                onCreatePaperFeeBatch(classId, title, amount, dueDate) { _, _ -> }
                showPaperFeeCreateDialog = false
            }
        )
    }

    if (showOtherFeeCreateDialog) {
        CreateOtherFeeDialog(
            students = students.filter { it.status == StudentStatus.ACTIVE },
            classMap = classMap,
            onAddStudentClick = onAddStudentClick,
            onDismiss = { showOtherFeeCreateDialog = false },
            onCreate = { studentId, subType, title, amount, discount, dueDate ->
                onCreateOtherFee(studentId, subType, title, amount, discount, dueDate)
                showOtherFeeCreateDialog = false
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
            }
        )
    }

    when (val target = activeCollectTarget) {
        is ActiveCollectTarget.Tuition -> {
            FeeCollectSheet(
                student = target.student,
                className = classMap[target.student.classId]?.name ?: "",
                title = target.currentCharge.title,
                currentChargeDue = target.currentCharge.remainingAmount,
                arrearsDue = target.arrears,
                isTuitionWithArrears = true,
                onDismiss = { activeCollectTarget = null },
                onSubmit = { amount, discount, paidDate, notes ->
                    onCollectTuitionFifo(
                        target.student.id,
                        target.currentCharge.id,
                        amount,
                        discount,
                        paidDate,
                        notes,
                        { receipt ->
                            activeCollectTarget = null
                            latestReceipt = receipt
                        },
                        { err -> onShowMessage(err) }
                    )
                }
            )
        }
        is ActiveCollectTarget.SingleCharge -> {
            FeeCollectSheet(
                student = target.student,
                className = classMap[target.student.classId]?.name ?: "",
                title = target.charge.title,
                currentChargeDue = target.charge.remainingAmount,
                arrearsDue = 0L,
                isTuitionWithArrears = false,
                onDismiss = { activeCollectTarget = null },
                onSubmit = { amount, discount, paidDate, notes ->
                    onCollectSingleCharge(
                        target.charge.id,
                        amount,
                        discount,
                        paidDate,
                        notes,
                        { receipt ->
                            activeCollectTarget = null
                            latestReceipt = receipt
                        },
                        { err -> onShowMessage(err) }
                    )
                }
            )
        }
        null -> Unit
    }

    latestReceipt?.let { receipt ->
        ReceiptPreviewSheet(
            receipt = receipt,
            profile = profile,
            onDismiss = { latestReceipt = null }
        )
    }

    pendingDeleteCharge?.let { charge ->
        val stName = studentMap[charge.studentId]?.name ?: ""
        AlertDialog(
            onDismissRequest = { pendingDeleteCharge = null },
            title = { Text(stringResource(R.string.delete_fee_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.delete_fee_warning,
                        charge.title,
                        FormatUtils.formatCurrency(charge.netAmount),
                        stName
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCharge(charge)
                        pendingDeleteCharge = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCharge = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun TuitionLedgerTab(
    isAdmin: Boolean,
    allCharges: List<FeeCharge>,
    students: List<Student>,
    studentMap: Map<String, Student>,
    classes: List<AcademyClass>,
    classMap: Map<String, AcademyClass>,
    monthKey: String,
    searchQuery: String,
    selectedClassId: String?,
    statusFilter: String,
    onMonthChange: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onClassFilterChange: (String?) -> Unit,
    onStatusFilterChange: (String) -> Unit,
    onGenerateMonthlyFees: () -> Unit,
    onCreateClassClick: () -> Unit,
    onAddStudentClick: () -> Unit,
    onCollectClick: (Student, FeeCharge, Long) -> Unit,
    onDeleteCharge: (FeeCharge) -> Unit,
    onWhatsAppClick: (Student) -> Unit
) {
    val tuitionCharges = remember(allCharges) {
        allCharges.filter { it.ledgerType == FeeLedgerType.TUITION }
    }
    val baseMonthCharges = remember(tuitionCharges, monthKey, selectedClassId, searchQuery, studentMap) {
        val q = searchQuery.trim()
        tuitionCharges.filter { c ->
            val st = studentMap[c.studentId]
            val matchesMonth = c.monthKey == monthKey
            val matchesClass = selectedClassId == null || c.classId == selectedClassId
            val matchesQuery = q.isEmpty() ||
                (st?.name?.contains(q, ignoreCase = true) == true) ||
                (st?.rollNo?.contains(q, ignoreCase = true) == true)
            matchesMonth && matchesClass && matchesQuery
        }
    }
    val monthCharges = remember(baseMonthCharges, statusFilter) {
        when (statusFilter) {
            "PENDING" -> baseMonthCharges.filter { it.remainingAmount > 0L }
            "PAID" -> baseMonthCharges.filter { it.remainingAmount == 0L }
            else -> baseMonthCharges
        }
    }

    // Arrears per student strictly from earlier months (< monthKey)
    val arrearsByStudent = remember(tuitionCharges, monthKey) {
        tuitionCharges
            .filter { (it.monthKey ?: "") < monthKey && it.remainingAmount > 0L }
            .groupBy { it.studentId }
            .mapValues { (_, list) -> list.sumOf { it.remainingAmount } }
    }

    val (totalBilled, totalCollected, totalPending) = remember(baseMonthCharges) {
        var billed = 0L
        var collected = 0L
        var pending = 0L
        for (c in baseMonthCharges) {
            billed += c.netAmount
            collected += c.paidAmount
            pending += c.remainingAmount
        }
        Triple(billed, collected, pending)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
        LazyVerticalGrid(
            columns = gridCols,
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MonthSwitcher(
                        monthKey = monthKey,
                        onMonthChange = onMonthChange,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (isAdmin) {
                        Button(
                            onClick = onGenerateMonthlyFees,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("generate_monthly_fees_btn")
                        ) {
                            Icon(Icons.Default.AddCard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.generate_monthly_fees),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                LedgerSummaryCard(billed = totalBilled, collected = totalCollected, pending = totalPending)
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchPillBar(
                    query = searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = stringResource(R.string.search_students_hint)
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = statusFilter == "ALL",
                                onClick = { onStatusFilterChange("ALL") },
                                label = { Text(stringResource(R.string.all)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = statusFilter == "PENDING",
                                onClick = {
                                    onStatusFilterChange(if (statusFilter == "PENDING") "ALL" else "PENDING")
                                },
                                label = { Text(stringResource(R.string.fees_status_pending)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = statusFilter == "PAID",
                                onClick = {
                                    onStatusFilterChange(if (statusFilter == "PAID") "ALL" else "PAID")
                                },
                                label = { Text(stringResource(R.string.fees_status_paid)) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedClassId == null,
                                onClick = { onClassFilterChange(null) },
                                label = { Text(stringResource(R.string.filter_all_classes)) }
                            )
                        }
                        items(classes, key = { it.id }) { cls ->
                            FilterChip(
                                selected = selectedClassId == cls.id,
                                onClick = { onClassFilterChange(if (selectedClassId == cls.id) null else cls.id) },
                                label = { Text(cls.name) }
                            )
                        }
                    }
                }
            }

            if (monthCharges.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val (actionLabel, actionClick) = when {
                        !isAdmin -> null to null
                        classes.isEmpty() -> stringResource(R.string.create_class_btn) to onCreateClassClick
                        students.isEmpty() -> stringResource(R.string.add_student) to onAddStudentClick
                        else -> stringResource(R.string.generate_monthly_fees) to onGenerateMonthlyFees
                    }
                    EmptyStateView(
                        title = when {
                            classes.isEmpty() -> stringResource(R.string.no_classes_prompt)
                            students.isEmpty() -> stringResource(R.string.students_empty_title)
                            else -> stringResource(R.string.tuition_empty)
                        },
                        icon = Icons.Default.Payments,
                        actionLabel = actionLabel,
                        onActionClick = actionClick
                    )
                }
            } else {
                items(monthCharges, key = { it.id }) { charge ->
                    val student = studentMap[charge.studentId] ?: return@items
                    val arrears = arrearsByStudent[student.id] ?: 0L
                    val totalPayable = charge.remainingAmount + arrears
                    val statusLabel = when (charge.status) {
                        FeeStatus.PAID -> stringResource(R.string.status_paid)
                        FeeStatus.PARTIAL -> stringResource(R.string.status_partial)
                        else -> stringResource(R.string.status_unpaid)
                    }
                    val tone = when (charge.status) {
                        FeeStatus.PAID -> BadgeTone.GREEN
                        FeeStatus.PARTIAL -> BadgeTone.AMBER
                        else -> BadgeTone.RED
                    }

                    GoogleCard(contentPadding = PaddingValues(14.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ColoredInitialAvatar(student.name, student.photoPath, size = 40.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = student.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.tuition_charge_line,
                                            classMap[student.classId]?.name ?: "",
                                            FormatUtils.formatCurrency(charge.netAmount),
                                            FormatUtils.formatCurrency(charge.paidAmount)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (arrears > 0L) {
                                        Text(
                                            text = stringResource(R.string.arrears_label, FormatUtils.formatCurrency(arrears)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                StatusBadge(text = statusLabel, tone = tone)
                            }
                            val hasActions = (isAdmin && charge.paidAmount == 0L) || totalPayable > 0L
                            if (hasActions) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isAdmin && charge.paidAmount == 0L) {
                                        IconButton(
                                            onClick = { onDeleteCharge(charge) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("delete_tuition_${charge.id}")
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = stringResource(R.string.delete)
                                            )
                                        }
                                    }
                                    if (totalPayable > 0L) {
                                        IconButton(
                                            onClick = { onWhatsAppClick(student) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("tuition_wa_${charge.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                                contentDescription = stringResource(R.string.wa_send_fee_reminder),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (isAdmin) {
                                            FilledTonalButton(
                                                onClick = { onCollectClick(student, charge, arrears) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("collect_tuition_${charge.id}")
                                            ) {
                                                Text(stringResource(R.string.collect))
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

@Composable
private fun PaperFeeLedgerTab(
    isAdmin: Boolean,
    allCharges: List<FeeCharge>,
    hasStudents: Boolean,
    studentMap: Map<String, Student>,
    classes: List<AcademyClass>,
    classMap: Map<String, AcademyClass>,
    searchQuery: String,
    selectedClassId: String?,
    pendingOnly: Boolean,
    onSearchChange: (String) -> Unit,
    onClassFilterChange: (String?) -> Unit,
    onPendingToggle: () -> Unit,
    onCreatePaperFeesClick: () -> Unit,
    onCreateClassClick: () -> Unit,
    onAddStudentClick: () -> Unit,
    onCollectClick: (Student, FeeCharge) -> Unit,
    onDeleteCharge: (FeeCharge) -> Unit,
    onWhatsAppClick: (Student) -> Unit
) {
    // Strictly ONLY PAPER_FEE ledger! Never mixed with tuition.
    val paperCharges = remember(allCharges) {
        allCharges.filter { it.ledgerType == FeeLedgerType.PAPER_FEE }
    }
    val (totalBilled, totalCollected, totalPending) = remember(paperCharges) {
        var billed = 0L
        var collected = 0L
        var pending = 0L
        for (c in paperCharges) {
            billed += c.netAmount
            collected += c.paidAmount
            pending += c.remainingAmount
        }
        Triple(billed, collected, pending)
    }

    val filtered = remember(paperCharges, searchQuery, selectedClassId, pendingOnly, studentMap) {
        val q = searchQuery.trim()
        paperCharges.filter { c ->
            val st = studentMap[c.studentId]
            val matchesClass = selectedClassId == null || c.classId == selectedClassId
            val matchesPending = !pendingOnly || c.remainingAmount > 0L
            val matchesQuery = q.isEmpty() ||
                c.title.contains(q, ignoreCase = true) ||
                (st?.name?.contains(q, ignoreCase = true) == true) ||
                (st?.rollNo?.contains(q, ignoreCase = true) == true)
            matchesClass && matchesPending && matchesQuery
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
        LazyVerticalGrid(
            columns = gridCols,
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isAdmin) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Button(
                        onClick = onCreatePaperFeesClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("create_paper_fees_btn")
                    ) {
                        Icon(Icons.Default.PostAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.create_paper_fee_charges))
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                LedgerSummaryCard(billed = totalBilled, collected = totalCollected, pending = totalPending)
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchPillBar(
                    query = searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = stringResource(R.string.search_students_hint)
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = pendingOnly,
                            onClick = onPendingToggle,
                            label = { Text(stringResource(R.string.pending_only)) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedClassId == null,
                            onClick = { onClassFilterChange(null) },
                            label = { Text(stringResource(R.string.all)) }
                        )
                    }
                    items(classes, key = { it.id }) { cls ->
                        FilterChip(
                            selected = selectedClassId == cls.id,
                            onClick = { onClassFilterChange(if (selectedClassId == cls.id) null else cls.id) },
                            label = { Text(cls.name) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val (actionLabel, actionClick) = when {
                        !isAdmin -> null to null
                        classes.isEmpty() -> stringResource(R.string.create_class_btn) to onCreateClassClick
                        !hasStudents -> stringResource(R.string.add_student) to onAddStudentClick
                        else -> stringResource(R.string.create_paper_fee_charges) to onCreatePaperFeesClick
                    }
                    EmptyStateView(
                        title = when {
                            classes.isEmpty() -> stringResource(R.string.no_classes_prompt)
                            !hasStudents -> stringResource(R.string.students_empty_title)
                            else -> stringResource(R.string.paper_fee_empty)
                        },
                        icon = Icons.Default.Description,
                        actionLabel = actionLabel,
                        onActionClick = actionClick
                    )
                }
            } else {
                items(filtered, key = { it.id }) { charge ->
                    val student = studentMap[charge.studentId] ?: return@items
                    val statusLabel = when (charge.status) {
                        FeeStatus.PAID -> stringResource(R.string.status_paid)
                        FeeStatus.PARTIAL -> stringResource(R.string.status_partial)
                        else -> stringResource(R.string.status_unpaid)
                    }
                    val tone = when (charge.status) {
                        FeeStatus.PAID -> BadgeTone.GREEN
                        FeeStatus.PARTIAL -> BadgeTone.AMBER
                        else -> BadgeTone.RED
                    }
                    GoogleCard(contentPadding = PaddingValues(14.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ColoredInitialAvatar(student.name, student.photoPath, size = 40.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = student.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${charge.title} · ${classMap[charge.classId]?.name ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.paper_fee_charge_line,
                                            FormatUtils.formatCurrency(charge.netAmount),
                                            FormatUtils.formatCurrency(charge.remainingAmount)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusBadge(text = statusLabel, tone = tone)
                            }
                            val hasActions = (isAdmin && charge.paidAmount == 0L) || charge.remainingAmount > 0L
                            if (hasActions) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isAdmin && charge.paidAmount == 0L) {
                                        IconButton(
                                            onClick = { onDeleteCharge(charge) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("delete_paper_${charge.id}")
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = stringResource(R.string.delete)
                                            )
                                        }
                                    }
                                    if (charge.remainingAmount > 0L) {
                                        IconButton(
                                            onClick = { onWhatsAppClick(student) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("paper_wa_${charge.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                                contentDescription = stringResource(R.string.wa_send_fee_reminder),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (isAdmin) {
                                            FilledTonalButton(
                                                onClick = { onCollectClick(student, charge) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("collect_paper_${charge.id}")
                                            ) {
                                                Text(stringResource(R.string.collect))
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

@Composable
private fun OtherFeesLedgerTab(
    isAdmin: Boolean,
    allCharges: List<FeeCharge>,
    studentMap: Map<String, Student>,
    classMap: Map<String, AcademyClass>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onAddOtherFeeClick: () -> Unit,
    onCollectClick: (Student, FeeCharge) -> Unit,
    onDeleteCharge: (FeeCharge) -> Unit,
    onWhatsAppClick: (Student) -> Unit
) {
    val otherCharges = remember(allCharges, searchQuery, studentMap) {
        val q = searchQuery.trim()
        allCharges.filter { c ->
            c.ledgerType == FeeLedgerType.OTHER && (
                q.isEmpty() ||
                    c.title.contains(q, ignoreCase = true) ||
                    (studentMap[c.studentId]?.name?.contains(q, ignoreCase = true) == true)
                )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
        LazyVerticalGrid(
            columns = gridCols,
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isAdmin) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Button(
                        onClick = onAddOtherFeeClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("add_other_fee_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_custom_fee))
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchPillBar(
                    query = searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = stringResource(R.string.search_students_hint)
                )
            }
            if (otherCharges.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyStateView(
                        title = stringResource(R.string.other_fee_empty),
                        icon = Icons.Default.Receipt,
                        actionLabel = if (isAdmin) stringResource(R.string.add_custom_fee) else null,
                        onActionClick = onAddOtherFeeClick
                    )
                }
            } else {
                items(otherCharges, key = { it.id }) { charge ->
                    val student = studentMap[charge.studentId] ?: return@items
                    val tone = when (charge.status) {
                        FeeStatus.PAID -> BadgeTone.GREEN
                        FeeStatus.PARTIAL -> BadgeTone.AMBER
                        else -> BadgeTone.RED
                    }
                    val statusLabel = when (charge.status) {
                        FeeStatus.PAID -> stringResource(R.string.status_paid)
                        FeeStatus.PARTIAL -> stringResource(R.string.status_partial)
                        else -> stringResource(R.string.status_unpaid)
                    }
                    GoogleCard(contentPadding = PaddingValues(14.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ColoredInitialAvatar(student.name, student.photoPath, size = 40.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = student.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${charge.title} · ${classMap[charge.classId]?.name ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.other_fee_charge_line,
                                            FormatUtils.formatCurrency(charge.netAmount),
                                            FormatUtils.formatCurrency(charge.remainingAmount)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusBadge(text = statusLabel, tone = tone)
                            }
                            val hasActions = (isAdmin && charge.paidAmount == 0L) || charge.remainingAmount > 0L
                            if (hasActions) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isAdmin && charge.paidAmount == 0L) {
                                        IconButton(
                                            onClick = { onDeleteCharge(charge) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("delete_other_${charge.id}")
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete))
                                        }
                                    }
                                    if (charge.remainingAmount > 0L) {
                                        IconButton(
                                            onClick = { onWhatsAppClick(student) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("other_wa_${charge.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                                contentDescription = stringResource(R.string.wa_send_fee_reminder),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (isAdmin) {
                                            FilledTonalButton(
                                                onClick = { onCollectClick(student, charge) },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(stringResource(R.string.collect))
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

@Composable
private fun DefaultersTab(
    isAdmin: Boolean,
    allCharges: List<FeeCharge>,
    studentMap: Map<String, Student>,
    classMap: Map<String, AcademyClass>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    ledgerSegment: Int,
    onSegmentChange: (Int) -> Unit,
    onCollectTuition: (Student, FeeCharge, Long) -> Unit,
    onCollectSingle: (Student, FeeCharge) -> Unit,
    onWhatsAppClick: (Student) -> Unit
) {
    val targetType = when (ledgerSegment) {
        0 -> FeeLedgerType.TUITION
        1 -> FeeLedgerType.PAPER_FEE
        else -> FeeLedgerType.OTHER
    }

    val grouped = remember(allCharges, targetType, searchQuery, studentMap) {
        val q = searchQuery.trim()
        allCharges
            .filter { it.ledgerType == targetType && it.remainingAmount > 0L }
            .groupBy { it.studentId }
            .toList()
            .filter { (studentId, _) ->
                if (q.isEmpty()) true
                else {
                    val st = studentMap[studentId]
                    (st?.name?.contains(q, ignoreCase = true) == true) ||
                        (st?.rollNo?.contains(q, ignoreCase = true) == true) ||
                        (st?.phone?.contains(q, ignoreCase = true) == true)
                }
            }
            .sortedByDescending { (_, list) -> list.sumOf { it.remainingAmount } }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
        LazyVerticalGrid(
            columns = gridCols,
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val labels = listOf(
                        stringResource(R.string.tab_tuition),
                        stringResource(R.string.tab_paper_fee),
                        stringResource(R.string.tab_other_fees)
                    )
                    labels.forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = ledgerSegment == idx,
                            onClick = { onSegmentChange(idx) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = labels.size)
                        ) {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                SearchPillBar(
                    query = searchQuery,
                    onQueryChange = onSearchChange,
                    placeholder = stringResource(R.string.search_defaulters_hint)
                )
            }

            if (grouped.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyStateView(
                        title = stringResource(R.string.defaulters_empty),
                        icon = Icons.Default.CheckCircleOutline
                    )
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val grandDue = remember(grouped) { grouped.sumOf { (_, list) -> list.sumOf { it.remainingAmount } } }
                    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                    val redText = if (isDark) StatusRedDarkText else StatusRedText
                    GoogleCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.defaulters_summary_banner,
                                    grouped.size,
                                    FormatUtils.formatCurrency(grandDue)
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = redText
                            )
                        }
                    }
                }
                items(grouped, key = { it.first }) { (studentId, charges) ->
                    val student = studentMap[studentId] ?: return@items
                    val totalDue = charges.sumOf { it.remainingAmount }
                    val sorted = charges.sortedBy { it.monthKey ?: "" }
                    val latest = sorted.last()
                    val olderArrears = totalDue - latest.remainingAmount

                    GoogleCard(contentPadding = PaddingValues(14.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ColoredInitialAvatar(student.name, student.photoPath, size = 40.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${student.name} (${classMap[student.classId]?.name ?: ""})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.defaulters_unpaid_line, charges.size, student.phone),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = stringResource(R.string.defaulters_due_line, FormatUtils.formatCurrency(totalDue)),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { onWhatsAppClick(student) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("defaulter_wa_${student.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = stringResource(R.string.wa_send_fee_reminder),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (isAdmin) {
                                    FilledTonalButton(
                                        onClick = {
                                            if (targetType == FeeLedgerType.TUITION) {
                                                onCollectTuition(student, latest, olderArrears)
                                            } else {
                                                onCollectSingle(student, sorted.first())
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(stringResource(R.string.collect))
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
private fun LedgerSummaryCard(billed: Long, collected: Long, pending: Long) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val greenText = if (isDark) StatusGreenDarkText else StatusGreenText
    val redText = if (isDark) StatusRedDarkText else StatusRedText
    GoogleCard(contentPadding = PaddingValues(14.dp)) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.padding(end = 12.dp)) {
                Text(stringResource(R.string.billed_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(FormatUtils.formatCurrency(billed), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Column(modifier = Modifier.padding(end = 12.dp)) {
                Text(stringResource(R.string.collected_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(FormatUtils.formatCurrency(collected), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = greenText)
            }
            Column {
                Text(stringResource(R.string.pending_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(FormatUtils.formatCurrency(pending), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = redText)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreatePaperFeeDialog(
    classes: List<AcademyClass>,
    exams: List<Exam>,
    onCreateClass: ((AcademyClass) -> Unit)? = null,
    onDismiss: () -> Unit,
    onCreate: (classId: String, title: String, amount: Long, dueDate: Long) -> Unit
) {
    val context = LocalContext.current
    var selectedClassId by rememberSaveable { mutableStateOf(classes.firstOrNull()?.id ?: "") }
    var paperTitle by rememberSaveable { mutableStateOf("") }
    var amountStr by rememberSaveable { mutableStateOf("") }
    var dueDate by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var classMenuExpanded by remember { mutableStateOf(false) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }

    var titleError by rememberSaveable { mutableStateOf<String?>(null) }
    var amountError by rememberSaveable { mutableStateOf<String?>(null) }
    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)

    val classExams = remember(exams, selectedClassId) {
        exams.filter { it.classId == selectedClassId }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_paper_fee_charges)) },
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
                    val selectedClass = classes.find { it.id == selectedClassId }
                    ExposedDropdownMenuBox(
                        expanded = classMenuExpanded,
                        onExpandedChange = { classMenuExpanded = !classMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedClass?.name ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.select_class)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = classMenuExpanded,
                            onDismissRequest = { classMenuExpanded = false }
                        ) {
                            classes.forEach { cls ->
                                DropdownMenuItem(
                                    text = { Text(cls.name) },
                                    onClick = {
                                        selectedClassId = cls.id
                                        classMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (classExams.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(classExams, key = { it.id }) { ex ->
                                AssistChip(
                                    onClick = {
                                        paperTitle = context.getString(R.string.paper_fee_chip_template, ex.name)
                                        titleError = null
                                    },
                                    label = { Text(ex.name) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = paperTitle,
                        onValueChange = { paperTitle = it; titleError = null },
                        label = { Text(stringResource(R.string.paper_fee_title_hint)) },
                        isError = titleError != null,
                        supportingText = titleError?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paper_fee_title_input")
                    )

                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it; amountError = null },
                        label = { Text(stringResource(R.string.paper_fee_per_student)) },
                        isError = amountError != null,
                        supportingText = amountError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paper_fee_amount_input")
                    )

                    DatePickerField(
                        label = stringResource(R.string.select_date),
                        dateMillis = dueDate,
                        onDateSelected = { dueDate = it }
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
                        var valid = true
                        if (paperTitle.isBlank()) { titleError = requiredMsg; valid = false }
                        val amt = amountStr.trim().toLongOrNull()
                        if (amt == null || amt <= 0L) { amountError = invalidAmountMsg; valid = false }
                        if (valid && amt != null && selectedClassId.isNotBlank()) {
                            onCreate(selectedClassId, paperTitle.trim(), amt, dueDate)
                        }
                    },
                    modifier = Modifier.testTag("confirm_create_paper_fees_btn")
                ) {
                    Text(stringResource(R.string.confirm))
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
                selectedClassId = newClass.id
                showInlineCreateClass = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateOtherFeeDialog(
    students: List<Student>,
    classMap: Map<String, AcademyClass>,
    onAddStudentClick: () -> Unit = {},
    onDismiss: () -> Unit,
    onCreate: (studentId: String, subType: String, title: String, amount: Long, discount: Long, dueDate: Long) -> Unit
) {
    var selectedStudentId by rememberSaveable { mutableStateOf(students.firstOrNull()?.id ?: "") }
    var isAdmission by rememberSaveable { mutableStateOf(true) }
    var customTitle by rememberSaveable { mutableStateOf("") }
    var amountStr by rememberSaveable { mutableStateOf("") }
    var discountStr by rememberSaveable { mutableStateOf("") }
    var dueDate by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var studentMenuExpanded by remember { mutableStateOf(false) }

    var titleError by rememberSaveable { mutableStateOf<String?>(null) }
    var amountError by rememberSaveable { mutableStateOf<String?>(null) }
    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)
    val admissionLabel = stringResource(R.string.fee_type_admission)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_custom_fee)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (students.isEmpty()) {
                    Text(stringResource(R.string.students_empty_title), color = MaterialTheme.colorScheme.error)
                } else {
                    val selectedStudent = students.find { it.id == selectedStudentId }
                    ExposedDropdownMenuBox(
                        expanded = studentMenuExpanded,
                        onExpandedChange = { studentMenuExpanded = !studentMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedStudent?.let { "${it.name} (${classMap[it.classId]?.name ?: ""})" } ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.select_student)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = studentMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = studentMenuExpanded,
                            onDismissRequest = { studentMenuExpanded = false }
                        ) {
                            students.forEach { st ->
                                DropdownMenuItem(
                                    text = { Text("${st.name} (${classMap[st.classId]?.name ?: ""})") },
                                    onClick = {
                                        selectedStudentId = st.id
                                        studentMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = isAdmission,
                            onClick = { isAdmission = true },
                            label = { Text(stringResource(R.string.fee_type_admission)) }
                        )
                        FilterChip(
                            selected = !isAdmission,
                            onClick = { isAdmission = false },
                            label = { Text(stringResource(R.string.fee_type_custom)) }
                        )
                    }

                    if (!isAdmission) {
                        OutlinedTextField(
                            value = customTitle,
                            onValueChange = { customTitle = it; titleError = null },
                            label = { Text(stringResource(R.string.custom_fee_title)) },
                            isError = titleError != null,
                            supportingText = titleError?.let { { Text(it) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it; amountError = null },
                        label = { Text(stringResource(R.string.fee_amount)) },
                        isError = amountError != null,
                        supportingText = amountError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = discountStr,
                        onValueChange = { discountStr = it },
                        label = { Text(stringResource(R.string.discount_amount)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    DatePickerField(
                        label = stringResource(R.string.select_date),
                        dateMillis = dueDate,
                        onDateSelected = { dueDate = it }
                    )
                }
            }
        },
        confirmButton = {
            if (students.isEmpty()) {
                Button(onClick = {
                    onDismiss()
                    onAddStudentClick()
                }) {
                    Text(stringResource(R.string.add_student))
                }
            } else {
                Button(
                    onClick = {
                        var valid = true
                        val resolvedTitle = if (isAdmission) admissionLabel else customTitle.trim()
                        if (!isAdmission && customTitle.isBlank()) {
                            titleError = requiredMsg; valid = false
                        }
                        val amt = amountStr.trim().toLongOrNull()
                        val disc = if (discountStr.isBlank()) 0L else discountStr.trim().toLongOrNull()
                        if (amt == null || amt <= 0L || disc == null || disc < 0L || disc > amt) {
                            amountError = invalidAmountMsg; valid = false
                        }
                        if (valid && amt != null && disc != null && selectedStudentId.isNotBlank()) {
                            onCreate(
                                selectedStudentId,
                                if (isAdmission) "Admission Fee" else "Custom Fee",
                                resolvedTitle,
                                amt,
                                disc,
                                dueDate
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
}
