package `in`.melo.presentation.components.player

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Brightens a cover colour until it reads on the dashboard's near-black backdrop. */
private fun Color.onDark(minLuminance: Float = 0.30f): Color {
    var c = this
    var step = 0
    while (c.luminance() < minLuminance && step < 8) { c = lerp(c, Color.White, 0.18f); step++ }
    return c
}

/** The colour's hue at full strength, so a pastel scheme colour still lights the dashboard; greys stay grey. */
private fun Color.vivid(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    if (hsv[1] < 0.08f) return this
    hsv[1] = hsv[1].coerceAtLeast(0.70f)
    hsv[2] = hsv[2].coerceAtLeast(0.95f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** The dial skin taken from the playing cover's colour scheme; it follows the cover's animated scheme. */
internal fun artworkSkin(scheme: ColorScheme): CarSkin {
    val primary = scheme.primary.vivid().onDark()
    val tertiary = scheme.tertiary.vivid().onDark()
    val secondary = scheme.secondary.vivid().onDark()
    return CarSkin(
        backdrop = listOf(lerp(primary, Color.Black, 0.72f), lerp(secondary, Color.Black, 0.90f)),
        ink = lerp(Color.White, primary, 0.12f),
        dim = lerp(primary, Color.Black, 0.45f),
        arcStart = primary, arcEnd = tertiary,
        tick = lerp(primary, Color.White, 0.45f), needle = tertiary,
        glow = true,
        accents = listOf(primary, secondary, tertiary),
    )
}

private fun DrawScope.textAt(text: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = true) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textSize = size
        this.color = color.toArgb()
        setShadowLayer(size * 0.25f, 0f, 0f, android.graphics.Color.BLACK)
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y + size * 0.36f, paint)
}

private fun polar(center: Offset, radius: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble() - 90.0)
    return Offset(center.x + radius * cos(a).toFloat(), center.y + radius * sin(a).toFloat())
}

/** A lit ring in the cover's colours, the frame shared by the clock and the compass. */
private fun DrawScope.artRing(skin: CarSkin, center: Offset, r: Float) {
    drawCircle(Brush.radialGradient(listOf(skin.backdrop.first(), skin.backdrop.last()), center, r), r, center)
    drawCircle(
        Brush.sweepGradient(listOf(skin.arcStart, skin.arcEnd, skin.accents.getOrElse(1) { skin.arcStart }, skin.arcStart), center),
        r * 0.955f, center, style = Stroke(width = r * 0.05f), alpha = 0.30f,
    )
    drawCircle(
        Brush.sweepGradient(listOf(skin.arcStart, skin.arcEnd, skin.accents.getOrElse(1) { skin.arcStart }, skin.arcStart), center),
        r * 0.955f, center, style = Stroke(width = r * 0.022f),
    )
}

/** Hours, minutes and seconds of the device clock, updated on each second. */
@Composable
private fun rememberTimeOfDay(): Triple<Int, Int, Int> {
    val time by produceState(initialValue = now()) {
        while (true) {
            value = now()
            delay(1000L - System.currentTimeMillis() % 1000L)
        }
    }
    return time
}

private fun now(): Triple<Int, Int, Int> = Calendar.getInstance().let {
    Triple(it.get(Calendar.HOUR), it.get(Calendar.MINUTE), it.get(Calendar.SECOND))
}

/** Analog clock with hands that start outside a centre hub, where the digital time is written. */
@Composable
internal fun CarAnalogClock(skin: CarSkin, digital: String, size: Dp, modifier: Modifier = Modifier) {
    val (h, m, s) = rememberTimeOfDay()
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        artRing(skin, c, r)
        for (i in 0 until 60) {
            val major = i % 5 == 0
            drawLine(
                color = if (major) skin.tick else skin.tick.copy(alpha = 0.40f),
                start = polar(c, r * (if (major) 0.78f else 0.83f), i * 6f),
                end = polar(c, r * 0.89f, i * 6f),
                strokeWidth = r * (if (major) 0.03f else 0.012f), cap = StrokeCap.Round,
            )
        }
        for (n in 1..12) {
            val at = polar(c, r * 0.66f, n * 30f)
            textAt(n.toString(), at.x, at.y, r * 0.11f, if (n % 3 == 0) skin.ink else skin.dim.onDark(0.18f))
        }
        val hub = r * 0.30f
        val hourDeg = (h + m / 60f) * 30f
        val minuteDeg = (m + s / 60f) * 6f
        val secondDeg = s * 6f
        drawLine(skin.ink, polar(c, hub, hourDeg), polar(c, r * 0.50f, hourDeg), r * 0.055f, StrokeCap.Round)
        drawLine(skin.arcStart, polar(c, hub, minuteDeg), polar(c, r * 0.72f, minuteDeg), r * 0.035f, StrokeCap.Round)
        drawLine(skin.needle, polar(c, hub, secondDeg), polar(c, r * 0.86f, secondDeg), r * 0.014f, StrokeCap.Round)
        drawCircle(skin.needle, r * 0.03f, polar(c, r * 0.86f, secondDeg))
        drawCircle(skin.backdrop.last().copy(alpha = 0.92f), hub, c)
        drawCircle(skin.arcStart.copy(alpha = 0.7f), hub, c, style = Stroke(width = r * 0.014f))
        textAt(digital, c.x, c.y, r * (if (digital.length > 5) 0.13f else 0.17f), skin.ink)
    }
}

/** A compass rose that turns with the heading under a fixed lubber mark; the heading reads in the middle. */
@Composable
internal fun CarCompass(skin: CarSkin, headingDeg: Float?, size: Dp, modifier: Modifier = Modifier) {
    // Unwrapped target so the rose takes the short way round across north.
    val unwrapped = remember { mutableFloatStateOf(headingDeg ?: 0f) }
    headingDeg?.let { target ->
        val current = unwrapped.floatValue
        val delta = ((target - current) % 360f + 540f) % 360f - 180f
        if (kotlin.math.abs(delta) > 0.5f) unwrapped.floatValue = current + delta
    }
    val heading by animateFloatAsState(unwrapped.floatValue, tween(450), label = "carCompass")
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        artRing(skin, c, r)
        rotate(-heading, c) {
            for (d in 0 until 360 step 5) {
                val major = d % 30 == 0
                drawLine(
                    color = if (d % 90 == 0) skin.arcEnd else skin.tick.copy(alpha = if (major) 0.9f else 0.35f),
                    start = polar(c, r * (if (major) 0.78f else 0.84f), d.toFloat()),
                    end = polar(c, r * 0.89f, d.toFloat()),
                    strokeWidth = r * (if (major) 0.022f else 0.01f), cap = StrokeCap.Round,
                )
            }
            listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f).forEach { (label, deg) ->
                val at = polar(c, r * 0.64f, deg)
                rotate(deg, at) { textAt(label, at.x, at.y, r * 0.15f, if (label == "N") skin.needle else skin.ink) }
            }
            // The rose's needle: the north half in the cover's accent, the south half dim.
            val north = Path().apply {
                val tip = polar(c, r * 0.50f, 0f)
                moveTo(tip.x, tip.y)
                lineTo(c.x - r * 0.07f, c.y); lineTo(c.x + r * 0.07f, c.y); close()
            }
            val south = Path().apply {
                val tip = polar(c, r * 0.50f, 180f)
                moveTo(tip.x, tip.y)
                lineTo(c.x - r * 0.07f, c.y); lineTo(c.x + r * 0.07f, c.y); close()
            }
            drawPath(north, skin.needle)
            drawPath(south, skin.dim.onDark(0.12f))
        }
        val lubber = Path().apply {
            moveTo(c.x, c.y - r * 0.93f)
            lineTo(c.x - r * 0.07f, c.y - r * 1.0f + r * 0.02f)
            lineTo(c.x + r * 0.07f, c.y - r * 1.0f + r * 0.02f); close()
        }
        drawPath(lubber, skin.arcEnd)
        drawCircle(skin.backdrop.last().copy(alpha = 0.92f), r * 0.26f, c)
        drawCircle(skin.arcStart.copy(alpha = 0.7f), r * 0.26f, c, style = Stroke(width = r * 0.014f))
        val label = headingDeg?.let { "${it.toInt()}°" } ?: "--"
        textAt(label, c.x, c.y - r * 0.05f, r * 0.13f, skin.ink)
        textAt(headingDeg?.let { cardinal(it) } ?: "", c.x, c.y + r * 0.12f, r * 0.09f, skin.arcStart, bold = false)
    }
}

/** Where the round clock and compass sit around the speed dial on a portrait screen. */
internal enum class ArtworkLayout { Row, TopCorners, BottomCorners, Rail, Medallion }

/** The album-coloured scenes: the dial skins' layout, coloured by the cover, with a round clock and compass. */
@Composable
internal fun ArtworkScene(ctx: CarSceneContext, layout: ArtworkLayout) {
    val skin = ctx.skin
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(skin.backdrop))) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(ctx.paddingValues)) {
            if (ctx.isLandscape) {
                val gauge = minOf(maxWidth * 0.21f, maxHeight * 0.42f)
                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1.15f).fillMaxSize().padding(vertical = 8.dp)) {
                        CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                    }
                    Column(
                        Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            CarAnalogClock(skin, ctx.clock, gauge)
                            CarCompass(skin, ctx.fix.headingDeg, gauge)
                        }
                        Spacer(Modifier.height(10.dp))
                        ctx.metadata()
                        ctx.progress()
                        ctx.controls()
                    }
                }
            } else {
                val w = maxWidth
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    when (layout) {
                        ArtworkLayout.TopCorners -> Box(Modifier.weight(1f).fillMaxWidth()) {
                            Box(Modifier.fillMaxSize().padding(top = w * 0.20f)) {
                                CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                            }
                            CarAnalogClock(skin, ctx.clock, w * 0.34f, Modifier.align(Alignment.TopStart))
                            CarCompass(skin, ctx.fix.headingDeg, w * 0.34f, Modifier.align(Alignment.TopEnd))
                        }
                        ArtworkLayout.BottomCorners -> Box(Modifier.weight(1f).fillMaxWidth()) {
                            Box(Modifier.fillMaxSize().padding(bottom = w * 0.16f)) {
                                CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                            }
                            CarAnalogClock(skin, ctx.clock, w * 0.34f, Modifier.align(Alignment.BottomStart))
                            CarCompass(skin, ctx.fix.headingDeg, w * 0.34f, Modifier.align(Alignment.BottomEnd))
                        }
                        ArtworkLayout.Rail -> Row(Modifier.weight(1f).fillMaxWidth()) {
                            Box(Modifier.weight(0.62f).fillMaxSize()) {
                                CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                            }
                            Column(Modifier.weight(0.38f).fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                                CarAnalogClock(skin, ctx.clock, w * 0.34f)
                                CarCompass(skin, ctx.fix.headingDeg, w * 0.34f)
                            }
                        }
                        ArtworkLayout.Medallion -> Box(Modifier.weight(1f).fillMaxWidth()) {
                            Box(Modifier.fillMaxSize().padding(w * 0.10f), contentAlignment = Alignment.Center) {
                                ctx.cover(Modifier.size(w * 0.72f).clip(CircleShape))
                            }
                            CarAnalogClock(skin, ctx.clock, w * 0.36f, Modifier.align(Alignment.BottomStart).padding(start = w * 0.02f))
                            CarCompass(skin, ctx.fix.headingDeg, w * 0.36f, Modifier.align(Alignment.BottomEnd).padding(end = w * 0.02f))
                        }
                        ArtworkLayout.Row -> {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                CarAnalogClock(skin, ctx.clock, w * 0.30f)
                                CarCompass(skin, ctx.fix.headingDeg, w * 0.30f)
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                            }
                        }
                    }
                    ctx.metadata()
                    ctx.progress()
                    ctx.controls()
                }
            }
        }
    }
}


