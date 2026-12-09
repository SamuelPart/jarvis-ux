package com.jarvis.assistant.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.JarvisCoreState
import com.jarvis.assistant.ui.theme.JarvisPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * AGSL Optical Liquid Glass RuntimeShader (Android 13+ / API 33+)
 * Strictly neutral titanium, alabaster refraction, and subtle Polestar amber warmth — Zero Neon.
 */
private const val OPTICAL_GLASS_AGSL = """
    uniform float2 uResolution;
    uniform float uTime;
    uniform float uAmplitude;
    uniform float uActiveWarmth;

    half4 main(float2 fragCoord) {
        float2 uv = (fragCoord - 0.5 * uResolution) / min(uResolution.x, uResolution.y);
        float dist = length(uv);
        if (dist > 0.5) {
            return half4(0.0, 0.0, 0.0, 0.0);
        }

        float wave = sin(uv.x * 9.0 + uTime * 2.2) * cos(uv.y * 8.0 - uTime * 1.7);
        float rim = smoothstep(0.48, 0.30, dist);
        float highlight = smoothstep(0.38, 0.02, length(uv + float2(0.12, 0.14) - wave * 0.03 * uAmplitude));

        half3 obsidian = half3(0.043, 0.047, 0.055);
        half3 silver = half3(0.847, 0.871, 0.914);
        half3 amber = half3(0.878, 0.427, 0.231);

        half3 base = mix(obsidian, silver, half(highlight * 0.26));
        base = mix(base, amber, half(uActiveWarmth * 0.14 * (0.5 + 0.5 * wave)));
        return half4(base, half(rim * 0.92));
    }
"""

@Composable
fun AcousticSphereCanvas(
    state: JarvisCoreState,
    voiceRmsLevel: Float,
    providerLabel: String,
    latencyMs: Long?,
    onTapSphere: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Spring-physics smoothed vocal amplitude
    val smoothAmplitude = remember { Animatable(0.06f) }

    LaunchedEffect(voiceRmsLevel, state) {
        val target = when (state) {
            JarvisCoreState.LISTENING -> voiceRmsLevel.coerceIn(0.18f, 1.0f)
            JarvisCoreState.SPEAKING -> 0.42f
            JarvisCoreState.THINKING -> 0.24f
            JarvisCoreState.REMOTE_SYNC -> 0.34f
            JarvisCoreState.IDLE -> 0.06f
        }
        smoothAmplitude.animateTo(
            targetValue = target,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "acousticPhase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sphereRotationPhase"
    )

    val syncPacketOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "syncBridgeFlow"
    )

    val agslShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(OPTICAL_GLASS_AGSL)
        } else {
            null
        }
    }

    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(248.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onTapSphere
                )
        ) {
            Canvas(modifier = Modifier.size(240.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val amp = smoothAmplitude.value
                val baseRadius = size.minDimension * (0.31f + amp * 0.045f)

                // 1. Diffused Optical Halo (Zero Neon)
                val haloColor = if (state == JarvisCoreState.LISTENING || state == JarvisCoreState.REMOTE_SYNC) {
                    JarvisPalette.PolestarAmber.copy(alpha = 0.14f)
                } else {
                    JarvisPalette.LuminousSilver.copy(alpha = 0.09f)
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(haloColor, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = baseRadius * 1.55f
                    ),
                    radius = baseRadius * 1.55f,
                    center = Offset(cx, cy)
                )

                // 2. AGSL Liquid Glass Core on Android 13+, or Radial Optical Brush fallback
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader != null) {
                    agslShader.setFloatUniform("uResolution", size.width, size.height)
                    agslShader.setFloatUniform("uTime", phase)
                    agslShader.setFloatUniform("uAmplitude", amp)
                    agslShader.setFloatUniform(
                        "uActiveWarmth",
                        if (state == JarvisCoreState.LISTENING || state == JarvisCoreState.REMOTE_SYNC) 1f else 0f
                    )
                    drawCircle(
                        brush = ShaderBrush(agslShader),
                        radius = baseRadius * 1.18f,
                        center = Offset(cx, cy)
                    )
                } else {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                JarvisPalette.AlabasterPrimary.copy(alpha = 0.18f),
                                JarvisPalette.GraphiteSurface,
                                JarvisPalette.ObsidianBase
                            ),
                            center = Offset(cx - baseRadius * 0.25f, cy - baseRadius * 0.28f),
                            radius = baseRadius * 1.15f
                        ),
                        radius = baseRadius,
                        center = Offset(cx, cy)
                    )
                }

                // 3. 3D Deformable Acoustic Latitude Mesh
                val latRings = 10
                val segments = 48
                val rotY = phase
                val rotX = 0.35f + sin(phase * 0.5f) * 0.12f

                fun project(theta: Float, phi: Float): Triple<Float, Float, Float> {
                    val h1 = sin(theta * 3f + phase * 2f) * cos(phi * 2f - phase)
                    val h2 = cos(theta * 5f - phase * 1.5f) * sin(phi * 4f + phase * 2f)
                    val r = baseRadius * (1f + amp * (0.16f * h1 + 0.08f * h2))

                    val x0 = r * sin(phi) * cos(theta)
                    val y0 = r * cos(phi)
                    val z0 = r * sin(phi) * sin(theta)

                    val x1 = x0 * cos(rotY) - z0 * sin(rotY)
                    val z1 = x0 * sin(rotY) + z0 * cos(rotY)
                    val y2 = y0 * cos(rotX) - z1 * sin(rotX)
                    val z2 = y0 * sin(rotX) + z1 * cos(rotX)

                    val perspective = 560f / (560f - z2)
                    return Triple(cx + x1 * perspective, cy + y2 * perspective, z2)
                }

                for (ring in 1 until latRings) {
                    val phi = (ring.toFloat() / latRings) * PI.toFloat()
                    val path = Path()
                    var avgZ = 0f

                    for (seg in 0..segments) {
                        val theta = (seg.toFloat() / segments) * (2f * PI).toFloat()
                        val (px, py, pz) = project(theta, phi)
                        avgZ += pz
                        if (seg == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }

                    val depthFactor = ((avgZ / (segments + 1)) / (baseRadius * 2.2f) + 0.32f)
                        .coerceIn(0.08f, 0.62f)

                    val strokeColor = if (state == JarvisCoreState.LISTENING && ring == latRings / 2) {
                        JarvisPalette.PolestarAmber.copy(alpha = (depthFactor + 0.2f).coerceAtMost(0.82f))
                    } else {
                        JarvisPalette.LuminousSilver.copy(alpha = depthFactor)
                    }

                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(width = 2.1f)
                    )
                }

                // Outer precision titanium hairline ring
                drawCircle(
                    color = JarvisPalette.AlabasterPrimary.copy(
                        alpha = if (state == JarvisCoreState.LISTENING) 0.28f else 0.08f
                    ),
                    radius = baseRadius + 24f + amp * 12f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5f)
                )
            }

            // Controlled Polestar Amber Active Indicator Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 20.dp, end = 22.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(JarvisPalette.GraphiteSurface.copy(alpha = 0.9f))
                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (state == JarvisCoreState.LISTENING || state == JarvisCoreState.REMOTE_SYNC) {
                                JarvisPalette.PolestarAmber
                            } else {
                                JarvisPalette.TitaniumSecondary
                            }
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when {
                        state == JarvisCoreState.LISTENING -> "REC"
                        latencyMs != null && state != JarvisCoreState.IDLE -> "${latencyMs}ms"
                        else -> "120HZ"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisPalette.LuminousSilver
                )
            }
        }

        // Spatial Sync Flow Indicator (Mobile -> PC)
        if (state == JarvisCoreState.REMOTE_SYNC) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(JarvisPalette.FrostedGlassElevated)
                    .border(1.dp, JarvisPalette.TitaniumHairline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Smartphone,
                    contentDescription = null,
                    tint = JarvisPalette.PolestarAmber,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Canvas(modifier = Modifier.width(56.dp).height(3.dp)) {
                    drawLine(
                        color = JarvisPalette.TitaniumHairline,
                        start = Offset(0f, size.height / 2),
                        end = Offset(size.width, size.height / 2),
                        strokeWidth = 4f
                    )
                    val packetX = syncPacketOffset * size.width
                    drawCircle(
                        color = JarvisPalette.PolestarAmber,
                        radius = 4.5f,
                        center = Offset(packetX, size.height / 2)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Outlined.DesktopWindows,
                    contentDescription = null,
                    tint = JarvisPalette.AlabasterPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        val stateCaption = when (state) {
            JarvisCoreState.IDLE -> "TOCA LA ESFERA ACÚSTICA PARA HABLAR"
            JarvisCoreState.LISTENING -> "ESCUCHANDO · VOZ EN TIEMPO REAL"
            JarvisCoreState.THINKING -> "PROCESANDO · ${providerLabel.uppercase()}"
            JarvisCoreState.SPEAKING -> "RESPONDIENDO · SÍNTESIS ACTIVA"
            JarvisCoreState.REMOTE_SYNC -> "PUENTE REALTIME · EJECUTANDO EN PC"
        }

        Text(
            text = stateCaption,
            style = MaterialTheme.typography.labelSmall,
            color = JarvisPalette.TitaniumSecondary
        )
    }
}
