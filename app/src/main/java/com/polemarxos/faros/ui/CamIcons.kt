package com.polemarxos.faros.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.data.LiveCam

/** Camera providers, each with its own icon and colour in the list and on the map (chosen by the user: Υ2, W1, S1). */
enum class CamKind(val color: Int, val icon: ImageVector) {
    YOUTUBE(0xFFD32F2F.toInt(), Icons.Default.PlayArrow),
    WINDY(0xFF1E88E5.toInt(), Icons.Default.PhotoCamera),
    MOUNTAIN(0xFF00897B.toInt(), Icons.Default.Landscape),
}

val LiveCam.kind get() = if (youtube != null) CamKind.YOUTUBE else CamKind.MOUNTAIN

private const val OFF = 0xFF8A8A80.toInt()

/** The provider's icon: white glyph on its colour, grey when the stream is off air. */
@Composable
fun CamBadge(kind: CamKind, on: Boolean = true, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).background(if (on) Color(kind.color) else MaterialTheme.colorScheme.surfaceVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(kind.icon, null, Modifier.size(size * 0.55f), tint = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The same icon for the map: circle with a white edge and the glyph drawn in white. */
fun camDot(context: Context, kind: CamKind, on: Boolean = true, sizeDp: Float = 24f): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val s = (sizeDp * d).toInt().coerceAtLeast(12)
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val fill = if (on) kind.color else OFF
    p.color = android.graphics.Color.WHITE; c.drawCircle(s / 2f, s / 2f, s / 2f, p)
    p.color = fill; c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * d, p)
    p.color = android.graphics.Color.WHITE
    val u = s / 24f   // drawing units on a 24 x 24 grid
    when (kind) {
        CamKind.YOUTUBE -> c.drawPath(Path().apply { moveTo(9.5f * u, 7f * u); lineTo(17.5f * u, 12f * u); lineTo(9.5f * u, 17f * u); close() }, p)
        CamKind.WINDY -> {
            c.drawRoundRect(RectF(6f * u, 9f * u, 18f * u, 17f * u), 1.5f * u, 1.5f * u, p)
            c.drawRect(9.5f * u, 7.5f * u, 14.5f * u, 9.5f * u, p)
            p.color = fill; c.drawCircle(12f * u, 13f * u, 2.6f * u, p)
        }
        CamKind.MOUNTAIN -> {
            c.drawPath(Path().apply { moveTo(5f * u, 17f * u); lineTo(10.5f * u, 8f * u); lineTo(16f * u, 17f * u); close() }, p)
            c.drawPath(Path().apply { moveTo(12.5f * u, 17f * u); lineTo(15.5f * u, 11.5f * u); lineTo(19f * u, 17f * u); close() }, p)
        }
    }
    return BitmapDrawable(context.resources, bmp)
}
