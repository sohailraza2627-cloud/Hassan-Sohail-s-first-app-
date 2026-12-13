package com.example.ui.screens.pin

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AcademyProfile
import com.example.util.ImageStorage
import kotlinx.coroutines.launch

@Composable
fun PinScreen(
    isSetupMode: Boolean,
    profile: AcademyProfile,
    isOfflineLocalMode: Boolean = false,
    onCreatePin: suspend (String) -> Unit,
    onVerifyPin: suspend (String) -> Boolean,
    onResetPinSignOut: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var enteredPin by rememberSaveable { mutableStateOf("") }
    var firstPin by rememberSaveable { mutableStateOf<String?>(null) }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var showForgotPinDialog by rememberSaveable { mutableStateOf(false) }

    val cachedLogo = remember(profile.logoPath) { ImageStorage.getCachedBitmap(profile.logoPath) }
    val logoBitmap by produceState(initialValue = cachedLogo, key1 = profile.logoPath) {
        value = if (profile.logoPath.isNullOrBlank()) {
            null
        } else {
            ImageStorage.getCachedBitmap(profile.logoPath) ?: ImageStorage.loadBitmapAsync(profile.logoPath)
        }
    }

    val mismatchText = stringResource(R.string.pin_mismatch)
    val wrongPinText = stringResource(R.string.pin_wrong)

    fun submitCurrentPin() {
        if (enteredPin.length !in 4..6 || isProcessing) return
        if (isSetupMode) {
            if (firstPin == null) {
                firstPin = enteredPin
                enteredPin = ""
                errorMsg = null
            } else {
                if (firstPin == enteredPin) {
                    isProcessing = true
                    scope.launch {
                        onCreatePin(enteredPin)
                        isProcessing = false
                    }
                } else {
                    errorMsg = mismatchText
                    firstPin = null
                    enteredPin = ""
                }
            }
        } else {
            isProcessing = true
            scope.launch {
                val ok = onVerifyPin(enteredPin)
                isProcessing = false
                if (!ok) {
                    errorMsg = wrongPinText
                    enteredPin = ""
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isLandscapeTwoPane = maxWidth >= 560.dp && maxHeight < 580.dp
            val compactHeight = maxHeight < 640.dp || maxWidth < 340.dp
            val keySize = when {
                maxWidth < 330.dp || maxHeight < 600.dp -> 56.dp
                maxWidth >= 600.dp && maxHeight >= 720.dp -> 72.dp
                else -> 66.dp
            }
            val rowGap = if (compactHeight) 8.dp else 12.dp
            val colGap = if (maxWidth < 340.dp) 12.dp else 16.dp

            val headerAndDotsContent: @Composable () -> Unit = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(if (compactHeight && !isLandscapeTwoPane) 56.dp else 68.dp)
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
                                    imageVector = if (isSetupMode) Icons.Default.School else Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(if (compactHeight && !isLandscapeTwoPane) 28.dp else 32.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(if (compactHeight) 10.dp else 16.dp))

                    Text(
                        text = when {
                            isSetupMode && firstPin == null -> stringResource(R.string.pin_create_title)
                            isSetupMode -> stringResource(R.string.pin_confirm_title)
                            else -> stringResource(R.string.pin_enter_title)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = when {
                            isSetupMode && firstPin == null -> stringResource(R.string.pin_create_subtitle)
                            isSetupMode -> stringResource(R.string.pin_confirm_subtitle)
                            else -> stringResource(R.string.pin_enter_subtitle, profile.academyName)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(if (compactHeight) 16.dp else 24.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (i in 0 until 6) {
                            val filled = i < enteredPin.length
                            val isRequiredSlot = i < 4
                            Box(
                                modifier = Modifier
                                    .size(if (filled) 16.dp else 14.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            filled -> MaterialTheme.colorScheme.primary
                                            isRequiredSlot -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                                        }
                                    )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.pin_length_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    AnimatedVisibility(visible = errorMsg != null) {
                        Text(
                            text = errorMsg.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                    }
                }
            }

            val keypadAndActionsContent: @Composable () -> Unit = {
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("C", "0", "DEL")
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
                        rows.forEach { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(colGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                row.forEach { key ->
                                    when (key) {
                                        "C" -> PinKeyButton(
                                            label = "C",
                                            testTag = "pin_key_clear",
                                            isSecondary = true,
                                            keySize = keySize,
                                            onClick = {
                                                enteredPin = ""
                                                errorMsg = null
                                            }
                                        )
                                        "DEL" -> Surface(
                                            onClick = {
                                                if (enteredPin.isNotEmpty()) {
                                                    enteredPin = enteredPin.dropLast(1)
                                                }
                                            },
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier
                                                .size(keySize)
                                                .testTag("pin_key_backspace")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                                    contentDescription = stringResource(R.string.pin_backspace),
                                                    tint = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                        else -> PinKeyButton(
                                            label = key,
                                            testTag = "pin_key_$key",
                                            keySize = keySize,
                                            onClick = {
                                                if (enteredPin.length < 6) {
                                                    enteredPin += key
                                                    errorMsg = null
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(if (compactHeight) 16.dp else 24.dp))

                    Button(
                        onClick = { submitCurrentPin() },
                        enabled = enteredPin.length in 4..6 && !isProcessing,
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 320.dp)
                            .heightIn(min = 50.dp)
                            .testTag("pin_submit_button")
                    ) {
                        Text(
                            text = if (isSetupMode) stringResource(R.string.pin_continue)
                            else stringResource(R.string.pin_unlock),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (!isSetupMode) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = { showForgotPinDialog = true },
                            modifier = Modifier.testTag("forgot_pin_btn")
                        ) {
                            Text(stringResource(R.string.forgot_pin))
                        }
                    }
                }
            }

            if (isLandscapeTwoPane) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.widthIn(max = 780.dp),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            headerAndDotsContent()
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            keypadAndActionsContent()
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = if (maxWidth < 360.dp) 16.dp else 24.dp,
                            vertical = if (compactHeight) 16.dp else 24.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.widthIn(max = 400.dp)
                    ) {
                        headerAndDotsContent()
                        Spacer(modifier = Modifier.height(if (compactHeight) 16.dp else 24.dp))
                        keypadAndActionsContent()
                    }
                }
            }
        }
    }

    if (showForgotPinDialog) {
        AlertDialog(
            onDismissRequest = { showForgotPinDialog = false },
            title = { Text(stringResource(R.string.forgot_pin_title)) },
            text = {
                Text(
                    stringResource(
                        if (isOfflineLocalMode) R.string.forgot_pin_msg_offline
                        else R.string.forgot_pin_msg_cloud
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showForgotPinDialog = false
                        onResetPinSignOut()
                    },
                    modifier = Modifier.testTag("confirm_forgot_pin_reset")
                ) {
                    Text(stringResource(R.string.reset_pin_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotPinDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun PinKeyButton(
    label: String,
    testTag: String,
    isSecondary: Boolean = false,
    keySize: Dp = 68.dp,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isSecondary) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(keySize)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
