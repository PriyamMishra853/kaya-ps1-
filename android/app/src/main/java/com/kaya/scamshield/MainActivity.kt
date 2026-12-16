package com.kaya.scamshield

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {

    private lateinit var orchestrator: ShieldOrchestrator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orchestrator = ShieldRuntime.get(this)
        enableEdgeToEdge()

        setContent {
            val state by orchestrator.uiState.collectAsState()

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

            MaterialTheme(colorScheme = darkColorScheme()) {
                Scaffold { innerPadding ->
                    ShieldDashboardScreen(
                        state = state,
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
                        onSelectMode = { orchestrator.setMode(it) },
                        onSelectScenario = { orchestrator.selectScenario(it) },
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
