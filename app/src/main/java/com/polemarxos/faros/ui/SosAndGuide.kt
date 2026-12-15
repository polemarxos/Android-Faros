package com.polemarxos.faros.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.faros.R
import com.polemarxos.faros.data.Settings

/** Greek emergency numbers. 112 works from any phone, even without a SIM. */
val EMERGENCY = listOf(
    "112" to R.string.n112,
    "166" to R.string.n166,
    "199" to R.string.n199,
    "100" to R.string.n100,
    "108" to R.string.n108,
    "2107793777" to R.string.npoison,
)

@Composable
fun EmergencyNumbers(actions: Actions) {
    Column {
        EMERGENCY.forEach { (num, label) ->
            Row(
                Modifier.fillMaxWidth().clickable { actions.call(num) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (num.length > 4) "210 779 3777" else num, Modifier.width(110.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFFC62828),
                )
                Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.Default.Call, stringResource(R.string.phone), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun SosDialog(actions: Actions, settings: Settings, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.sos_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Button(
                    onClick = { actions.call("112"); onClose() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Call, null); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.call_112), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.size(8.dp))
                EmergencyNumbers(actions)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Button(onClick = { actions.imOk(); onClose() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Favorite, null); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.im_ok_send))
                }
                if (settings.contacts.isEmpty()) Text(
                    stringResource(R.string.no_contacts), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}

private data class GuideTopic(val title: Int, val body: Int)

private val TOPICS = listOf(
    GuideTopic(R.string.g_quake, R.array.g_quake),
    GuideTopic(R.string.g_fire, R.array.g_fire),
    GuideTopic(R.string.g_flood, R.array.g_flood),
    GuideTopic(R.string.g_snow, R.array.g_snow),
    GuideTopic(R.string.g_heat, R.array.g_heat),
)

object Kit {
    fun load(context: Context): Set<Int> =
        context.getSharedPreferences("kit", Context.MODE_PRIVATE).getStringSet("done", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()

    fun save(context: Context, done: Set<Int>) =
        context.getSharedPreferences("kit", Context.MODE_PRIVATE).edit().putStringSet("done", done.map { it.toString() }.toSet()).apply()
}

@Composable
fun GuideScreen(startOpen: Int = -1) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(startOpen) }
    var done by remember { mutableStateOf(Kit.load(context)) }
    val kit = stringArrayResource(R.array.g_kit)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TOPICS.forEachIndexed { i, t ->
            item {
                PlaceCard {
                    Row(Modifier.fillMaxWidth().clickable { open = if (open == i) -1 else i }, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(t.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Icon(if (open == i) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    if (open == i) stringArrayResource(t.body).forEach { line ->
                        Row(Modifier.padding(top = 6.dp)) {
                            Text("•", Modifier.width(16.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text(line, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.g_kit), Modifier.padding(start = 4.dp)) }
        item {
            Text(
                stringResource(R.string.g_kit_done, done.count { it < kit.size }, kit.size), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(kit.indices.toList()) { i ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    done = if (i in done) done - i else done + i
                    Kit.save(context, done)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(i in done, { on -> done = if (on) done + i else done - i; Kit.save(context, done) })
                Text(kit[i], style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { Source(stringResource(R.string.source_guide)) }
    }
}
