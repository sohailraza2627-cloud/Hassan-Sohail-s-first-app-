package com.example.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.local.AcademyMember
import com.example.data.local.AcademyProfile
import com.example.data.local.AuthSession
import com.example.data.local.TeacherPermissions
import com.example.data.local.UserRole
import com.example.data.sync.SyncStatus
import com.example.ui.components.BadgeTone
import com.example.ui.components.GoogleCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadge
import com.example.ui.components.SyncStatusBadge
import com.example.util.AppLockSuppressor
import com.example.util.DatabaseBackupHelper
import com.example.util.FormatUtils
import com.example.util.ImageStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profile: AcademyProfile,
    authSession: AuthSession,
    syncStatus: SyncStatus,
    devicePrefix: String,
    hasPinSet: Boolean,
    autoLockEnabled: Boolean = true,
    members: List<AcademyMember>,
    isFirebaseConfigured: Boolean,
    isDarkMode: Boolean,
    onToggleDarkMode: (Boolean) -> Unit,
    remindersEnabled: Boolean = false,
    reminderHour: Int = 17,
    onToggleReminders: (Boolean) -> Unit = {},
    onSelectReminderHour: (Int) -> Unit = {},
    onToggleAutoLock: (Boolean) -> Unit = {},
    onLockNow: () -> Unit = {},
    trashCount: Int = 0,
    onOpenTrash: () -> Unit = {},
    onSaveProfile: (name: String, tagline: String, phone: String, address: String, logoPath: String?) -> Unit,
    onChangePin: suspend (currentPin: String, newPin: String) -> Boolean,
    onSetDevicePrefix: (String) -> Unit,
    onInviteTeacher: suspend (name: String, email: String, permissions: TeacherPermissions) -> Result<AcademyMember>,
    onUpdateTeacherPermissions: suspend (member: AcademyMember, permissions: TeacherPermissions) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    onRemoveTeacher: suspend (AcademyMember) -> Result<Unit> = { Result.success(Unit) },
    onManualSync: () -> Unit = {},
    onSignOut: (CredentialManager) -> Unit,
    onExportBackup: (suspend (android.net.Uri) -> Result<Unit>)? = null,
    onRestoreBackup: (suspend (android.net.Uri, Boolean) -> Result<Unit>)? = null,
    onDatabaseRestored: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val isAdmin = authSession.isAdmin

    var academyName by rememberSaveable(profile.academyName) { mutableStateOf(profile.academyName) }
    var tagline by rememberSaveable(profile.tagline) { mutableStateOf(profile.tagline) }
    var phone by rememberSaveable(profile.phone) { mutableStateOf(profile.phone) }
    var address by rememberSaveable(profile.address) { mutableStateOf(profile.address) }
    var logoPath by rememberSaveable(profile.logoPath) { mutableStateOf(profile.logoPath) }
    var nameErr by rememberSaveable { mutableStateOf<String?>(null) }
    var prefixInput by rememberSaveable(devicePrefix) { mutableStateOf(devicePrefix) }

    var showChangePinDialog by rememberSaveable { mutableStateOf(false) }
    var showAddTeacherDialog by rememberSaveable { mutableStateOf(false) }
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingRestoreUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRemoveMember by remember { mutableStateOf<AcademyMember?>(null) }
    var pendingPermissionsMember by remember { mutableStateOf<AcademyMember?>(null) }
    var isRemovingMember by remember { mutableStateOf(false) }

    val requiredMsg = stringResource(R.string.field_required)
    val backupOkMsg = stringResource(R.string.backup_success)
    val backupErrMsg = stringResource(R.string.backup_error)
    val restoreOkMsg = stringResource(R.string.restore_success)
    val restoreInvalidMsg = stringResource(R.string.restore_invalid_file)
    val reminderEnabledMsg = stringResource(R.string.reminder_enabled_msg)
    val reminderDisabledMsg = stringResource(R.string.reminder_disabled_msg)
    val reminderDeniedMsg = stringResource(R.string.reminder_permission_denied)
    val syncTriggeredMsg = stringResource(R.string.sync_triggered_msg)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleReminders(true)
            onShowMessage(reminderEnabledMsg)
        } else {
            onToggleReminders(false)
            onShowMessage(reminderDeniedMsg)
        }
    }

    val cachedLogo = remember(logoPath) { ImageStorage.getCachedBitmap(logoPath) }
    val logoBitmap by produceState(initialValue = cachedLogo, key1 = logoPath) {
        value = if (logoPath.isNullOrBlank()) {
            null
        } else {
            ImageStorage.getCachedBitmap(logoPath) ?: ImageStorage.loadBitmapAsync(logoPath)
        }
    }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let {
            scope.launch {
                val saved = ImageStorage.copyUriToInternalStorageAsync(context, it, "academy_logo")
                if (saved != null) {
                    logoPath = saved
                }
            }
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        uri?.let { dest ->
            scope.launch {
                val res = onExportBackup?.invoke(dest) ?: withContext(Dispatchers.IO) {
                    DatabaseBackupHelper.exportDatabaseToUri(context, dest)
                }
                onShowMessage(if (res.isSuccess) backupOkMsg else backupErrMsg)
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { src ->
            pendingRestoreUriString = src.toString()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // Account & Cloud Sync
            item { SectionHeader(title = stringResource(R.string.account_section)) }
            item {
                GoogleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = authSession.name.ifBlank { profile.academyName },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (authSession.isOfflineLocalMode) {
                                    stringResource(R.string.auth_continue_offline)
                                } else {
                                    authSession.email
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        SyncStatusBadge(status = syncStatus)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBadge(
                            text = stringResource(
                                if (isAdmin) R.string.role_admin else R.string.role_teacher
                            ),
                            tone = if (isAdmin) BadgeTone.GREEN else BadgeTone.BLUE,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (isFirebaseConfigured && !authSession.isOfflineLocalMode) {
                            OutlinedButton(
                                onClick = {
                                    onManualSync()
                                    onShowMessage(syncTriggeredMsg)
                                },
                                modifier = Modifier.testTag("manual_sync_btn")
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.sync_now))
                            }
                        }
                        OutlinedButton(
                            onClick = { showSignOutConfirm = true },
                            modifier = Modifier.testTag("sign_out_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.sign_out))
                        }
                    }
                }
            }


            // Teacher Login Accounts (Admin only)
            if (isAdmin) {
                item { SectionHeader(title = stringResource(R.string.teacher_accounts_title)) }
                item {
                    GoogleCard {
                        Text(
                            text = stringResource(R.string.teacher_accounts_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))

                        val teacherMembers = remember(members) {
                            members.filter { it.role == UserRole.TEACHER }
                        }
                        val canManageCloudTeachers = isFirebaseConfigured && !authSession.isOfflineLocalMode
                        if (teacherMembers.isEmpty()) {
                            Text(
                                text = stringResource(R.string.no_teacher_accounts),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                teacherMembers.forEachIndexed { idx, member ->
                                    val isInvite = member.uid.startsWith("invite:")
                                    if (idx > 0) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = member.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = member.email,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                            }
                                            if (canManageCloudTeachers) {
                                                IconButton(
                                                    onClick = { pendingRemoveMember = member },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("remove_teacher_${member.uid}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.PersonRemove,
                                                        contentDescription = stringResource(
                                                            if (isInvite) R.string.revoke_invite_btn else R.string.remove_teacher_btn
                                                        ),
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                        val memberPerms = remember(member.permissionsJson) {
                                            TeacherPermissions.fromJson(member.permissionsJson)
                                        }
                                        val permCount = memberPerms.allowedCount()
                                        val (permSummaryText, permTone) = when {
                                            memberPerms.isAllEnabled() -> {
                                                stringResource(
                                                    R.string.teacher_perm_summary_all,
                                                    permCount,
                                                    TeacherPermissions.TOTAL_COUNT
                                                ) to BadgeTone.GREEN
                                            }
                                            permCount == 0 -> {
                                                stringResource(
                                                    R.string.teacher_perm_summary_none,
                                                    TeacherPermissions.TOTAL_COUNT
                                                ) to BadgeTone.RED
                                            }
                                            else -> {
                                                stringResource(
                                                    R.string.teacher_perm_summary_custom,
                                                    permCount,
                                                    TeacherPermissions.TOTAL_COUNT
                                                ) to BadgeTone.BLUE
                                            }
                                        }
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            StatusBadge(
                                                text = stringResource(
                                                    if (isInvite) R.string.teacher_status_invited else R.string.role_teacher
                                                ),
                                                tone = if (isInvite) BadgeTone.AMBER else BadgeTone.BLUE,
                                                modifier = Modifier.align(Alignment.CenterVertically)
                                            )
                                            StatusBadge(
                                                text = permSummaryText,
                                                tone = permTone,
                                                modifier = Modifier
                                                    .align(Alignment.CenterVertically)
                                                    .testTag("teacher_perm_badge_${member.uid}")
                                            )
                                        }
                                        if (canManageCloudTeachers) {
                                            OutlinedButton(
                                                onClick = { pendingPermissionsMember = member },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("teacher_permissions_btn_${member.uid}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Tune,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.teacher_permissions_btn))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        if (!canManageCloudTeachers) {
                            Text(
                                text = stringResource(R.string.auth_firebase_not_configured),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        OutlinedButton(
                            onClick = { showAddTeacherDialog = true },
                            enabled = canManageCloudTeachers,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("add_teacher_account_btn")
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.add_teacher_account))
                        }
                    }
                }
            }

            // Academy Profile
            item { SectionHeader(title = stringResource(R.string.academy_profile_section)) }
            item {
                GoogleCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(60.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val loadedLogo = logoBitmap
                                if (loadedLogo != null && !loadedLogo.isRecycled) {
                                    Image(
                                        bitmap = loadedLogo.asImageBitmap(),
                                        contentDescription = academyName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.School,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                        if (isAdmin) {
                            FlowRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        AppLockSuppressor.suppressNextLock()
                                        logoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.change_logo),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                                if (logoPath != null) {
                                    IconButton(
                                        onClick = { logoPath = null },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.remove_logo))
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = academyName,
                        onValueChange = { if (isAdmin) { academyName = it; nameErr = null } },
                        readOnly = !isAdmin,
                        label = { Text(stringResource(R.string.academy_name_label)) },
                        isError = nameErr != null,
                        supportingText = nameErr?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_academy_name_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tagline,
                        onValueChange = { if (isAdmin) tagline = it },
                        readOnly = !isAdmin,
                        label = { Text(stringResource(R.string.academy_tagline_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { if (isAdmin) phone = it },
                        readOnly = !isAdmin,
                        label = { Text(stringResource(R.string.academy_phone_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = address,
                        onValueChange = { if (isAdmin) address = it },
                        readOnly = !isAdmin,
                        label = { Text(stringResource(R.string.academy_address_label)) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isAdmin) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (academyName.isBlank()) {
                                    nameErr = requiredMsg
                                } else {
                                    onSaveProfile(academyName, tagline, phone, address, logoPath)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("save_profile_btn")
                        ) {
                            Text(stringResource(R.string.save))
                        }
                    }
                }
            }

            // Device Receipt Prefix (Admin only)
            if (isAdmin) {
                item {
                    GoogleCard {
                        Text(
                            text = stringResource(R.string.device_receipt_prefix_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        val preview = FormatUtils.normalizeDevicePrefix(prefixInput)
                        Text(
                            text = stringResource(R.string.device_receipt_prefix_hint, preview),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = prefixInput,
                                onValueChange = { raw ->
                                    prefixInput = raw.filter { it.isLetterOrDigit() }.take(4).uppercase()
                                },
                                label = { Text(stringResource(R.string.device_receipt_prefix_label)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("device_prefix_input")
                            )
                            Button(
                                onClick = { onSetDevicePrefix(prefixInput) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("save_device_prefix_btn")
                            ) {
                                Text(stringResource(R.string.save))
                            }
                        }
                    }
                }
            }

            item { SectionHeader(title = stringResource(R.string.appearance_section)) }
            item {
                val appLocales = AppCompatDelegate.getApplicationLocales()
                val activeLangTag = remember(appLocales) {
                    appLocales.get(0)?.language ?: ""
                }
                GoogleCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.dark_mode_label),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                stringResource(R.string.dark_mode_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isDarkMode,
                            onCheckedChange = onToggleDarkMode,
                            modifier = Modifier.testTag("dark_mode_switch")
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("language_selector"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.language_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.language_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val options = listOf(
                                Triple("", R.string.language_system, "lang_system"),
                                Triple("en", R.string.language_english, "lang_en"),
                                Triple("ur", R.string.language_urdu, "lang_ur")
                            )
                            options.forEachIndexed { index, (tag, labelRes, itemTag) ->
                                val selected = when {
                                    tag.isEmpty() -> activeLangTag.isEmpty()
                                    else -> activeLangTag == tag
                                }
                                SegmentedButton(
                                    selected = selected,
                                    onClick = {
                                        val localeList = if (tag.isEmpty()) {
                                            LocaleListCompat.getEmptyLocaleList()
                                        } else {
                                            LocaleListCompat.forLanguageTags(tag)
                                        }
                                        AppCompatDelegate.setApplicationLocales(localeList)
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = options.size
                                    ),
                                    modifier = Modifier.testTag(itemTag)
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { SectionHeader(title = stringResource(R.string.reminders_section)) }
            item {
                GoogleCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.reminders_enabled_label),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.reminders_enabled_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = remindersEnabled,
                            onCheckedChange = { enable ->
                                if (!enable) {
                                    onToggleReminders(false)
                                    onShowMessage(reminderDisabledMsg)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onToggleReminders(true)
                                    onShowMessage(reminderEnabledMsg)
                                }
                            },
                            modifier = Modifier.testTag("reminders_switch")
                        )
                    }
                    AnimatedVisibility(visible = remindersEnabled) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                            Text(
                                text = stringResource(R.string.reminder_time_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(8.dp))
                            val hourOptions = listOf(
                                16 to R.string.reminder_time_4pm,
                                17 to R.string.reminder_time_5pm,
                                18 to R.string.reminder_time_6pm,
                                20 to R.string.reminder_time_8pm
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                hourOptions.forEach { (hour, labelRes) ->
                                    FilterChip(
                                        selected = reminderHour == hour,
                                        onClick = { onSelectReminderHour(hour) },
                                        label = { Text(stringResource(labelRes)) },
                                        modifier = Modifier.testTag("reminder_hour_$hour")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { SectionHeader(title = stringResource(R.string.security_section)) }
            item {
                GoogleCard(contentPadding = PaddingValues(0.dp)) {
                    Surface(
                        onClick = { showChangePinDialog = true },
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_pin_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(Icons.Default.LockReset, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(if (hasPinSet) R.string.change_pin else R.string.set_pin),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(if (hasPinSet) R.string.change_pin_subtitle else R.string.set_pin_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (hasPinSet) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.auto_lock_label),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.auto_lock_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoLockEnabled,
                                onCheckedChange = onToggleAutoLock,
                                modifier = Modifier.testTag("auto_lock_switch")
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Surface(
                            onClick = onLockNow,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_app_now_btn")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.lock_app_now),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        stringResource(R.string.lock_app_now_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isAdmin) {
                item { SectionHeader(title = stringResource(R.string.backup_section)) }
                item {
                    GoogleCard(contentPadding = PaddingValues(0.dp)) {
                        Surface(
                            onClick = {
                                val fileName = "academy_manager_backup_${FormatUtils.currentDateKey()}.zip"
                                AppLockSuppressor.suppressNextLock()
                                backupLauncher.launch(fileName)
                            },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_db_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.backup_database), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(stringResource(R.string.backup_database_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Surface(
                            onClick = {
                                AppLockSuppressor.suppressNextLock()
                                restoreLauncher.launch(arrayOf("*/*"))
                            },
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restore_db_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.restore_database), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(stringResource(R.string.restore_database_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Surface(
                            onClick = onOpenTrash,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_trash_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.trash_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = if (trashCount > 0) {
                                            stringResource(R.string.trash_count_subtitle, trashCount)
                                        } else {
                                            stringResource(R.string.trash_subtitle)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

    if (showAddTeacherDialog) {
        InviteTeacherAccountDialog(
            onDismiss = { showAddTeacherDialog = false },
            onInvite = onInviteTeacher,
            onSuccess = { member ->
                showAddTeacherDialog = false
                onShowMessage(context.getString(R.string.teacher_invite_sent, member.email))
            }
        )
    }

    pendingPermissionsMember?.let { targetMember ->
        val initialPerms = remember(targetMember.uid, targetMember.permissionsJson) {
            TeacherPermissions.fromJson(targetMember.permissionsJson)
        }
        TeacherPermissionsDialog(
            memberKey = targetMember.uid,
            teacherName = targetMember.name,
            initialPermissions = initialPerms,
            onDismiss = { pendingPermissionsMember = null },
            onSave = { updatedPerms ->
                val res = onUpdateTeacherPermissions(targetMember, updatedPerms)
                res.onSuccess {
                    pendingPermissionsMember = null
                    onShowMessage(context.getString(R.string.teacher_permissions_saved, targetMember.name))
                }.onFailure { err ->
                    onShowMessage(err.localizedMessage ?: context.getString(R.string.teacher_permissions_save_failed))
                }
            }
        )
    }

    pendingRemoveMember?.let { target ->
        val isInvite = target.uid.startsWith("invite:")
        AlertDialog(
            onDismissRequest = { if (!isRemovingMember) pendingRemoveMember = null },
            title = {
                Text(
                    stringResource(
                        if (isInvite) R.string.revoke_invite_title else R.string.remove_teacher_title
                    )
                )
            },
            text = {
                Text(
                    if (isInvite) {
                        stringResource(R.string.revoke_invite_msg, target.email)
                    } else {
                        stringResource(R.string.remove_teacher_msg, target.name, target.email)
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isRemovingMember = true
                        scope.launch {
                            val res = onRemoveTeacher(target)
                            isRemovingMember = false
                            pendingRemoveMember = null
                            res.onSuccess {
                                val msg = if (isInvite) {
                                    context.getString(R.string.invite_revoked_msg, target.email)
                                } else {
                                    context.getString(R.string.teacher_removed_msg, target.name)
                                }
                                onShowMessage(msg)
                            }.onFailure { err ->
                                onShowMessage(err.localizedMessage ?: context.getString(R.string.error_generic))
                            }
                        }
                    },
                    enabled = !isRemovingMember,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_remove_teacher_btn")
                ) {
                    if (isRemovingMember) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        stringResource(
                            if (isInvite) R.string.revoke_invite_btn else R.string.remove_teacher_btn
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRemoveMember = null },
                    enabled = !isRemovingMember
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            hasPinSet = hasPinSet,
            onDismiss = { showChangePinDialog = false },
            onSubmit = { currentPin, newPin ->
                scope.launch {
                    val ok = onChangePin(currentPin, newPin)
                    if (ok) {
                        showChangePinDialog = false
                        onShowMessage(context.getString(R.string.pin_changed_success))
                    } else {
                        onShowMessage(context.getString(R.string.pin_wrong))
                    }
                }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.sign_out_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut(credentialManager)
                    }
                ) {
                    Text(stringResource(R.string.sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (pendingRestoreUriString != null) {
        var pauseCloudOnRestore by rememberSaveable(pendingRestoreUriString) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingRestoreUriString = null },
            title = { Text(stringResource(R.string.restore_confirm_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.restore_confirm_message))
                    if (!authSession.isOfflineLocalMode && isFirebaseConfigured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = pauseCloudOnRestore,
                                onCheckedChange = { pauseCloudOnRestore = it },
                                modifier = Modifier.testTag("restore_pause_cloud_checkbox")
                            )
                            Text(
                                text = stringResource(R.string.restore_pause_cloud_option),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (!pauseCloudOnRestore) {
                            Text(
                                text = stringResource(R.string.restore_sync_cloud_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uri = android.net.Uri.parse(pendingRestoreUriString)
                        val pauseCloud = pauseCloudOnRestore
                        pendingRestoreUriString = null
                        scope.launch {
                            val res = onRestoreBackup?.invoke(uri, pauseCloud) ?: withContext(Dispatchers.IO) {
                                DatabaseBackupHelper.restoreDatabaseFromUri(context, uri)
                            }
                            if (res.isSuccess) {
                                onShowMessage(restoreOkMsg)
                                onDatabaseRestored()
                            } else {
                                onShowMessage(restoreInvalidMsg)
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUriString = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InviteTeacherAccountDialog(
    onDismiss: () -> Unit,
    onInvite: suspend (name: String, email: String, permissions: TeacherPermissions) -> Result<AcademyMember>,
    onSuccess: (AcademyMember) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var selectedPermissions by remember { mutableStateOf(TeacherPermissions.ALL) }
    var showCustomizeDialog by remember { mutableStateOf(false) }

    val requiredMsg = stringResource(R.string.field_required)
    val invalidEmailMsg = stringResource(R.string.auth_invalid_email)
    val inviteFailedMsg = stringResource(R.string.invite_teacher_failed)

    val permCount = selectedPermissions.allowedCount()
    val summaryLabel = when {
        selectedPermissions.isAllEnabled() -> stringResource(
            R.string.teacher_perm_summary_all, permCount, TeacherPermissions.TOTAL_COUNT
        )
        permCount == 0 -> stringResource(
            R.string.teacher_perm_summary_none, TeacherPermissions.TOTAL_COUNT
        )
        else -> stringResource(
            R.string.teacher_perm_summary_custom, permCount, TeacherPermissions.TOTAL_COUNT
        )
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text(stringResource(R.string.add_teacher_account)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.invite_teacher_google_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text(stringResource(R.string.teacher_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; errorMsg = null },
                    label = { Text(stringResource(R.string.teacher_google_email_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.invite_initial_access),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { showCustomizeDialog = true },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("invite_customize_permissions_btn")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.invite_customize_permissions))
                    }
                }
                Text(
                    text = summaryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedPermissions == TeacherPermissions.ALL,
                        onClick = { selectedPermissions = TeacherPermissions.ALL },
                        label = { Text(stringResource(R.string.teacher_perm_preset_full)) }
                    )
                    FilterChip(
                        selected = selectedPermissions == TeacherPermissions.PRESET_ATTENDANCE_EXAMS,
                        onClick = { selectedPermissions = TeacherPermissions.PRESET_ATTENDANCE_EXAMS },
                        label = { Text(stringResource(R.string.teacher_perm_preset_att_exams)) }
                    )
                    FilterChip(
                        selected = selectedPermissions == TeacherPermissions.PRESET_VIEW_ONLY,
                        onClick = { selectedPermissions = TeacherPermissions.PRESET_VIEW_ONLY },
                        label = { Text(stringResource(R.string.teacher_perm_preset_view_only)) }
                    )
                    FilterChip(
                        selected = selectedPermissions == TeacherPermissions.PRESET_MINIMAL,
                        onClick = { selectedPermissions = TeacherPermissions.PRESET_MINIMAL },
                        label = { Text(stringResource(R.string.teacher_perm_preset_minimal)) }
                    )
                }

                AnimatedVisibility(visible = errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanEmail = email.trim().lowercase()
                    when {
                        name.isBlank() -> errorMsg = requiredMsg
                        !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> errorMsg = invalidEmailMsg
                        else -> {
                            isBusy = true
                            errorMsg = null
                            scope.launch {
                                val res = onInvite(name, cleanEmail, selectedPermissions.normalized())
                                isBusy = false
                                res.onSuccess(onSuccess)
                                res.onFailure { err ->
                                    errorMsg = err.localizedMessage ?: inviteFailedMsg
                                }
                            }
                        }
                    }
                },
                enabled = !isBusy
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(stringResource(R.string.invite_teacher_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.cancel))
            }
        }
    )

    if (showCustomizeDialog) {
        TeacherPermissionsDialog(
            memberKey = "invite_draft",
            teacherName = name.ifBlank { stringResource(R.string.role_teacher) },
            initialPermissions = selectedPermissions,
            onDismiss = { showCustomizeDialog = false },
            onSave = { updated ->
                selectedPermissions = updated
                showCustomizeDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeacherPermissionsDialog(
    memberKey: String,
    teacherName: String,
    initialPermissions: TeacherPermissions,
    onDismiss: () -> Unit,
    onSave: suspend (TeacherPermissions) -> Unit
) {
    val scope = rememberCoroutineScope()
    var draft by remember(memberKey) { mutableStateOf(initialPermissions.normalized()) }
    var isSaving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(stringResource(R.string.teacher_permissions_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.teacher_permissions_subtitle, teacherName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = stringResource(R.string.teacher_perm_presets),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = draft == TeacherPermissions.ALL,
                        onClick = { draft = TeacherPermissions.ALL },
                        label = { Text(stringResource(R.string.teacher_perm_preset_full)) },
                        modifier = Modifier.testTag("perm_preset_full")
                    )
                    FilterChip(
                        selected = draft == TeacherPermissions.PRESET_ATTENDANCE_EXAMS,
                        onClick = { draft = TeacherPermissions.PRESET_ATTENDANCE_EXAMS },
                        label = { Text(stringResource(R.string.teacher_perm_preset_att_exams)) },
                        modifier = Modifier.testTag("perm_preset_att_exams")
                    )
                    FilterChip(
                        selected = draft == TeacherPermissions.PRESET_VIEW_ONLY,
                        onClick = { draft = TeacherPermissions.PRESET_VIEW_ONLY },
                        label = { Text(stringResource(R.string.teacher_perm_preset_view_only)) },
                        modifier = Modifier.testTag("perm_preset_view_only")
                    )
                    FilterChip(
                        selected = draft == TeacherPermissions.PRESET_MINIMAL,
                        onClick = { draft = TeacherPermissions.PRESET_MINIMAL },
                        label = { Text(stringResource(R.string.teacher_perm_preset_minimal)) },
                        modifier = Modifier.testTag("perm_preset_minimal")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = { draft = TeacherPermissions.ALL },
                        enabled = !isSaving,
                        modifier = Modifier.testTag("perm_allow_all_btn")
                    ) {
                        Text(stringResource(R.string.teacher_perm_allow_all))
                    }
                    TextButton(
                        onClick = { draft = TeacherPermissions.NONE },
                        enabled = !isSaving,
                        modifier = Modifier.testTag("perm_clear_all_btn")
                    ) {
                        Text(stringResource(R.string.teacher_perm_clear_all))
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.teacher_perm_group_dashboard),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_dashboard_stats_title),
                    subtitle = stringResource(R.string.perm_dashboard_stats_desc),
                    checked = draft.viewDashboardStats,
                    onCheckedChange = { draft = draft.copy(viewDashboardStats = it) },
                    testTag = "perm_toggle_dashboard_stats"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_dashboard_finance_title),
                    subtitle = stringResource(R.string.perm_dashboard_finance_desc),
                    checked = draft.viewDashboardFinance,
                    onCheckedChange = { draft = draft.copy(viewDashboardFinance = it) },
                    testTag = "perm_toggle_dashboard_finance"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.teacher_perm_group_academics),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_students_title),
                    subtitle = stringResource(R.string.perm_students_desc),
                    checked = draft.viewStudents,
                    onCheckedChange = { draft = draft.copy(viewStudents = it) },
                    testTag = "perm_toggle_students"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_classes_title),
                    subtitle = stringResource(R.string.perm_classes_desc),
                    checked = draft.viewClasses,
                    onCheckedChange = { draft = draft.copy(viewClasses = it) },
                    testTag = "perm_toggle_classes"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_attendance_view_title),
                    subtitle = stringResource(R.string.perm_attendance_view_desc),
                    checked = draft.viewAttendance,
                    onCheckedChange = { enabled ->
                        draft = draft.copy(viewAttendance = enabled).normalized()
                    },
                    testTag = "perm_toggle_attendance_view"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_attendance_mark_title),
                    subtitle = stringResource(R.string.perm_attendance_mark_desc),
                    checked = draft.markAttendance,
                    onCheckedChange = { enabled ->
                        draft = if (enabled) {
                            draft.copy(viewAttendance = true, markAttendance = true)
                        } else {
                            draft.copy(markAttendance = false)
                        }
                    },
                    testTag = "perm_toggle_attendance_mark"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.teacher_perm_group_exams),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_exams_view_title),
                    subtitle = stringResource(R.string.perm_exams_view_desc),
                    checked = draft.viewExams,
                    onCheckedChange = { enabled ->
                        draft = draft.copy(viewExams = enabled).normalized()
                    },
                    testTag = "perm_toggle_exams_view"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_exams_mark_title),
                    subtitle = stringResource(R.string.perm_exams_mark_desc),
                    checked = draft.editExamMarks,
                    onCheckedChange = { enabled ->
                        draft = if (enabled) {
                            draft.copy(viewExams = true, editExamMarks = true)
                        } else {
                            draft.copy(editExamMarks = false)
                        }
                    },
                    testTag = "perm_toggle_exams_mark"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.teacher_perm_group_finance),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_fees_title),
                    subtitle = stringResource(R.string.perm_fees_desc),
                    checked = draft.viewFees,
                    onCheckedChange = { draft = draft.copy(viewFees = it) },
                    testTag = "perm_toggle_fees"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_teachers_title),
                    subtitle = stringResource(R.string.perm_teachers_desc),
                    checked = draft.viewTeachers,
                    onCheckedChange = { enabled ->
                        draft = draft.copy(viewTeachers = enabled).normalized()
                    },
                    testTag = "perm_toggle_teachers"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_teacher_salaries_title),
                    subtitle = stringResource(R.string.perm_teacher_salaries_desc),
                    checked = draft.viewTeacherSalaries,
                    onCheckedChange = { enabled ->
                        draft = if (enabled) {
                            draft.copy(viewTeachers = true, viewTeacherSalaries = true)
                        } else {
                            draft.copy(viewTeacherSalaries = false)
                        }
                    },
                    testTag = "perm_toggle_teacher_salaries"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_ledger_title),
                    subtitle = stringResource(R.string.perm_ledger_desc),
                    checked = draft.viewLedger,
                    onCheckedChange = { draft = draft.copy(viewLedger = it) },
                    testTag = "perm_toggle_ledger"
                )
                PermissionToggleRow(
                    title = stringResource(R.string.perm_reports_title),
                    subtitle = stringResource(R.string.perm_reports_desc),
                    checked = draft.viewReports,
                    onCheckedChange = { draft = draft.copy(viewReports = it) },
                    testTag = "perm_toggle_reports"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    isSaving = true
                    scope.launch {
                        onSave(draft.normalized())
                        isSaving = false
                    }
                },
                enabled = !isSaving,
                modifier = Modifier.testTag("save_teacher_permissions_btn")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun PermissionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Surface(
        onClick = { onCheckedChange(!checked) },
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}

@Composable
private fun ChangePinDialog(
    hasPinSet: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (currentPin: String, newPin: String) -> Unit
) {
    var currentPin by rememberSaveable { mutableStateOf("") }
    var newPin by rememberSaveable { mutableStateOf("") }
    var confirmPin by rememberSaveable { mutableStateOf("") }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }

    val mismatchMsg = stringResource(R.string.pin_mismatch)
    val lengthHintMsg = stringResource(R.string.pin_length_hint)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (hasPinSet) R.string.pin_change_title else R.string.set_pin)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasPinSet) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) currentPin = it; errorMsg = null },
                        label = { Text(stringResource(R.string.pin_current_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it; errorMsg = null },
                    label = { Text(stringResource(R.string.pin_new_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it; errorMsg = null },
                    label = { Text(stringResource(R.string.pin_confirm_new_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        hasPinSet && currentPin.length !in 4..6 -> errorMsg = lengthHintMsg
                        newPin.length !in 4..6 -> errorMsg = lengthHintMsg
                        newPin != confirmPin -> errorMsg = mismatchMsg
                        else -> onSubmit(currentPin, newPin)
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
