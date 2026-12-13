package com.example.ui.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlin.math.abs
import com.example.AcademyManagerApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import com.example.data.local.TeacherPermissions
import com.example.ui.components.LoadingStateView
import com.example.ui.components.LocalFloatingBarBottomPadding
import com.example.ui.components.ParentWhatsAppSheet
import com.example.ui.components.SyncStatusBadge
import com.example.util.AppLockSuppressor
import com.example.util.FormatUtils
import com.example.util.ParentMessageRequest
import com.example.util.WhatsAppMessageType
import com.example.ui.screens.attendance.AttendanceScreen
import com.example.ui.screens.auth.AuthScreen
import com.example.ui.screens.classes.ClassDetailScreen
import com.example.ui.screens.classes.ClassesScreen
import com.example.ui.screens.dashboard.DashboardScreen
import com.example.ui.screens.exams.ExamDetailScreen
import com.example.ui.screens.exams.ExamsScreen
import com.example.ui.screens.fees.FeesScreen
import com.example.ui.screens.ledger.LedgerScreen
import com.example.ui.screens.more.MoreScreen
import com.example.ui.screens.pin.PinScreen
import com.example.ui.screens.reports.ReportsScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.students.StudentDetailScreen
import com.example.ui.screens.students.StudentsScreen
import com.example.ui.screens.teachers.TeachersScreen
import com.example.ui.screens.trash.TrashScreen
import com.example.ui.viewmodel.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object AcademyRoutes {
    const val HOME = "home"
    const val STUDENTS_CREATE = "students_create"

    const val STUDENT_DETAIL = "student_detail/{studentId}"
    const val TEACHERS = "teachers?create={create}"
    const val CLASSES = "classes?create={create}"
    const val CLASS_DETAIL = "class_detail/{classId}"
    const val LEDGER = "ledger"
    const val EXAMS = "exams?create={create}"
    const val EXAM_DETAIL = "exam_detail/{examId}"
    const val REPORTS = "reports"
    const val TRASH = "trash"
    const val SETTINGS = "settings"

    fun studentDetail(id: String) = "student_detail/$id"
    fun classDetail(id: String) = "class_detail/$id"
    fun examDetail(id: String) = "exam_detail/$id"
    fun classes(openCreate: Boolean = false) = "classes?create=$openCreate"
    fun teachers(openCreate: Boolean = false) = "teachers?create=$openCreate"
    fun exams(openCreate: Boolean = false) = "exams?create=$openCreate"
}

private data class BottomNavItem(
    val tabIndex: Int,
    val titleRes: Int,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

object BottomTabSwipeLogic {
    const val TAB_HOME = 0
    const val TAB_STUDENTS = 1
    const val TAB_ATTENDANCE = 2
    const val TAB_FEES = 3
    const val TAB_MORE = 4
    const val TAB_COUNT = 5

    fun canMovePrevious(currentIndex: Int): Boolean = currentIndex > 0

    fun canMoveNext(currentIndex: Int, tabCount: Int = TAB_COUNT): Boolean =
        currentIndex in 0 until (tabCount - 1)

    fun resolveAdjacentIndex(currentIndex: Int, delta: Int, tabCount: Int = TAB_COUNT): Int {
        if (tabCount <= 0) return 0
        val clampedCurrent = currentIndex.coerceIn(0, tabCount - 1)
        return (clampedCurrent + delta).coerceIn(0, tabCount - 1)
    }
}

@Composable
fun AcademyRoot(
    appLockViewModel: AppLockViewModel,
    academicsViewModel: AcademicsViewModel? = null,
    financeViewModel: FinanceViewModel? = null
) {
    val gateState by appLockViewModel.gateState.collectAsStateWithLifecycle()
    val authSession by appLockViewModel.authSession.collectAsStateWithLifecycle()
    val pendingGoogleUser by appLockViewModel.pendingGoogleUser.collectAsStateWithLifecycle()
    val authNotice by appLockViewModel.authNotice.collectAsStateWithLifecycle()
    val profile by appLockViewModel.academyProfile.collectAsStateWithLifecycle()
    val isDarkMode by appLockViewModel.isDarkMode.collectAsStateWithLifecycle()

    when (gateState) {
        PinGateState.Loading -> {
            // Avoid a visible spinner blink during rapid (~15ms) startup reads; fade in only if genuinely slow
            var showSlowSpinner by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(240)
                showSlowSpinner = true
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = showSlowSpinner,
                    enter = fadeIn(animationSpec = tween(150))
                ) {
                    LoadingStateView()
                }
            }
        }
        PinGateState.NeedsAuth -> {
            AuthScreen(
                isFirebaseConfigured = appLockViewModel.isFirebaseConfigured,
                pendingGoogleUser = pendingGoogleUser,
                externalErrorMessage = authNotice,
                onConsumeExternalError = appLockViewModel::clearAuthNotice,
                onGoogleIdToken = appLockViewModel::signInWithGoogleIdToken,
                onCreateAcademyWithGoogle = appLockViewModel::completeAdminAcademyCreation,
                onCancelGoogleSetup = appLockViewModel::cancelPendingGoogleSetup,
                onContinueOfflineLocal = appLockViewModel::continueOfflineLocalMode
            )
        }
        PinGateState.NeedsPinSetup -> {
            PinScreen(
                isSetupMode = true,
                profile = profile,
                onCreatePin = { pin -> appLockViewModel.createInitialPin(pin) },
                onVerifyPin = { false }
            )
        }
        PinGateState.Locked -> {
            PinScreen(
                isSetupMode = false,
                profile = profile,
                isOfflineLocalMode = authSession.isOfflineLocalMode,
                onCreatePin = {},
                onVerifyPin = { pin -> appLockViewModel.verifyAndUnlock(pin) },
                onResetPinSignOut = { appLockViewModel.resetPinAndSignOut() }
            )
        }
        PinGateState.Unlocked -> {
            val resolvedAcademicsVm = academicsViewModel ?: viewModel()
            val resolvedFinanceVm = financeViewModel ?: viewModel()
            key(authSession.uid) {
                UnlockedAcademyShell(
                    appLockViewModel = appLockViewModel,
                    academicsViewModel = resolvedAcademicsVm,
                    financeViewModel = resolvedFinanceVm,
                    isDarkMode = isDarkMode
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnlockedAcademyShell(
    appLockViewModel: AppLockViewModel,
    academicsViewModel: AcademicsViewModel,
    financeViewModel: FinanceViewModel,
    isDarkMode: Boolean
) {
    val context = LocalContext.current
    val app = context.applicationContext as AcademyManagerApp
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun showMessage(msg: String) {
        scope.launch {
            snackbarHostState.showSnackbar(msg)
        }
    }

    val profile by appLockViewModel.academyProfile.collectAsStateWithLifecycle()
    val authSession by appLockViewModel.authSession.collectAsStateWithLifecycle()
    val syncStatus by appLockViewModel.syncStatus.collectAsStateWithLifecycle()
    val isAdmin = authSession.isAdmin
    val teacherPermissions = remember(isAdmin, authSession.permissionsJson) {
        if (isAdmin) TeacherPermissions.ALL else authSession.teacherPermissions
    }

    var activeWhatsAppTarget by remember { mutableStateOf<Pair<Student, ParentMessageRequest>?>(null) }

    val navItems = remember(isAdmin, teacherPermissions) {
        buildList {
            add(BottomNavItem(BottomTabSwipeLogic.TAB_HOME, R.string.dashboard_title, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home, "nav_home"))
            if (isAdmin || teacherPermissions.viewStudents) {
                add(BottomNavItem(BottomTabSwipeLogic.TAB_STUDENTS, R.string.students_title, R.string.nav_students, Icons.Filled.People, Icons.Outlined.People, "nav_students"))
            }
            if (isAdmin || teacherPermissions.viewAttendance) {
                add(BottomNavItem(BottomTabSwipeLogic.TAB_ATTENDANCE, R.string.attendance_title, R.string.nav_attendance, Icons.AutoMirrored.Filled.FactCheck, Icons.AutoMirrored.Outlined.FactCheck, "nav_attendance"))
            }
            if (isAdmin || teacherPermissions.viewFees) {
                add(BottomNavItem(BottomTabSwipeLogic.TAB_FEES, R.string.fees_title, R.string.nav_fees, Icons.Filled.Payments, Icons.Outlined.Payments, "nav_fees"))
            }
            add(BottomNavItem(BottomTabSwipeLogic.TAB_MORE, R.string.more_title, R.string.nav_more, Icons.Filled.Menu, Icons.Outlined.Menu, "nav_more"))
        }
    }

    val focusManager = LocalFocusManager.current
    var currentPagerLogicalTab by rememberSaveable { mutableIntStateOf(BottomTabSwipeLogic.TAB_HOME) }
    var requestedLogicalTab by remember { mutableIntStateOf(BottomTabSwipeLogic.TAB_HOME) }
    var requestedLogicalTabVersion by remember { mutableIntStateOf(0) }
    var lastHandledLogicalTabVersion by remember { mutableIntStateOf(0) }
    var feesRequestedTab by remember { mutableIntStateOf(0) }
    var feesRequestedTabVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(navItems) {
        if (navItems.none { it.tabIndex == currentPagerLogicalTab }) {
            currentPagerLogicalTab = BottomTabSwipeLogic.TAB_HOME
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AcademyRoutes.HOME
    val isOnMainPager = currentRoute == AcademyRoutes.HOME
    val showBottomBar = isOnMainPager || currentRoute == AcademyRoutes.STUDENTS_CREATE
    val activeTabIndex by remember(currentRoute, currentPagerLogicalTab, navItems) {
        derivedStateOf {
            if (currentRoute == AcademyRoutes.STUDENTS_CREATE) {
                BottomTabSwipeLogic.TAB_STUDENTS
            } else if (navItems.any { it.tabIndex == currentPagerLogicalTab }) {
                currentPagerLogicalTab
            } else {
                BottomTabSwipeLogic.TAB_HOME
            }
        }
    }

    fun navigateTopTab(targetTabId: Int, feesSubTab: Int? = null) {
        if (navItems.none { it.tabIndex == targetTabId }) {
            showMessage(context.getString(R.string.access_restricted_by_admin))
            return
        }
        focusManager.clearFocus()
        if (targetTabId == BottomTabSwipeLogic.TAB_FEES && feesSubTab != null) {
            feesRequestedTab = feesSubTab
            feesRequestedTabVersion++
        }
        currentPagerLogicalTab = targetTabId
        requestedLogicalTab = targetTabId
        requestedLogicalTabVersion++
        if (!isOnMainPager) {
            navController.popBackStack(AcademyRoutes.HOME, inclusive = false)
        }
    }

    fun navigateGuarded(allowed: Boolean, route: String) {
        if (isAdmin || allowed) {
            navController.navigate(route)
        } else {
            showMessage(context.getString(R.string.access_restricted_by_admin))
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp
        val isFloatingBottomBarVisible = showBottomBar && !useNavRail
        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val floatingBarClearance = if (isFloatingBottomBarVisible) {
            102.dp + navBarBottomInset
        } else {
            0.dp
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (showBottomBar) {
                WindowInsets.safeDrawing.exclude(WindowInsets.ime)
            } else {
                WindowInsets(0, 0, 0, 0)
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (showBottomBar) {
                    val activeItem = navItems.find { it.tabIndex == activeTabIndex } ?: navItems.first()
                    val topTitle = stringResource(activeItem.titleRes)
                    TopAppBar(
                        title = {
                            Text(
                                text = topTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            SyncStatusBadge(
                                status = syncStatus,
                                onClick = { appLockViewModel.triggerManualSync() },
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                }
            },
            bottomBar = {
                if (isFloatingBottomBarVisible) {
                    GooglePhotosFloatingBottomBar(
                        navItems = navItems,
                        activeTabIndex = activeTabIndex,
                        onSelectTab = { navigateTopTab(it) }
                    )
                }
            }
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val effectiveContentPadding = if (isFloatingBottomBarVisible) {
                PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = 0.dp
                )
            } else {
                innerPadding
            }
            CompositionLocalProvider(LocalFloatingBarBottomPadding provides floatingBarClearance) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(effectiveContentPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                if (showBottomBar && useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0, 0, 0, 0)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            navItems.forEach { item ->
                                val selected = activeTabIndex == item.tabIndex
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(item.tabIndex) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(item.labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AcademyRoutes.HOME,
                        enterTransition = { fadeIn(animationSpec = tween(110)) },
                        exitTransition = { fadeOut(animationSpec = tween(90)) },
                        popEnterTransition = { fadeIn(animationSpec = tween(110)) },
                        popExitTransition = { fadeOut(animationSpec = tween(90)) },
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 1120.dp)
                    ) {
                        composable(AcademyRoutes.HOME) {
                            key(navItems.map { it.tabIndex }) {
                                val initialPage = remember(navItems) {
                                    navItems.indexOfFirst { it.tabIndex == currentPagerLogicalTab }.takeIf { it >= 0 } ?: 0
                                }
                                val pagerState = rememberPagerState(initialPage = initialPage) { navItems.size }
                                var preloadAdjacentPages by remember { mutableStateOf(false) }

                                LaunchedEffect(Unit) {
                                    delay(260)
                                    preloadAdjacentPages = true
                                }

                                LaunchedEffect(pagerState) {
                                    snapshotFlow { pagerState.currentPage }.collect { page ->
                                        navItems.getOrNull(page)?.let { currentPagerLogicalTab = it.tabIndex }
                                    }
                                }
                                LaunchedEffect(pagerState.settledPage) {
                                    focusManager.clearFocus()
                                    navItems.getOrNull(pagerState.settledPage)?.let {
                                        currentPagerLogicalTab = it.tabIndex
                                    }
                                }
                                LaunchedEffect(requestedLogicalTabVersion) {
                                    if (requestedLogicalTabVersion > lastHandledLogicalTabVersion) {
                                        lastHandledLogicalTabVersion = requestedLogicalTabVersion
                                        val targetPage = navItems.indexOfFirst { it.tabIndex == requestedLogicalTab }
                                        if (targetPage >= 0 && targetPage != pagerState.currentPage) {
                                            if (abs(targetPage - pagerState.currentPage) <= 1) {
                                                pagerState.animateScrollToPage(targetPage)
                                            } else {
                                                pagerState.scrollToPage(targetPage)
                                            }
                                        }
                                    }
                                }

                                BackHandler(enabled = currentPagerLogicalTab != BottomTabSwipeLogic.TAB_HOME) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(0)
                                    }
                                }

                                HorizontalPager(
                                    state = pagerState,
                                    beyondViewportPageCount = if (preloadAdjacentPages) 1 else 0,
                                    key = { page -> navItems.getOrNull(page)?.tabIndex ?: page },
                                    modifier = Modifier.fillMaxSize()
                                ) { page ->
                                    val logicalTab = navItems.getOrNull(page)?.tabIndex ?: BottomTabSwipeLogic.TAB_HOME
                                    when (logicalTab) {
                                        BottomTabSwipeLogic.TAB_HOME -> {
                                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                                            val attendanceRecords by academicsViewModel.attendanceRecords.collectAsStateWithLifecycle()
                                            val feeCharges by financeViewModel.feeCharges.collectAsStateWithLifecycle()
                                            val feePayments by financeViewModel.feePayments.collectAsStateWithLifecycle()
                                            val ledgerEntries by financeViewModel.ledgerEntries.collectAsStateWithLifecycle()
                                            DashboardScreen(
                                                profile = profile,
                                                isAdmin = isAdmin,
                                                permissions = teacherPermissions,
                                                students = students,
                                                attendanceRecords = attendanceRecords,
                                                feeCharges = feeCharges,
                                                feePayments = feePayments,
                                                ledgerEntries = ledgerEntries,
                                                onNavigateToStudents = { navigateTopTab(BottomTabSwipeLogic.TAB_STUDENTS) },
                                                onQuickAddStudent = {
                                                    if (isAdmin) navController.navigate(AcademyRoutes.STUDENTS_CREATE)
                                                    else navigateTopTab(BottomTabSwipeLogic.TAB_STUDENTS)
                                                },
                                                onNavigateToClasses = {
                                                    navigateGuarded(teacherPermissions.viewClasses, AcademyRoutes.classes(openCreate = isAdmin))
                                                },
                                                onNavigateToAttendance = { navigateTopTab(BottomTabSwipeLogic.TAB_ATTENDANCE) },
                                                onNavigateToFees = { navigateTopTab(BottomTabSwipeLogic.TAB_FEES, feesSubTab = 0) },
                                                onNavigateToPaperFee = { navigateTopTab(BottomTabSwipeLogic.TAB_FEES, feesSubTab = 1) },
                                                onNavigateToDefaulters = { navigateTopTab(BottomTabSwipeLogic.TAB_FEES, feesSubTab = 3) },
                                                onNavigateToLedger = {
                                                    navigateGuarded(teacherPermissions.viewLedger, AcademyRoutes.LEDGER)
                                                },
                                                onNavigateToReports = {
                                                    navigateGuarded(teacherPermissions.viewReports, AcademyRoutes.REPORTS)
                                                },
                                                onNavigateToTeachers = {
                                                    navigateGuarded(teacherPermissions.viewTeachers, AcademyRoutes.teachers(openCreate = false))
                                                },
                                                onQuickAddTeacher = {
                                                    navigateGuarded(teacherPermissions.viewTeachers, AcademyRoutes.teachers(openCreate = isAdmin))
                                                },
                                                onNavigateToExams = {
                                                    navigateGuarded(teacherPermissions.viewExams, AcademyRoutes.exams(openCreate = isAdmin))
                                                },
                                                onUpdateAcademyName = { newName ->
                                                    appLockViewModel.saveProfile(
                                                        academyName = newName,
                                                        tagline = profile.tagline,
                                                        phone = profile.phone,
                                                        address = profile.address,
                                                        logoPath = profile.logoPath
                                                    ) {
                                                        showMessage(context.getString(R.string.profile_saved))
                                                    }
                                                }
                                            )
                                        }

                                        BottomTabSwipeLogic.TAB_STUDENTS -> {
                                            val studentsState by academicsViewModel.studentsState.collectAsStateWithLifecycle()
                                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                                            StudentsScreen(
                                                studentsState = studentsState,
                                                classes = classes,
                                                subjects = subjects,
                                                isAdmin = isAdmin,
                                                initialShowCreate = false,
                                                onStudentClick = { id ->
                                                    navigateGuarded(teacherPermissions.viewStudents, AcademyRoutes.studentDetail(id))
                                                },
                                            onSaveStudent = { st ->
                                                academicsViewModel.saveStudent(st) {
                                                    showMessage(context.getString(R.string.student_saved))
                                                }
                                            },
                                            onSaveClass = { academicsViewModel.saveClass(it) },
                                            onSetStudentStatus = { st, status ->
                                                academicsViewModel.setStudentStatus(st, status) {
                                                    val msgRes = when (status) {
                                                        StudentStatus.PASSED_OUT -> R.string.student_marked_passed_out
                                                        StudentStatus.LEFT -> R.string.student_marked_left
                                                        else -> R.string.student_reactivated
                                                    }
                                                    showMessage(context.getString(msgRes))
                                                }
                                            },
                                            onDeleteStudent = { st ->
                                                academicsViewModel.deleteStudent(st) {
                                                    showMessage(context.getString(R.string.student_deleted))
                                                }
                                            },
                                            onNavigateToClasses = {
                                                navigateGuarded(teacherPermissions.viewClasses, AcademyRoutes.classes(openCreate = isAdmin))
                                            }
                                        )
                                    }

                                    BottomTabSwipeLogic.TAB_ATTENDANCE -> {
                                        val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                                        val students by academicsViewModel.students.collectAsStateWithLifecycle()
                                        val attendanceRecords by academicsViewModel.attendanceRecords.collectAsStateWithLifecycle()
                                        val selectedAttClassId by academicsViewModel.selectedAttendanceClassId.collectAsStateWithLifecycle()
                                        val selectedAttDateKey by academicsViewModel.selectedAttendanceDateKey.collectAsStateWithLifecycle()
                                        val attDraft by academicsViewModel.attendanceDraft.collectAsStateWithLifecycle()
                                        val attLoading by academicsViewModel.attendanceLoading.collectAsStateWithLifecycle()
                                        AttendanceScreen(
                                            classes = classes,
                                            students = students,
                                            allAttendanceRecords = attendanceRecords,
                                            selectedClassId = selectedAttClassId,
                                            selectedDateKey = selectedAttDateKey,
                                            draftList = attDraft,
                                            isLoading = attLoading,
                                            isAdmin = isAdmin,
                                            canMarkAttendance = teacherPermissions.markAttendance,
                                            onSelectClass = academicsViewModel::selectAttendanceClass,
                                            onSelectDate = academicsViewModel::selectAttendanceDate,
                                            onSetStatus = academicsViewModel::setStudentAttendanceStatus,
                                            onToggleStatus = academicsViewModel::toggleStudentAttendanceStatus,
                                            onMarkAllPresent = academicsViewModel::markAllPresent,
                                            onSaveAttendance = {
                                                academicsViewModel.saveAttendance { formattedDate ->
                                                    showMessage(context.getString(R.string.attendance_saved, formattedDate))
                                                }
                                            },
                                            onSaveClass = { academicsViewModel.saveClass(it) },
                                            onAddStudentClick = { navController.navigate(AcademyRoutes.STUDENTS_CREATE) },
                                            onSendAttendanceWhatsApp = { student, className, dateLabel, status ->
                                                activeWhatsAppTarget = student to ParentMessageRequest(
                                                    type = WhatsAppMessageType.ATTENDANCE_ALERT,
                                                    academyName = profile.academyName,
                                                    studentName = student.name,
                                                    className = className,
                                                    dateLabel = dateLabel,
                                                    attendanceStatus = status
                                                )
                                            }
                                        )
                                    }

                                    BottomTabSwipeLogic.TAB_FEES -> {
                                        val feeChargesState by financeViewModel.feeChargesState.collectAsStateWithLifecycle()
                                        val students by academicsViewModel.students.collectAsStateWithLifecycle()
                                        val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                                        val exams by academicsViewModel.exams.collectAsStateWithLifecycle()
                                        val classMap = remember(classes) { classes.associateBy { it.id } }
                                        FeesScreen(
                                            initialTab = feesRequestedTab,
                                            requestedTabVersion = feesRequestedTabVersion,
                                            onConsumeRequestedTab = { feesRequestedTabVersion = 0 },
                                            isAdmin = isAdmin,
                                            feeChargesState = feeChargesState,
                                            students = students,
                                            classes = classes,
                                            exams = exams,
                                            profile = profile,
                                            onGenerateMonthlyTuition = { mKey, cId, _ ->
                                                financeViewModel.generateMonthlyTuitionFees(mKey, cId) { created, skipped ->
                                                    showMessage(context.getString(R.string.fees_generated_result, created, skipped))
                                                }
                                            },
                                            onCreatePaperFeeBatch = { cId, title, amt, due, _ ->
                                                financeViewModel.createPaperFeeCharges(cId, title, amt, due) { created, skipped ->
                                                    showMessage(context.getString(R.string.paper_fees_created_result, created, skipped))
                                                }
                                            },
                                            onCreateOtherFee = { sId, subType, title, amt, disc, due ->
                                                financeViewModel.createOtherFeeCharge(sId, subType, title, amt, disc, due) {
                                                    showMessage(context.getString(R.string.save))
                                                }
                                            },
                                            onCollectTuitionFifo = financeViewModel::collectTuitionPaymentFifo,
                                            onCollectSingleCharge = financeViewModel::collectSingleChargePayment,
                                            onDeleteCharge = financeViewModel::deleteFeeCharge,
                                            onSaveClass = { academicsViewModel.saveClass(it) },
                                            onAddStudentClick = { navController.navigate(AcademyRoutes.STUDENTS_CREATE) },
                                            onShowMessage = ::showMessage,
                                            onSendFeeWhatsApp = { student, tDue, pDue, oDue ->
                                                activeWhatsAppTarget = student to ParentMessageRequest(
                                                    type = WhatsAppMessageType.FEE_REMINDER,
                                                    academyName = profile.academyName,
                                                    studentName = student.name,
                                                    className = classMap[student.classId]?.name ?: "",
                                                    tuitionPending = tDue,
                                                    paperFeePending = pDue,
                                                    otherFeePending = oDue
                                                )
                                            }
                                        )
                                    }

                                    else -> {
                                        val totalTrashCount by academicsViewModel.totalTrashCount.collectAsStateWithLifecycle()
                                        MoreScreen(
                                            isAdmin = isAdmin,
                                            permissions = teacherPermissions,
                                            trashCount = totalTrashCount,
                                            onOpenTeachers = {
                                                navigateGuarded(teacherPermissions.viewTeachers, AcademyRoutes.teachers(openCreate = false))
                                            },
                                            onOpenClasses = {
                                                navigateGuarded(teacherPermissions.viewClasses, AcademyRoutes.classes(openCreate = false))
                                            },
                                            onOpenExams = {
                                                navigateGuarded(teacherPermissions.viewExams, AcademyRoutes.exams(openCreate = false))
                                            },
                                            onOpenLedger = {
                                                navigateGuarded(teacherPermissions.viewLedger, AcademyRoutes.LEDGER)
                                            },
                                            onOpenReports = {
                                                navigateGuarded(teacherPermissions.viewReports, AcademyRoutes.REPORTS)
                                            },
                                            onOpenTrash = { navController.navigate(AcademyRoutes.TRASH) },
                                            onOpenSettings = { navController.navigate(AcademyRoutes.SETTINGS) }
                                        )
                                    }
                                }
                            }
                            }
                        }

                        composable(AcademyRoutes.STUDENTS_CREATE) {
                            if (!isAdmin) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val studentsState by academicsViewModel.studentsState.collectAsStateWithLifecycle()
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            StudentsScreen(
                                studentsState = studentsState,
                                classes = classes,
                                subjects = subjects,
                                isAdmin = isAdmin,
                                initialShowCreate = true,
                                onCreateDialogClosed = { navController.popBackStack() },
                                onStudentClick = { id -> navController.navigate(AcademyRoutes.studentDetail(id)) },
                                onSaveStudent = { st ->
                                    academicsViewModel.saveStudent(st) {
                                        showMessage(context.getString(R.string.student_saved))
                                    }
                                },
                                onSaveClass = { academicsViewModel.saveClass(it) },
                                onSetStudentStatus = { st, status ->
                                    academicsViewModel.setStudentStatus(st, status) {
                                        val msgRes = when (status) {
                                            StudentStatus.PASSED_OUT -> R.string.student_marked_passed_out
                                            StudentStatus.LEFT -> R.string.student_marked_left
                                            else -> R.string.student_reactivated
                                        }
                                        showMessage(context.getString(msgRes))
                                    }
                                },
                                onDeleteStudent = { st ->
                                    academicsViewModel.deleteStudent(st) {
                                        showMessage(context.getString(R.string.student_deleted))
                                    }
                                },
                                onNavigateToClasses = { navController.navigate(AcademyRoutes.classes(openCreate = true)) }
                            )
                        }

                        composable(
                            route = AcademyRoutes.STUDENT_DETAIL,
                            arguments = listOf(navArgument("studentId") { type = NavType.StringType })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewStudents) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val studentId = entry.arguments?.getString("studentId") ?: ""
                            val student by academicsViewModel.observeStudent(studentId).collectAsStateWithLifecycle(initialValue = null)
                            val stAttendance by academicsViewModel.observeStudentAttendance(studentId).collectAsStateWithLifecycle(initialValue = emptyList())
                            val stCharges by financeViewModel.observeStudentFeeCharges(studentId).collectAsStateWithLifecycle(initialValue = emptyList())
                            val stPayments by financeViewModel.observeStudentFeePayments(studentId).collectAsStateWithLifecycle(initialValue = emptyList())
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val exams by academicsViewModel.exams.collectAsStateWithLifecycle()
                            val examMarks by academicsViewModel.examMarks.collectAsStateWithLifecycle()

                            StudentDetailScreen(
                                student = student,
                                classes = classes,
                                subjects = subjects,
                                allStudents = students,
                                exams = exams,
                                allExamMarks = examMarks,
                                attendanceRecords = stAttendance,
                                feeCharges = stCharges,
                                feePayments = stPayments,
                                profile = profile,
                                isAdmin = isAdmin,
                                canViewAttendance = teacherPermissions.viewAttendance,
                                canViewFees = teacherPermissions.viewFees,
                                canViewExams = teacherPermissions.viewExams,
                                onSendWhatsAppRequest = { st, req -> activeWhatsAppTarget = st to req },
                                onBack = { navController.popBackStack() },
                                onSaveStudent = { st ->
                                    academicsViewModel.saveStudent(st) {
                                        showMessage(context.getString(R.string.student_saved))
                                    }
                                },
                                onSetStatus = { st, status ->
                                    academicsViewModel.setStudentStatus(st, status) {
                                        val msgRes = when (status) {
                                            StudentStatus.PASSED_OUT -> R.string.student_marked_passed_out
                                            StudentStatus.LEFT -> R.string.student_marked_left
                                            else -> R.string.student_reactivated
                                        }
                                        showMessage(context.getString(msgRes))
                                    }
                                },
                                onDeleteStudent = { st ->
                                    academicsViewModel.deleteStudent(st) {
                                        showMessage(context.getString(R.string.student_deleted))
                                    }
                                },
                                computeExamResults = academicsViewModel::computeExamResults
                            )
                        }

                        composable(
                            route = AcademyRoutes.TEACHERS,
                            arguments = listOf(navArgument("create") { type = NavType.BoolType; defaultValue = false })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewTeachers) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val openCreate = isAdmin && (entry.arguments?.getBoolean("create") ?: false)
                            val teachersState by academicsViewModel.teachersState.collectAsStateWithLifecycle()
                            val salaryPayments by academicsViewModel.salaryPayments.collectAsStateWithLifecycle()
                            TeachersScreen(
                                teachersState = teachersState,
                                salaryPayments = salaryPayments,
                                isAdmin = isAdmin,
                                canViewSalaries = teacherPermissions.viewTeacherSalaries,
                                initialShowCreate = openCreate,
                                onBack = { navController.popBackStack() },
                                onSaveTeacher = { academicsViewModel.saveTeacher(it) },
                                onDeleteTeacher = { academicsViewModel.deleteTeacher(it) },
                                onRecordSalary = { teacher, mKey, amt, paidDate, notes, alsoExp ->
                                    academicsViewModel.recordSalaryPayment(
                                        teacher, mKey, amt, paidDate, notes, alsoExp
                                    ) {
                                        showMessage(context.getString(R.string.salary_paid_msg))
                                    }
                                },
                                onDeleteSalary = { academicsViewModel.deleteSalaryPayment(it) }
                            )
                        }

                        composable(
                            route = AcademyRoutes.CLASSES,
                            arguments = listOf(navArgument("create") { type = NavType.BoolType; defaultValue = false })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewClasses) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val openCreate = isAdmin && (entry.arguments?.getBoolean("create") ?: false)
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            ClassesScreen(
                                classes = classes,
                                students = students,
                                subjects = subjects,
                                isAdmin = isAdmin,
                                initialShowCreate = openCreate,
                                onBack = { navController.popBackStack() },
                                onClassClick = { id -> navController.navigate(AcademyRoutes.classDetail(id)) },
                                onSaveClass = { academicsViewModel.saveClass(it) },
                                onDeleteClass = { cls ->
                                    academicsViewModel.deleteClass(cls) { result ->
                                        result.onFailure {
                                            val count = students.count { s -> s.classId == cls.id }
                                            showMessage(context.getString(R.string.delete_class_has_students, count))
                                        }
                                    }
                                }
                            )
                        }

                        composable(
                            route = AcademyRoutes.CLASS_DETAIL,
                            arguments = listOf(navArgument("classId") { type = NavType.StringType })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewClasses) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val classId = entry.arguments?.getString("classId") ?: ""
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val attendanceRecords by academicsViewModel.attendanceRecords.collectAsStateWithLifecycle()
                            val feeCharges by financeViewModel.feeCharges.collectAsStateWithLifecycle()
                            val exams by academicsViewModel.exams.collectAsStateWithLifecycle()
                            val examMarks by academicsViewModel.examMarks.collectAsStateWithLifecycle()

                            val cls = classes.find { it.id == classId }
                            val clsSubjects by academicsViewModel.observeSubjectsByClass(classId)
                                .collectAsStateWithLifecycle(initialValue = emptyList())
                            val clsTimetable by academicsViewModel.observeTimetableByClass(classId)
                                .collectAsStateWithLifecycle(initialValue = emptyList())

                            val clsStudents = remember(students, classId) {
                                students.filter { it.classId == classId }
                            }
                            val clsAttendance = remember(attendanceRecords, classId) {
                                attendanceRecords.filter { it.classId == classId }
                            }
                            val clsCharges = remember(feeCharges, classId) {
                                feeCharges.filter { it.classId == classId }
                            }
                            val clsExams = remember(exams, classId) {
                                exams.filter { it.classId == classId }
                            }

                            ClassDetailScreen(
                                academyClass = cls,
                                subjects = clsSubjects,
                                timetable = clsTimetable,
                                classStudents = clsStudents,
                                attendanceRecords = clsAttendance,
                                feeCharges = clsCharges,
                                exams = clsExams,
                                examMarks = examMarks,
                                computeExamResults = academicsViewModel::computeExamResults,
                                allClasses = classes,
                                onPassOutBatch = { ids ->
                                    academicsViewModel.passOutStudentsBatch(ids) { count ->
                                        showMessage(context.getString(R.string.batch_passed_out_msg, count))
                                    }
                                },
                                onPromoteBatch = { ids, targetId ->
                                    academicsViewModel.promoteStudentsBatch(ids, targetId) { count ->
                                        val targetName = classes.find { it.id == targetId }?.name ?: ""
                                        showMessage(context.getString(R.string.batch_promoted_msg, count, targetName))
                                    }
                                },
                                onStudentClick = { id ->
                                    navigateGuarded(teacherPermissions.viewStudents, AcademyRoutes.studentDetail(id))
                                },
                                isAdmin = isAdmin,
                                canViewStudents = teacherPermissions.viewStudents,
                                canViewAttendance = teacherPermissions.viewAttendance,
                                canViewFees = teacherPermissions.viewFees,
                                canViewExams = teacherPermissions.viewExams,
                                onEnsureClassSubjectsSynced = academicsViewModel::ensureClassSubjectsSynced,
                                onBack = { navController.popBackStack() },
                                onSaveSubject = { academicsViewModel.saveSubject(it) },
                                onDeleteSubject = { academicsViewModel.deleteSubject(it) },
                                onSaveTimetable = { academicsViewModel.saveTimetableEntry(it) },
                                onDeleteTimetable = { academicsViewModel.deleteTimetableEntry(it) }
                            )
                        }

                        composable(AcademyRoutes.LEDGER) {
                            if (!isAdmin && !teacherPermissions.viewLedger) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val ledgerState by financeViewModel.ledgerEntriesState.collectAsStateWithLifecycle()
                            val feePayments by financeViewModel.feePayments.collectAsStateWithLifecycle()
                            LedgerScreen(
                                ledgerState = ledgerState,
                                feePayments = feePayments,
                                isAdmin = isAdmin,
                                onBack = { navController.popBackStack() },
                                onSaveEntry = { financeViewModel.saveLedgerEntry(it) },
                                onDeleteEntry = { financeViewModel.deleteLedgerEntry(it) }
                            )
                        }

                        composable(
                            route = AcademyRoutes.EXAMS,
                            arguments = listOf(navArgument("create") { type = NavType.BoolType; defaultValue = false })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewExams) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val openCreate = isAdmin && (entry.arguments?.getBoolean("create") ?: false)
                            val examsState by academicsViewModel.examsState.collectAsStateWithLifecycle()
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            ExamsScreen(
                                examsState = examsState,
                                classes = classes,
                                subjects = subjects,
                                students = students,
                                isAdmin = isAdmin,
                                initialShowCreate = openCreate,
                                onBack = { navController.popBackStack() },
                                onExamClick = { id -> navController.navigate(AcademyRoutes.examDetail(id)) },
                                onSaveExam = { academicsViewModel.saveExam(it) },
                                onSaveClass = { academicsViewModel.saveClass(it) },
                                onDeleteExam = { academicsViewModel.deleteExam(it) }
                            )
                        }

                        composable(
                            route = AcademyRoutes.EXAM_DETAIL,
                            arguments = listOf(navArgument("examId") { type = NavType.StringType })
                        ) { entry ->
                            if (!isAdmin && !teacherPermissions.viewExams) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val examId = entry.arguments?.getString("examId") ?: ""
                            val exams by academicsViewModel.exams.collectAsStateWithLifecycle()
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            val exam = exams.find { it.id == examId }
                            val cls = classes.find { it.id == exam?.classId }
                            val clsStudents = remember(students, exam) {
                                students.filter { it.classId == exam?.classId }
                                    .sortedBy { it.rollNo }
                            }
                            val clsSubjects = remember(subjects, exam) {
                                subjects.filter { it.classId == exam?.classId }
                            }
                            val marks by app.repository.observeExamMarks(examId)
                                .collectAsStateWithLifecycle(initialValue = emptyList())

                            ExamDetailScreen(
                                exam = exam,
                                academyClass = cls,
                                classStudents = clsStudents,
                                classSubjects = clsSubjects,
                                examMarks = marks,
                                profile = profile,
                                isAdmin = isAdmin,
                                canEditMarks = teacherPermissions.editExamMarks,
                                onEnsureClassSubjectsSynced = academicsViewModel::ensureClassSubjectsSynced,
                                onAddStudentClick = { navController.navigate(AcademyRoutes.STUDENTS_CREATE) },
                                onUpdateSubjectTotalMarks = { eId, subject, newMax ->
                                    academicsViewModel.updateSubjectTotalMarksForExam(eId, subject, newMax) {
                                        showMessage(context.getString(R.string.max_marks_updated))
                                    }
                                },
                                computeExamResults = academicsViewModel::computeExamResults,
                                onBack = { navController.popBackStack() },
                                onSaveMarks = { eId, subject, map, evaluatedIds ->
                                    academicsViewModel.saveExamMarksForSubject(eId, subject, map, evaluatedIds) {
                                        showMessage(context.getString(R.string.marks_saved))
                                    }
                                },
                                onSendExamWhatsApp = { student, ex, className, result ->
                                    activeWhatsAppTarget = student to ParentMessageRequest(
                                        type = WhatsAppMessageType.EXAM_RESULT,
                                        academyName = profile.academyName,
                                        studentName = student.name,
                                        className = className,
                                        subjectOrExamTitle = ex.name,
                                        dateLabel = FormatUtils.formatDate(ex.examDate),
                                        obtainedMarks = FormatUtils.formatMarks(result.obtainedTotal),
                                        totalMarks = result.maxTotal.toString(),
                                        percentageLabel = FormatUtils.formatPercent(result.percentage),
                                        grade = result.grade
                                    )
                                }
                            )
                        }

                        composable(AcademyRoutes.REPORTS) {
                            if (!isAdmin && !teacherPermissions.viewReports) {
                                LaunchedEffect(Unit) {
                                    showMessage(context.getString(R.string.access_restricted_by_admin))
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val subjects by academicsViewModel.subjects.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val attendanceRecords by academicsViewModel.attendanceRecords.collectAsStateWithLifecycle()
                            val feeCharges by financeViewModel.feeCharges.collectAsStateWithLifecycle()
                            val feePayments by financeViewModel.feePayments.collectAsStateWithLifecycle()
                            val ledgerEntries by financeViewModel.ledgerEntries.collectAsStateWithLifecycle()
                            val exams by academicsViewModel.exams.collectAsStateWithLifecycle()
                            val examMarks by academicsViewModel.examMarks.collectAsStateWithLifecycle()
                            val teachers by academicsViewModel.teachers.collectAsStateWithLifecycle()
                            val salaryPayments by academicsViewModel.salaryPayments.collectAsStateWithLifecycle()
                            ReportsScreen(
                                profile = profile,
                                isAdmin = isAdmin,
                                permissions = teacherPermissions,
                                classes = classes,
                                subjects = subjects,
                                students = students,
                                attendanceRecords = attendanceRecords,
                                feeCharges = feeCharges,
                                feePayments = feePayments,
                                ledgerEntries = ledgerEntries,
                                exams = exams,
                                examMarks = examMarks,
                                teachers = teachers,
                                salaryPayments = salaryPayments,
                                computeExamResults = academicsViewModel::computeExamResults,
                                onBack = { navController.popBackStack() },
                                onShowError = ::showMessage
                            )
                        }

                        composable(AcademyRoutes.TRASH) {
                            if (!isAdmin) {
                                LaunchedEffect(Unit) {
                                    navController.popBackStack()
                                }
                                return@composable
                            }
                            val delStudents by academicsViewModel.deletedStudents.collectAsStateWithLifecycle()
                            val delClasses by academicsViewModel.deletedClasses.collectAsStateWithLifecycle()
                            val delTeachers by academicsViewModel.deletedTeachers.collectAsStateWithLifecycle()
                            val delExams by academicsViewModel.deletedExams.collectAsStateWithLifecycle()
                            val delCharges by financeViewModel.deletedFeeCharges.collectAsStateWithLifecycle()
                            val delSalaries by academicsViewModel.deletedSalaryPayments.collectAsStateWithLifecycle()
                            val delLedger by financeViewModel.deletedLedgerEntries.collectAsStateWithLifecycle()
                            val students by academicsViewModel.students.collectAsStateWithLifecycle()
                            val classes by academicsViewModel.classes.collectAsStateWithLifecycle()
                            val teachers by academicsViewModel.teachers.collectAsStateWithLifecycle()

                            TrashScreen(
                                deletedStudents = delStudents,
                                deletedClasses = delClasses,
                                deletedTeachers = delTeachers,
                                deletedExams = delExams,
                                deletedFeeCharges = delCharges,
                                deletedSalaryPayments = delSalaries,
                                deletedLedgerEntries = delLedger,
                                activeStudents = students,
                                activeClasses = classes,
                                activeTeachers = teachers,
                                onRestoreStudent = { st ->
                                    academicsViewModel.restoreStudent(st) {
                                        showMessage(context.getString(R.string.trash_restored_msg, st.name))
                                    }
                                },
                                onPurgeStudent = { st ->
                                    academicsViewModel.purgeStudent(st) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreClass = { cls ->
                                    academicsViewModel.restoreClass(cls) {
                                        showMessage(context.getString(R.string.trash_restored_msg, cls.name))
                                    }
                                },
                                onPurgeClass = { cls ->
                                    academicsViewModel.purgeClass(cls) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreTeacher = { t ->
                                    academicsViewModel.restoreTeacher(t) {
                                        showMessage(context.getString(R.string.trash_restored_msg, t.name))
                                    }
                                },
                                onPurgeTeacher = { t ->
                                    academicsViewModel.purgeTeacher(t) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreExam = { ex ->
                                    academicsViewModel.restoreExam(ex) {
                                        showMessage(context.getString(R.string.trash_restored_msg, ex.name))
                                    }
                                },
                                onPurgeExam = { ex ->
                                    academicsViewModel.purgeExam(ex) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreFeeCharge = { fc ->
                                    financeViewModel.restoreFeeCharge(fc) {
                                        showMessage(context.getString(R.string.trash_restored_msg, fc.title))
                                    }
                                },
                                onPurgeFeeCharge = { fc ->
                                    financeViewModel.purgeFeeCharge(fc) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreSalaryPayment = { sp ->
                                    academicsViewModel.restoreSalaryPayment(sp) {
                                        showMessage(context.getString(R.string.trash_restored_msg, FormatUtils.formatMonthKey(sp.monthKey)))
                                    }
                                },
                                onPurgeSalaryPayment = { sp ->
                                    academicsViewModel.purgeSalaryPayment(sp) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onRestoreLedgerEntry = { le ->
                                    financeViewModel.restoreLedgerEntry(le) {
                                        showMessage(context.getString(R.string.trash_restored_msg, le.title))
                                    }
                                },
                                onPurgeLedgerEntry = { le ->
                                    financeViewModel.purgeLedgerEntry(le) {
                                        showMessage(context.getString(R.string.trash_purged_msg))
                                    }
                                },
                                onEmptyTrash = {
                                    academicsViewModel.emptyAllTrash {
                                        showMessage(context.getString(R.string.trash_emptied_msg))
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AcademyRoutes.SETTINGS) {
                            val devicePrefix by appLockViewModel.devicePrefix.collectAsStateWithLifecycle()
                            val hasPinSet by appLockViewModel.hasPinSet.collectAsStateWithLifecycle()
                            val autoLockEnabled by appLockViewModel.autoLockEnabled.collectAsStateWithLifecycle()
                            val remindersEnabled by appLockViewModel.remindersEnabled.collectAsStateWithLifecycle()
                            val reminderHour by appLockViewModel.reminderHour.collectAsStateWithLifecycle()
                            val members by appLockViewModel.members.collectAsStateWithLifecycle()
                            val totalTrashCount by academicsViewModel.totalTrashCount.collectAsStateWithLifecycle()
                            SettingsScreen(
                                profile = profile,
                                authSession = authSession,
                                syncStatus = syncStatus,
                                devicePrefix = devicePrefix,
                                hasPinSet = hasPinSet,
                                autoLockEnabled = autoLockEnabled,
                                members = members,
                                isFirebaseConfigured = appLockViewModel.isFirebaseConfigured,
                                isDarkMode = isDarkMode,
                                onToggleDarkMode = appLockViewModel::setDarkMode,
                                remindersEnabled = remindersEnabled,
                                reminderHour = reminderHour,
                                onToggleReminders = appLockViewModel::setRemindersEnabled,
                                onSelectReminderHour = appLockViewModel::setReminderHour,
                                onToggleAutoLock = appLockViewModel::setAutoLockEnabled,
                                onLockNow = appLockViewModel::lockNow,
                                trashCount = totalTrashCount,
                                onOpenTrash = { navController.navigate(AcademyRoutes.TRASH) },
                                onSaveProfile = { name, tag, phone, addr, logo ->
                                    appLockViewModel.saveProfile(name, tag, phone, addr, logo) {
                                        showMessage(context.getString(R.string.profile_saved))
                                    }
                                },
                                onChangePin = appLockViewModel::setOrChangePin,
                                onSetDevicePrefix = { newPrefix ->
                                    appLockViewModel.setDevicePrefix(newPrefix) {
                                        showMessage(context.getString(R.string.prefix_saved))
                                    }
                                },
                                onInviteTeacher = appLockViewModel::inviteTeacherByEmail,
                                onUpdateTeacherPermissions = appLockViewModel::updateTeacherPermissions,
                                onRemoveTeacher = appLockViewModel::removeTeacherMember,
                                onManualSync = appLockViewModel::triggerManualSync,
                                onSignOut = appLockViewModel::signOut,
                                onExportBackup = appLockViewModel::exportBackupArchive,
                                onRestoreBackup = appLockViewModel::restoreBackupArchive,
                                onDatabaseRestored = {
                                    (context as? Activity)?.let { activity ->
                                        AppLockSuppressor.suppressNextLock()
                                        val restartIntent = Intent(activity, MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                        }
                                        activity.startActivity(restartIntent)
                                        activity.finish()
                                    }
                                },
                                onShowMessage = ::showMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
            }
        }
    }

    activeWhatsAppTarget?.let { (student, request) ->
        ParentWhatsAppSheet(
            student = student,
            request = request,
            initialDraft = academicsViewModel.buildLocalParentMessage(request),
            onDismiss = { activeWhatsAppTarget = null },
            onSendResult = { res ->
                res.onFailure { err ->
                    showMessage(err.localizedMessage ?: context.getString(R.string.error_generic))
                }
            }
        )
    }
}

@Composable
private fun GooglePhotosFloatingBottomBar(
    navItems: List<BottomNavItem>,
    activeTabIndex: Int,
    onSelectTab: (Int) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val barSurfaceColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    }
    val barBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = if (isDark) 0.55f else 0.75f
    )
    val primaryItems = remember(navItems) {
        navItems.filter { it.tabIndex != BottomTabSwipeLogic.TAB_MORE }
    }
    val moreItem = remember(navItems) {
        navItems.find { it.tabIndex == BottomTabSwipeLogic.TAB_MORE }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxWidth < 360.dp
        Row(
            modifier = Modifier.padding(
                start = if (compact) 8.dp else 12.dp,
                top = 8.dp,
                end = if (compact) 8.dp else 12.dp,
                bottom = 26.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (primaryItems.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = barSurfaceColor,
                    border = BorderStroke(1.dp, barBorderColor),
                    shadowElevation = 6.dp,
                    tonalElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier.padding(if (compact) 3.dp else 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        primaryItems.forEach { item ->
                            val selected = activeTabIndex == item.tabIndex
                            val pillColor by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 160),
                                label = "nav_pill_bg"
                            )
                            val contentTint by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                animationSpec = tween(durationMillis = 160),
                                label = "nav_pill_tint"
                            )

                            Surface(
                                onClick = { onSelectTab(item.tabIndex) },
                                shape = CircleShape,
                                color = pillColor,
                                modifier = Modifier
                                    .defaultMinSize(
                                        minWidth = if (compact) 44.dp else 46.dp,
                                        minHeight = 48.dp
                                    )
                                    .height(48.dp)
                                    .animateContentSize(
                                        animationSpec = spring(
                                            dampingRatio = 0.88f,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                    .testTag(item.testTag)
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        horizontal = if (compact) {
                                            if (selected) 10.dp else 9.dp
                                        } else {
                                            if (selected) 13.dp else 12.dp
                                        }
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                        tint = contentTint,
                                        modifier = Modifier.size(if (compact) 19.dp else 21.dp)
                                    )
                                    AnimatedVisibility(
                                        visible = selected,
                                        enter = fadeIn(tween(130)) + expandHorizontally(tween(160)),
                                        exit = fadeOut(tween(90)) + shrinkHorizontally(tween(140))
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
                                            Text(
                                                text = stringResource(item.labelRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = contentTint,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = if (compact) Modifier.widthIn(max = 76.dp) else Modifier
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            moreItem?.let { item ->
                val moreSelected = activeTabIndex == item.tabIndex
                val circleBg by animateColorAsState(
                    targetValue = if (moreSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        barSurfaceColor
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "nav_more_bg"
                )
                val circleTint by animateColorAsState(
                    targetValue = if (moreSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "nav_more_tint"
                )
                val circleBorder = if (moreSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    barBorderColor
                }

                Surface(
                    onClick = { onSelectTab(item.tabIndex) },
                    shape = CircleShape,
                    color = circleBg,
                    border = BorderStroke(1.dp, circleBorder),
                    shadowElevation = 6.dp,
                    tonalElevation = 3.dp,
                    modifier = Modifier
                        .size(if (compact) 48.dp else 56.dp)
                        .testTag(item.testTag)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (moreSelected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = stringResource(item.labelRes),
                            tint = circleTint,
                            modifier = Modifier.size(if (compact) 21.dp else 23.dp)
                        )
                    }
                }
            }
        }
    }
}
