package `in`.melo.presentation.components.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/** A looping 0..2π phase for ambient motion. */
@Composable
private fun rememberPhase(periodMs: Int, name: String): Float {
    val transition = rememberInfiniteTransition(label = name)
    val phase by transition.animateFloat(
        0f, (2f * PI).toFloat(),
        infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = name,
    )
    return phase
}

/** Mean level of a slice of the band array — feeds one region of a scene. */
private fun bandMean(bands: FloatArray, lo: Int, hi: Int): Float {
    if (bands.isEmpty()) return 0f
    val l = lo.coerceIn(0, bands.size)
    val h = hi.coerceIn(l, bands.size)
    var sum = 0f
    for (i in l until h) sum += bands[i]
    return sum / (h - l).coerceAtLeast(1)
}

private fun speedText(fix: CarFix): String =
    fix.speedKmh?.let { "%d km/h".format(it.toInt()) } ?: "-- km/h"

/**
 * Aurora Flow: ribbons of light sweep behind a floating cover; each ribbon rides a different
 * slice of the spectrum.
 */
@Composable
internal fun AuroraScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    val phase = rememberPhase(7000, "aurora")
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
            .padding(ctx.paddingValues),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val bands = ctx.levels.bands.value
            val w = size.width
            val h = size.height
            val layers = skin.accents.size
            val steps = 40
            for (i in 0 until layers) {
                val region = bandMean(bands, i * AUDIO_BANDS / layers, (i + 1) * AUDIO_BANDS / layers)
                val baseY = h * (0.26f + i * 0.15f)
                val amp = h * (0.05f + region * 0.15f)
                val path = Path()
                path.moveTo(0f, h)
                for (s in 0..steps) {
                    val x = w * s / steps
                    val f = s.toFloat() / steps
                    val y = baseY +
                        sin(f * PI.toFloat() * (1.5f + i * 0.5f) + phase * (i + 1) + i * 1.7f) * amp +
                        sin(f * PI.toFloat() * 5f - phase * (i + 2)) * amp * 0.4f
                    path.lineTo(x, y)
                }
                path.lineTo(w, h)
                path.close()
                drawPath(
                    path,
                    Brush.verticalGradient(
                        listOf(skin.accents[i].copy(alpha = 0.34f), skin.accents[i].copy(alpha = 0.02f)),
                        startY = baseY - amp, endY = h,
                    ),
                )
            }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                CarStatusChip(skin, ctx.clock)
                Spacer(Modifier.weight(1f))
                CarStatusChip(skin, speedText(ctx.fix))
                Spacer(Modifier.weight(1f))
                CarStatusChip(skin, ctx.headingLabel)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val side = min(maxWidth, maxHeight) * (if (ctx.isLandscape) 0.92f else 0.80f)
                Canvas(Modifier.size(side * 1.15f).align(Alignment.Center)) {
                    val e = ctx.levels.energy.value
                    drawCircle(
                        Brush.radialGradient(
                            listOf(skin.accents[0].copy(alpha = 0.30f + e * 0.30f), Color.Transparent),
                        ),
                    )
                }
                ctx.cover(
                    Modifier
                        .size(side)
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(30.dp)),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ctx.metadata()
                ctx.progress()
                ctx.controls()
            }
        }
    }
}

/**
 * Spectrum Wall: a classic analyzer wall along the bottom; the cover sits top-right as a framed
 * panel next to a big digital speed readout.
 */
@Composable
internal fun SpectrumScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    val bars = 32
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
            .padding(ctx.paddingValues),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val levels = ctx.levels.bands.value
            val w = size.width
            val h = size.height
            val fieldH = h * 0.55f
            val gap = w * 0.006f
            val bw = (w - gap * (bars + 1)) / bars
            val spectrum = Brush.verticalGradient(
                listOf(skin.accents[2], skin.accents[1], skin.accents[0]),
                startY = h - fieldH, endY = h,
            )
            for (i in 0 until bars) {
                val lvl = levels[(i * AUDIO_BANDS / bars).coerceAtMost(AUDIO_BANDS - 1)]
                val bh = (lvl * fieldH * 0.92f).coerceAtLeast(bw * 0.35f)
                val x = gap + i * (bw + gap)
                drawRoundRect(
                    brush = spectrum, topLeft = Offset(x, h - bh), size = Size(bw, bh),
                    cornerRadius = CornerRadius(bw * 0.32f),
                )
                drawRoundRect(
                    color = skin.ink.copy(alpha = 0.85f),
                    topLeft = Offset(x, h - bh), size = Size(bw, bw * 0.42f),
                    cornerRadius = CornerRadius(bw * 0.32f),
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column {
                    Text(
                        text = ctx.fix.speedKmh?.let { "%d".format(it.toInt()) } ?: "--",
                        color = skin.ink, fontSize = 52.sp, fontWeight = FontWeight.Black,
                    )
                    Text(text = "km/h", color = skin.dim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    CarStatusChip(skin, ctx.clock)
                    Spacer(Modifier.height(8.dp))
                    CarStatusChip(skin, ctx.headingLabel)
                }
                Spacer(Modifier.weight(1f))
                ctx.cover(
                    Modifier
                        .size(if (ctx.isLandscape) 170.dp else 150.dp)
                        .clip(RoundedCornerShape(22.dp)),
                )
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ctx.metadata()
                ctx.progress()
                ctx.controls()
            }
        }
    }
}

/**
 * Vinyl Deck: the cover spins as a record label while it plays, over warm grooves; speed reads on
 * a brass HUD block, controls stay below.
 */
@Composable
internal fun VinylScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    val playing by rememberUpdatedState(ctx.isPlaying)
    val spin by produceState(initialValue = 0f) {
        while (true) {
            if (playing()) value = (value + 2.6f) % 360f
            delay(33)
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
            .padding(ctx.paddingValues)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            CarStatusChip(skin, ctx.clock)
            Spacer(Modifier.weight(1f))
            CarStatusChip(skin, ctx.headingLabel)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val dial = min(maxWidth, maxHeight)
            Canvas(Modifier.size(dial).align(Alignment.Center)) {
                val c = Offset(size.width / 2, size.height / 2)
                val r = size.minDimension / 2
                val e = ctx.levels.energy.value
                drawCircle(skin.accents[0].copy(alpha = 0.12f + e * 0.30f), radius = r * 1.01f, center = c)
                drawCircle(skin.accents[2], radius = r * 0.97f, center = c)
                for (g in 1..6) {
                    drawCircle(
                        skin.ink.copy(alpha = 0.05f), radius = r * (0.97f - g * 0.055f), center = c,
                        style = Stroke(width = r * 0.008f),
                    )
                }
                rotate(spin, c) {
                    drawArc(
                        skin.ink.copy(alpha = 0.07f), 0f, 55f, false,
                        Offset(c.x - r * 0.88f, c.y - r * 0.88f), Size(r * 1.76f, r * 1.76f),
                        style = Stroke(width = r * 0.12f, cap = StrokeCap.Butt),
                    )
                    drawArc(
                        skin.ink.copy(alpha = 0.05f), 180f, 55f, false,
                        Offset(c.x - r * 0.88f, c.y - r * 0.88f), Size(r * 1.76f, r * 1.76f),
                        style = Stroke(width = r * 0.12f, cap = StrokeCap.Butt),
                    )
                }
            }
            ctx.cover(
                Modifier
                    .size(dial * 0.64f)
                    .align(Alignment.Center)
                    .clip(CircleShape),
            )
            Canvas(Modifier.size(dial).align(Alignment.Center)) {
                drawCircle(skin.accents[0], radius = size.minDimension * 0.035f, center = center)
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 8.dp)) {
                Text(
                    text = ctx.fix.speedKmh?.let { "%d".format(it.toInt()) } ?: "--",
                    color = skin.accents[0], fontSize = 42.sp, fontWeight = FontWeight.Black,
                )
                Text(text = "km/h", color = skin.dim, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        ctx.metadata()
        ctx.progress()
        ctx.controls()
    }
}

/**
 * Orbit: three cold plasma rings turn around the cover; each ring's segments flare with a third
 * of the spectrum.
 */
@Composable
internal fun OrbitScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    val phase = rememberPhase(11000, "orbit")
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
            .padding(ctx.paddingValues)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            CarStatusChip(skin, ctx.clock)
            Spacer(Modifier.weight(1f))
            CarStatusChip(skin, ctx.headingLabel)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val dial = min(maxWidth, maxHeight)
            Canvas(Modifier.size(dial).align(Alignment.Center)) {
                val c = Offset(size.width / 2, size.height / 2)
                val r = size.minDimension / 2
                val bands = ctx.levels.bands.value
                val segs = 12
                for (ring in 0..2) {
                    val ringR = r * (0.62f + ring * 0.13f)
                    val topLeft = Offset(c.x - ringR, c.y - ringR)
                    val arcSize = Size(ringR * 2, ringR * 2)
                    // Integer turn factors: the ring lands exactly on a segment when the phase
                    // loops, so the rotation never visibly snaps.
                    val turns = when (ring) { 0 -> 1f; 1 -> -1f; else -> 2f }
                    val rotation = (phase / (2f * PI.toFloat()) * 360f) * turns
                    rotate(rotation, c) {
                        for (j in 0 until segs) {
                            val lvl = bands[(ring * 8 + j * 8 / segs).coerceAtMost(AUDIO_BANDS - 1)]
                            drawArc(
                                color = skin.accents[ring].copy(alpha = 0.18f + lvl * 0.8f),
                                startAngle = j * (360f / segs) + 1.5f,
                                sweepAngle = 360f / segs * (0.35f + lvl * 0.6f),
                                useCenter = false, topLeft = topLeft, size = arcSize,
                                style = Stroke(width = r * (0.022f + lvl * 0.02f), cap = StrokeCap.Round),
                            )
                        }
                    }
                }
            }
            ctx.cover(
                Modifier
                    .size(dial * 0.52f)
                    .align(Alignment.Center)
                    .clip(CircleShape),
            )
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = dial * 0.02f)) {
                Text(
                    text = speedText(ctx.fix),
                    color = skin.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
        ctx.metadata()
        ctx.progress()
        ctx.controls()
    }
}

/**
 * Night Drive: a lit road rushes toward the horizon, its lane markers racing with speed and the
 * music; the cover hangs like a billboard.
 */
@Composable
internal fun DriveScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    val speed by rememberUpdatedState(ctx.fix.speedKmh)
    val scroll by produceState(initialValue = 0f) {
        while (true) {
            val rate = 0.14f + (speed ?: 0f) / 800f + ctx.levels.energy.value * 0.30f
            value = (value + rate * 0.033f) % 1f
            delay(33)
        }
    }
    val swayT by produceState(initialValue = 0f) {
        while (true) {
            value += 0.045f
            delay(33)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
            .padding(ctx.paddingValues),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val e = ctx.levels.energy.value
            val horizonY = h * 0.40f
            // A gentle sway with the music: the road drifts and the car rocks on it.
            val sway = sin(swayT) * w * (0.004f + e * 0.008f)
            val vanX = w * 0.5f + sin(swayT * 0.5f) * w * 0.004f
            drawCircle(
                Brush.radialGradient(
                    listOf(skin.accents[0].copy(alpha = 0.10f + e * 0.15f), Color.Transparent),
                    center = Offset(vanX, horizonY), radius = w * 0.42f,
                ),
                radius = w * 0.42f, center = Offset(vanX, horizonY),
            )
            val road = Path()
            road.moveTo(0f, h)
            road.lineTo(vanX - w * 0.09f, horizonY)
            road.lineTo(vanX + w * 0.09f, horizonY)
            road.lineTo(w, h)
            road.close()
            drawPath(road, skin.accents[2])
            drawLine(skin.accents[0].copy(alpha = 0.55f), Offset(vanX - w * 0.09f, horizonY), Offset(0f, h), strokeWidth = 3f)
            drawLine(skin.accents[0].copy(alpha = 0.55f), Offset(vanX + w * 0.09f, horizonY), Offset(w, h), strokeWidth = 3f)
            for (k in 0 until 7) {
                val z = (k / 7f + scroll) % 1f
                val y = horizonY + (h - horizonY) * z * z
                drawRoundRect(
                    color = skin.accents[1].copy(alpha = 0.25f + 0.75f * z),
                    topLeft = Offset(vanX - (2f + 7f * z), y),
                    size = Size(4f + 14f * z, 6f + 30f * z),
                    cornerRadius = CornerRadius(4f + 4f * z),
                )
            }
            for (k in 0 until 5) {
                val z = 0.12f + k * 0.19f
                val y = horizonY + (h - horizonY) * z * z
                val halfW = w * 0.09f + (w * 0.5f - w * 0.09f) * z
                for (side in -1..1 step 2) {
                    drawCircle(
                        skin.accents[1].copy(alpha = 0.30f + e * 0.45f),
                        radius = 3f + 8f * z,
                        center = Offset(vanX + side * halfW * 1.18f, y),
                    )
                }
            }
            // A car cruising on the lane, tail lights on, rocking with the beat.
            driveCar(skin, Offset(vanX + sway, h * 0.86f + sin(swayT * 1.3f) * h * 0.004f), w * 0.24f, e)
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column {
                    Text(
                        text = ctx.fix.speedKmh?.let { "%d".format(it.toInt()) } ?: "--",
                        color = skin.accents[0], fontSize = 54.sp, fontWeight = FontWeight.Black,
                    )
                    Text(text = "km/h", color = skin.dim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CarStatusChip(skin, ctx.clock)
                        CarStatusChip(skin, ctx.headingLabel)
                    }
                }
                Spacer(Modifier.weight(1f))
                ctx.cover(
                    Modifier
                        .size(if (ctx.isLandscape) 170.dp else 150.dp)
                        .clip(RoundedCornerShape(18.dp)),
                )
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ctx.metadata()
                ctx.progress()
                ctx.controls()
            }
        }
    }
}

/**
 * A stylised car seen from behind, parked on its wheels at [baseCenter]: dark body and cabin,
 * tail lights burning brighter as the music gets louder, with a red spill on the asphalt.
 */
private fun DrawScope.driveCar(skin: CarSkin, baseCenter: Offset, carWidth: Float, e: Float) {
    val carH = carWidth * 0.52f
    val bodyH = carH * 0.45f
    val bodyTop = baseCenter.y - bodyH - carH * 0.08f
    val cx = baseCenter.x
    // Shadow and the red light the tail lamps throw on the road.
    drawOval(
        Color.Black.copy(alpha = 0.45f),
        topLeft = Offset(cx - carWidth * 0.62f, baseCenter.y - carH * 0.05f),
        size = Size(carWidth * 1.24f, carH * 0.14f),
    )
    drawOval(
        Color(0xFFFF2D2D).copy(alpha = 0.10f + e * 0.18f),
        topLeft = Offset(cx - carWidth * 0.7f, baseCenter.y + carH * 0.01f),
        size = Size(carWidth * 1.4f, carH * 0.22f),
    )
    // Cabin: a trapezoid roof and the rear window inset in it.
    val cabinW = carWidth * 0.64f
    val cabinH = carH * 0.34f
    val cabin = Path()
    cabin.moveTo(cx - cabinW * 0.55f, bodyTop)
    cabin.lineTo(cx - cabinW * 0.40f, bodyTop - cabinH)
    cabin.lineTo(cx + cabinW * 0.40f, bodyTop - cabinH)
    cabin.lineTo(cx + cabinW * 0.55f, bodyTop)
    cabin.close()
    drawPath(cabin, Color(0xFF0B0F16))
    val glassW = cabinW * 0.72f
    val glass = Path()
    glass.moveTo(cx - glassW * 0.52f, bodyTop - cabinH * 0.10f)
    glass.lineTo(cx - glassW * 0.42f, bodyTop - cabinH * 0.82f)
    glass.lineTo(cx + glassW * 0.42f, bodyTop - cabinH * 0.82f)
    glass.lineTo(cx + glassW * 0.52f, bodyTop - cabinH * 0.10f)
    glass.close()
    drawPath(glass, skin.dim.copy(alpha = 0.55f))
    // Body with a slight shoulder line.
    drawRoundRect(
        Color(0xFF0D1117),
        topLeft = Offset(cx - carWidth * 0.5f, bodyTop), size = Size(carWidth, bodyH + carH * 0.08f),
        cornerRadius = CornerRadius(bodyH * 0.45f),
    )
    drawLine(
        skin.ink.copy(alpha = 0.10f), Offset(cx - carWidth * 0.46f, bodyTop + bodyH * 0.30f),
        Offset(cx + carWidth * 0.46f, bodyTop + bodyH * 0.30f), strokeWidth = carH * 0.015f,
    )
    // Tail lights: a soft halo then the lit bar, both breathing with the music.
    val tailW = carWidth * 0.20f
    val tailH = carH * 0.075f
    val tailY = bodyTop + bodyH * 0.34f
    for (side in -1..1 step 2) {
        val tx = cx + side * carWidth * 0.36f - tailW / 2
        drawRoundRect(
            Color(0xFFFF2D2D).copy(alpha = 0.25f + e * 0.5f),
            topLeft = Offset(tx - tailW * 0.25f, tailY - tailH * 0.8f),
            size = Size(tailW * 1.5f, tailH * 2.6f), cornerRadius = CornerRadius(tailH),
        )
        drawRoundRect(
            Color(0xFFFF2D2D).copy(alpha = 0.90f),
            topLeft = Offset(tx, tailY), size = Size(tailW, tailH),
            cornerRadius = CornerRadius(tailH * 0.5f),
        )
    }
    // Number plate and the wheels under the arches.
    drawRoundRect(
        skin.dim.copy(alpha = 0.5f),
        topLeft = Offset(cx - carWidth * 0.08f, bodyTop + bodyH * 0.5f),
        size = Size(carWidth * 0.16f, bodyH * 0.22f), cornerRadius = CornerRadius(bodyH * 0.05f),
    )
    for (side in -1..1 step 2) {
        drawRoundRect(
            Color(0xFF05070B),
            topLeft = Offset(cx + side * carWidth * 0.42f - carWidth * 0.05f, baseCenter.y - carH * 0.10f),
            size = Size(carWidth * 0.10f, carH * 0.12f), cornerRadius = CornerRadius(carH * 0.04f),
        )
    }
}
