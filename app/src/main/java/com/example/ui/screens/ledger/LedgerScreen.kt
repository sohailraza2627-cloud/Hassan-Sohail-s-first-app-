package com.example.ui.screens.ledger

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.*
import com.example.ui.components.*
import com.example.ui.theme.StatusGreenDarkText
import com.example.ui.theme.StatusGreenText
import com.example.ui.theme.StatusRedDarkText
import com.example.ui.theme.StatusRedText
import com.example.ui.viewmodel.DataLoadState
import com.example.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    ledgerState: DataLoadState<List<LedgerEntry>>,
    feePayments: List<FeePayment>,
    isAdmin: Boolean = true,
    onBack: () -> Unit,
    onSaveEntry: (LedgerEntry) -> Unit,
    onDeleteEntry: (LedgerEntry) -> Unit
) {
    var monthKey by rememberSaveable { mutableStateOf(FormatUtils.currentMonthKey()) }
    var filterType by rememberSaveable { mutableStateOf("ALL") } // ALL, INCOME, EXPENSE
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<LedgerEntry?>(null) }
    var pendingDeleteEntry by remember { mutableStateOf<LedgerEntry?>(null) }

    val monthFeeIncome = remember(feePayments, monthKey) {
        feePayments.filter { it.monthKey == monthKey && it.ledgerType != FeeLedgerType.PAPER_FEE }
            .sumOf { it.amountPaid }
    }
    val monthPaperIncome = remember(feePayments, monthKey) {
        feePayments.filter { it.monthKey == monthKey && it.ledgerType == FeeLedgerType.PAPER_FEE }
            .sumOf { it.amountPaid }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ledger_title)) },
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
                    onClick = { showAddDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_ledger_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_ledger_entry))
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (ledgerState) {
                is DataLoadState.Loading -> LoadingStateView()
                is DataLoadState.Error -> ErrorStateView(ledgerState.message)
                is DataLoadState.Success -> {
                    val monthEntries = remember(ledgerState.data, monthKey) {
                        ledgerState.data.filter { it.monthKey == monthKey }
                    }
                    val (manualIncome, totalExpenses) = remember(monthEntries) {
                        var inc = 0L
                        var exp = 0L
                        for (e in monthEntries) {
                            when (e.type) {
                                LedgerType.INCOME -> inc += e.amount
                                LedgerType.EXPENSE -> exp += e.amount
                            }
                        }
                        inc to exp
                    }
                    val totalIncome = monthFeeIncome + monthPaperIncome + manualIncome
                    val net = totalIncome - totalExpenses
                    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                    val greenText = if (isDark) StatusGreenDarkText else StatusGreenText
                    val redText = if (isDark) StatusRedDarkText else StatusRedText

                    val filteredEntries = remember(monthEntries, filterType) {
                        when (filterType) {
                            LedgerType.INCOME -> monthEntries.filter { it.type == LedgerType.INCOME }
                            LedgerType.EXPENSE -> monthEntries.filter { it.type == LedgerType.EXPENSE }
                            else -> monthEntries
                        }
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val gridCols = if (maxWidth >= 640.dp) GridCells.Adaptive(minSize = 310.dp) else GridCells.Fixed(1)
                        LazyVerticalGrid(
                            columns = gridCols,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    MonthSwitcher(monthKey = monthKey, onMonthChange = { monthKey = it })
                                }
                            }

                            item(span = { GridItemSpan(maxLineSpan) }) {
                                GoogleCard {
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(end = 12.dp)) {
                                            Text(stringResource(R.string.income), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(FormatUtils.formatCurrency(totalIncome), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = greenText)
                                        }
                                        Column(modifier = Modifier.padding(end = 12.dp)) {
                                            Text(stringResource(R.string.expense), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(FormatUtils.formatCurrency(totalExpenses), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = redText)
                                        }
                                        Column {
                                            Text(stringResource(R.string.net_balance), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                FormatUtils.formatCurrency(net),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (net >= 0L) greenText else redText
                                            )
                                        }
                                    }
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    Text(
                                        stringResource(
                                            R.string.ledger_fee_breakdown_line,
                                            stringResource(R.string.fee_collections_summary),
                                            FormatUtils.formatCurrency(monthFeeIncome),
                                            FormatUtils.formatCurrency(monthPaperIncome),
                                            FormatUtils.formatCurrency(manualIncome)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            item(span = { GridItemSpan(maxLineSpan) }) {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilterChip(
                                        selected = filterType == "ALL",
                                        onClick = { filterType = "ALL" },
                                        label = { Text(stringResource(R.string.all)) }
                                    )
                                    FilterChip(
                                        selected = filterType == LedgerType.INCOME,
                                        onClick = { filterType = LedgerType.INCOME },
                                        label = { Text(stringResource(R.string.income)) }
                                    )
                                    FilterChip(
                                        selected = filterType == LedgerType.EXPENSE,
                                        onClick = { filterType = LedgerType.EXPENSE },
                                        label = { Text(stringResource(R.string.expense)) }
                                    )
                                }
                            }

                            if (filteredEntries.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    EmptyStateView(
                                        title = stringResource(R.string.ledger_empty),
                                        icon = Icons.Default.AccountBalanceWallet,
                                        actionLabel = if (isAdmin) stringResource(R.string.add_ledger_entry) else null,
                                        onActionClick = { showAddDialog = true }
                                    )
                                }
                            } else {
                                items(filteredEntries, key = { it.id }) { entry ->
                                    val isIncome = entry.type == LedgerType.INCOME
                                    val isEditable = isAdmin && entry.linkedSalaryPaymentId == null
                                    GoogleCard(
                                        onClick = if (isEditable) { { editingEntry = entry } } else null,
                                        contentPadding = PaddingValues(14.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(
                                                        text = entry.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Text(
                                                        text = FormatUtils.formatDate(entry.date),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    if (entry.notes.isNotBlank()) {
                                                        Text(
                                                            text = entry.notes,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Column(
                                                    horizontalAlignment = Alignment.End,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = (if (isIncome) "+" else "-") + FormatUtils.formatCurrency(entry.amount),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (isIncome) greenText else redText
                                                    )
                                                    StatusBadge(
                                                        text = localizedLedgerCategory(entry.category),
                                                        tone = if (isIncome) BadgeTone.GREEN else BadgeTone.RED
                                                    )
                                                }
                                            }
                                            if (isEditable || isAdmin) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.End,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (isEditable) {
                                                        IconButton(
                                                            onClick = { editingEntry = entry },
                                                            modifier = Modifier
                                                                .minimumInteractiveComponentSize()
                                                                .testTag("edit_ledger_${entry.id}")
                                                        ) {
                                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_ledger_entry))
                                                        }
                                                    }
                                                    if (isAdmin) {
                                                        IconButton(
                                                            onClick = { pendingDeleteEntry = entry },
                                                            modifier = Modifier
                                                                .minimumInteractiveComponentSize()
                                                                .testTag("delete_ledger_${entry.id}")
                                                        ) {
                                                            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete))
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
    }

    if (showAddDialog || editingEntry != null) {
        LedgerEntryFormDialog(
            initial = editingEntry,
            onDismiss = {
                showAddDialog = false
                editingEntry = null
            },
            onSave = { saved ->
                onSaveEntry(saved)
                showAddDialog = false
                editingEntry = null
            }
        )
    }

    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text(stringResource(R.string.delete_ledger_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.delete_ledger_warning,
                        entry.title,
                        FormatUtils.formatCurrency(entry.amount)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEntry(entry)
                        pendingDeleteEntry = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun LedgerEntryFormDialog(
    initial: LedgerEntry? = null,
    onDismiss: () -> Unit,
    onSave: (LedgerEntry) -> Unit
) {
    val formKey = initial?.id ?: "new"
    var type by rememberSaveable(formKey) { mutableStateOf(initial?.type ?: LedgerType.EXPENSE) }
    val expenseCategories = listOf("Rent", "Salaries", "Electricity & Bills", "Supplies", "Maintenance", "Other")
    val incomeCategories = listOf("Other Income", "Books & Notes", "Donation", "Misc")
    val baseCategories = if (type == LedgerType.EXPENSE) expenseCategories else incomeCategories
    val categories = if (initial != null && initial.type == type && initial.category !in baseCategories) {
        listOf(initial.category) + baseCategories
    } else {
        baseCategories
    }

    var category by rememberSaveable(formKey) {
        mutableStateOf(initial?.category ?: expenseCategories.first())
    }
    var title by rememberSaveable(formKey) { mutableStateOf(initial?.title ?: "") }
    var amountStr by rememberSaveable(formKey) { mutableStateOf(initial?.amount?.toString() ?: "") }
    var dateMillis by rememberSaveable(formKey) { mutableStateOf(initial?.date ?: System.currentTimeMillis()) }
    var notes by rememberSaveable(formKey) { mutableStateOf(initial?.notes ?: "") }

    var titleErr by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    var amountErr by rememberSaveable(formKey) { mutableStateOf<String?>(null) }
    val requiredMsg = stringResource(R.string.field_required)
    val invalidAmountMsg = stringResource(R.string.invalid_amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.add_ledger_entry else R.string.edit_ledger_entry
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = type == LedgerType.EXPENSE,
                        onClick = {
                            type = LedgerType.EXPENSE
                            if (category !in expenseCategories) category = expenseCategories.first()
                        },
                        label = { Text(stringResource(R.string.expense)) }
                    )
                    FilterChip(
                        selected = type == LedgerType.INCOME,
                        onClick = {
                            type = LedgerType.INCOME
                            if (category !in incomeCategories) category = incomeCategories.first()
                        },
                        label = { Text(stringResource(R.string.income)) }
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(localizedLedgerCategory(cat)) }
                        )
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; titleErr = null },
                    label = { Text(stringResource(R.string.entry_title)) },
                    isError = titleErr != null,
                    supportingText = titleErr?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it; amountErr = null },
                    label = { Text(stringResource(R.string.fee_amount)) },
                    isError = amountErr != null,
                    supportingText = amountErr?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                DatePickerField(
                    label = stringResource(R.string.select_date),
                    dateMillis = dateMillis,
                    onDateSelected = { dateMillis = it }
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.notes)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    var valid = true
                    if (title.isBlank()) { titleErr = requiredMsg; valid = false }
                    val amt = amountStr.trim().toLongOrNull()
                    if (amt == null || amt <= 0L) { amountErr = invalidAmountMsg; valid = false }
                    if (valid && amt != null) {
                        val entry = (initial ?: LedgerEntry(
                            type = type,
                            category = category,
                            title = title.trim(),
                            amount = amt,
                            date = dateMillis,
                            monthKey = FormatUtils.toMonthKey(dateMillis),
                            notes = notes.trim()
                        )).copy(
                            type = type,
                            category = category,
                            title = title.trim(),
                            amount = amt,
                            date = dateMillis,
                            monthKey = FormatUtils.toMonthKey(dateMillis),
                            notes = notes.trim()
                        )
                        onSave(entry)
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

@Composable
private fun localizedLedgerCategory(category: String): String {
    return when (category) {
        "Rent" -> stringResource(R.string.cat_rent)
        "Salaries" -> stringResource(R.string.cat_salaries)
        "Electricity & Bills" -> stringResource(R.string.cat_bills)
        "Supplies" -> stringResource(R.string.cat_supplies)
        "Maintenance" -> stringResource(R.string.cat_maintenance)
        "Other" -> stringResource(R.string.cat_other)
        "Other Income" -> stringResource(R.string.cat_other_income)
        "Books & Notes" -> stringResource(R.string.cat_books)
        "Donation" -> stringResource(R.string.cat_donation)
        "Misc" -> stringResource(R.string.cat_misc)
        else -> category
    }
}
