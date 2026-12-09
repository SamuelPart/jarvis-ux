package com.jarvis.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.ChatTurnDto
import com.jarvis.assistant.ui.theme.JarvisPalette

const val TAB_CORE = 0
const val TAB_ECOSYSTEM = 1
const val TAB_MOTOR = 2
const val TAB_MEMORY = 3

fun Modifier.jarvisBackdrop(): Modifier = this
    .background(JarvisPalette.ObsidianBase)
    .drawBehind {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF20242C), Color(0xFF111318), JarvisPalette.ObsidianBase),
                center = androidx.compose.ui.geometry.Offset(size.width * 0.50f, -size.height * 0.22f),
                radius = size.width * 1.18f
            )
        )
        drawCircle(
            color = Color(0x1FFFFFFF),
            radius = size.width * 0.38f,
            center = androidx.compose.ui.geometry.Offset(size.width * 0.06f, size.height * 0.28f),
            style = Stroke(width = 1f)
        )
        drawCircle(
            color = JarvisPalette.PolestarAmber.copy(alpha = 0.045f),
            radius = size.width * 0.52f,
            center = androidx.compose.ui.geometry.Offset(size.width * 1.02f, size.height * 0.08f)
        )
    }

@Composable
fun MobileTopBar(
    bridgeOnline: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF3A3F49), Color(0xFF111318))))
                    .border(1.dp, JarvisPalette.TitaniumHairline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "J",
                    color = JarvisPalette.AlabasterPrimary,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "JARVIS",
                    style = MaterialTheme.typography.titleMedium,
                    color = JarvisPalette.AlabasterPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    letterSpacing = 1.8.sp
                )
                Text(
                    text = "SPATIAL OS · ANDROID",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.TitaniumSecondary,
                    fontSize = 8.sp,
                    letterSpacing = 1.4.sp
                )
            }
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (bridgeOnline) JarvisPalette.LuminousSilver else JarvisPalette.PolestarAmber)
            )
            Text(
                text = if (bridgeOnline) "PUENTE ON" else "MODO LOCAL",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisPalette.LuminousSilver,
                fontSize = 8.sp
            )
        }
    }
}

@Composable
fun AndroidBottomNav(
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple("Núcleo", Icons.Outlined.GraphicEq, TAB_CORE),
        Triple("Ecosistema", Icons.Outlined.Hub, TAB_ECOSYSTEM),
        Triple("Motor", Icons.Outlined.Tune, TAB_MOTOR),
        Triple("Historial", Icons.Outlined.History, TAB_MEMORY)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xEC111318))
            .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(24.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { (label, icon, index) ->
            val active = selected == index
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (active) JarvisPalette.FrostedGlassElevated else Color.Transparent)
                    .clickable { onSelected(index) }
                    .padding(vertical = 8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) JarvisPalette.AlabasterPrimary else JarvisPalette.TitaniumSecondary,
                    fontSize = 8.sp,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

@Composable
fun CommandComposer(
    value: String,
    onValueChange: (String) -> Unit,
    listening: Boolean,
    onMic: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xE814161A))
            .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(22.dp))
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            onClick = onMic,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (listening) JarvisPalette.PolestarAmber else JarvisPalette.FrostedGlassElevated)
                .border(1.dp, if (listening) JarvisPalette.PolestarAmber else JarvisPalette.TitaniumHairline, CircleShape)
        ) {
            Icon(
                imageVector = Icons.Outlined.Mic,
                contentDescription = "Hablar con JARVIS",
                tint = if (listening) JarvisPalette.ObsidianBase else JarvisPalette.AlabasterPrimary,
                modifier = Modifier.size(19.dp)
            )
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            placeholder = {
                Text(
                    text = "Di Jarvis… o escribe una orden",
                    color = JarvisPalette.TitaniumSecondary,
                    fontSize = 13.sp
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = JarvisPalette.AlabasterPrimary,
                focusedTextColor = JarvisPalette.AlabasterPrimary,
                unfocusedTextColor = JarvisPalette.AlabasterPrimary
            ),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
        )

        IconButton(
            onClick = onSend,
            enabled = value.isNotBlank(),
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (value.isNotBlank()) JarvisPalette.AlabasterPrimary else JarvisPalette.GraphiteSurface)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Send,
                contentDescription = "Enviar orden",
                tint = if (value.isNotBlank()) JarvisPalette.ObsidianBase else JarvisPalette.TitaniumSecondary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
fun ScreenHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = eyebrow.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = JarvisPalette.PolestarAmber,
                fontSize = 8.sp,
                letterSpacing = 1.4.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = title,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                color = JarvisPalette.AlabasterPrimary
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .border(1.dp, JarvisPalette.TitaniumHairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(JarvisPalette.LuminousSilver)
            )
        }
    }
}

@Composable
fun QuickCommandChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = JarvisPalette.LuminousSilver,
        fontSize = 9.sp,
        letterSpacing = 0.5.sp,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(JarvisPalette.FrostedGlass)
            .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
fun QuickCommandRail(
    commands: List<String>,
    onCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        commands.forEach { command -> QuickCommandChip(command, { onCommand(command) }) }
    }
}

@Composable
fun MemoryTimeline(
    turns: List<ChatTurnDto>,
    factsCount: Int,
    lastThought: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val memoryTurns = turns.takeLast(40).asReversed()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 2.dp, vertical = 2.dp)
    ) {
        ScreenHeader(
            eyebrow = "Historial y memoria",
            title = "Tu conversación con JARVIS"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(JarvisPalette.FrostedGlass)
                .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(18.dp))
                .padding(13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "${turns.size / 2} TURNOS · $factsCount RECUERDOS",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.AlabasterPrimary,
                    fontSize = 9.sp
                )
                if (lastThought.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lastThought,
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisPalette.TitaniumSecondary,
                        maxLines = 2,
                        fontSize = 11.sp
                    )
                }
            }
            IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Limpiar memoria",
                    tint = JarvisPalette.TitaniumSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (memoryTurns.isEmpty()) {
                item {
                    Text(
                        text = "Aún no hay conversación guardada. Empieza preguntándole algo a JARVIS.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisPalette.TitaniumSecondary,
                        fontStyle = FontStyle.Italic,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
            items(memoryTurns) { turn ->
                val isUser = turn.role == "user"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (isUser) 34.dp else 0.dp, end = if (isUser) 0.dp else 34.dp)
                        .clip(RoundedCornerShape(if (isUser) 18.dp else 18.dp))
                        .background(if (isUser) JarvisPalette.FrostedGlassElevated else Color(0xCC14161A))
                        .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(18.dp))
                        .padding(horizontal = 13.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (isUser) "TÚ" else "JARVIS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) JarvisPalette.TitaniumSecondary else JarvisPalette.PolestarAmber,
                        fontSize = 8.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = turn.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisPalette.AlabasterPrimary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}
