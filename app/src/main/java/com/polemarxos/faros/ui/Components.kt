package com.polemarxos.faros.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.Feed
import com.polemarxos.faros.data.LocState

object Tone {
    val green = Color(0xFF2E7D32)
    val teal = Color(0xFF00796B)
    val amber = Color(0xFFB26A00)
    val red = Color(0xFFC62828)
    val grey = Color(0xFF6B7280)
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 2)
    }
}

/** The two buttons under every place: Phone and Navigation (Google Maps). */
@Composable
fun CallNavButtons(phone: String, onCall: () -> Unit, onNavigate: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val pad = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp)
        FilledTonalButton(onClick = onCall, enabled = phone.isNotBlank(), modifier = Modifier.weight(1f), contentPadding = pad) {
            Icon(Icons.Default.Call, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.phone), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(onClick = onNavigate, modifier = Modifier.weight(1f), contentPadding = pad) {
            Icon(Icons.Default.Directions, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.navigate), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PlaceCard(content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) { Column(Modifier.padding(14.dp)) { content() } }
}

@Composable
fun Notice(icon: ImageVector, text: String, button: String? = null, onClick: () -> Unit = {}) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                if (button != null) TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) { Text(button) }
            }
        }
    }
}

@Composable
fun LocationNotice(state: LocState, onAsk: () -> Unit) {
    when (state) {
        LocState.NO_PERMISSION -> Notice(Icons.Default.LocationOff, stringResource(R.string.loc_needed), stringResource(R.string.allow), onAsk)
        LocState.UNAVAILABLE -> Notice(Icons.Default.LocationOff, stringResource(R.string.loc_unavailable), stringResource(R.string.retry), onAsk)
        else -> {}
    }
}

@Composable
fun <T> FeedStatus(feed: Feed<T>, onRetry: () -> Unit) {
    if (feed.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (feed.error) Notice(Icons.Default.CloudOff, stringResource(R.string.load_failed), stringResource(R.string.retry), onRetry)
}

@Composable
fun Empty(text: String) {
    Text(
        text, Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun Source(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(8.dp), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
