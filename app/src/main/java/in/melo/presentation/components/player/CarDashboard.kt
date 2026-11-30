package `in`.melo.presentation.components.player

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.SettingsStore
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Palette and dial style of one car dashboard skin. */
internal class CarSkin(
    val backdrop: List<Color>,
    val ink: Color,
    val dim: Color,
    val arcStart: Color,
    val arcEnd: Color,
    val tick: Color,
    val needle: Color,
    val redline: Color? = null,
    val numbers: Boolean = true,
    val bezel: Boolean = false,
    val glow: Boolean = false,
    val segmented: Boolean = false,
    val accents: List<Color> = emptyList(),
)

internal fun carSkin(key: String): CarSkin = when (key) {
    // Sport tachometer: white dial marks, a redline zone and a red needle.
    AppSettings.CAR_THEME_REDLINE -> CarSkin(
        backdrop = listOf(Color(0xFF101014), Color(0xFF050507)),
        ink = Color(0xFFF5F5F7), dim = Color(0xFF6E6E78),
        arcStart = Color(0xFF8E8E99), arcEnd = Color(0xFFFF3B30),
        tick = Color(0xFFD7D7DE), needle = Color(0xFFFF3B30), redline = Color(0xFFFF3B30),
    )
    // Neon night: a glowing cyan-to-magenta arc on deep blue.
    AppSettings.CAR_THEME_NEON -> CarSkin(
        backdrop = listOf(Color(0xFF0B1026), Color(0xFF05061A)),
        ink = Color(0xFFEAF6FF), dim = Color(0xFF4C5688),
        arcStart = Color(0xFF00E5FF), arcEnd = Color(0xFFFF4FD8),
        tick = Color(0xFF39406E), needle = Color(0xFF00E5FF),
        numbers = false, glow = true,
    )
    // Chrome classic: a metal bezel and an amber needle on a light-marked dark dial.
    AppSettings.CAR_THEME_CHROME -> CarSkin(
        backdrop = listOf(Color(0xFF1C1E22), Color(0xFF101114)),
        ink = Color(0xFFEDEDEF), dim = Color(0xFF7A7D84),
        arcStart = Color(0xFF9DA2AB), arcEnd = Color(0xFF9DA2AB),
        tick = Color(0xFFC9CCD4), needle = Color(0xFFFFB340),
        bezel = true,
    )
    // Amber retro: a single warm hue, thin marks, minimal chrome.
    AppSettings.CAR_THEME_AMBER -> CarSkin(
        backdrop = listOf(Color(0xFF171208), Color(0xFF0B0803)),
        ink = Color(0xFFFFD9A0), dim = Color(0xFF6E5A38),
        arcStart = Color(0xFF7A5C22), arcEnd = Color(0xFFFFB340),
        tick = Color(0xFFB98A44), needle = Color(0xFFFFB340),
        numbers = false,
    )
    // Emerald HUD: segmented blocks lighting up green toward teal.
    AppSettings.CAR_THEME_EMERALD -> CarSkin(
        backdrop = listOf(Color(0xFF071812), Color(0xFF030D09)),
        ink = Color(0xFFDFF7EC), dim = Color(0xFF3E6154),
        arcStart = Color(0xFF34D17B), arcEnd = Color(0xFF1BE3CF),
        tick = Color(0xFF1E3A2E), needle = Color(0xFFA7F3D0),
        numbers = false, segmented = true,
    )
    // Aurora Flow: northern-light ribbons breathing behind the cover.
    AppSettings.CAR_THEME_AURORA -> CarSkin(
        backdrop = listOf(Color(0xFF070B1E), Color(0xFF03040C)),
        ink = Color(0xFFE8F1FF), dim = Color(0xFF4C5A8A),
        arcStart = Color(0xFF3EE6C4), arcEnd = Color(0xFFF472B6),
        tick = Color(0xFF3E4C7E), needle = Color(0xFF3EE6C4),
        accents = listOf(Color(0xFF3EE6C4), Color(0xFF8B5CF6), Color(0xFFF472B6), Color(0xFF38BDF8)),
    )
    // Spectrum Wall: a classic green-to-red analyzer wall.
    AppSettings.CAR_THEME_BARS -> CarSkin(
        backdrop = listOf(Color(0xFF0A0A0C), Color(0xFF000000)),
        ink = Color(0xFFF5F5F7), dim = Color(0xFF3A3A44),
        arcStart = Color(0xFF22C55E), arcEnd = Color(0xFFEF4444),
        tick = Color(0xFF3A3A44), needle = Color(0xFFEF4444),
        accents = listOf(Color(0xFF22C55E), Color(0xFFEAB308), Color(0xFFEF4444)),
    )
    // Vinyl Deck: a turntable in warm brass and oxblood.
    AppSettings.CAR_THEME_VINYL -> CarSkin(
        backdrop = listOf(Color(0xFF1B1410), Color(0xFF0C0906)),
        ink = Color(0xFFF2E3C6), dim = Color(0xFF6E5F49),
        arcStart = Color(0xFF8C6A2F), arcEnd = Color(0xFFD4AF37),
        tick = Color(0xFF8A7554), needle = Color(0xFFD4AF37),
        accents = listOf(Color(0xFFD4AF37), Color(0xFF8C1D18), Color(0xFF14100C)),
    )
    // Orbit: three cold plasma rings turning around the cover.
    AppSettings.CAR_THEME_ORBIT -> CarSkin(
        backdrop = listOf(Color(0xFF060A14), Color(0xFF020409)),
        ink = Color(0xFFE6F1FF), dim = Color(0xFF3C4C68),
        arcStart = Color(0xFF38BDF8), arcEnd = Color(0xFF818CF8),
        tick = Color(0xFF2E3C5C), needle = Color(0xFFE0F2FE),
        accents = listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFFE0F2FE)),
    )
    // Night Drive: a lit road rushing under a HUD.
    else -> CarSkin(
        backdrop = listOf(Color(0xFF0B0F1A), Color(0xFF05070D)),
        ink = Color(0xFFEAF2FF), dim = Color(0xFF46536B),
        arcStart = Color(0xFF67E8F9), arcEnd = Color(0xFFF59E0B),
        tick = Color(0xFF2E3A52), needle = Color(0xFFF59E0B),
        accents = listOf(Color(0xFF67E8F9), Color(0xFFF59E0B), Color(0xFF141A2E)),
    )
}

/** What the dashboard shows for motion: GPS speed, and GPS course with a compass fallback. */
internal class CarFix(
    val speedKmh: Float? = null,
    val headingDeg: Float? = null,
    val hasFix: Boolean = false,
)

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun rememberCarFix(): CarFix {
    val context = LocalContext.current.applicationContext
    val store = remember { SettingsStore.get(context) }
    val asked = remember { store.settings.value.carLocationAsked }
    var permitted by remember { mutableStateOf(hasLocationPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = hasLocationPermission(context)
    }
    LaunchedEffect(Unit) {
        if (!permitted && !asked) {
            store.update { it.copy(carLocationAsked = true) }
            launcher.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    var speedKmh by remember { mutableFloatStateOf(-1f) }
    var gpsHeading by remember { mutableFloatStateOf(-1f) }
    var compassHeading by remember { mutableFloatStateOf(-1f) }
    var hasFix by remember { mutableStateOf(false) }

    @SuppressLint("MissingPermission")
    DisposableEffect(permitted) {
        val locations = context.getSystemService(LocationManager::class.java)
        var listener: LocationListener? = null
        if (permitted && locations != null) {
            listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    hasFix = true
                    speedKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
                    if (location.hasBearing() && location.speed > 0.8f) gpsHeading = location.bearing
                }

                // Abstract before Android 11: a head unit calls them when GPS turns off or on.
                override fun onProviderDisabled(provider: String) {}
                override fun onProviderEnabled(provider: String) {}
                @Deprecated("Called only before Android 10")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            }
            runCatching { locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, listener) }
            runCatching { locations.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, listener) }
        }
        onDispose { listener?.let { runCatching { locations?.removeUpdates(it) } } }
    }

    DisposableEffect(Unit) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val rotation = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        var sensorListener: SensorEventListener? = null
        if (rotation != null) {
            val matrix = FloatArray(9)
            val orientation = FloatArray(3)
            sensorListener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    SensorManager.getOrientation(matrix, orientation)
                    compassHeading = (Math.toDegrees(orientation[0].toDouble()).toFloat() + 360f) % 360f
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensors.registerListener(sensorListener, rotation, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { sensorListener?.let { sensors?.unregisterListener(it) } }
    }

    return CarFix(
        speedKmh = speedKmh.takeIf { it >= 0f },
        headingDeg = gpsHeading.takeIf { it >= 0f } ?: compassHeading.takeIf { it >= 0f },
        hasFix = hasFix,
    )
}

/** System clock in the device's own 12/24-hour format, ticking once a second. */
@Composable
internal fun rememberClock(): String {
    val context = LocalContext.current
    val time by produceState(initialValue = "", context) {
        val format = android.text.format.DateFormat.getTimeFormat(context)
        while (true) { value = format.format(Date()); delay(1000) }
    }
    return time
}

internal fun cardinal(deg: Float): String =
    arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg + 22.5f) / 45f).toInt() % 8)]

private const val GAUGE_START = 135f
private const val GAUGE_SWEEP = 270f
private const val GAUGE_MAX_KMH = 240f

private fun DrawScope.gaugeTicks(skin: CarSkin, center: Offset, radius: Float) {
    for (v in 0..240 step 20) {
        val angle = Math.toRadians((GAUGE_START + GAUGE_SWEEP * v / GAUGE_MAX_KMH).toDouble())
        val major = v % 40 == 0
        val outer = radius * 0.90f
        val inner = radius * (if (major) 0.80f else 0.845f)
        val inRedline = skin.redline != null && v >= 200
        drawLine(
            color = if (inRedline) skin.redline else skin.tick.copy(alpha = if (major) 0.95f else 0.55f),
            start = Offset(center.x + inner * cos(angle).toFloat(), center.y + inner * sin(angle).toFloat()),
            end = Offset(center.x + outer * cos(angle).toFloat(), center.y + outer * sin(angle).toFloat()),
            strokeWidth = if (major) radius * 0.018f else radius * 0.009f,
            cap = StrokeCap.Round,
        )
    }
}

/** Speed numbers, drawn over the cover so the enlarged art never hides them. */
private fun DrawScope.gaugeNumbers(skin: CarSkin, center: Offset, radius: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD; textSize = radius * 0.085f
        setShadowLayer(radius * 0.03f, 0f, 0f, android.graphics.Color.BLACK)
    }
    for (v in 0..240 step 40) {
        val angle = Math.toRadians((GAUGE_START + GAUGE_SWEEP * v / GAUGE_MAX_KMH).toDouble())
        val inRedline = skin.redline != null && v >= 200
        val textR = radius * 0.68f
        drawContext.canvas.nativeCanvas.drawText(
            v.toString(),
            center.x + textR * cos(angle).toFloat(),
            center.y + textR * sin(angle).toFloat() + paint.textSize * 0.36f,
            paint.apply { color = (if (inRedline) skin.redline else skin.tick).toArgb() },
        )
    }
}

/** A circular spectrum around the dial: radial bars that dance inward with the music. */
private fun DrawScope.gaugeReactiveRing(skin: CarSkin, center: Offset, radius: Float, bands: FloatArray) {
    if (bands.isEmpty()) return
    val segs = 56
    for (i in 0 until segs) {
        val lvl = bands[(i * AUDIO_BANDS / segs).coerceAtMost(AUDIO_BANDS - 1)]
        val angle = Math.toRadians(i * 360.0 / segs - 90.0)
        val edge = radius * 0.965f
        val len = radius * (0.012f + lvl * 0.105f)
        drawLine(
            color = androidx.compose.ui.graphics.lerp(skin.arcStart, skin.arcEnd, i.toFloat() / (segs - 1))
                .copy(alpha = 0.22f + lvl * 0.78f),
            start = Offset(center.x + edge * cos(angle).toFloat(), center.y + edge * sin(angle).toFloat()),
            end = Offset(center.x + (edge - len) * cos(angle).toFloat(), center.y + (edge - len) * sin(angle).toFloat()),
            strokeWidth = radius * 0.015f, cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.gaugeArc(skin: CarSkin, center: Offset, radius: Float, fraction: Float) {
    val arcRadius = radius * 0.935f
    val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
    val arcSize = androidx.compose.ui.geometry.Size(arcRadius * 2, arcRadius * 2)
    val width = radius * 0.045f
    drawArc(skin.dim.copy(alpha = 0.35f), GAUGE_START, GAUGE_SWEEP, false, topLeft, arcSize,
        style = Stroke(width = width, cap = StrokeCap.Round))
    if (fraction <= 0f) return
    // A sweep gradient starts at 3 o'clock: turn the canvas so its zero meets the dial's start.
    rotate(GAUGE_START, center) {
        if (skin.glow) drawArc(
            Brush.sweepGradient(listOf(skin.arcStart, skin.arcEnd), center),
            0f, GAUGE_SWEEP * fraction, false, topLeft, arcSize,
            style = Stroke(width = width * 3.2f, cap = StrokeCap.Round), alpha = 0.30f,
        )
        drawArc(
            Brush.sweepGradient(listOf(skin.arcStart, skin.arcEnd), center),
            0f, GAUGE_SWEEP * fraction, false, topLeft, arcSize,
            style = Stroke(width = width, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.gaugeSegments(skin: CarSkin, center: Offset, radius: Float, fraction: Float) {
    val segRadius = radius * 0.87f
    val topLeft = Offset(center.x - segRadius, center.y - segRadius)
    val arcSize = androidx.compose.ui.geometry.Size(segRadius * 2, segRadius * 2)
    val count = 40
    val lit = (count * fraction).toInt()
    for (i in 0 until count) {
        val start = GAUGE_START + i * (GAUGE_SWEEP / count) + 1.4f
        val sweep = GAUGE_SWEEP / count - 2.8f
        val t = i.toFloat() / (count - 1)
        val on = i < lit
        drawArc(
            color = if (on) androidx.compose.ui.graphics.lerp(skin.arcStart, skin.arcEnd, t)
                else skin.dim.copy(alpha = 0.28f),
            startAngle = start, sweepAngle = sweep, useCenter = false, topLeft = topLeft, size = arcSize,
            style = Stroke(width = radius * 0.055f, cap = StrokeCap.Butt),
        )
    }
}

private fun DrawScope.gaugeNeedle(skin: CarSkin, center: Offset, radius: Float, fraction: Float) {
    val angle = Math.toRadians((GAUGE_START + GAUGE_SWEEP * fraction).toDouble())
    val tip = radius * 0.86f
    drawLine(
        color = skin.needle,
        start = center,
        end = Offset(center.x + tip * cos(angle).toFloat(), center.y + tip * sin(angle).toFloat()),
        strokeWidth = radius * 0.02f, cap = StrokeCap.Round,
    )
    drawCircle(skin.needle, radius * 0.045f, center)
    drawCircle(skin.backdrop.last(), radius * 0.022f, center)
}

private fun DrawScope.gaugeBezel(skin: CarSkin, center: Offset, radius: Float) {
    drawCircle(skin.tick.copy(alpha = 0.9f), radius * 0.985f, center,
        style = Stroke(width = radius * 0.03f))
    drawCircle(skin.tick.copy(alpha = 0.28f), radius * 0.955f, center,
        style = Stroke(width = radius * 0.012f))
}

/** Dial around the cover: track arc, ticks, the speed sweep and the needle. */
@Composable
internal fun CarDial(
    skin: CarSkin,
    speedKmh: Float?,
    energy: State<Float>,
    bands: State<FloatArray>,
    cover: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dial = min(maxWidth, maxHeight)
        val fraction = ((speedKmh ?: 0f) / GAUGE_MAX_KMH).coerceIn(0f, 1f)
        Canvas(Modifier.size(dial).align(Alignment.Center)) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2
            val e = energy.value
            if (skin.bezel) gaugeBezel(skin, c, r)
            if (skin.segmented) gaugeSegments(skin, c, r, fraction)
            else {
                gaugeArc(skin, c, r, fraction)
                gaugeTicks(skin, c, r)
            }
            // The rim is the meter: a ring of bars dancing inward with the audio spectrum.
            gaugeReactiveRing(skin, c, r, bands.value)
            if (e > 0.01f) {
                drawCircle(
                    skin.arcEnd.copy(alpha = e * 0.35f), radius = r * 0.93f, center = c,
                    style = Stroke(width = r * (0.02f + e * 0.08f)),
                )
                if (!skin.segmented && fraction > 0f) {
                    val arcRadius = r * 0.935f
                    val topLeft = Offset(c.x - arcRadius, c.y - arcRadius)
                    val arcSize = androidx.compose.ui.geometry.Size(arcRadius * 2, arcRadius * 2)
                    rotate(GAUGE_START, c) {
                        drawArc(
                            Brush.sweepGradient(listOf(skin.arcStart, skin.arcEnd), c),
                            0f, GAUGE_SWEEP * fraction, false, topLeft, arcSize,
                            style = Stroke(width = r * 0.045f * 2.6f, cap = StrokeCap.Round),
                            alpha = e * 0.35f,
                        )
                    }
                }
            }
        }
        cover(
            Modifier
                .size(dial * 0.78f)
                .align(Alignment.Center)
                .clip(CircleShape)
        )
        // Numbers and the needle ride over the cover, like a real dial's over its medallion.
        Canvas(Modifier.size(dial).align(Alignment.Center)) {
            val r = size.minDimension / 2
            val c = Offset(size.width / 2, size.height / 2)
            val e = energy.value
            if (skin.numbers && !skin.segmented) gaugeNumbers(skin, c, r)
            gaugeNeedle(skin, c, r, fraction)
            if (e > 0.01f) {
                val angle = Math.toRadians((GAUGE_START + GAUGE_SWEEP * fraction).toDouble())
                drawCircle(
                    skin.needle.copy(alpha = 0.30f + e * 0.5f), radius = r * (0.03f + e * 0.035f),
                    center = Offset(c.x + r * 0.86f * cos(angle).toFloat(), c.y + r * 0.86f * sin(angle).toFloat()),
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = dial * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = speedKmh?.let { "%d".format(it.toInt()) } ?: "--",
                color = skin.ink,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (dial.toPx() * 0.075f).toSp() },
                fontWeight = FontWeight.Bold,
            )
            Text(text = "km/h", color = skin.dim, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun CarStatusChip(skin: CarSkin, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(skin.ink.copy(alpha = 0.08f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = skin.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Everything a scene draws with: data feeds plus the shared player sections. */
internal class CarSceneContext(
    val skin: CarSkin,
    val fix: CarFix,
    val clock: String,
    val headingLabel: String,
    val levels: AudioLevels,
    val isPlaying: () -> Boolean,
    val isLandscape: Boolean,
    val paddingValues: PaddingValues,
    val cover: @Composable (Modifier) -> Unit,
    val metadata: @Composable () -> Unit,
    val progress: @Composable () -> Unit,
    val controls: @Composable () -> Unit,
)

/**
 * The car screen: the album cover sits inside a speedometer dial, with the time and the heading
 * beside it; the regular metadata, progress and transport stay below.
 */
@Composable
internal fun CarDashboard(
    themeKey: String,
    isLandscape: Boolean,
    isPlaying: () -> Boolean,
    paddingValues: PaddingValues,
    cover: @Composable (Modifier) -> Unit,
    metadata: @Composable () -> Unit,
    progress: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    val artScheme = LocalPlayerArtScheme.current ?: MaterialTheme.colorScheme
    val fixedSkin = remember(themeKey) { carSkin(themeKey) }
    val skin = if (themeKey in AppSettings.CAR_THEME_ARTWORK_KEYS) artworkSkin(artScheme) else fixedSkin
    val fix = rememberCarFix()
    val clock = rememberClock()
    val levels = rememberAudioLevels(isPlaying)
    val headingLabel = fix.headingDeg?.let { "%d°  %s".format(it.toInt(), cardinal(it)) } ?: "--"
    val ctx = CarSceneContext(
        skin, fix, clock, headingLabel, levels, isPlaying, isLandscape, paddingValues,
        cover, metadata, progress, controls,
    )

    when (themeKey) {
        AppSettings.CAR_THEME_AURORA -> AuroraScene(ctx)
        AppSettings.CAR_THEME_BARS -> SpectrumScene(ctx)
        AppSettings.CAR_THEME_VINYL -> VinylScene(ctx)
        AppSettings.CAR_THEME_ORBIT -> OrbitScene(ctx)
        AppSettings.CAR_THEME_DRIVE -> DriveScene(ctx)
        AppSettings.CAR_THEME_ARTWORK -> ArtworkScene(ctx, ArtworkLayout.Row)
        AppSettings.CAR_THEME_ARTWORK_CORNERS -> ArtworkScene(ctx, ArtworkLayout.TopCorners)
        AppSettings.CAR_THEME_ARTWORK_CLUSTER -> ArtworkScene(ctx, ArtworkLayout.BottomCorners)
        AppSettings.CAR_THEME_ARTWORK_COCKPIT -> ArtworkScene(ctx, ArtworkLayout.Rail)
        AppSettings.CAR_THEME_ARTWORK_MEDALLION -> ArtworkScene(ctx, ArtworkLayout.Medallion)
        else -> DialScene(ctx)
    }
}

/** The five dial skins: album art inside the speedometer, chips on top. */
@Composable
private fun DialScene(ctx: CarSceneContext) {
    val skin = ctx.skin
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(skin.backdrop))
    ) {
        if (ctx.isLandscape) {
            Row(
                Modifier.fillMaxSize().padding(ctx.paddingValues).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1.15f).fillMaxSize().padding(vertical = 8.dp)) {
                    CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CarStatusChip(skin, ctx.clock)
                        CarStatusChip(skin, ctx.headingLabel)
                    }
                    Spacer(Modifier.height(10.dp))
                    ctx.metadata()
                    ctx.progress()
                    ctx.controls()
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(ctx.paddingValues).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    CarStatusChip(skin, ctx.clock)
                    Spacer(Modifier.weight(1f))
                    CarStatusChip(skin, ctx.headingLabel)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    CarDial(skin, ctx.fix.speedKmh, ctx.levels.energy, ctx.levels.bands, ctx.cover)
                }
                ctx.metadata()
                ctx.progress()
                ctx.controls()
            }
        }
    }
}
