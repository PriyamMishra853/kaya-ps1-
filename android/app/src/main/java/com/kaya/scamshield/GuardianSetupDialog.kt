package com.kaya.scamshield

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * Strictly skippable Guardian Setup wizard for protecting children and elderly parents.
 * Sends cellular-only offline SMS alerts (zero cloud, zero internet permissions).
 */
@Composable
fun GuardianSetupDialog(
    initialConfig: GuardianConfig,
    pickedPhoneFromContacts: String?,
    hasSmsPermission: Boolean,
    statusMessage: String?,
    onPickContact: () -> Unit,
    onRequestSmsPermission: () -> Unit,
    onSendTestSms: (GuardianConfig) -> Unit,
    onSave: (GuardianConfig) -> Unit,
    onSkip: () -> Unit
) {
    var profile by remember(initialConfig) { mutableStateOf(initialConfig.profileType) }
    var personName by remember(initialConfig) { mutableStateOf(initialConfig.protectedPersonName) }
    var phone by remember(initialConfig, pickedPhoneFromContacts) {
        mutableStateOf(
            pickedPhoneFromContacts?.takeIf { it.isNotBlank() } ?: initialConfig.guardianPhone
        )
    }
    var autoSms by remember(initialConfig) { mutableStateOf(initialConfig.autoSmsEnabled) }

    val phoneValid = phone.isBlank() || GuardianPhoneValidator.isValidIndianNumber(phone)
    val canEnableSms = GuardianPhoneValidator.isValidIndianNumber(phone)

    Dialog(onDismissRequest = onSkip) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131C31)),
            border = BorderStroke(1.dp, Color(0xFF233252)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color(0xFF10B981)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Guardian Mode Setup",
                                color = Color(0xFFF8FAFC),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Optional offline SMS safety net",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }
                    TextButton(onClick = onSkip) {
                        Text("Skip for Now", color = Color(0xFF94A3B8), fontWeight = FontWeight.SemiBold)
                    }
                }

                Text(
                    text = "Who uses this phone?",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProtectedProfileType.entries.forEach { entry ->
                        FilterChip(
                            selected = profile == entry,
                            onClick = { profile = entry },
                            label = { Text(entry.label, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = personName,
                    onValueChange = { personName = it },
                    label = { Text("Phone owner name (optional)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Guardian Mobile (+91 10-digit)", fontSize = 12.sp) },
                        isError = !phoneValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onPickContact) {
                        Icon(Icons.Default.Contacts, contentDescription = "Pick Contact")
                    }
                }
                if (!phoneValid) {
                    Text(
                        text = "Enter a valid 10-digit Indian mobile number (e.g. 9876543210 or +919876543210)",
                        color = Color(0xFFF87171),
                        fontSize = 11.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Send Offline SMS Alert",
                            color = Color(0xFFF8FAFC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Max 1 SMS per call / 5-min cooldown. Zero transcript or audio shared.",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = autoSms,
                        onCheckedChange = { want ->
                            autoSms = want
                            if (want && !hasSmsPermission) {
                                onRequestSmsPermission()
                            }
                        }
                    )
                }

                if (autoSms && !hasSmsPermission) {
                    OutlinedButton(
                        onClick = onRequestSmsPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Sms, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Grant Offline SMS Permission", fontSize = 12.sp)
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = Color(0xFF34D399),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onSendTestSms(
                                GuardianConfig(
                                    onboardingCompleted = true,
                                    profileType = profile,
                                    protectedPersonName = personName,
                                    guardianPhone = phone,
                                    autoSmsEnabled = autoSms && canEnableSms
                                )
                            )
                        },
                        enabled = canEnableSms,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Send Test SMS", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            onSave(
                                GuardianConfig(
                                    onboardingCompleted = true,
                                    profileType = profile,
                                    protectedPersonName = personName,
                                    guardianPhone = phone,
                                    autoSmsEnabled = autoSms && canEnableSms
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Setup", color = Color(0xFF04120E), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFF64748B))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Uses cellular SMS only — app still holds 0 INTERNET permissions.",
                        color = Color(0xFF64748B),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}
