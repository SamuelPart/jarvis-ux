package com.jarvis.assistant.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.ConnectedDeviceDto
import com.jarvis.assistant.ui.components.ScreenHeader
import com.jarvis.assistant.ui.theme.JarvisPalette

@Composable
fun EcosystemScreen(
    lanPcIp: String,
    lanPin: String,
    lanPcName: String,
    isLanPaired: Boolean,
    supabaseUrl: String,
    supabaseAnonKey: String,
    authenticatedEmail: String,
    deviceKey: String,
    devices: List<ConnectedDeviceDto>,
    statusMessage: String,
    onPairWifi: (ip: String, pin: String) -> Unit,
    onUnpairWifi: () -> Unit,
    onConnectBridge: (url: String, anonKey: String, email: String, password: String) -> Unit,
    onApplyScannedQr: (String) -> Unit,
    onSignOut: () -> Unit,
    onSendQuickPcTest: (String) -> Unit
) {
    var ipInput by remember(lanPcIp) { mutableStateOf(lanPcIp) }
    var pinInput by remember(lanPin) { mutableStateOf(lanPin) }
    var showCloudAdvanced by remember { mutableStateOf(false) }

    var urlInput by remember(supabaseUrl) { mutableStateOf(supabaseUrl) }
    var keyInput by remember(supabaseAnonKey) { mutableStateOf(supabaseAnonKey) }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }

    val windowsCloudNode = devices.firstOrNull { it.platform == "WINDOWS" }
    val pcOnline = isLanPaired || windowsCloudNode?.isOnline == true
    val pcTitle = when {
        isLanPaired && lanPcName.isNotBlank() -> lanPcName
        windowsCloudNode != null -> windowsCloudNode.deviceName
        else -> "Tu PC Windows"
    }
    val pcSubtitle = when {
        isLanPaired -> "Wi-Fi Directo · $lanPcIp"
        windowsCloudNode?.isOnline == true -> "Nube Realtime Activa"
        else -> "Sin vincular aún"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(
            eyebrow = "Ecosistema en vivo",
            title = "Tu constelación de dispositivos"
        )

        // 1. Live Device Status Pair (Android + Windows)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DeviceStatusCard(
                title = "Este Celular",
                subtitle = deviceKey,
                isOnline = true,
                isWindows = false,
                modifier = Modifier.weight(1f)
            )
            DeviceStatusCard(
                title = pcTitle,
                subtitle = pcSubtitle,
                isOnline = pcOnline,
                isWindows = true,
                modifier = Modifier.weight(1f)
            )
        }

        // 2. PRIMARY 1-STEP SMART-TV STYLE WI-FI PAIRING CARD (Zero Accounts!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(22.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Wifi,
                    contentDescription = null,
                    tint = JarvisPalette.PolestarAmber,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "VINCULACIÓN RÁPIDA EN 1 PASO (MISMO WI-FI)",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.AlabasterPrimary
                )
            }

            if (isLanPaired) {
                Text(
                    text = "Conectado con $pcTitle ($lanPcIp). Ya puedes pedirle cosas a tu PC desde aquí o pedirle a tu PC que ponga alarmas en tu celular.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisPalette.TitaniumSecondary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSendQuickPcTest("Jarvis, abre YouTube en mi computadora") },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisPalette.AlabasterPrimary,
                            contentColor = JarvisPalette.ObsidianBase
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Probar: YouTube en PC", style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        onClick = onUnpairWifi,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisPalette.GraphiteSurface,
                            contentColor = JarvisPalette.TitaniumSecondary
                        )
                    ) {
                        Text("Desconectar", style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                Text(
                    text = "Abre JARVIS en tu computadora Windows → pestaña Ecosistema, y escribe los dos números que aparecen en pantalla (sin crear cuentas ni claves):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisPalette.TitaniumSecondary
                )

                OutlinedTextField(
                    value = ipInput,
                    onValueChange = {
                        if (it.trim().startsWith("{") || it.trim().startsWith("jarvis://")) {
                            onApplyScannedQr(it)
                        } else {
                            ipInput = it
                        }
                    },
                    label = { Text("1. IP de tu PC (ej. 192.168.1.45)", color = JarvisPalette.TitaniumSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisPalette.LuminousSilver,
                        unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                        focusedTextColor = JarvisPalette.AlabasterPrimary,
                        unfocusedTextColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("2. Código PIN de 6 dígitos (ej. 482910)", color = JarvisPalette.TitaniumSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisPalette.LuminousSilver,
                        unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                        focusedTextColor = JarvisPalette.AlabasterPrimary,
                        unfocusedTextColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { onPairWifi(ipInput, pinInput) },
                    enabled = ipInput.isNotBlank() && pinInput.length == 6,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisPalette.AlabasterPrimary,
                        contentColor = JarvisPalette.ObsidianBase
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Conectar con mi PC ahora", style = MaterialTheme.typography.titleMedium)
                }
            }

            if (statusMessage.isNotBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.PolestarAmber
                )
            }
        }

        // 3. COLLAPSIBLE OPTIONAL CLOUD MODE (4G/5G Out-of-Home — Hidden by default)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showCloudAdvanced = !showCloudAdvanced },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CloudQueue,
                        contentDescription = null,
                        tint = JarvisPalette.TitaniumSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Modo Nube 4G/5G fuera de casa (Opcional · Avanzado)",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisPalette.TitaniumSecondary
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = JarvisPalette.TitaniumSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            if (showCloudAdvanced) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("https://tu-proyecto.supabase.co", color = JarvisPalette.TitaniumSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisPalette.LuminousSilver,
                        unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                        focusedTextColor = JarvisPalette.AlabasterPrimary,
                        unfocusedTextColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    placeholder = { Text("Supabase Anon Public Key", color = JarvisPalette.TitaniumSecondary) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisPalette.LuminousSilver,
                        unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                        focusedTextColor = JarvisPalette.AlabasterPrimary,
                        unfocusedTextColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (authenticatedEmail.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NUBE ACTIVA · $authenticatedEmail",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisPalette.PolestarAmber
                        )
                        Button(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisPalette.GraphiteSurface,
                                contentColor = JarvisPalette.AlabasterPrimary
                            )
                        ) {
                            Text("Cerrar nube", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        placeholder = { Text("Correo Supabase", color = JarvisPalette.TitaniumSecondary) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JarvisPalette.LuminousSilver,
                            unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                            focusedTextColor = JarvisPalette.AlabasterPrimary,
                            unfocusedTextColor = JarvisPalette.AlabasterPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        placeholder = { Text("Contraseña", color = JarvisPalette.TitaniumSecondary) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JarvisPalette.LuminousSilver,
                            unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                            focusedTextColor = JarvisPalette.AlabasterPrimary,
                            unfocusedTextColor = JarvisPalette.AlabasterPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = { onConnectBridge(urlInput, keyInput, emailInput, passwordInput) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisPalette.FrostedGlassElevated,
                            contentColor = JarvisPalette.AlabasterPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Activar Nube Remota", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun DeviceStatusCard(
    title: String,
    subtitle: String,
    isOnline: Boolean,
    isWindows: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(JarvisPalette.FrostedGlass)
            .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isWindows) Icons.Outlined.DesktopWindows else Icons.Outlined.Smartphone,
                contentDescription = null,
                tint = JarvisPalette.AlabasterPrimary,
                modifier = Modifier.size(18.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (isOnline) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumSecondary
                        )
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (isOnline) "LISTO" else "OFFLINE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOnline) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = JarvisPalette.AlabasterPrimary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = JarvisPalette.TitaniumSecondary
        )
    }
}
