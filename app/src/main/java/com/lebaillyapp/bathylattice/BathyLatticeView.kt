package com.lebaillyapp.bathylattice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@Composable
fun BathyLatticeView() {
    var rotationX by remember { mutableStateOf(35f) }
    var rotationY by remember { mutableStateOf(0f) }
    var zoom by remember { mutableStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    var isUserInteracting by remember { mutableStateOf(false) }
    var seed by remember { mutableIntStateOf(Random.nextInt(100_000, 999_999)) }

    // État d'activation du radar et progression du ping
    var isRadarEnabled by remember { mutableStateOf(true) }
    var radarRadius by remember { mutableFloatStateOf(-50f) }
    val radarWave = 0f

    // Switches de configuration
    var isCircularGrid by remember { mutableStateOf(true) }
    var isRadialPingMode by remember { mutableStateOf(false) }

    // Altitude et progression de la sonde verticale
    val probeTopY = -450f
    var probeProgress by remember { mutableFloatStateOf(0f) }

    // Framerate bridé à ~15 FPS (66ms)
    val targetFrameIntervalMillis = 66L

    // Boucle radar
    LaunchedEffect(isRadarEnabled) {
        if (isRadarEnabled) {
            while (isActive) {
                val startTime = System.currentTimeMillis()
                val duration = 10000f

                while (isActive) {
                    val elapsed = (System.currentTimeMillis() - startTime).toFloat()
                    radarRadius = -50f + (elapsed / duration) * 1700f
                    if (radarRadius >= 1700f) break
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        delay(targetFrameIntervalMillis)
                    }
                }
                delay(2000)
            }
        }
    }

    // Boucle de la sonde
    LaunchedEffect(Unit) {
        while (isActive) {
            val startTime = System.currentTimeMillis()
            val descentDuration = 14000f
            val ascentDuration = 14000f

            while (isActive) {
                val elapsed = (System.currentTimeMillis() - startTime).toFloat()
                probeProgress = (elapsed / descentDuration).coerceIn(0f, 1f)
                if (probeProgress >= 1f) break
                delay(targetFrameIntervalMillis)
            }

            val returnStartTime = System.currentTimeMillis()
            while (isActive) {
                val elapsed = (System.currentTimeMillis() - returnStartTime).toFloat()
                probeProgress = (1.0f - (elapsed / ascentDuration)).coerceIn(0f, 1f)
                if (probeProgress <= 0f) break
                delay(targetFrameIntervalMillis)
            }
        }
    }

    var gridResolution by remember { mutableFloatStateOf(40f) }
    val resolution = gridResolution.toInt()

    var abyssDepthState by remember { mutableFloatStateOf(420f) }
    val maxAbyssDepth = abyssDepthState

    val cols = resolution
    val rows = resolution
    val spacing = 20f * (40f / resolution.toFloat())
    val gridWidth = cols * spacing
    val gridHeight = rows * spacing
    val gridCenterX = gridWidth / 2f
    val gridCenterZ = gridHeight / 2f

    // Pré-calcul du relief
    val basePoints = remember(seed, resolution, maxAbyssDepth, isCircularGrid) {
        val rng = Random(seed)

        val curveFreq = rng.nextFloat() * 0.01f + 0.008f
        val curveAmp = rng.nextFloat() * 90f + 40f
        val curvePhase = rng.nextFloat() * (Math.PI.toFloat() * 2f)

        val innerTrenchWidth = rng.nextFloat() * 50f + 130f
        val preBasinWidth = rng.nextFloat() * 80f + 290f

        val abyssOffsetZ = (rng.nextFloat() - 0.5f) * 0.7f
        val abyssDepthBoost = rng.nextFloat() * 100f + 160f

        val p1 = rng.nextFloat() * 10f
        val p2 = rng.nextFloat() * 10f
        val f1 = rng.nextFloat() * 0.02f + 0.018f
        val f2 = rng.nextFloat() * 0.025f + 0.02f

        val noisePhaseX = rng.nextFloat() * 30f
        val noisePhaseZ = rng.nextFloat() * 30f
        val ridgePhase1 = rng.nextFloat() * 50f
        val ridgePhase2 = rng.nextFloat() * 50f

        var deepestY = 0f
        var deepestX = gridCenterX
        var deepestZ = gridCenterZ

        val mesh = Array(rows + 1) { r ->
            Array(cols + 1) { c ->
                val x = c * spacing
                val z = r * spacing

                val nx = (x - gridCenterX) / gridCenterX
                val nz = (z - gridCenterZ) / gridCenterZ

                val distSq = nx * nx + nz * nz
                val isInside = if (isCircularGrid) distSq <= 1.0f else true

                val mask = if (isCircularGrid) {
                    val distFromCenter = sqrt(distSq).coerceIn(0f, 1f)
                    1.0f - smoothstep(0.65f, 1.0f, distFromCenter)
                } else {
                    val edgeX = (1.0f - abs(nx)).coerceIn(0f, 1f)
                    val edgeZ = (1.0f - abs(nz)).coerceIn(0f, 1f)
                    (edgeX * edgeZ).coerceIn(0f, 1f).pow(0.45f)
                }

                val trenchAxisX = gridCenterX + sin(z * curveFreq + curvePhase) * curveAmp
                val distFromTrench = abs(x - trenchAxisX)

                val preBasinMask = (1.0f - (distFromTrench / preBasinWidth)).coerceIn(0f, 1f)
                val smoothPreBasin = preBasinMask * preBasinMask * (3.0f - 2.0f * preBasinMask)

                val innerMask = (1.0f - (distFromTrench / innerTrenchWidth)).coerceIn(0f, 1f)
                val smoothInnerTrench = innerMask * innerMask * (3.0f - 2.0f * innerMask)

                val macroRidges =
                    sin(x * 0.028f + ridgePhase1) * cos(z * 0.025f + ridgePhase2) * 45f +
                            cos(x * 0.055f - ridgePhase2) * sin(z * 0.05f + ridgePhase1) * 24f

                val mesoTerrain =
                    sin(x * 0.14f + noisePhaseX) * cos(z * 0.13f + noisePhaseZ) * 22f +
                            sin(x * 0.28f) * sin(z * 0.26f) * 11f +
                            cos(x * 0.55f) * sin(z * 0.5f) * 5f

                val preBasinDepth = maxAbyssDepth * 0.36f * smoothPreBasin * (
                        0.65f + 0.35f * sin(z * 0.015f + p1)
                        )

                var valleyProfile = preBasinDepth + maxAbyssDepth * 0.64f * smoothInnerTrench * (
                        0.5f +
                                0.3f * sin(z * f1 + p1) +
                                0.2f * cos(x * f2 + p2)
                        )

                val localTrenchNx = (x - trenchAxisX) / gridCenterX
                val localNz = (nz - abyssOffsetZ) * 0.6f
                val coreDist = sqrt(localTrenchNx * localTrenchNx + localNz * localNz).coerceIn(0f, 1f)
                val majorAbyssDrop = (1.0f - coreDist).let { it * it * it * it } * abyssDepthBoost
                valleyProfile += majorAbyssDrop

                val terrainChaos = (macroRidges + mesoTerrain) * (0.35f + 0.65f * smoothPreBasin)

                val y = ((valleyProfile + terrainChaos) * mask).coerceAtLeast(0f)

                if (isInside && y > deepestY) {
                    deepestY = y
                    deepestX = x
                    deepestZ = z
                }

                val depthProgress = (y / (maxAbyssDepth + 60f)).coerceIn(0f, 1f)

                MeshPoint(x, y, z, depthProgress, 0f, isInside)
            }
        }
        Triple(mesh, deepestX, deepestZ)
    }

    val points = basePoints.first
    val abyssTargetX = basePoints.second
    val abyssTargetZ = basePoints.third

    // Auto-rotation à 15 FPS
    LaunchedEffect(isUserInteracting) {
        if (!isUserInteracting) {
            delay(500)
            while (!isUserInteracting) {
                rotationY += 0.65f
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    delay(targetFrameIntervalMillis)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        isUserInteracting = event.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        seed = Random.nextInt(100_000, 999_999)
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    isUserInteracting = true
                    zoom = (zoom * gestureZoom).coerceIn(0.4f, 4.0f)

                    if (gestureZoom == 1f) {
                        rotationY += pan.x * 0.5f
                        rotationX -= pan.y * 0.5f
                        rotationX = rotationX.coerceIn(-50f, 50f)
                    } else {
                        panOffset += pan
                    }
                }
            }
    ) {
        val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f) }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val centerX = (width / 2f) + panOffset.x
            val centerY = (height / 2f) + panOffset.y

            val radX = Math.toRadians(rotationX.toDouble()).toFloat()
            val radY = Math.toRadians(rotationY.toDouble()).toFloat()
            val cosX = cos(radX)
            val sinX = sin(radX)
            val cosY = cos(radY)
            val sinY = sin(radY)

            fun project(x: Float, y: Float, z: Float): Offset {
                val lx = x - gridWidth / 2f
                val lz = z - gridHeight / 2f
                val ly = y

                val x1 = lx * cosY + lz * sinY
                val y1 = ly
                val z1 = -lx * sinY + lz * cosY

                val x2 = x1
                val y2 = y1 * cosX - z1 * sinX
                val z2 = y1 * sinX + z1 * cosX

                val distance = 700f
                val scale = (distance / (distance + z2 + 400f)) * zoom

                return Offset(
                    x = centerX + x2 * scale,
                    y = centerY + y2 * scale
                )
            }

            fun getDepthColor(depthProgress: Float): Color {
                return when {
                    depthProgress < 0.15f -> Color(0xFF00E5FF).copy(alpha = 0.5f)
                    depthProgress < 0.60f -> {
                        val t = (depthProgress - 0.15f) / 0.45f
                        val r = (0x00 + t * (0x67 - 0x00)).toInt()
                        val g = (0xE5 + t * (0x12 - 0xE5)).toInt()
                        val b = (0xFF + t * (0xB4 - 0xFF)).toInt()
                        Color(r, g, b, 200)
                    }
                    else -> {
                        val t = (depthProgress - 0.60f) / 0.40f
                        val r = (0x67 + t * (0xFF - 0x67)).toInt()
                        val g = (0x12 + t * (0x13 - 0x12)).toInt()
                        val b = (0xB4 + t * (0x30 - 0xB4)).toInt()
                        Color(r, g, b, 255)
                    }
                }
            }

            val originX = 0f
            val originZ = gridHeight

            var deepestActualY = 0f
            for (r in 0..rows) {
                for (c in 0..cols) {
                    val pt = points[r][c]
                    if (pt.isInside && abs(pt.x - abyssTargetX) < spacing && abs(pt.z - abyssTargetZ) < spacing) {
                        deepestActualY = pt.y
                        break
                    }
                }
            }

            // 1. Calcul du maillage animé
            val animatedPoints = Array(rows + 1) { r ->
                Array(cols + 1) { c ->
                    val pt = points[r][c]
                    val x = pt.x
                    val originalY = pt.y
                    val z = pt.z
                    val baseDepthProgress = pt.depthProgress
                    val isInside = pt.isInside

                    val waveGlow: Float
                    val finalY: Float

                    if (isRadarEnabled) {
                        val distFromOrigin = if (isRadialPingMode) {
                            val dx = x - gridCenterX
                            val dz = z - gridCenterZ
                            sqrt(dx * dx + dz * dz)
                        } else {
                            val dx = x - originX
                            val dz = z - originZ
                            sqrt(dx * dx + dz * dz)
                        }

                        val distToWaveFront = abs(distFromOrigin - radarRadius)
                        waveGlow = (1.0f - (distToWaveFront / 20.0f)).coerceIn(0f, 1f)

                        val waveImpression = sin(waveGlow * Math.PI.toFloat()).coerceAtLeast(0f) * radarWave
                        finalY = (originalY - waveImpression)
                    } else {
                        waveGlow = 0f
                        finalY = originalY
                    }

                    MeshPoint(x, finalY, z, baseDepthProgress, waveGlow, isInside)
                }
            }

            // 2. Rendu des lignes du maillage
            for (r in 0..rows) {
                for (c in 0..cols) {
                    val current = animatedPoints[r][c]
                    if (!current.isInside) continue

                    val baseColor = getDepthColor(current.depthProgress)
                    val waveGlow = current.waveGlow

                    val col = if (waveGlow > 0f) {
                        Color(
                            red = kotlin.math.min(1f, baseColor.red + waveGlow * 0.9f),
                            green = kotlin.math.min(1f, baseColor.green + waveGlow * 0.95f),
                            blue = 1f,
                            alpha = kotlin.math.min(1f, baseColor.alpha + waveGlow * 0.7f)
                        )
                    } else {
                        baseColor
                    }
                    val strokeW = if (waveGlow > 0f) 1.0f + waveGlow * 1.8f else 1.0f

                    if (c < cols) {
                        val nextC = animatedPoints[r][c + 1]
                        if (nextC.isInside) {
                            val p1 = project(current.x, current.y, current.z)
                            val p2 = project(nextC.x, nextC.y, nextC.z)
                            drawLine(color = col, start = p1, end = p2, strokeWidth = strokeW)
                        }
                    }

                    if (r < rows) {
                        val nextR = animatedPoints[r + 1][c]
                        if (nextR.isInside) {
                            val p1 = project(current.x, current.y, current.z)
                            val p3 = project(nextR.x, nextR.y, nextR.z)
                            drawLine(color = col, start = p1, end = p3, strokeWidth = strokeW)
                        }
                    }
                }
            }

            // 2b. Bordure circulaire 3D fermant le disque en mode DISC MODE
            if (isCircularGrid) {
                val ringSegments = 72
                val ringRadius = gridWidth / 2f
                val baseRingColor = Color(0xFF00E5FF).copy(alpha = 0.65f)

                for (i in 0 until ringSegments) {
                    val angle1 = (i.toFloat() / ringSegments) * (Math.PI.toFloat() * 2f)
                    val angle2 = ((i + 1).toFloat() / ringSegments) * (Math.PI.toFloat() * 2f)

                    val x1 = gridCenterX + cos(angle1) * ringRadius
                    val z1 = gridCenterZ + sin(angle1) * ringRadius

                    val x2 = gridCenterX + cos(angle2) * ringRadius
                    val z2 = gridCenterZ + sin(angle2) * ringRadius

                    val segmentGlow = if (isRadarEnabled) {
                        val midX = (x1 + x2) * 0.5f
                        val midZ = (z1 + z2) * 0.5f
                        val distFromOrigin = if (isRadialPingMode) {
                            ringRadius
                        } else {
                            val dx = midX - originX
                            val dz = midZ - originZ
                            sqrt(dx * dx + dz * dz)
                        }
                        val distToWaveFront = abs(distFromOrigin - radarRadius)
                        (1.0f - (distToWaveFront / 20.0f)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }

                    val ringColor = if (segmentGlow > 0f) {
                        Color(
                            red = kotlin.math.min(1f, baseRingColor.red + segmentGlow * 0.9f),
                            green = kotlin.math.min(1f, baseRingColor.green + segmentGlow * 0.95f),
                            blue = 1f,
                            alpha = kotlin.math.min(1f, baseRingColor.alpha + segmentGlow * 0.35f)
                        )
                    } else {
                        baseRingColor
                    }
                    val ringStroke = if (segmentGlow > 0f) 1.5f + segmentGlow * 1.5f else 1.5f

                    val pStart = project(x1, 0f, z1)
                    val pEnd = project(x2, 0f, z2)
                    drawLine(
                        color = ringColor,
                        start = pStart,
                        end = pEnd,
                        strokeWidth = ringStroke
                    )
                }
            }

            // 3. Marqueur et sonde verticale
            val abyssBottomOffsetProjected = project(abyssTargetX, deepestActualY, abyssTargetZ)
            val probeTopProjected = project(abyssTargetX, probeTopY, abyssTargetZ)

            drawLine(
                color = Color(0xFFFFFFFF).copy(alpha = 0.5f),
                start = probeTopProjected,
                end = abyssBottomOffsetProjected,
                strokeWidth = 2.5f,
                pathEffect = dashEffect
            )

            val currentProbeY = probeTopY + (deepestActualY - probeTopY) * probeProgress
            val currentProbeOffsetProjected = project(abyssTargetX, currentProbeY, abyssTargetZ)

            drawCircle(
                color = Color(0xFFFF5252),
                radius = 6f,
                center = currentProbeOffsetProjected
            )
            drawCircle(
                color = Color(0xFFFF5252).copy(alpha = 0.3f),
                radius = 10f,
                center = currentProbeOffsetProjected
            )

            val markerSize = 6f * zoom
            drawLine(Color(0xFFFF5252), Offset(abyssBottomOffsetProjected.x - markerSize, abyssBottomOffsetProjected.y), Offset(abyssBottomOffsetProjected.x + markerSize, abyssBottomOffsetProjected.y), strokeWidth = 2f)
            drawLine(Color(0xFFFF5252), Offset(abyssBottomOffsetProjected.x, abyssBottomOffsetProjected.y - markerSize), Offset(abyssBottomOffsetProjected.x, abyssBottomOffsetProjected.y + markerSize), strokeWidth = 2f)
        }

        // Panneau de contrôle des Seekbars en bas à droite
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .width(160.dp),
            horizontalAlignment = Alignment.End
        ) {
            Slider(
                value = gridResolution,
                onValueChange = {
                    gridResolution = it
                    isUserInteracting = true
                },
                valueRange = 20f..120f,
                steps = 12,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF00E5FF),
                    activeTrackColor = Color(0xFF00E5FF).copy(alpha = 0.7f),
                    inactiveTrackColor = Color(0xFF00E5FF).copy(alpha = 0.15f)
                ),
                modifier = Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            isUserInteracting = event.changes.any { it.pressed }
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(4.dp))

            Slider(
                value = abyssDepthState,
                onValueChange = {
                    abyssDepthState = it
                    isUserInteracting = true
                },
                valueRange = 100f..1000f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF00E5FF),
                    activeTrackColor = Color(0xFF00E5FF).copy(alpha = 0.7f),
                    inactiveTrackColor = Color(0xFF00E5FF).copy(alpha = 0.15f)
                ),
                modifier = Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            isUserInteracting = event.changes.any { it.pressed }
                        }
                    }
                }
            )
        }

        // Groupe de switches en haut à droite
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.End
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "RADAR PING",
                    color = Color(0xFF00E5FF).copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Switch(
                    checked = isRadarEnabled,
                    onCheckedChange = { isRadarEnabled = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF00E5FF),
                        checkedTrackColor = Color(0xFF00E5FF).copy(alpha = 0.3f),
                        uncheckedThumbColor = Color.Gray,
                        uncheckedTrackColor = Color.DarkGray
                    ),
                    modifier = Modifier.scale(0.8f)
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "DISC MODE",
                    color = Color(0xFF00E5FF).copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Switch(
                    checked = isCircularGrid,
                    onCheckedChange = { isCircularGrid = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF00E5FF),
                        checkedTrackColor = Color(0xFF00E5FF).copy(alpha = 0.3f),
                        uncheckedThumbColor = Color.Gray,
                        uncheckedTrackColor = Color.DarkGray
                    ),
                    modifier = Modifier.scale(0.8f)
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "RADIAL PING",
                    color = Color(0xFF00E5FF).copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Switch(
                    checked = isRadialPingMode,
                    onCheckedChange = { isRadialPingMode = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF00E5FF),
                        checkedTrackColor = Color(0xFF00E5FF).copy(alpha = 0.3f),
                        uncheckedThumbColor = Color.Gray,
                        uncheckedTrackColor = Color.DarkGray
                    ),
                    modifier = Modifier.scale(0.8f)
                )
            }
        }

        // HUD Infos en bas à gauche
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
        ) {
            Text(
                text = "GRID // ${resolution}x${resolution}",
                color = Color(0xFF00E5FF).copy(alpha = 0.45f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "DEPTH // ${maxAbyssDepth.toInt()}m",
                color = Color(0xFF00E5FF).copy(alpha = 0.45f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "SEED // $seed",
                color = Color(0xFF00E5FF).copy(alpha = 0.45f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

data class MeshPoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val depthProgress: Float,
    val waveGlow: Float,
    val isInside: Boolean
)