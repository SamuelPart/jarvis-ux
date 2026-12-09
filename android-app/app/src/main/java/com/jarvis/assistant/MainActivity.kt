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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.assistant.ui.JarvisViewModel
import com.jarvis.assistant.ui.components.AcousticSphereCanvas
import com.jarvis.assistant.ui.components.AndroidBottomNav
import com.jarvis.assistant.ui.components.CommandComposer
import com.jarvis.assistant.ui.components.MemoryTimeline
import com.jarvis.assistant.ui.components.MobileTopBar
import com.jarvis.assistant.ui.components.QuickCommandRail
import com.jarvis.assistant.ui.components.TAB_CORE
import com.jarvis.assistant.ui.components.TAB_ECOSYSTEM
import com.jarvis.assistant.ui.components.TAB_MEMORY
import com.jarvis.assistant.ui.components.TAB_MOTOR
import com.jarvis.assistant.ui.components.jarvisBackdrop
import com.jarvis.assistant.platform.JarvisNotificationGuardianService
import com.jarvis.assistant.platform.OrbOverlayService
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

    var selectedTab by remember { mutableIntStateOf(TAB_CORE) }
    var textCommand by remember { mutableStateOf("") }
    var showWidgetHint by remember { mutableStateOf(false) }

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
            // Ask once to exempt from aggressive battery sleep so “Jarvis” works with screen off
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

    LaunchedEffect(Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (state.isAlwaysWakeEnabled) {
            if (hasMic) {
                com.jarvis.assistant.platform.JarvisWakeWordService.start(context)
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
    }

    val openGuardianWithAccess = {
        if (JarvisNotificationGuardianService.isNotificationAccessGranted(context)) {
            vm.toggleGuardian()
        } else {
            vm.setGuardianEnabled(false)
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    val orbToggleWithPermission = {
        if (Settings.canDrawOverlays(context)) {
            val next = !state.isOrbOverlayEnabled
            vm.setOrbOverlayEnabled(next)
            if (next) {
                OrbOverlayService.start(context)
            } else {
                OrbOverlayService.stop(context)
            }
        } else {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            )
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .jarvisBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MobileTopBar(
                bridgeOnline = state.authenticatedEmail.isNotBlank() || state.isLanPaired,
                modifier = Modifier.padding(top = 4.dp)
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (selectedTab) {
                    TAB_CORE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "NÚCLEO · ${state.activeProviderLabel.uppercase()}",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.TitaniumSecondary,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.4.sp
                                )
                                Text(
                                    text = state.latencyMs?.let { "${it} ms" } ?: "EN ESPERA",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                    color = JarvisPalette.LuminousSilver,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.2.sp
                                )
                            }

                            AcousticSphereCanvas(
                                state = state.coreState,
                                voiceRmsLevel = state.voiceRmsLevel,
                                providerLabel = state.activeProviderLabel,
                                latencyMs = state.latencyMs,
                                onTapSphere = triggerVoiceWithPermission,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                ControlPulseCard(
                                    icon = Icons.Outlined.Hearing,
                                    active = state.isAlwaysWakeEnabled,
                                    title = if (state.isAlwaysWakeEnabled) "ESCUCHA EN 2º PLANO" else "ACTIVAR ESCUCHA",
                                    detail = if (state.isAlwaysWakeEnabled) "solo obedece tras “Jarvis”" else "se activa solo tras tu permiso",
                                    onClick = toggleWakeSentinelWithPermissions,
                                    modifier = Modifier.weight(1f)
                                )
                                ControlPulseCard(
                                    icon = Icons.Outlined.TouchApp,
                                    active = state.isHandsEnabled,
                                    title = if (state.isHandsEnabled) "CONTROL TÁCTIL ON" else "CONTROL TÁCTIL",
                                    detail = if (state.isHandsEnabled) "toques y gestos autónomos" else "configurar Accesibilidad",
                                    onClick = vm::openHandsControlSetup,
                                    modifier = Modifier.weight(1f)
                                )
                                ControlPulseCard(
                                    icon = Icons.Outlined.NotificationsActive,
                                    active = state.isGuardianEnabled,
                                    title = if (state.isGuardianEnabled) "VIGÍA ON" else "VIGÍA",
                                    detail = if (state.isGuardianEnabled)
                                        "×3 cada ${state.guardianRepeatIntervalSeconds}s · con calma"
                                    else "mensajes y llamadas",
                                    onClick = openGuardianWithAccess,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (state.isGuardianEnabled) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    GuardianMiniChip(
                                        icon = Icons.Outlined.NotificationsActive,
                                        label = "cada ${state.guardianRepeatIntervalSeconds}s",
                                        active = true,
                                        onClick = vm::cycleGuardianRepeatInterval,
                                        modifier = Modifier.weight(1f)
                                    )
                                    GuardianMiniChip(
                                        icon = Icons.Outlined.Hearing,
                                        label = if (state.isGuardianQuietHoursEnabled) "silencio 23–07 ✓" else "silencio 23–07",
                                        active = state.isGuardianQuietHoursEnabled,
                                        onClick = { vm.setGuardianQuietHoursEnabled(!state.isGuardianQuietHoursEnabled) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                GuardianMiniChip(
                                    icon = Icons.Outlined.Circle,
                                    label = if (state.isOrbOverlayEnabled) "orbe flotante ON" else "orbe flotante",
                                    active = state.isOrbOverlayEnabled,
                                    onClick = orbToggleWithPermission,
                                    modifier = Modifier.weight(1f)
                                )
                                GuardianMiniChip(
                                    icon = Icons.Outlined.RadioButtonUnchecked,
                                    label = "widget launcher",
                                    active = false,
                                    onClick = { showWidgetHint = !showWidgetHint },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showWidgetHint) {
                                Text(
                                    text = "Widget «JARVIS Vigía» 1×1: mantén pulsado el launcher → Widgets → JARVIS. Muestra calma / ¡urgente! / silencio, nunca el contenido.",
                                    color = JarvisPalette.TitaniumSecondary,
                                    fontSize = 7.5.sp,
                                    lineHeight = 10.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 6.dp)
                                )
                            }

                            QuickCommandRail(
                                commands = listOf(
                                    "Abre YouTube en mi PC",
                                    "Estado del sistema",
                                    "Pon alarma en mi Android",
                                    "Bloquea mi PC"
                                ),
                                onCommand = vm::submitUtterance,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                    TAB_ECOSYSTEM -> {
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
                                selectedTab = TAB_CORE
                                vm.submitUtterance(sample)
                            }
                        )
                    }
                    TAB_MOTOR -> {
                        ByokControlScreen(
                            slots = state.providerSlots,
                            onUpdateKey = vm::updateProviderSlot,
                            onPingSlot = vm::pingProviderSlot,
                            guardianAdvancedAiEnabled = state.isGuardianAdvancedAiEnabled,
                            onSetGuardianAdvancedAi = vm::setGuardianAdvancedAiEnabled
                        )
                    }
                    TAB_MEMORY -> {
                        MemoryTimeline(
                            turns = state.conversationTurns,
                            factsCount = state.factsCount,
                            lastThought = state.lastThought,
                            onClear = vm::clearConversationMemory,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            CommandComposer(
                value = textCommand,
                onValueChange = { textCommand = it },
                listening = state.coreState.name == "LISTENING",
                onMic = triggerVoiceWithPermission,
                onSend = {
                    if (textCommand.isNotBlank()) {
                        vm.submitUtterance(textCommand)
                        textCommand = ""
                    }
                }
            )
            Spacer(modifier = Modifier.size(2.dp))
            AndroidBottomNav(
                selected = selectedTab,
                onSelected = { selectedTab = it }
            )
        }
    }
}

@Composable
private fun GuardianMiniChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(if (active) JarvisPalette.PolestarAmberSoft else JarvisPalette.FrostedGlass)
            .border(1.dp, if (active) JarvisPalette.PolestarAmber.copy(alpha = 0.4f) else JarvisPalette.TitaniumHairline, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumSecondary,
            modifier = Modifier.size(12.dp)
        )
        androidx.compose.material3.Text(
            text = label,
            color = if (active) JarvisPalette.LuminousSilver else JarvisPalette.TitaniumSecondary,
            fontSize = 8.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ControlPulseCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .background(if (active) JarvisPalette.PolestarAmberSoft else JarvisPalette.FrostedGlass)
            .border(1.dp, if (active) JarvisPalette.PolestarAmber.copy(alpha = 0.45f) else JarvisPalette.TitaniumHairline, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(30.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (active) JarvisPalette.PolestarAmber else JarvisPalette.FrostedGlassElevated),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) JarvisPalette.ObsidianBase else JarvisPalette.AlabasterPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
            androidx.compose.material3.Text(
                text = title,
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = if (active) JarvisPalette.LuminousSilver else JarvisPalette.TitaniumSecondary,
                fontSize = 7.5.sp,
                letterSpacing = 0.8.sp,
                maxLines = 1
            )
            androidx.compose.material3.Text(
                text = detail,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = JarvisPalette.AlabasterPrimary,
                fontSize = 8.5.sp,
                lineHeight = 11.sp,
                maxLines = 2
            )
        }
    }
}
