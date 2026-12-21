package com.polemarxos.faros.beach

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.ATHENS
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object BeachTexts {
    fun isGreek(c: Context) = c.resources.configuration.locales[0].language == "el"

    /** Beaufort colours: green calm, yellow-green 3, amber 4, orange 5, red 6–7, purple 8+. */
    fun bfColor(bf: Int): Color = when {
        bf <= 2 -> Color(0xFF1E9E5A)
        bf == 3 -> Color(0xFF7CB342)
        bf == 4 -> Color(0xFFE9A800)
        bf == 5 -> Color(0xFFF57C00)
        bf <= 7 -> Color(0xFFD84315)
        else -> Color(0xFF8E24AA)
    }

    fun time(t: Long): String = Instant.ofEpochMilli(t).atZone(ATHENS).format(DateTimeFormatter.ofPattern("HH:mm"))

    fun dayTime(t: Long, greek: Boolean): String = Instant.ofEpochMilli(t).atZone(ATHENS)
        .format(DateTimeFormatter.ofPattern("EEE HH:mm", if (greek) Locale.forLanguageTag("el") else Locale.ENGLISH))

    fun deg(v: Double) = "${v.roundToInt()}°"
    fun waves(v: Double) = String.format(Locale.ROOT, "%.1f m", v)

    fun skyIcon(s: Sky): ImageVector = when (s) {
        Sky.CLEAR -> Icons.Filled.WbSunny
        Sky.PARTLY -> Icons.Filled.WbCloudy
        Sky.CLOUDY, Sky.FOG -> Icons.Filled.Cloud
        Sky.RAIN -> Icons.Filled.WaterDrop
        Sky.SNOW -> Icons.Outlined.AcUnit
        Sky.STORM -> Icons.Filled.Thunderstorm
    }

    fun skyText(s: Sky) = when (s) {
        Sky.CLEAR -> R.string.bch_sky_clear
        Sky.PARTLY -> R.string.bch_sky_partly
        Sky.CLOUDY -> R.string.bch_sky_cloudy
        Sky.FOG -> R.string.bch_sky_fog
        Sky.RAIN -> R.string.bch_sky_rain
        Sky.SNOW -> R.string.bch_sky_snow
        Sky.STORM -> R.string.bch_sky_storm
    }

    fun reason(r: Reason) = when (r) {
        Reason.CALM -> R.string.bch_r_calm
        Reason.LIGHT_WIND -> R.string.bch_r_light
        Reason.WINDY -> R.string.bch_r_windy
        Reason.GUSTS -> R.string.bch_r_gusts
        Reason.SMALL_WAVES -> R.string.bch_r_small_waves
        Reason.BIG_WAVES -> R.string.bch_r_big_waves
        Reason.NEAR -> R.string.bch_r_near
        Reason.FAR -> R.string.bch_r_far
        Reason.WARM_SEA -> R.string.bch_r_warm_sea
        Reason.COLD -> R.string.bch_r_cold
        Reason.SUNNY -> R.string.bch_r_sunny
        Reason.RAIN -> R.string.bch_r_rain
        Reason.STORM -> R.string.bch_r_storm
        Reason.OFFSHORE -> R.string.bch_r_offshore
        Reason.ONSHORE -> R.string.bch_r_onshore
    }

    fun good(r: Reason) = r in setOf(Reason.OFFSHORE, Reason.CALM, Reason.LIGHT_WIND, Reason.SMALL_WAVES, Reason.NEAR, Reason.WARM_SEA, Reason.SUNNY)
}

/** Round badge with the Beaufort number. */
@Composable
fun BfBadge(bf: Int?, size: Dp = 44.dp) {
    val c = bf?.let { BeachTexts.bfColor(it) } ?: MaterialTheme.colorScheme.outline
    Box(Modifier.size(size).clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(bf?.toString() ?: "–", color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.44f).sp)
            if (size >= 40.dp) Text("Bf", color = Color.White.copy(alpha = 0.9f), fontSize = (size.value * 0.22f).sp, lineHeight = (size.value * 0.24f).sp)
        }
    }
}

/** Arrow that points where the wind blows to (meteorological direction + 180°). */
@Composable
fun WindArrow(dir: Int, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 18.dp) {
    Icon(Icons.Outlined.Navigation, null, Modifier.size(size).rotate(dir + 180f), tint = tint)
}

/** "ΒΔ 4 Bf (Μαΐστρος) · ριπές 6 Bf". */
@Composable
fun windLine(h: BeachHour): String {
    val greek = BeachTexts.isGreek(LocalContext.current)
    val dir = Compass.short(h.dir, greek) + if (greek) " (${Compass.windName(h.dir)})" else ""
    val base = "$dir · ${Beaufort.name(h.bf, greek)}"
    return if (h.gustBf > h.bf + 1) base + " · " + stringResource(R.string.bch_gusts, h.gustBf) else base
}

@Composable
fun Stat(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReasonChips(reasons: List<Reason>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        reasons.forEach { r ->
            val good = BeachTexts.good(r)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (good) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = if (good) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
            ) { Text(stringResource(BeachTexts.reason(r)), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** Small "hour → Bf" column used in the hourly strip. */
@Composable
fun HourCell(h: BeachHour, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(BeachTexts.skyIcon(Sky.of(h.code)), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
        BfBadge(h.bf, 30.dp)
        WindArrow(h.dir, size = 14.dp)
        Text(BeachTexts.deg(h.temp), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        h.wave?.let { Text(BeachTexts.waves(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary) }
    }
}

val WavesIcon get() = Icons.Outlined.Waves
val BackIcon get() = Icons.AutoMirrored.Filled.ArrowBack

/** Stats that wrap onto a second line on narrow screens or with big text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatGrid(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

/** The heart (chosen by the user): red and filled when the beach is a favourite. */
@Composable
fun FavoriteButton(id: String, favorites: Set<String>) {
    val on = id in favorites
    androidx.compose.material3.IconButton(onClick = { BeachPrefs.toggleFavorite(id) }) {
        Icon(
            if (on) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            stringResource(if (on) R.string.bch_fav_remove else R.string.bch_fav_add),
            tint = if (on) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
