package com.example.ui.screens.more

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Grading
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TeacherPermissions
import com.example.ui.components.GoogleCard
import com.example.ui.components.LocalFloatingBarBottomPadding
import com.example.ui.components.SectionHeader

private data class MoreMenuSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
    val testTag: String
)

@Composable
fun MoreScreen(
    isAdmin: Boolean = true,
    permissions: TeacherPermissions = TeacherPermissions.ALL,
    trashCount: Int = 0,
    onOpenTeachers: () -> Unit,
    onOpenClasses: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenLedger: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenTrash: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val effectivePerms = if (isAdmin) TeacherPermissions.ALL else permissions.normalized()

    val academicItems = buildList {
        if (effectivePerms.viewTeachers) {
            add(
                MoreMenuSpec(
                    icon = Icons.Default.Badge,
                    title = stringResource(R.string.teachers_title),
                    subtitle = stringResource(
                        if (isAdmin || effectivePerms.viewTeacherSalaries) R.string.salary_records
                        else R.string.teachers_subtitle_no_salary
                    ),
                    onClick = onOpenTeachers,
                    testTag = "more_teachers"
                )
            )
        }
        if (effectivePerms.viewClasses) {
            add(
                MoreMenuSpec(
                    icon = Icons.Default.Class,
                    title = stringResource(R.string.classes_title),
                    subtitle = "${stringResource(R.string.tab_subjects)} & ${stringResource(R.string.tab_timetable)}",
                    onClick = onOpenClasses,
                    testTag = "more_classes"
                )
            )
        }
        if (effectivePerms.viewExams) {
            add(
                MoreMenuSpec(
                    icon = Icons.AutoMirrored.Filled.Grading,
                    title = stringResource(R.string.exams_title),
                    subtitle = if (isAdmin || effectivePerms.editExamMarks) {
                        "${stringResource(R.string.enter_marks)} & ${stringResource(R.string.results_and_ranks)}"
                    } else {
                        stringResource(R.string.results_and_ranks)
                    },
                    onClick = onOpenExams,
                    testTag = "more_exams"
                )
            )
        }
    }

    val financeItems = buildList {
        if (effectivePerms.viewLedger) {
            add(
                MoreMenuSpec(
                    icon = Icons.Default.AccountBalanceWallet,
                    title = stringResource(R.string.ledger_title),
                    subtitle = "${stringResource(R.string.income)} & ${stringResource(R.string.expense)}",
                    onClick = onOpenLedger,
                    testTag = "more_ledger"
                )
            )
        }
        if (effectivePerms.viewReports) {
            add(
                MoreMenuSpec(
                    icon = Icons.Default.Assessment,
                    title = stringResource(R.string.reports_title),
                    subtitle = "${stringResource(R.string.export_pdf)} & ${stringResource(R.string.export_csv)}",
                    onClick = onOpenReports,
                    testTag = "more_reports"
                )
            )
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("more_screen"),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + LocalFloatingBarBottomPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        if (academicItems.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.more_academics))
            }
            item {
                GoogleCard(contentPadding = PaddingValues(0.dp)) {
                    academicItems.forEachIndexed { idx, spec ->
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        MoreRowItem(
                            icon = spec.icon,
                            title = spec.title,
                            subtitle = spec.subtitle,
                            onClick = spec.onClick,
                            testTag = spec.testTag
                        )
                    }
                }
            }
        }

        if (financeItems.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.more_finance))
            }
            item {
                GoogleCard(contentPadding = PaddingValues(0.dp)) {
                    financeItems.forEachIndexed { idx, spec ->
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        MoreRowItem(
                            icon = spec.icon,
                            title = spec.title,
                            subtitle = spec.subtitle,
                            onClick = spec.onClick,
                            testTag = spec.testTag
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(title = stringResource(R.string.more_system))
        }
        item {
            GoogleCard(contentPadding = PaddingValues(0.dp)) {
                if (isAdmin) {
                    MoreRowItem(
                        icon = Icons.Default.DeleteSweep,
                        title = stringResource(R.string.trash_title),
                        subtitle = if (trashCount > 0) {
                            stringResource(R.string.trash_count_subtitle, trashCount)
                        } else {
                            stringResource(R.string.trash_subtitle)
                        },
                        badgeCount = trashCount,
                        onClick = onOpenTrash,
                        testTag = "more_trash"
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
                MoreRowItem(
                    icon = Icons.Default.Settings,
                    title = stringResource(R.string.settings_title),
                    subtitle = if (isAdmin) {
                        "${stringResource(R.string.academy_profile_section)}, ${stringResource(R.string.change_pin)}, ${stringResource(R.string.backup_section)}"
                    } else {
                        "${stringResource(R.string.academy_profile_section)}, ${stringResource(R.string.appearance_section)}, ${stringResource(R.string.change_pin)}"
                    },
                    onClick = onOpenSettings,
                    testTag = "more_settings"
                )
            }
        }
        }
    }
}

@Composable
private fun MoreRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeCount: Int = 0,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (badgeCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
