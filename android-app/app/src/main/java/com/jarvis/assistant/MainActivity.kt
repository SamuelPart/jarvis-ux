package com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.assistant.ui.JarvisViewModel
import com.jarvis.assistant.ui.components.AcousticSphereCanvas
import com.jarvis.assistant.ui.screens.ByokControlScreen
import com.jarvis.assistant.ui.screens.EcosystemScreen
import com.jarvis.assistant.ui.theme.JarvisPalette
import com.jarvis.assistant.ui.theme.JarvisSpatialTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JarvisSpatialTheme {
                JarvisRootApp()
            }
        }
    }
}

@Composable
private fun JarvisRootApp(vm: JarvisViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var textCommand by remember { mutableStateOf("") }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.toggleVoiceSphere()
        }
    }

    val sentinelPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micOk) {
            vm.setAlwaysWakeEnabled(true)
            // Ask once to exempt from aggressive battery sleep so "Jarvis" works with screen off
            runCatching {
                val pm = context.getSystemService(PowerManager::class.java)
                if (pm != null && !pm.isIgnoringBatteryOptimizations(context.packageName)) {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                }
            }
        } else {
            // No mic permission: do not claim background listening is active.
            vm.setAlwaysWakeEnabled(false)
        }
    }

    val toggleWakeSentinelWithPermissions = {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            vm.toggleAlwaysWakeWord()
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            sentinelPermissionsLauncher.launch(perms)
        }
    }

    // Resume Sentinel automatically on app launch if previously enabled by the user
    LaunchedEffect(Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (state.isAlwaysWakeEnabled) {
            if (hasMic) {
                com.jarvis.assistant.platform.JarvisWakeWordService.start(context)
            } else {
                // General STT mode is enabled by default; request mic only from the foreground UI.
                val perms = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.toTypedArray()
                sentinelPermissionsLauncher.launch(perms)
            }
        }
    }

    val triggerVoiceWithPermission = {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            vm.toggleVoiceSphere()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisPalette.ObsidianBase)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Precision Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(JarvisPalette.PolestarAmber)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "JARVIS",
                    style = MaterialTheme.typography.headlineSmall,
                    color = JarvisPalette.AlabasterPrimary
                )
            }

            Text(
                text = if (state.authenticatedEmail.isNotBlank()) "PUENTE PC · ONLINE" else "MODO LOCAL",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisPalette.LuminousSilver,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(JarvisPalette.FrostedGlass)
                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }

        // Spatial Glass Segmented Navigation
        val tabs = listOf(
            Triple("Núcleo", Icons.Outlined.GraphicEq, 0),
            Triple("Ecosistema", Icons.Outlined.Hub, 1),
            Triple("Motor IA", Icons.Outlined.Tune, 2)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(JarvisPalette.GraphiteSurface)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(18.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEach { (label, icon, idx) ->
                val active = selectedTab == idx
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) JarvisPalette.FrostedGlassElevated else JarvisPalette.GraphiteSurface)
                        .clickable { selectedTab = idx }
                        .padding(vertical = 9.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (active) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Screen Content
        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))

                        AcousticSphereCanvas(
                            state = state.coreState,
                            voiceRmsLevel = state.voiceRmsLevel,
                            providerLabel = state.activeProviderLabel,
                            latencyMs = state.latencyMs,
                            onTapSphere = triggerVoiceWithPermission
                        )

                        // Background Jarvis control pills
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // 1. Background Jarvis Listener (ignores everything until “Jarvis”)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(JarvisPalette.FrostedGlass)
                                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(14.dp))
                                    .clickable { toggleWakeSentinelWithPermissions() }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Hearing,
                                        contentDescription = null,
                                        tint = if (state.isAlwaysWakeEnabled) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (state.isAlwaysWakeEnabled) {
                                            "En segundo plano ACTIVO — solo obedece tras “Jarvis”"
                                        } else {
                                            "Activar escucha en segundo plano (solo obedece tras “Jarvis”)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (state.isAlwaysWakeEnabled) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary
                                    )
                                }
                                Text(
                                    text = if (state.isAlwaysWakeEnabled) "ON" else "ACTIVAR →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.PolestarAmber
                                )
                            }

                            // 2. Hands-Free Touch Control Status Pill
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(JarvisPalette.FrostedGlass)
                                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(14.dp))
                                    .clickable { vm.openHandsControlSetup() }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.TouchApp,
                                        contentDescription = null,
                                        tint = if (state.isHandsEnabled) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (state.isHandsEnabled) {
                                            "Control táctil autónomo ACTIVO (toques y gestos)"
                                        } else {
                                            "Activar Control en Pantalla (para que JARVIS toque por ti)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (state.isHandsEnabled) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary
                                    )
                                }
                                Text(
                                    text = if (state.isHandsEnabled) "ON" else "ACTIVAR →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.PolestarAmber
                                )
                            }
                        }

                        // Spatial Glass Persistent Memory & Conversation Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 225.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(JarvisPalette.FrostedGlass)
                                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(22.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "MEMORIA (${state.conversationTurns.size / 2} TURNOS · ${state.factsCount} RECUERDOS)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.LuminousSilver
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = state.activeProviderLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisPalette.TitaniumSecondary
                                    )
                                    if (state.conversationTurns.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = "Reiniciar memoria",
                                            tint = JarvisPalette.TitaniumSecondary,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable { vm.clearConversationMemory() }
                                        )
                                    }
                                }
                            }

                            if (state.lastThought.isNotBlank()) {
                                Text(
                                    text = "Razonamiento: ${state.lastThought}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.TitaniumSecondary,
                                    maxLines = 1
                                )
                            }

                            if (state.conversationTurns.isEmpty()) {
                                Text(
                                    text = "“${state.userTranscript}”",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = JarvisPalette.TitaniumSecondary
                                )
                                Spacer(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(JarvisPalette.TitaniumHairline)
                                )
                                Text(
                                    text = state.assistantReply,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = JarvisPalette.AlabasterPrimary
                                )
                            } else {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(state.conversationTurns.takeLast(10)) { turn ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (turn.role == "user") JarvisPalette.FrostedGlassElevated
                                                    else JarvisPalette.ObsidianBase.copy(alpha = 0.7f)
                                                )
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = if (turn.role == "user") "TÚ" else "JARVIS",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (turn.role == "user") JarvisPalette.TitaniumSecondary else JarvisPalette.PolestarAmber
                                            )
                                            Text(
                                                text = turn.content,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = JarvisPalette.AlabasterPrimary
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.failoverNotice.isNotBlank()) {
                                Text(
                                    text = state.failoverNotice,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.PolestarAmber
                                )
                            }
                        }
                    }
                }

                1 -> {
                    EcosystemScreen(
                        lanPcIp = state.lanPcIp,
                        lanPin = state.lanPin,
                        lanPcName = state.lanPcName,
                        isLanPaired = state.isLanPaired,
                        supabaseUrl = state.supabaseUrl,
                        supabaseAnonKey = state.supabaseAnonKey,
                        authenticatedEmail = state.authenticatedEmail,
                        deviceKey = state.deviceKey,
                        devices = state.connectedDevices,
                        statusMessage = state.bridgeStatusMessage,
                        onPairWifi = vm::pairWithPcWifi,
                        onUnpairWifi = vm::unpairPcWifi,
                        onConnectBridge = vm::connectSupabaseBridge,
                        onApplyScannedQr = vm::applyScannedQrPayload,
                        onSignOut = vm::signOutBridge,
                        onSendQuickPcTest = { sample ->
                            selectedTab = 0
                            vm.submitUtterance(sample)
                        }
                    )
                }

                2 -> {
                    ByokControlScreen(
                        slots = state.providerSlots,
                        onUpdateKey = vm::updateProviderSlot,
                        onPingSlot = vm::pingProviderSlot
                    )
                }
            }
        }

        // Bottom Command Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = textCommand,
                onValueChange = { textCommand = it },
                placeholder = {
                    Text(
                        text = "Ordena a tu Android o a tu PC...",
                        color = JarvisPalette.TitaniumSecondary
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisPalette.LuminousSilver,
                    unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                    focusedTextColor = JarvisPalette.AlabasterPrimary,
                    unfocusedTextColor = JarvisPalette.AlabasterPrimary
                ),
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(10.dp))

            IconButton(
                onClick = {
                    if (textCommand.isNotBlank()) {
                        vm.submitUtterance(textCommand)
                        textCommand = ""
                    } else {
                        triggerVoiceWithPermission()
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(JarvisPalette.AlabasterPrimary)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "Enviar orden",
                    tint = JarvisPalette.ObsidianBase
                )
            }
        }
    }
}
