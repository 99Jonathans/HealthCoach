package com.example.healthcoach.ui

import android.app.KeyguardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.data.DIET_TYPES
import com.example.healthcoach.data.DietProfile
import com.example.healthcoach.data.DietProfileStore

/** Localized label of a diet type id. */
@Composable
private fun dietTypeName(id: String): String = stringResource(
    when (id) {
        "vegetarian" -> R.string.set_diet_vegetarian
        "vegan" -> R.string.set_diet_vegan
        "pescatarian" -> R.string.set_diet_pescatarian
        "low_carb" -> R.string.set_diet_low_carb
        "keto" -> R.string.set_diet_keto
        "dairy_free" -> R.string.set_diet_dairy_free
        "gluten_free" -> R.string.set_diet_gluten_free
        "halal" -> R.string.set_diet_halal
        "kosher" -> R.string.set_diet_kosher
        else -> R.string.set_diet_none
    }
)

/**
 * Structured diet profile: diet type, allergies and dislikes. Saved into three tokens; the AI prompt
 * and the local food suggestion cards respect them (allergens are never suggested).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DietProfileCard(vm: MainViewModel) {
    val saved by vm.dietProfile.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var type by rememberSaveable(saved) { mutableStateOf(saved.dietType) }
    var allergies by rememberSaveable(saved) { mutableStateOf(DietProfileStore.joinList(saved.allergies)) }
    var dislikes by rememberSaveable(saved) { mutableStateOf(DietProfileStore.joinList(saved.dislikes)) }

    AppCard(stringResource(R.string.set_diet_title), Green) {
        Text(stringResource(R.string.set_diet_note), color = Muted, fontSize = 12.sp)
        Text(stringResource(R.string.set_diet_type), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            DIET_TYPES.forEach { id ->
                FilterChip(
                    selected = type == id,
                    onClick = { type = id },
                    label = { Text(dietTypeName(id), fontSize = 12.sp) }
                )
            }
        }
        OutlinedTextField(
            allergies, { allergies = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_diet_allergies)) }
        )
        OutlinedTextField(
            dislikes, { dislikes = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_diet_dislikes)) }
        )
        Button(
            onClick = {
                vm.saveDietProfile(
                    DietProfile(
                        dietType = type,
                        allergies = DietProfileStore.parseList(allergies),
                        dislikes = DietProfileStore.parseList(dislikes)
                    )
                )
                vm.say(ctx.getString(R.string.set_diet_saved))
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.set_diet_save)) }
    }
}

/**
 * Optional app lock: asks for the device screen lock (PIN, pattern, password or biometric) when the
 * app opens. Off by default and stored only on this phone (never part of backups).
 */
@Composable
fun AppLockCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val enabled by vm.appLock.collectAsStateWithLifecycle()
    val delay by vm.appLockDelay.collectAsStateWithLifecycle()
    fun deviceSecure(): Boolean = runCatching {
        (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
    }.getOrDefault(false)
    // Re-check on resume: a device lock set while the app is open must unlock the option at once.
    var secure by remember { mutableStateOf(deviceSecure()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { secure = deviceSecure() }
    AppCard(stringResource(R.string.app_lock_title), Purple) {
        Text(
            stringResource(if (secure) R.string.app_lock_note else R.string.app_lock_no_device_lock),
            color = Muted, fontSize = 12.sp
        )
        if (secure) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_lock_toggle), Modifier.weight(1f), fontSize = 13.sp)
                Switch(checked = enabled, onCheckedChange = { vm.saveAppLock(it) })
            }
            if (enabled) {
                Text(stringResource(R.string.t2_lock_delay), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        0 to R.string.t2_lock_immediate,
                        60 to R.string.t2_lock_1min,
                        300 to R.string.t2_lock_5min
                    ).forEach { (seconds, label) ->
                        FilterChip(
                            selected = delay == seconds,
                            onClick = { vm.saveAppLockDelay(seconds) },
                            label = { Text(stringResource(label), fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedButton(onClick = { vm.lockNow() }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.t2_lock_now))
                }
            }
        }
    }
}
