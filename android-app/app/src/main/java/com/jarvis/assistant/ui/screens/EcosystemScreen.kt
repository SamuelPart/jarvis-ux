package com.jarvis.assistant.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Smartphone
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.jarvis.assistant.data.ConnectedDeviceDto
import com.jarvis.assistant.ui.theme.JarvisPalette

@Composable
fun EcosystemScreen(
    supabaseUrl: String,
    supabaseAnonKey: String,
    authenticatedEmail: String,
    deviceKey: String,
    devices: List<ConnectedDeviceDto>,
    statusMessage: String,
    onConnectBridge: (url: String, anonKey: String, email: String, password: String) -> Unit,
    onApplyScannedQr: (String) -> Unit,
    onSignOut: () -> Unit,
    onSendQuickPcTest: (String) -> Unit
) {
    var urlInput by remember(supabaseUrl) { mutableStateOf(supabaseUrl) }
    var keyInput by remember(supabaseAnonKey) { mutableStateOf(supabaseAnonKey) }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var qrPayloadInput by remember { mutableStateOf("") }
    var showQrCard by remember { mutableStateOf(false) }

    val windowsNode = devices.firstOrNull { it.platform == "WINDOWS" }

    val qrBitmap = remember(urlInput, deviceKey, showQrCard) {
        if (!showQrCard) null
        else generatePairingQrBitmap("jarvis://pair?device=$deviceKey&bridge=$urlInput")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Connected Ecosystem Spatial Glass Cards (Android + Windows)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DeviceStatusCard(
                title = "Este Android",
                subtitle = deviceKey,
                isOnline = true,
                isWindows = false,
                modifier = Modifier.weight(1f)
            )
            DeviceStatusCard(
                title = windowsNode?.deviceName ?: "Windows 11 PC",
                subtitle = if (windowsNode?.isOnline == true) "Realtime Activo" else "Esperando vínculo",
                isOnline = windowsNode?.isOnline == true,
                isWindows = true,
                modifier = Modifier.weight(1f)
            )
        }

        // Quick Remote PC Trigger Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ACCIONES DIRECTAS HACIA WINDOWS",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.LuminousSilver
                )
                Button(
                    onClick = { showQrCard = !showQrCard },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisPalette.FrostedGlassElevated,
                        contentColor = JarvisPalette.AlabasterPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (showQrCard) "Ocultar QR" else "Código QR", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (showQrCard && qrBitmap != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(JarvisPalette.ObsidianBase)
                        .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Código QR de vinculación JARVIS",
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Escanea este código desde la isla flotante de Windows o pega abajo el payload QR de tu PC.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisPalette.TitaniumSecondary
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = qrPayloadInput,
                        onValueChange = { qrPayloadInput = it },
                        placeholder = {
                            Text("Pegar payload QR de Windows...", color = JarvisPalette.TitaniumSecondary)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JarvisPalette.LuminousSilver,
                            unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                            focusedTextColor = JarvisPalette.AlabasterPrimary,
                            unfocusedTextColor = JarvisPalette.AlabasterPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onApplyScannedQr(qrPayloadInput)
                            qrPayloadInput = ""
                        },
                        enabled = qrPayloadInput.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisPalette.AlabasterPrimary,
                            contentColor = JarvisPalette.ObsidianBase
                        )
                    ) {
                        Text("Vincular", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSendQuickPcTest("Jarvis, abre YouTube en mi computadora") },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisPalette.FrostedGlassElevated,
                        contentColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("YouTube en PC", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = { onSendQuickPcTest("Abre Chrome en mi PC") },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisPalette.FrostedGlassElevated,
                        contentColor = JarvisPalette.AlabasterPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Chrome en PC", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Supabase Auth & Bridge Credentials Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "PUENTE SUPABASE REALTIME (RLS)",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisPalette.LuminousSilver
            )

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
                        text = "CONECTADO · $authenticatedEmail",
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
                        Text("Desvincular", style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it },
                    placeholder = { Text("Correo de tu cuenta JARVIS", color = JarvisPalette.TitaniumSecondary) },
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
                        containerColor = JarvisPalette.AlabasterPrimary,
                        contentColor = JarvisPalette.ObsidianBase
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sincronizar Ecosistema", style = MaterialTheme.typography.titleMedium)
                }
            }

            if (statusMessage.isNotBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.TitaniumSecondary
                )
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
                    text = if (isOnline) "ONLINE" else "OFFLINE",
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

private fun generatePairingQrBitmap(content: String): Bitmap? {
    return runCatching {
        val size = 256
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(
                    x,
                    y,
                    if (matrix.get(x, y)) android.graphics.Color.parseColor("#0B0C0E")
                    else android.graphics.Color.parseColor("#F5F5F7")
                )
            }
        }
        bmp
    }.getOrNull()
}
