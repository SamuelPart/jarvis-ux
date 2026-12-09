package com.jarvis.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.LlmProviderId
import com.jarvis.assistant.data.ProviderSlotConfig
import com.jarvis.assistant.ui.components.ScreenHeader
import com.jarvis.assistant.ui.theme.JarvisPalette

@Composable
fun ByokControlScreen(
    slots: List<ProviderSlotConfig>,
    onUpdateKey: (LlmProviderId, String, Boolean) -> Unit,
    onPingSlot: (ProviderSlotConfig) -> Unit,
    guardianAdvancedAiEnabled: Boolean = false,
    onSetGuardianAdvancedAi: (Boolean) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ScreenHeader(
                eyebrow = "Motor de inferencia",
                title = "BYOK · tu cerebro, tus claves"
            )
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (guardianAdvancedAiEnabled) JarvisPalette.PolestarAmberSoft else JarvisPalette.FrostedGlass)
                    .border(1.dp, if (guardianAdvancedAiEnabled) JarvisPalette.PolestarAmber.copy(alpha = 0.45f) else JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VIGÍA CON BYOK · OPCIONAL",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (guardianAdvancedAiEnabled) JarvisPalette.PolestarAmber else JarvisPalette.LuminousSilver
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = "Si lo activas, JARVIS envía el texto autorizado de una alerta urgente a tu proveedor activo para pedir consejo breve. Por defecto analiza en el dispositivo y nunca ejecuta acciones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisPalette.TitaniumSecondary
                        )
                    }
                    Switch(
                        checked = guardianAdvancedAiEnabled,
                        onCheckedChange = onSetGuardianAdvancedAi,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JarvisPalette.ObsidianBase,
                            checkedTrackColor = JarvisPalette.AlabasterPrimary,
                            uncheckedThumbColor = JarvisPalette.TitaniumSecondary,
                            uncheckedTrackColor = JarvisPalette.GraphiteSurface
                        )
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(JarvisPalette.FrostedGlass)
                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = "ENRUTADOR BYOK · ROTACIÓN GRATUITA",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.LuminousSilver
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tus claves se cifran en Android Keystore (EncryptedSharedPreferences). Si un motor responde 429 o 503, JARVIS salta automáticamente al siguiente activo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisPalette.TitaniumSecondary
                )
            }
        }

        itemsIndexed(slots) { index, slot ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(JarvisPalette.FrostedGlass)
                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "0${index + 1} · ${slot.provider.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = JarvisPalette.AlabasterPrimary
                        )
                        Text(
                            text = slot.provider.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisPalette.TitaniumSecondary
                        )
                    }

                    Switch(
                        checked = slot.enabled,
                        onCheckedChange = { enabled ->
                            onUpdateKey(slot.provider, slot.apiKey, enabled)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JarvisPalette.ObsidianBase,
                            checkedTrackColor = JarvisPalette.AlabasterPrimary,
                            uncheckedThumbColor = JarvisPalette.TitaniumSecondary,
                            uncheckedTrackColor = JarvisPalette.GraphiteSurface
                        )
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = slot.apiKey,
                    onValueChange = { updated ->
                        onUpdateKey(slot.provider, updated, slot.enabled)
                    },
                    placeholder = {
                        Text(
                            text = "Ingresa tu API Key de ${slot.provider.displayName}...",
                            color = JarvisPalette.TitaniumSecondary
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisPalette.LuminousSilver,
                        unfocusedBorderColor = JarvisPalette.TitaniumHairline,
                        focusedTextColor = JarvisPalette.AlabasterPrimary,
                        unfocusedTextColor = JarvisPalette.AlabasterPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = slot.lastPingMs?.let { "PING EN VIVO · ${it} ms (${slot.statusLabel})" }
                            ?: "ESTADO · ${slot.statusLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (slot.statusLabel == "ONLINE") {
                            JarvisPalette.LuminousSilver
                        } else {
                            JarvisPalette.TitaniumSecondary
                        }
                    )

                    Button(
                        onClick = { onPingSlot(slot) },
                        enabled = slot.apiKey.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisPalette.FrostedGlassElevated,
                            contentColor = JarvisPalette.AlabasterPrimary
                        )
                    ) {
                        Text("Probar conexión", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}
