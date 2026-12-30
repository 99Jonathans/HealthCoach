package com.example.healthcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R

/**
 * Process-scoped unlock state. It survives rotation (same process) but is reset when Android starts a new
 * process, so a restored activity can never skip the lock after the app was killed in the background.
 */
internal object AppLockSession {
    @Volatile var unlocked: Boolean = false
    /** Counts system UI started by this activity (pickers, Health Connect, share sheet, settings). */
    @Volatile var externalUiDepth: Int = 0
    /** True after returning from such system UI until the app is in the foreground again. */
    @Volatile var skipLockOnce: Boolean = false
    /** Time the last system UI launch succeeded (stale flags from earlier launches are ignored). */
    @Volatile var lastExternalAtMs: Long = 0L
    /** Time the app was left for system UI, used to lock after a long absence on return. */
    @Volatile var externalSinceMs: Long = 0L
    /** True while the system credential screen for the app lock is open. */
    @Volatile var credentialPrompt: Boolean = false
}

/** Full-screen cover shown instead of the app content while the optional app lock is waiting for the device credential. */
@Composable
fun AppLockScreen(onUnlock: () -> Unit) {
    Box(Modifier.fillMaxSize().background(AppGradient), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(64.dp).background(Green.copy(alpha = 0.14f), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Lock, null, tint = Green, modifier = Modifier.size(30.dp))
            }
            Text(stringResource(R.string.app_lock_unlock_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(stringResource(R.string.app_lock_unlock_text), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            Button(onClick = onUnlock, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.app_lock_unlock_button))
            }
        }
    }
}
