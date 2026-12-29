package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/** "Get better recommendations" popup for listeners without a YouTube Music sign-in. */
@Composable
fun YtLoginPrompt(onLogin: (dontShowAgain: Boolean) -> Unit, onDismiss: (dontShowAgain: Boolean) -> Unit) {
    var dontShow by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { onDismiss(dontShow) }) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 16.dp)) {
                Text("Get better recommendations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                Text(
                    "Log in to YouTube Music, or create a free account, to get personalized songs and queues.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().toggleable(dontShow, role = Role.Checkbox) { dontShow = it }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = dontShow, onCheckedChange = null)
                    Spacer(Modifier.width(18.dp))
                    Text("Don\u2019t show again", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(24.dp))
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                    Button(onClick = { onLogin(dontShow) }, shape = CircleShape) { Text("Take me to YT Music login") }
                    TextButton(onClick = { onDismiss(dontShow) }) { Text("OK, thanks") }
                }
            }
        }
    }
}
