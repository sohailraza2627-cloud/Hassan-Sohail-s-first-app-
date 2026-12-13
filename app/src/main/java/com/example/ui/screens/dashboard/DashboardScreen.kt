package com.example.ui.screens.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.Grading
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.ui.components.BadgeTone
import com.example.ui.components.GoogleCard
import com.example.ui.components.LocalFloatingBarBottomPadding
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.theme.HeroDarkEnd
import com.example.ui.theme.HeroDarkStart
import com.example.ui.theme.HeroGradientEnd
import com.example.ui.theme.HeroGradientStart
import com.example.ui.theme.StatusGreenDarkText
import com.example.ui.theme.StatusGreenText
import com.example.ui.theme.StatusRedDarkText
import com.example.ui.theme.StatusRedText
import com.example.util.FormatUtils
import com.example.util.ImageStorage

@Composable
fun DashboardScreen(
    profile: AcademyProfile,
    isAdmin: Boolean = true,
    permissions: TeacherPermissions = TeacherPermissions.ALL,
    students: List<Student>,
    attendanceRecords: List<AttendanceRecord>,
    feeCharges: List<FeeCharge>,
    feePayments: List<FeePayment>,
    ledgerEntries: List<LedgerEntry>,
    onNavigateToStudents: () -> Unit,
    onQuickAddStudent: () -> Unit = onNavigateToStudents,
    onNavigateToClasses: () -> Unit = {},
    onNavigateToAttendance: () -> Unit,
    onNavigateToFees: () -> Unit,
    onNavigateToPaperFee: () -> Unit,
    onNavigateToDefaulters: () -> Unit = onNavigateToFees,
    onNavigateToLedger: () -> Unit,
    onNavigateToReports: () -> Unit,
    onNavigateToTeachers: () -> Unit = {},
    onQuickAddTeacher: () -> Unit = onNavigateToTeachers,
    onNavigateToExams: () -> Unit = {},
    onUpdateAcademyName: (String) -> Unit = {}
) {
    val effectivePerms = remember(isAdmin, permissions) {
        if (isAdmin) TeacherPermissions.ALL else permissions.normalized()
    }
    var showEditAcademyNameDialog by rememberSaveable { mutableStateOf(false) }
    val todayKey = remember { FormatUtils.currentDateKey() }
    val currentMonthKey = remember { FormatUtils.currentMonthKey() }
    val formattedToday = remember(todayKey) { FormatUtils.formatDateKey(todayKey) }
    val formattedCurrentMonth = remember(currentMonthKey) { FormatUtils.formatMonthKey(currentMonthKey) }
    val cachedLogo = remember(profile.logoPath) { ImageStorage.getCachedBitmap(profile.logoPath) }
    val logoBitmap by produceState(initialValue = cachedLogo, key1 = profile.logoPath) {
        value = if (profile.logoPath.isNullOrBlank()) {
            null
        } else {
            ImageStorage.getCachedBitmap(profile.logoPath) ?: ImageStorage.loadBitmapAsync(profile.logoPath)
        }
    }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val greenText = if (isDark) StatusGreenDarkText else StatusGreenText
    val redText = if (isDark) StatusRedDarkText else StatusRedText

    // Metrics (single-pass aggregations to avoid repeated list scans)
    val (activeStudents, passedOutStudents, leftStudents) = remember(students) {
        var active = 0
        var passedOut = 0
        var left = 0
        for (st in students) {
            when (st.status) {
                StudentStatus.ACTIVE -> active++
                StudentStatus.PASSED_OUT -> passedOut++
                StudentStatus.LEFT -> left++
            }
        }
        Triple(active, passedOut, left)
    }

    val (todayTotal, todayPresent, todayAbsent) = remember(attendanceRecords, todayKey) {
        var total = 0
        var present = 0
        var absent = 0
        for (rec in attendanceRecords) {
            if (rec.dateKey == todayKey) {
                total++
                when (rec.status) {
                    AttendanceStatus.PRESENT -> present++
                    AttendanceStatus.ABSENT -> absent++
                }
            }
        }
        Triple(total, present, absent)
    }
    val pendingAttendanceCount = remember(activeStudents, todayTotal) {
        (activeStudents - todayTotal).coerceAtLeast(0)
    }
    val todayAttPct = remember(todayTotal, todayPresent) {
        if (todayTotal == 0) null else (todayPresent * 100.0 / todayTotal).toInt()
    }

    // Separate Tuition & Paper Fee totals!
    val (tuitionCollectedThisMonth, paperFeeCollectedThisMonth) = remember(feePayments, currentMonthKey) {
        var tuition = 0L
        var paper = 0L
        for (pay in feePayments) {
            if (pay.monthKey == currentMonthKey) {
                if (pay.ledgerType == FeeLedgerType.PAPER_FEE) {
                    paper += pay.amountPaid
                } else {
                    tuition += pay.amountPaid
                }
            }
        }
        tuition to paper
    }

    val (currentMonthBilled, currentMonthCollectedFromCharges, tuitionPendingTotal, paperPendingTotal) =
        remember(feeCharges, currentMonthKey) {
            var monthBilled = 0L
            var monthCollected = 0L
            var tuitionPend = 0L
            var paperPend = 0L
            for (charge in feeCharges) {
                if (charge.monthKey == currentMonthKey) {
                    monthBilled += charge.netAmount
                    monthCollected += charge.paidAmount
                }
                if (charge.ledgerType == FeeLedgerType.PAPER_FEE) {
                    paperPend += charge.remainingAmount
                } else {
                    tuitionPend += charge.remainingAmount
                }
            }
            FeeMetricsSummary(monthBilled, monthCollected, tuitionPend, paperPend)
        }
    val collectionPct = remember(currentMonthCollectedFromCharges, currentMonthBilled) {
        FormatUtils.collectionPercentage(currentMonthCollectedFromCharges, currentMonthBilled)
    }
    val totalPending = tuitionPendingTotal + paperPendingTotal

    val (manualIncomeThisMonth, expenseThisMonth) = remember(ledgerEntries, currentMonthKey) {
        var income = 0L
        var expense = 0L
        for (entry in ledgerEntries) {
            if (entry.monthKey == currentMonthKey) {
                when (entry.type) {
                    LedgerType.INCOME -> income += entry.amount
                    LedgerType.EXPENSE -> expense += entry.amount
                }
            }
        }
        income to expense
    }
    val totalIncomeThisMonth = tuitionCollectedThisMonth + paperFeeCollectedThisMonth + manualIncomeThisMonth
    val netThisMonth = totalIncomeThisMonth - expenseThisMonth

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val metricCols = when {
            maxWidth < 340.dp -> 1
            maxWidth < 600.dp -> 2
            maxWidth < 880.dp -> 3
            else -> 4
        }
        val adminActionCols = when {
            maxWidth < 340.dp -> 2
            maxWidth < 600.dp -> 3
            else -> 5
        }
        val screenWidth = maxWidth

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(
                start = if (screenWidth < 360.dp) 12.dp else 16.dp,
                top = 16.dp,
                end = if (screenWidth < 360.dp) 12.dp else 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        // Hero Academy Card
        item {
            val heroBrush = remember(isDark) {
                Brush.linearGradient(
                    colors = if (isDark) listOf(HeroDarkStart, HeroDarkEnd) else listOf(HeroGradientStart, HeroGradientEnd)
                )
            }
            Surface(
                onClick = { if (isAdmin) showEditAcademyNameDialog = true },
                enabled = isAdmin,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_hero_card"),
                shadowElevation = 3.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroBrush)
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.2f),
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    val loadedLogo = logoBitmap
                                    if (loadedLogo != null && !loadedLogo.isRecycled) {
                                        Image(
                                            bitmap = loadedLogo.asImageBitmap(),
                                            contentDescription = profile.academyName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.School,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = profile.academyName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isAdmin) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.18f),
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = stringResource(R.string.edit_academy_name),
                                                    tint = Color.White.copy(alpha = 0.92f),
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (profile.tagline.isNotBlank()) {
                                    Text(
                                        text = profile.tagline,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = formattedToday,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.8f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = formattedCurrentMonth,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            if (!isAdmin) {
                                Surface(
                                    shape = RoundedCornerShape(100.dp),
                                    color = Color.White.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.role_teacher),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2-column metric grid filtered by admin-granted permissions
        val showStudentsMetric = effectivePerms.viewDashboardStats && effectivePerms.viewStudents
        val showAttendanceMetric = effectivePerms.viewDashboardStats && effectivePerms.viewAttendance
        val showFinanceFeesMetric = effectivePerms.viewDashboardFinance && effectivePerms.viewFees
        val showFinanceLedgerMetric = effectivePerms.viewDashboardFinance && effectivePerms.viewLedger

        if (showStudentsMetric || showAttendanceMetric || showFinanceFeesMetric || showFinanceLedgerMetric) {
            item {
                val visibleMetrics = buildList {
                    if (showStudentsMetric) {
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_total_students),
                                value = activeStudents.toString(),
                                subtitle = if (passedOutStudents > 0) {
                                    stringResource(R.string.metric_students_with_alumni, activeStudents, passedOutStudents, leftStudents)
                                } else {
                                    stringResource(R.string.metric_active_students_sub, activeStudents, leftStudents)
                                },
                                icon = Icons.Default.People,
                                valueColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onNavigateToStudents,
                                testTag = "card_total_students"
                            )
                        )
                    }
                    if (showAttendanceMetric) {
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_today_attendance),
                                value = todayAttPct?.let { "$it%" } ?: "—",
                                subtitle = if (todayTotal == 0) {
                                    stringResource(R.string.metric_not_marked)
                                } else {
                                    stringResource(R.string.metric_today_attendance_sub, todayPresent, todayTotal)
                                },
                                icon = Icons.AutoMirrored.Filled.FactCheck,
                                valueColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onNavigateToAttendance,
                                testTag = "card_today_attendance"
                            )
                        )
                    }
                    if (showFinanceFeesMetric) {
                        val tuitionCollectedStr = remember(tuitionCollectedThisMonth) {
                            FormatUtils.formatCurrency(tuitionCollectedThisMonth)
                        }
                        val paperCollectedStr = remember(paperFeeCollectedThisMonth) {
                            FormatUtils.formatCurrency(paperFeeCollectedThisMonth)
                        }
                        val totalPendingStr = remember(totalPending) {
                            FormatUtils.formatCurrency(totalPending)
                        }
                        val tuitionPendingStr = remember(tuitionPendingTotal) {
                            FormatUtils.formatCurrency(tuitionPendingTotal)
                        }
                        val paperPendingStr = remember(paperPendingTotal) {
                            FormatUtils.formatCurrency(paperPendingTotal)
                        }
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_tuition_collected),
                                value = tuitionCollectedStr,
                                subtitle = formattedCurrentMonth,
                                icon = Icons.Default.Payments,
                                valueColor = greenText,
                                onClick = onNavigateToFees,
                                testTag = "card_tuition_collected"
                            )
                        )
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_paper_collected),
                                value = paperCollectedStr,
                                subtitle = formattedCurrentMonth,
                                icon = Icons.Default.Description,
                                valueColor = MaterialTheme.colorScheme.onSurface,
                                onClick = onNavigateToPaperFee,
                                testTag = "card_paper_collected"
                            )
                        )
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_total_pending),
                                value = totalPendingStr,
                                subtitle = stringResource(
                                    R.string.metric_pending_breakdown,
                                    tuitionPendingStr,
                                    paperPendingStr
                                ),
                                icon = Icons.Default.PendingActions,
                                valueColor = if (totalPending > 0L) redText else MaterialTheme.colorScheme.onSurface,
                                onClick = onNavigateToDefaulters,
                                testTag = "card_total_pending"
                            )
                        )
                    }
                    if (showFinanceLedgerMetric) {
                        val netStr = remember(netThisMonth) { FormatUtils.formatCurrency(netThisMonth) }
                        val incomeStr = remember(totalIncomeThisMonth) { FormatUtils.formatCurrency(totalIncomeThisMonth) }
                        val expenseStr = remember(expenseThisMonth) { FormatUtils.formatCurrency(expenseThisMonth) }
                        add(
                            DashboardMetricSpec(
                                title = stringResource(R.string.metric_income_vs_expense),
                                value = netStr,
                                subtitle = stringResource(
                                    R.string.metric_income_expense_sub,
                                    incomeStr,
                                    expenseStr
                                ),
                                icon = Icons.Default.AccountBalanceWallet,
                                valueColor = if (netThisMonth >= 0L) greenText else redText,
                                onClick = onNavigateToLedger,
                                testTag = "card_income_expense"
                            )
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    visibleMetrics.chunked(metricCols).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowItems.forEach { metric ->
                                DashboardMetricCard(
                                    title = metric.title,
                                    value = metric.value,
                                    subtitle = metric.subtitle,
                                    icon = metric.icon,
                                    valueColor = metric.valueColor,
                                    onClick = metric.onClick,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag(metric.testTag)
                                )
                            }
                            repeat(metricCols - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Daily Highlights & Fee Collection Progress (only permitted stats)
        val showCollectionHighlight =
            effectivePerms.viewDashboardFinance && effectivePerms.viewFees && currentMonthBilled > 0L
        val showAttendanceHighlight =
            effectivePerms.viewDashboardStats && effectivePerms.viewAttendance && activeStudents > 0
        if (showCollectionHighlight || showAttendanceHighlight) {
            item {
                GoogleCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (showCollectionHighlight) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.dashboard_hero_collection_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (totalPending > 0L) {
                                        Text(
                                            text = stringResource(R.string.dashboard_view_defaulters),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clickable(onClick = onNavigateToDefaulters)
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { (collectionPct / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp),
                                    color = greenText,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    strokeCap = StrokeCap.Round
                                )
                                val collectedChargesStr = remember(currentMonthCollectedFromCharges) {
                                    FormatUtils.formatCurrency(currentMonthCollectedFromCharges)
                                }
                                val billedChargesStr = remember(currentMonthBilled) {
                                    FormatUtils.formatCurrency(currentMonthBilled)
                                }
                                Text(
                                    text = stringResource(
                                        R.string.dashboard_collection_progress,
                                        collectedChargesStr,
                                        billedChargesStr,
                                        collectionPct
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (showAttendanceHighlight) {
                            if (showCollectionHighlight) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = onNavigateToAttendance)
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val statusTone = when {
                                    todayAbsent > 0 -> BadgeTone.RED
                                    pendingAttendanceCount > 0 -> BadgeTone.AMBER
                                    else -> BadgeTone.GREEN
                                }
                                val statusText = when {
                                    todayAbsent > 0 -> stringResource(R.string.dashboard_absent_today_cta, todayAbsent)
                                    pendingAttendanceCount > 0 -> stringResource(R.string.dashboard_pending_attendance_cta, pendingAttendanceCount)
                                    else -> stringResource(R.string.dashboard_all_attendance_done)
                                }
                                StatusBadge(
                                    text = when {
                                        todayAbsent > 0 -> stringResource(R.string.badge_absent_count, todayAbsent)
                                        pendingAttendanceCount > 0 -> stringResource(R.string.badge_pending_count, pendingAttendanceCount)
                                        else -> stringResource(R.string.badge_done)
                                    },
                                    tone = statusTone
                                )
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Actions Grid
        item {
            SectionHeader(title = stringResource(R.string.quick_actions))
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isAdmin) {
                    val primaryC = MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    val secondaryC = MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    val tertiaryC = MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                    val adminActions = listOf(
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_create_class),
                            icon = Icons.Default.Class,
                            containerColor = primaryC.first,
                            contentColor = primaryC.second,
                            onClick = onNavigateToClasses,
                            testTag = "qa_create_class"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_add_student),
                            icon = Icons.Default.PersonAdd,
                            containerColor = secondaryC.first,
                            contentColor = secondaryC.second,
                            onClick = onQuickAddStudent,
                            testTag = "qa_add_student"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_add_teacher),
                            icon = Icons.Default.PersonAddAlt1,
                            containerColor = tertiaryC.first,
                            contentColor = tertiaryC.second,
                            onClick = onQuickAddTeacher,
                            testTag = "qa_add_teacher"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_create_exam),
                            icon = Icons.AutoMirrored.Filled.Grading,
                            containerColor = tertiaryC.first,
                            contentColor = tertiaryC.second,
                            onClick = onNavigateToExams,
                            testTag = "qa_exams"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_mark_attendance),
                            icon = Icons.Default.HowToReg,
                            containerColor = primaryC.first,
                            contentColor = primaryC.second,
                            onClick = onNavigateToAttendance,
                            testTag = "qa_mark_attendance"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_collect_fee),
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            containerColor = secondaryC.first,
                            contentColor = secondaryC.second,
                            onClick = onNavigateToFees,
                            testTag = "qa_collect_fee"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_pay_salary),
                            icon = Icons.Default.Badge,
                            containerColor = secondaryC.first,
                            contentColor = secondaryC.second,
                            onClick = onNavigateToTeachers,
                            testTag = "qa_pay_salary"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.ledger_title),
                            icon = Icons.Default.AccountBalanceWallet,
                            containerColor = tertiaryC.first,
                            contentColor = tertiaryC.second,
                            onClick = onNavigateToLedger,
                            testTag = "qa_ledger"
                        ),
                        TeacherQuickActionSpec(
                            label = stringResource(R.string.action_reports),
                            icon = Icons.Default.Assessment,
                            containerColor = primaryC.first,
                            contentColor = primaryC.second,
                            onClick = onNavigateToReports,
                            testTag = "qa_reports"
                        )
                    )
                    adminActions.chunked(adminActionCols).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowActions.forEach { action ->
                                QuickActionTile(
                                    label = action.label,
                                    icon = action.icon,
                                    containerColor = action.containerColor,
                                    contentColor = action.contentColor,
                                    onClick = action.onClick,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag(action.testTag)
                                )
                            }
                            repeat(adminActionCols - rowActions.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    val primaryC = MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    val secondaryC = MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                    val tertiaryC = MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                    val teacherActions = buildList {
                        if (effectivePerms.viewAttendance) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(
                                        if (effectivePerms.markAttendance) R.string.action_mark_attendance
                                        else R.string.attendance_title
                                    ),
                                    icon = Icons.Default.HowToReg,
                                    containerColor = primaryC.first,
                                    contentColor = primaryC.second,
                                    onClick = onNavigateToAttendance,
                                    testTag = "qa_mark_attendance"
                                )
                            )
                        }
                        if (effectivePerms.viewStudents) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.students_title),
                                    icon = Icons.Default.People,
                                    containerColor = secondaryC.first,
                                    contentColor = secondaryC.second,
                                    onClick = onNavigateToStudents,
                                    testTag = "qa_students"
                                )
                            )
                        }
                        if (effectivePerms.viewExams) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.exams_title),
                                    icon = Icons.AutoMirrored.Filled.Grading,
                                    containerColor = tertiaryC.first,
                                    contentColor = tertiaryC.second,
                                    onClick = onNavigateToExams,
                                    testTag = "qa_exams"
                                )
                            )
                        }
                        if (effectivePerms.viewClasses) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.classes_title),
                                    icon = Icons.Default.Class,
                                    containerColor = primaryC.first,
                                    contentColor = primaryC.second,
                                    onClick = onNavigateToClasses,
                                    testTag = "qa_classes"
                                )
                            )
                        }
                        if (effectivePerms.viewFees) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.fees_title),
                                    icon = Icons.Default.Payments,
                                    containerColor = secondaryC.first,
                                    contentColor = secondaryC.second,
                                    onClick = onNavigateToFees,
                                    testTag = "qa_fees"
                                )
                            )
                        }
                        if (effectivePerms.viewTeachers) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.teachers_title),
                                    icon = Icons.Default.Badge,
                                    containerColor = tertiaryC.first,
                                    contentColor = tertiaryC.second,
                                    onClick = onNavigateToTeachers,
                                    testTag = "qa_teachers"
                                )
                            )
                        }
                        if (effectivePerms.viewLedger) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.ledger_title),
                                    icon = Icons.Default.AccountBalanceWallet,
                                    containerColor = secondaryC.first,
                                    contentColor = secondaryC.second,
                                    onClick = onNavigateToLedger,
                                    testTag = "qa_ledger"
                                )
                            )
                        }
                        if (effectivePerms.viewReports) {
                            add(
                                TeacherQuickActionSpec(
                                    label = stringResource(R.string.action_reports),
                                    icon = Icons.Default.Assessment,
                                    containerColor = tertiaryC.first,
                                    contentColor = tertiaryC.second,
                                    onClick = onNavigateToReports,
                                    testTag = "qa_reports"
                                )
                            )
                        }
                    }

                    if (teacherActions.isEmpty()) {
                        GoogleCard(
                            contentPadding = PaddingValues(16.dp),
                            modifier = Modifier.testTag("teacher_no_modules_card")
                        ) {
                            Text(
                                text = stringResource(R.string.teacher_no_modules_enabled),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        val cols = when {
                            screenWidth < 340.dp -> 2
                            screenWidth < 600.dp -> if (teacherActions.size <= 2 || teacherActions.size == 4) 2 else 3
                            else -> minOf(5, teacherActions.size).coerceAtLeast(2)
                        }
                        teacherActions.chunked(cols).forEach { rowActions ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowActions.forEach { action ->
                                    QuickActionTile(
                                        label = action.label,
                                        icon = action.icon,
                                        containerColor = action.containerColor,
                                        contentColor = action.contentColor,
                                        onClick = action.onClick,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag(action.testTag)
                                    )
                                }
                                repeat(cols - rowActions.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showEditAcademyNameDialog && isAdmin) {
        EditAcademyNameDialog(
            initialName = profile.academyName,
            onDismiss = { showEditAcademyNameDialog = false },
            onSave = { newName ->
                onUpdateAcademyName(newName)
                showEditAcademyNameDialog = false
            }
        )
    }
}

@Composable
private fun DashboardMetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    GoogleCard(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GoogleCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = 88.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = containerColor,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class FeeMetricsSummary(
    val monthBilled: Long,
    val monthCollected: Long,
    val tuitionPending: Long,
    val paperPending: Long
)

private data class DashboardMetricSpec(
    val title: String,
    val value: String,
    val subtitle: String,
    val icon: ImageVector,
    val valueColor: Color,
    val onClick: () -> Unit,
    val testTag: String
)

private data class TeacherQuickActionSpec(
    val label: String,
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
    val onClick: () -> Unit,
    val testTag: String
)

@Composable
private fun EditAcademyNameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }
    val requiredMsg = stringResource(R.string.field_required)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_academy_name)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text(stringResource(R.string.academy_name_label)) },
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { err -> { Text(err) } },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_academy_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isBlank()) {
                        errorMsg = requiredMsg
                    } else {
                        onSave(trimmed)
                    }
                },
                modifier = Modifier.testTag("save_academy_name_btn")
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

