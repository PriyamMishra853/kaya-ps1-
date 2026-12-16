package com.kaya.scamshield

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {

    private lateinit var orchestrator: ShieldOrchestrator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orchestrator = ShieldRuntime.get(this)
        enableEdgeToEdge()

        setContent {
            val state by orchestrator.uiState.collectAsState()
            var pickedContactPhone by remember { mutableStateOf<String?>(null) }

            val micLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) {
                orchestrator.refreshPermissions()
            }

            val notifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) {
                orchestrator.refreshPermissions()
            }

            val smsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) {
                orchestrator.refreshPermissions()
            }

            val contactPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val uri = result.data?.data ?: return@rememberLauncherForActivityResult
                    contentResolver.query(
                        uri,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            pickedContactPhone = cursor.getString(0)
                        }
                    }
                }
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
                Scaffold { innerPadding ->
                    ShieldDashboardScreen(
                        state = state,
                        pickedContactPhone = pickedContactPhone,
                        onRequestMicPermission = {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onRequestOverlayPermission = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                            startActivity(intent)
                        },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestSmsPermission = {
                            smsLauncher.launch(Manifest.permission.SEND_SMS)
                        },
                        onPickContact = {
                            val pickIntent = Intent(
                                Intent.ACTION_PICK,
                                ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                            )
                            contactPickerLauncher.launch(pickIntent)
                        },
                        onOpenGuardianSetup = {
                            pickedContactPhone = null
                            orchestrator.openGuardianSetup()
                        },
                        onSaveGuardianConfig = { cfg ->
                            pickedContactPhone = null
                            orchestrator.saveGuardianConfig(cfg)
                        },
                        onSendTestGuardianSms = { cfg ->
                            orchestrator.sendTestGuardianSms(cfg)
                        },
                        onSkipGuardianSetup = {
                            pickedContactPhone = null
                            orchestrator.dismissGuardianSetup(skipOnboarding = true)
                        },
                        onSelectMode = { orchestrator.setMode(it) },
                        onSelectScenario = { orchestrator.selectScenario(it) },
                        onSelectMicSource = { orchestrator.selectLiveMicSource(it) },
                        onSelectAsrLanguage = { orchestrator.setAsrLanguage(it) },
                        onToggleWhisperDemo = { orchestrator.setUseWhisperOnDemoWav(it) },
                        onTogglePlayAloud = { orchestrator.setPlayDemoAudioAloud(it) },
                        onStartLive = {
                            if (state.hasMicPermission) {
                                CallShieldForegroundService.startLive(this)
                            } else {
                                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onStartDemo = {
                            CallShieldForegroundService.startDemo(this, state.selectedScenarioId)
                        },
                        onStopAndWipe = {
                            CallShieldForegroundService.stopAndWipe(this)
                        },
                        onClearBenchmarks = {
                            orchestrator.clearLatencyBenchmarks()
                        },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        orchestrator.refreshPermissions()
    }
}
