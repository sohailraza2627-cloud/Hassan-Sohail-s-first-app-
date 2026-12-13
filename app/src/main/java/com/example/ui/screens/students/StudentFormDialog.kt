package com.example.ui.screens.students

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AcademyClass
import com.example.data.local.Student
import com.example.data.local.StudentStatus
import com.example.data.local.Subject
import com.example.ui.components.ColoredInitialAvatar
import com.example.ui.components.DatePickerField
import com.example.ui.screens.classes.ClassFormDialog
import com.example.util.AppLockSuppressor
import com.example.util.FormatUtils
import com.example.util.ImageStorage
import com.example.util.SubjectCatalog
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudentFormDialog(
    initialStudent: Student? = null,
    classes: List<AcademyClass>,
    existingStudents: List<Student> = emptyList(),
    allSubjects: List<Subject> = emptyList(),
    onCreateClass: ((AcademyClass) -> Unit)? = null,
    onNavigateToClasses: () -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (Student) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = initialStudent != null

    var name by rememberSaveable(initialStudent?.id) { mutableStateOf(initialStudent?.name ?: "") }
    var fatherName by rememberSaveable(initialStudent?.id) { mutableStateOf(initialStudent?.fatherName ?: "") }
    var phone by rememberSaveable(initialStudent?.id) { mutableStateOf(initialStudent?.phone ?: "") }
    var guardianWhatsapp by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.guardianWhatsapp ?: "")
    }
    var address by rememberSaveable(initialStudent?.id) { mutableStateOf(initialStudent?.address ?: "") }
    var selectedClassId by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.classId ?: classes.firstOrNull()?.id ?: "")
    }
    val selectedClass = remember(classes, selectedClassId) { classes.find { it.id == selectedClassId } }

    var rollManuallyEdited by rememberSaveable(initialStudent?.id) { mutableStateOf(isEdit) }
    val suggestedRoll = remember(selectedClassId, existingStudents) {
        val classRolls = existingStudents
            .filter { it.classId == selectedClassId && it.status == StudentStatus.ACTIVE }
            .map { it.rollNo }
        FormatUtils.suggestNextRollNo(classRolls)
    }
    var rollNo by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.rollNo ?: suggestedRoll)
    }
    LaunchedEffect(selectedClassId, suggestedRoll) {
        if (!isEdit && !rollManuallyEdited) {
            rollNo = suggestedRoll
        }
    }
    var admissionDate by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.admissionDate ?: System.currentTimeMillis())
    }
    var discountStr by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.monthlyDiscount?.takeIf { it > 0L }?.toString() ?: "")
    }
    var photoPath by rememberSaveable(initialStudent?.id) { mutableStateOf(initialStudent?.photoPath) }
    var status by rememberSaveable(initialStudent?.id) {
        mutableStateOf(initialStudent?.status ?: StudentStatus.ACTIVE)
    }

    // Subject Selection State
    val initialParsedSubjects = remember(initialStudent?.id, initialStudent?.assignedSubjects) {
        SubjectCatalog.parseSubjects(initialStudent?.assignedSubjects)
    }
    val hasExistingExplicitSubjects = initialParsedSubjects.isNotEmpty()

    val selectedBaseCompulsory = remember(initialStudent?.id) {
        mutableStateListOf<String>().apply {
            if (hasExistingExplicitSubjects) {
                SubjectCatalog.COMPULSORY_BASE.forEach { base ->
                    if (initialParsedSubjects.any { it.equals(base, ignoreCase = true) }) {
                        add(base)
                    }
                }
            } else {
                addAll(SubjectCatalog.COMPULSORY_BASE)
            }
        }
    }

    var additionalOverridden by rememberSaveable(initialStudent?.id) {
        mutableStateOf(hasExistingExplicitSubjects)
    }
    var selectedAdditionalCompulsory by rememberSaveable(initialStudent?.id) {
        mutableStateOf(
            if (hasExistingExplicitSubjects) {
                initialParsedSubjects.firstOrNull { sub ->
                    SubjectCatalog.ADDITIONAL_COMPULSORY_OPTIONS.any { it.equals(sub, ignoreCase = true) }
                }
            } else {
                SubjectCatalog.normalizeAdditionalCompulsory(selectedClass?.additionalCompulsorySubject)
            }
        )
    }

    // Sync default additional compulsory subject when selecting a different class for a new/unconfigured student
    LaunchedEffect(selectedClass?.id, selectedClass?.additionalCompulsorySubject) {
        if (!additionalOverridden && selectedClass != null) {
            selectedAdditionalCompulsory = SubjectCatalog.normalizeAdditionalCompulsory(
                selectedClass.additionalCompulsorySubject
            )
        }
    }

    var pair1Choice by rememberSaveable(initialStudent?.id) {
        mutableStateOf(
            initialParsedSubjects.firstOrNull {
                it.equals(SubjectCatalog.MATHEMATICS, ignoreCase = true) ||
                    it.equals(SubjectCatalog.BIOLOGY, ignoreCase = true)
            }
        )
    }
    var pair2Choice by rememberSaveable(initialStudent?.id) {
        mutableStateOf(
            initialParsedSubjects.firstOrNull {
                it.equals(SubjectCatalog.CHEMISTRY, ignoreCase = true) ||
                    it.equals(SubjectCatalog.COMPUTER_SCIENCE, ignoreCase = true)
            }
        )
    }
    var pair3Choice by rememberSaveable(initialStudent?.id) {
        mutableStateOf(
            initialParsedSubjects.firstOrNull {
                it.equals(SubjectCatalog.PHYSICS, ignoreCase = true) ||
                    it.equals(SubjectCatalog.ECONOMICS, ignoreCase = true)
            }
        )
    }

    val availableCustomSubjects = remember(selectedClass, allSubjects, initialParsedSubjects) {
        val classCustom = SubjectCatalog.customSubjectsForClass(selectedClass)
        val dbCustom = allSubjects
            .filter { it.classId == selectedClassId }
            .map { it.name }
            .filterNot { SubjectCatalog.isStandardSubject(it) }
        val studentCustom = initialParsedSubjects.filterNot { SubjectCatalog.isStandardSubject(it) }
        SubjectCatalog.parseSubjects((classCustom + dbCustom + studentCustom).joinToString(", "))
    }

    val selectedCustomSubjects = remember(initialStudent?.id) {
        mutableStateListOf<String>().apply {
            if (hasExistingExplicitSubjects) {
                addAll(initialParsedSubjects.filterNot { SubjectCatalog.isStandardSubject(it) })
            } else {
                addAll(SubjectCatalog.customSubjectsForClass(selectedClass))
            }
        }
    }

    LaunchedEffect(selectedClassId) {
        if (!isEdit && !hasExistingExplicitSubjects) {
            selectedCustomSubjects.clear()
            selectedCustomSubjects.addAll(SubjectCatalog.customSubjectsForClass(selectedClass))
        }
    }

    val currentSubjectList = SubjectCatalog.buildStudentSubjectList(
        selectedBaseCompulsory = selectedBaseCompulsory,
        selectedAdditionalCompulsory = selectedAdditionalCompulsory,
        pairChoices = listOf(pair1Choice, pair2Choice, pair3Choice),
        selectedCustomSubjects = selectedCustomSubjects
    )

    var nameError by rememberSaveable { mutableStateOf<String?>(null) }
    var fatherError by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneError by rememberSaveable { mutableStateOf<String?>(null) }
    var whatsappError by rememberSaveable { mutableStateOf<String?>(null) }
    var rollError by rememberSaveable { mutableStateOf<String?>(null) }
    var classError by rememberSaveable { mutableStateOf<String?>(null) }
    var discountError by rememberSaveable { mutableStateOf<String?>(null) }

    var pendingConfirmInfo by remember { mutableStateOf<PendingStudentConfirmation?>(null) }
    var classMenuExpanded by remember { mutableStateOf(false) }
    var showInlineCreateClass by rememberSaveable { mutableStateOf(false) }

    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)
    val invalidWhatsappMsg = stringResource(R.string.whatsapp_invalid_error)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let {
            scope.launch {
                val savedPath = ImageStorage.copyUriToInternalStorageAsync(context, it, "student_photos")
                if (savedPath != null) {
                    photoPath = savedPath
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(if (isEdit) R.string.edit_student else R.string.add_student)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (classes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_classes_prompt),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    // Photo picker row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ColoredInitialAvatar(
                            name = name.ifBlank { "S" },
                            photoPath = photoPath,
                            size = 56.dp
                        )
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    AppLockSuppressor.suppressNextLock()
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("pick_student_photo_btn")
                            ) {
                                Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.choose_photo))
                            }
                            if (photoPath != null) {
                                IconButton(
                                    onClick = { photoPath = null },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.remove_photo)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; nameError = null },
                        label = { Text(stringResource(R.string.student_name)) },
                        isError = nameError != null,
                        supportingText = nameError?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_name_input")
                    )

                    OutlinedTextField(
                        value = fatherName,
                        onValueChange = { fatherName = it; fatherError = null },
                        label = { Text(stringResource(R.string.father_name)) },
                        isError = fatherError != null,
                        supportingText = fatherError?.let { { Text(it) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_father_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = rollNo,
                            onValueChange = {
                                rollNo = it
                                rollManuallyEdited = true
                                rollError = null
                            },
                            label = { Text(stringResource(R.string.roll_no)) },
                            trailingIcon = if (!isEdit && rollNo != suggestedRoll) {
                                {
                                    TextButton(
                                        onClick = {
                                            rollNo = suggestedRoll
                                            rollManuallyEdited = false
                                            rollError = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text(stringResource(R.string.auto_roll_hint), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            } else null,
                            isError = rollError != null,
                            supportingText = rollError?.let { { Text(it) } },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("student_roll_input")
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it; phoneError = null },
                            label = { Text(stringResource(R.string.phone_number)) },
                            isError = phoneError != null,
                            supportingText = phoneError?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.3f)
                                .testTag("student_phone_input")
                        )
                    }

                    val normalizedPreview = remember(guardianWhatsapp) {
                        WhatsAppHelper.normalizeWhatsAppNumber(guardianWhatsapp)
                    }
                    OutlinedTextField(
                        value = guardianWhatsapp,
                        onValueChange = { guardianWhatsapp = it; whatsappError = null },
                        label = { Text(stringResource(R.string.guardian_whatsapp_label)) },
                        placeholder = { Text(stringResource(R.string.guardian_whatsapp_placeholder)) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        isError = whatsappError != null,
                        supportingText = {
                            when {
                                whatsappError != null -> Text(whatsappError!!)
                                guardianWhatsapp.isNotBlank() && normalizedPreview != null ->
                                    Text(stringResource(R.string.whatsapp_formatted_preview, normalizedPreview))
                                else -> Text(stringResource(R.string.guardian_whatsapp_hint))
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_whatsapp_input")
                    )

                    val previousEntries = remember(initialStudent?.whatsappHistory) {
                        WhatsAppHelper.parseHistoryEntries(initialStudent?.whatsappHistory.orEmpty())
                    }
                    if (previousEntries.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.whatsapp_history_inline,
                                previousEntries.joinToString(", ")
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Class Dropdown
                    ExposedDropdownMenuBox(
                        expanded = classMenuExpanded,
                        onExpandedChange = { classMenuExpanded = !classMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedClass?.name ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.select_class)) },
                            isError = classError != null,
                            supportingText = classError?.let { { Text(it) } },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                                .testTag("student_class_dropdown")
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
                                        classError = null
                                        rollError = null
                                        classMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Subject Selection Section
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.student_subjects_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.student_subjects_count, currentSubjectList.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val classDefaultAdd = SubjectCatalog.normalizeAdditionalCompulsory(
                        selectedClass?.additionalCompulsorySubject
                    )
                    Text(
                        text = stringResource(R.string.student_compulsory_subjects),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.student_compulsory_override_hint, classDefaultAdd),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SubjectCatalog.COMPULSORY_BASE.forEach { base ->
                            val selected = selectedBaseCompulsory.any { it.equals(base, ignoreCase = true) }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (selected) {
                                        selectedBaseCompulsory.removeAll { it.equals(base, ignoreCase = true) }
                                    } else {
                                        selectedBaseCompulsory.add(base)
                                    }
                                },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(base) }
                            )
                        }
                        SubjectCatalog.ADDITIONAL_COMPULSORY_OPTIONS.forEach { opt ->
                            val selected = selectedAdditionalCompulsory.equals(opt, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    additionalOverridden = true
                                    selectedAdditionalCompulsory = if (selected) null else opt
                                },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(opt) },
                                modifier = Modifier.testTag("student_compulsory_${opt.lowercase().replace(" ", "_")}")
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.student_elective_pairs_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ElectivePairSelectorRow(
                        pair = SubjectCatalog.ELECTIVE_PAIRS[0],
                        selected = pair1Choice,
                        onSelect = { pair1Choice = if (pair1Choice.equals(it, ignoreCase = true)) null else it }
                    )
                    ElectivePairSelectorRow(
                        pair = SubjectCatalog.ELECTIVE_PAIRS[1],
                        selected = pair2Choice,
                        onSelect = { pair2Choice = if (pair2Choice.equals(it, ignoreCase = true)) null else it }
                    )
                    ElectivePairSelectorRow(
                        pair = SubjectCatalog.ELECTIVE_PAIRS[2],
                        selected = pair3Choice,
                        onSelect = { pair3Choice = if (pair3Choice.equals(it, ignoreCase = true)) null else it }
                    )

                    if (availableCustomSubjects.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.student_custom_class_subjects),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableCustomSubjects.forEach { custom ->
                                val selected = selectedCustomSubjects.any { it.equals(custom, ignoreCase = true) }
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (selected) {
                                            selectedCustomSubjects.removeAll { it.equals(custom, ignoreCase = true) }
                                        } else {
                                            selectedCustomSubjects.add(custom)
                                        }
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    label = { Text(custom) }
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    DatePickerField(
                        label = stringResource(R.string.admission_date),
                        dateMillis = admissionDate,
                        onDateSelected = { admissionDate = it }
                    )

                    val parsedDiscount = discountStr.trim().toLongOrNull()
                    val exceedsClassFee = selectedClass != null &&
                        parsedDiscount != null &&
                        parsedDiscount > selectedClass.monthlyFee
                    val discountSupportText: String? = when {
                        discountError != null -> discountError
                        exceedsClassFee && selectedClass != null -> stringResource(
                            R.string.discount_exceeds_fee_error,
                            FormatUtils.formatCurrency(selectedClass.monthlyFee)
                        )
                        selectedClass != null -> {
                            val netTuition = (selectedClass.monthlyFee - (parsedDiscount ?: 0L).coerceAtLeast(0L))
                                .coerceAtLeast(0L)
                            stringResource(
                                R.string.student_net_tuition_preview,
                                FormatUtils.formatCurrency(netTuition)
                            )
                        }
                        else -> null
                    }
                    OutlinedTextField(
                        value = discountStr,
                        onValueChange = { discountStr = it; discountError = null },
                        label = { Text(stringResource(R.string.monthly_discount)) },
                        isError = discountError != null || exceedsClassFee,
                        supportingText = discountSupportText?.let { msg -> { Text(msg) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_discount_input")
                    )

                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(stringResource(R.string.address)) },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_address_input")
                    )
                }
            }
        },
        confirmButton = {
            if (classes.isEmpty()) {
                Button(
                    onClick = {
                        if (onCreateClass != null) {
                            showInlineCreateClass = true
                        } else {
                            onDismiss()
                            onNavigateToClasses()
                        }
                    },
                    modifier = Modifier.testTag("student_create_class_btn")
                ) {
                    Text(stringResource(R.string.create_class_btn))
                }
            } else {
                Button(
                    onClick = {
                        var valid = true
                        if (name.isBlank()) { nameError = requiredMsg; valid = false }
                        if (fatherName.isBlank()) { fatherError = requiredMsg; valid = false }
                        if (phone.isBlank()) { phoneError = requiredMsg; valid = false }
                        if (rollNo.isBlank()) {
                            rollError = requiredMsg; valid = false
                        } else if (
                            status == StudentStatus.ACTIVE &&
                            FormatUtils.isDuplicateActiveRollNo(
                                rollNo = rollNo,
                                classId = selectedClassId,
                                students = existingStudents,
                                excludeStudentId = initialStudent?.id
                            )
                        ) {
                            rollError = context.getString(R.string.duplicate_roll_no_error, rollNo.trim())
                            valid = false
                        }
                        if (selectedClassId.isBlank() || classes.none { it.id == selectedClassId }) {
                            classError = requiredMsg; valid = false
                        }
                        val discount = if (discountStr.isBlank()) 0L else discountStr.trim().toLongOrNull()
                        if (discount == null || discount < 0L) {
                            discountError = invalidAmountMsg; valid = false
                        } else if (selectedClass != null && discount > selectedClass.monthlyFee) {
                            discountError = context.getString(
                                R.string.discount_exceeds_fee_error,
                                FormatUtils.formatCurrency(selectedClass.monthlyFee)
                            )
                            valid = false
                        }
                        val rawWa = guardianWhatsapp.trim()
                        val normalizedWa = if (rawWa.isBlank()) "" else WhatsAppHelper.normalizeWhatsAppNumber(rawWa)
                        if (rawWa.isNotBlank() && normalizedWa == null) {
                            whatsappError = invalidWhatsappMsg
                            valid = false
                        }

                        if (valid && discount != null && normalizedWa != null) {
                            val oldRaw = initialStudent?.guardianWhatsapp?.trim().orEmpty()
                            val oldNormalized = WhatsAppHelper.normalizeWhatsAppNumber(oldRaw) ?: oldRaw
                            val whatsappChanged = isEdit && oldRaw.isNotBlank() && oldNormalized != normalizedWa

                            val updatedHistory = if (whatsappChanged) {
                                WhatsAppHelper.appendHistory(
                                    existingHistory = initialStudent.whatsappHistory,
                                    previousNumber = oldNormalized
                                )
                            } else {
                                initialStudent?.whatsappHistory.orEmpty()
                            }

                            val serializedSubjects = SubjectCatalog.serializeSubjects(currentSubjectList)
                            val oldSubjectsSerialized = SubjectCatalog.serializeSubjects(initialParsedSubjects)
                            val subjectsChanged = isEdit && oldSubjectsSerialized != serializedSubjects

                            val candidate = Student(
                                id = initialStudent?.id ?: UUID.randomUUID().toString(),
                                name = name.trim(),
                                fatherName = fatherName.trim(),
                                phone = phone.trim(),
                                address = address.trim(),
                                classId = selectedClassId,
                                rollNo = rollNo.trim(),
                                admissionDate = admissionDate,
                                photoPath = photoPath,
                                guardianWhatsapp = normalizedWa,
                                whatsappHistory = updatedHistory,
                                monthlyDiscount = discount,
                                status = status,
                                leftDate = initialStudent?.leftDate,
                                assignedSubjects = serializedSubjects,
                                createdAt = initialStudent?.createdAt ?: System.currentTimeMillis()
                            )

                            if (whatsappChanged || subjectsChanged) {
                                pendingConfirmInfo = PendingStudentConfirmation(
                                    candidate = candidate,
                                    whatsappChanged = whatsappChanged,
                                    oldWhatsapp = oldRaw,
                                    newWhatsapp = normalizedWa,
                                    subjectsChanged = subjectsChanged,
                                    newSubjectsDisplay = serializedSubjects
                                )
                            } else {
                                onSave(candidate)
                            }
                        }
                    },
                    modifier = Modifier.testTag("save_student_button")
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )

    if (showInlineCreateClass) {
        ClassFormDialog(
            initial = null,
            onDismiss = { showInlineCreateClass = false },
            onSave = { newClass ->
                onCreateClass?.invoke(newClass)
                selectedClassId = newClass.id
                classError = null
                showInlineCreateClass = false
            }
        )
    }

    pendingConfirmInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingConfirmInfo = null },
            title = {
                Text(
                    stringResource(
                        when {
                            info.whatsappChanged && !info.subjectsChanged -> R.string.whatsapp_change_confirm_title
                            info.subjectsChanged && !info.whatsappChanged -> R.string.subjects_change_confirm_title
                            else -> R.string.student_profile_change_confirm_title
                        }
                    )
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (info.whatsappChanged && !info.subjectsChanged) {
                        val newDisplay = info.newWhatsapp.ifBlank { stringResource(R.string.wa_removed_label) }
                        Text(stringResource(R.string.whatsapp_change_confirm_msg, info.oldWhatsapp, newDisplay))
                    } else if (info.subjectsChanged && !info.whatsappChanged) {
                        Text(stringResource(R.string.subjects_change_confirm_msg, info.newSubjectsDisplay))
                    } else {
                        val newDisplay = info.newWhatsapp.ifBlank { stringResource(R.string.wa_removed_label) }
                        Text(stringResource(R.string.whatsapp_change_summary, info.oldWhatsapp, newDisplay))
                        Text(stringResource(R.string.subjects_change_summary, info.newSubjectsDisplay))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirmInfo = null
                        onSave(info.candidate)
                    },
                    modifier = Modifier.testTag("confirm_student_update_btn")
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmInfo = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ElectivePairSelectorRow(
    pair: com.example.util.ElectivePair,
    selected: String?,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(pair.first, pair.second).forEach { option ->
            val isSelected = selected.equals(option, ignoreCase = true)
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(option) },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null,
                label = { Text(option, maxLines = 1) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("elective_${option.lowercase().replace(" ", "_")}")
            )
        }
    }
}

private data class PendingStudentConfirmation(
    val candidate: Student,
    val whatsappChanged: Boolean,
    val oldWhatsapp: String,
    val newWhatsapp: String,
    val subjectsChanged: Boolean,
    val newSubjectsDisplay: String
)
