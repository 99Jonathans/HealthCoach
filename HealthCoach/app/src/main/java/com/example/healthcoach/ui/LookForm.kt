package com.example.healthcoach.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.healthcoach.MainViewModel
import com.example.healthcoach.R
import com.example.healthcoach.addProgressPhoto
import com.example.healthcoach.data.Measurement
import com.example.healthcoach.data.ProgressPhoto
import com.example.healthcoach.data.ProgressPhotos
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.lookFormCheck
import com.example.healthcoach.data.parseLookMeasureInput
import com.example.healthcoach.data.progressPhotoNewestAvailable
import com.example.healthcoach.data.progressPhotoOldest
import com.example.healthcoach.data.signedFmt1
import com.example.healthcoach.deleteProgressPhoto
import com.example.healthcoach.updateProgressPhoto
import java.time.LocalDate

private val METRIC_KEYS = listOf("waist", "hip", "chest", "neck", "arm")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookFormSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    val measurements by vm.measurements.collectAsStateWithLifecycle()
    val body by vm.body.collectAsStateWithLifecycle()
    val workouts by vm.allWorkouts.collectAsStateWithLifecycle()
    val photos by vm.progressPhotos.collectAsStateWithLifecycle()
    val todayKey by vm.todayKey.collectAsStateWithLifecycle()
    val workoutGoal by vm.workoutGoal.collectAsStateWithLifecycle()
    val today = remember(todayKey) { runCatching { LocalDate.parse(todayKey) }.getOrDefault(LocalDate.now()) }
    val form = remember(measurements, body, workouts, photos, today, workoutGoal) {
        lookFormCheck(measurements, body, workouts, photos, today, workoutGoal)
    }
    // Only photos whose local file still exists can be compared or sent to the AI provider (disk check on IO).
    var availablePhotos by remember(photos) { mutableStateOf(emptyList<com.example.healthcoach.data.ProgressPhoto>()) }
    LaunchedEffect(photos) {
        availablePhotos = withContext(Dispatchers.IO) { photos.filter { java.io.File(it.path).isFile } }
    }
    val newestAvailable = remember(availablePhotos) { progressPhotoNewestAvailable(availablePhotos) }
    val weights = remember(body) {
        body.filter { it.weightKg != null && it.weightKg > 0.0 }.sortedBy { it.ts }.map { it.weightKg!!.toFloat() }
    }
    var showWeight by rememberSaveable { mutableStateOf(false) }
    var showMeasure by rememberSaveable { mutableStateOf(false) }
    var showAllMeasures by rememberSaveable { mutableStateOf(false) }
    var deleteMeasure by remember { mutableStateOf<Measurement?>(null) }
    // Saved across rotation (Uri is Parcelable) so the date/note dialog and the picked photo survive a turn.
    var pickedPhoto by rememberSaveable { mutableStateOf<Uri?>(null) }
    var openPhoto by remember { mutableStateOf<ProgressPhoto?>(null) }
    var editPhoto by remember { mutableStateOf<ProgressPhoto?>(null) }
    var deletePhoto by remember { mutableStateOf<ProgressPhoto?>(null) }

    val denied = { vm.say(ctx.getString(R.string.look_camera_permission)) }
    val photoSource = rememberLookPhotoSource(onPicked = { pickedPhoto = it }, onDenied = denied)

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item("score") {
            AppCard(stringResource(R.string.look_form_score_title), Green, style = CardStyle.Elevated, modifier = Modifier.testTag("look_form_score")) {
                if (form.score == null) {
                    Text(stringResource(R.string.look_form_empty_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.look_form_empty_text), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { showMeasure = true }) {
                            Icon(Icons.Filled.FitnessCenter, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.look_form_measure_add), fontSize = 12.5.sp)
                        }
                        OutlinedButton(onClick = { photoSource.openGallery() }) {
                            Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.look_form_photos_title), fontSize = 12.5.sp)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LookScoreRing(form.score, lookScoreColor(form.score), size = 116.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                stringResource(lookScoreLabelRes(form.score)), style = MaterialTheme.typography.titleLarge,
                                color = lookScoreColor(form.score)
                            )
                            Text(stringResource(R.string.look_form_score_sub), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                    form.trainingScore?.let {
                        LookScoreBar(stringResource(R.string.look_form_part_training, form.sessionsLast28, form.weeklyGoal * 4), it, Blue)
                    }
                    form.measurementScore?.let {
                        LookScoreBar(stringResource(R.string.look_form_part_measure, form.measurementsLast60), it, Purple)
                    }
                    form.checkinScore?.let {
                        LookScoreBar(stringResource(R.string.look_form_part_photos, form.photosLast30), it, Pink)
                    }
                }
                Text(stringResource(R.string.look_form_disclaimer), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        }

        item("measurements") {
            AppCard(
                stringResource(R.string.look_form_measure_title), Blue,
                trailing = {
                    TextButton(onClick = { showMeasure = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.look_form_add), fontSize = 12.sp)
                    }
                }
            ) {
                if (measurements.isEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.look_form_measure_empty_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.look_form_measure_empty), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                } else {
                    if (form.measurementDeltas.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.look_form_measure_changes))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            METRIC_KEYS.forEach { key ->
                                val d = form.measurementDeltas[key] ?: return@forEach
                                LookTag(stringResource(R.string.look_form_delta_cm, stringResource(metricLabelRes(key)), d.delta.signedFmt1()), Blue)
                            }
                        }
                        Text(stringResource(R.string.look_form_measure_changes_note), color = Muted, fontSize = 10.5.sp, lineHeight = 15.sp)
                    }
                    val latest = measurements.maxWithOrNull(compareBy<Measurement> { it.ts }.thenBy { it.id })
                    if (latest != null) {
                        val vals = METRIC_KEYS.mapNotNull { key ->
                            val v = com.example.healthcoach.data.measurementValue(latest, key)
                            if (v > 0.0) stringResource(metricLabelRes(key)) + " " + v.fmt1() + " cm" else null
                        }
                        if (vals.isNotEmpty()) {
                            Surface(shape = RoundedCornerShape(12.dp), color = Blue.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(stringResource(R.string.look_form_measure_latest, formatIsoDate(latest.date, "MMMd")), color = Blue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text(vals.joinToString(" · "), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = Line.copy(alpha = 0.5f))
                    val shown = if (showAllMeasures) measurements else measurements.take(4)
                    shown.forEach { m ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(formatIsoDate(m.date, "yMMMd"), color = Muted, fontSize = 11.sp)
                                val text = METRIC_KEYS.mapNotNull { key ->
                                    val v = com.example.healthcoach.data.measurementValue(m, key)
                                    if (v > 0.0) stringResource(metricLabelRes(key)) + " " + v.fmt1() + " cm" else null
                                }.joinToString(" · ")
                                Text(text, fontSize = 12.5.sp)
                            }
                            IconButton(onClick = { deleteMeasure = m }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.common_delete), tint = Muted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    if (measurements.size > 4) {
                        LookLinkButton(stringResource(if (showAllMeasures) R.string.look_form_show_less else R.string.look_form_show_all, measurements.size)) {
                            showAllMeasures = !showAllMeasures
                        }
                    }
                }
            }
        }

        item("weight") {
            AppCard(
                stringResource(R.string.look_form_weight_title), Gold,
                trailing = {
                    TextButton(onClick = { showWeight = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(Icons.Filled.Add, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(R.string.look_form_add), fontSize = 12.sp)
                    }
                }
            ) {
                val latestW = form.latestWeightKg
                if (latestW == null) {
                    Text(stringResource(R.string.look_form_weight_empty), color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                } else {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.look_form_weight_value, latestW.fmt1()), fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                            fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                        )
                        form.weightChange30d?.let { d ->
                            LookTag(stringResource(R.string.look_form_weight_change_30d, d.signedFmt1() + " kg"), Blue)
                        }
                    }
                    if (weights.size >= 2) {
                        Sparkline(weights.takeLast(60), Gold, height = 64.dp)
                        Text(stringResource(R.string.look_form_weight_trend), color = Muted, fontSize = 10.5.sp)
                    }
                    Text(stringResource(R.string.look_form_weight_note), color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
                }
            }
        }

        item("photos") {
            AppCard(stringResource(R.string.look_form_photos_title), Purple) {
                Text(stringResource(R.string.look_form_photos_note), color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { photoSource.openCamera() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.look_photo_camera), fontSize = 12.5.sp)
                    }
                    OutlinedButton(onClick = { photoSource.openGallery() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.look_photo_gallery), fontSize = 12.5.sp)
                    }
                }
                if (photos.isEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = Surf2.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.PhotoCamera, null, tint = Muted.copy(alpha = 0.6f), modifier = Modifier.size(28.dp))
                            Text(stringResource(R.string.look_form_photos_empty), color = Muted, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                        }
                    }
                } else {
                    val oldest = progressPhotoOldest(availablePhotos)
                    val newest = newestAvailable
                    if (oldest != null && newest != null && oldest.id != newest.id) {
                        SectionTitle(stringResource(R.string.look_form_compare))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                oldest to stringResource(R.string.look_form_before),
                                newest to stringResource(R.string.look_form_after)
                            ).forEach { (p, label) ->
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Surface(
                                        onClick = { openPhoto = p }, shape = RoundedCornerShape(14.dp),
                                        color = Surf2, border = BorderStroke(1.dp, Line), modifier = Modifier.fillMaxWidth().aspectRatio(0.8f)
                                    ) {
                                        LookPhotoFrame(
                                            p.path, Modifier.fillMaxSize(), maxPx = 420, placeholder = Icons.Filled.FitnessCenter,
                                            contentDescription = stringResource(R.string.look_form_photo_a11y, formatIsoDate(p.date, "MMMd"))
                                        )
                                    }
                                    Text(
                                        "$label · ${formatIsoDate(p.date, "MMMd")}", color = Muted, fontSize = 10.5.sp,
                                        maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                    SectionTitle(stringResource(R.string.look_form_photos_all, photos.size))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(photos, key = { it.id }) { p ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp)) {
                                Surface(
                                    onClick = { openPhoto = p }, shape = RoundedCornerShape(12.dp),
                                    color = Surf2, border = BorderStroke(1.dp, Line), modifier = Modifier.size(88.dp)
                                ) {
                                    LookPhotoFrame(
                                        p.path, Modifier.fillMaxSize(), maxPx = 240, placeholder = Icons.Filled.FitnessCenter,
                                        contentDescription = stringResource(R.string.look_form_photo_a11y, formatIsoDate(p.date, "MMMd"))
                                    )
                                }
                                Text(
                                    formatIsoDate(p.date, "MMMd"), color = Muted, fontSize = 10.5.sp,
                                    maxLines = 1, modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item("physique") {
            LookPhysiqueSection(
                vm, hasPhoto = newestAvailable != null,
                sourceLabel = newestAvailable?.let { stringResource(R.string.look_forecast_source_progress, formatIsoDate(it.date, "MMMd")) }
            )
        }

        item("forecast") {
            LookForecastCard(
                vm, "body", hasPhoto = newestAvailable != null,
                sourceLabel = newestAvailable?.let {
                    stringResource(R.string.look_forecast_source_progress, formatIsoDate(it.date, "MMMd"))
                }
            )
        }
    }

    if (showWeight) LookWeightSheet(vm, onDismiss = { showWeight = false })
    if (showMeasure) LookMeasureSheet(vm, today, onDismiss = { showMeasure = false })

    pickedPhoto?.let { uri ->
        var date by rememberSaveable(uri.toString()) { mutableStateOf(today.toString()) }
        var note by rememberSaveable(uri.toString()) { mutableStateOf("") }
        val dateIso = ProgressPhotos.validDate(date, today)
        AlertDialog(
            onDismissRequest = { pickedPhoto = null },
            title = { Text(stringResource(R.string.look_form_photo_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.look_form_photo_selected), color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        date, { date = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.look_form_photo_date)) }, isError = dateIso == null,
                        supportingText = { Text(stringResource(R.string.look_form_photo_date_hint), fontSize = 11.sp) }
                    )
                    OutlinedTextField(
                        note, { note = it.take(ProgressPhotos.MAX_NOTE) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.look_form_photo_caption)) }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = dateIso != null, onClick = {
                    vm.addProgressPhoto(uri, dateIso!!, note)
                    pickedPhoto = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { pickedPhoto = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    openPhoto?.let { p ->
        val current = photos.firstOrNull { it.id == p.id } ?: p
        AlertDialog(
            onDismissRequest = { openPhoto = null },
            title = { Text(formatIsoDate(current.date, "yMMMd")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookPhotoFrame(
                        current.path, Modifier.fillMaxWidth().height(300.dp), maxPx = 960,
                        scale = ContentScale.Fit, placeholder = Icons.Filled.FitnessCenter,
                        contentDescription = stringResource(R.string.look_form_photo_a11y, formatIsoDate(current.date, "MMMd"))
                    )
                    if (current.note.isNotBlank()) Text(current.note, fontSize = 13.sp, lineHeight = 18.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { editPhoto = current; openPhoto = null }) {
                    Text(stringResource(R.string.common_edit))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { deletePhoto = current; openPhoto = null }) {
                        Text(stringResource(R.string.common_delete), color = Warn)
                    }
                    TextButton(onClick = { openPhoto = null }) { Text(stringResource(R.string.common_close)) }
                }
            }
        )
    }

    editPhoto?.let { p ->
        val current = photos.firstOrNull { it.id == p.id } ?: p
        var date by rememberSaveable(current.id) { mutableStateOf(current.date) }
        var note by rememberSaveable(current.id) { mutableStateOf(current.note) }
        val dateIso = ProgressPhotos.validDate(date, today)
        AlertDialog(
            onDismissRequest = { editPhoto = null },
            title = { Text(stringResource(R.string.look_form_photo_edit_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        date, { date = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.look_form_photo_date)) }, isError = dateIso == null,
                        supportingText = { Text(stringResource(R.string.look_form_photo_date_hint), fontSize = 11.sp) }
                    )
                    OutlinedTextField(
                        note, { note = it.take(ProgressPhotos.MAX_NOTE) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.look_form_photo_caption)) }
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = dateIso != null, onClick = {
                    vm.updateProgressPhoto(current, dateIso!!, note)
                    editPhoto = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { editPhoto = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    deletePhoto?.let { p ->
        AlertDialog(
            onDismissRequest = { deletePhoto = null },
            title = { Text(stringResource(R.string.look_form_photo_delete_title)) },
            text = { Text(stringResource(R.string.look_form_photo_delete_text, formatIsoDate(p.date, "yMMMd"))) },
            confirmButton = {
                TextButton(onClick = { vm.deleteProgressPhoto(p); deletePhoto = null }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { deletePhoto = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    deleteMeasure?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteMeasure = null },
            title = { Text(stringResource(R.string.look_form_measure_delete_title)) },
            text = { Text(stringResource(R.string.look_form_measure_delete_text, formatIsoDate(m.date, "yMMMd"))) },
            confirmButton = {
                TextButton(onClick = { vm.deleteMeasurement(m); deleteMeasure = null }) {
                    Text(stringResource(R.string.common_delete), color = Warn)
                }
            },
            dismissButton = { TextButton(onClick = { deleteMeasure = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
}

private fun metricLabelRes(key: String): Int = when (key) {
    "waist" -> R.string.look_form_waist
    "hip" -> R.string.look_form_hip
    "chest" -> R.string.look_form_chest
    "neck" -> R.string.look_form_neck
    else -> R.string.look_form_arm
}

@Composable
private fun LookWeightSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    var weight by rememberSaveable { mutableStateOf("") }
    val kg = weight.replace(',', '.').toDoubleOrNull()
    val valid = kg != null && kg in 30.0..400.0
    AppSheet(
        title = stringResource(R.string.look_form_weight_add), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.common_save), confirmEnabled = valid,
        onConfirm = { vm.addWeight(kg!!, null) }
    ) {
        Text(stringResource(R.string.look_form_weight_sheet_note), color = Muted, fontSize = 12.sp)
        DecimalField(stringResource(R.string.look_form_weight_kg), weight, Modifier.fillMaxWidth()) { weight = it }
        if (weight.isNotBlank() && !valid) Text(stringResource(R.string.look_form_weight_invalid), color = Warn, fontSize = 11.5.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookMeasureSheet(vm: MainViewModel, today: LocalDate, onDismiss: () -> Unit) {
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    var waist by rememberSaveable { mutableStateOf("") }
    var hip by rememberSaveable { mutableStateOf("") }
    var chest by rememberSaveable { mutableStateOf("") }
    var neck by rememberSaveable { mutableStateOf("") }
    var arm by rememberSaveable { mutableStateOf("") }
    val input = parseLookMeasureInput(date, waist, hip, chest, neck, arm, today)
    AppSheet(
        title = stringResource(R.string.look_form_measure_add), onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.common_save), confirmEnabled = input.canSave,
        onConfirm = {
            val day = input.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (day != null) vm.addMeasurement(day, input.waist, input.hip, input.chest, input.neck, input.arm)
        }
    ) {
        Text(stringResource(R.string.look_form_measure_sheet_note), color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            date, { date = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.look_form_photo_date)) },
            isError = input.invalidDate,
            supportingText = {
                Text(
                    stringResource(
                        if (input.invalidDate) R.string.look_form_measure_date_invalid else R.string.look_form_photo_date_hint
                    ),
                    fontSize = 11.sp
                )
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecimalField(stringResource(R.string.look_form_waist), waist, Modifier.weight(1f)) { waist = it }
            DecimalField(stringResource(R.string.look_form_hip), hip, Modifier.weight(1f)) { hip = it }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecimalField(stringResource(R.string.look_form_chest), chest, Modifier.weight(1f)) { chest = it }
            DecimalField(stringResource(R.string.look_form_neck), neck, Modifier.weight(1f)) { neck = it }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DecimalField(stringResource(R.string.look_form_arm), arm, Modifier.weight(1f)) { arm = it }
            Spacer(Modifier.weight(1f))
        }
        if (input.invalidValue) {
            Text(stringResource(R.string.look_form_measure_invalid), color = Warn, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
        Text(stringResource(R.string.look_form_measure_hint), color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
    }
}
