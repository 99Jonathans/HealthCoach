package com.example.healthcoach.data

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Look tab: profile, face analysis, skin routine, hair library, style colors
// and form progress. All data stays in the encrypted token store or private
// app files; no Room schema change and no automatic upload.
// ---------------------------------------------------------------------------

val LOOK_FACE_SHAPES = listOf("oval", "round", "square", "heart", "oblong", "diamond")
val LOOK_SKIN_TYPES = listOf("normal", "dry", "oily", "combination", "sensitive")
val LOOK_SKIN_CONCERNS = listOf("blemishes", "redness", "pores", "dryness", "pigmentation", "under_eyes", "fine_lines", "dullness")
val LOOK_HAIR_TEXTURES = listOf("straight", "wavy", "curly", "coily")
val LOOK_HAIR_LENGTHS = listOf("short", "medium", "long")
val LOOK_HAIR_EFFORTS = listOf("low", "medium", "high")
val LOOK_STYLE_GOALS = listOf("clean", "classic", "modern", "soft", "edgy")
val LOOK_UNDERTONES = listOf("warm", "cool", "neutral", "olive")
val LOOK_BEARDS = listOf("none", "stubble", "short", "full", "unsure")

data class LookProfile(
    val faceShape: String = "",
    val skinType: String = "",
    val concerns: List<String> = emptyList(),
    val hairTexture: String = "",
    val hairLength: String = "",
    val hairEffort: String = "",
    val styleGoal: String = "",
    val undertone: String = "",
    val beard: String = "",
    val glasses: Boolean = false,
    val notes: String = ""
)

private fun <T> JsonObject.safeGet(k: String, f: (kotlinx.serialization.json.JsonPrimitive) -> T?): T? =
    runCatching { this[k]?.jsonPrimitive?.let(f) }.getOrNull()

private fun JsonObject.str(k: String): String = safeGet(k) { it.contentOrNull }.orEmpty()
private fun JsonObject.int(k: String): Int? = safeGet(k) { it.intOrNull }
private fun JsonObject.dbl(k: String): Double? =
    safeGet(k) { it.contentOrNull?.trim()?.toDoubleOrNull() }?.takeIf { it.isFinite() }
private fun JsonObject.lng(k: String): Long = safeGet(k) { it.longOrNull } ?: 0L
private fun JsonObject.obj(k: String): JsonObject? = runCatching { this[k]?.jsonObject }.getOrNull()
private fun JsonObject.arr(k: String): JsonArray? = runCatching { this[k]?.jsonArray }.getOrNull()

private fun stringList(a: JsonArray?): List<String> =
    a?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        ?.distinct().orEmpty()

fun cleanLookProfile(p: LookProfile): LookProfile = LookProfile(
    faceShape = p.faceShape.takeIf { it in LOOK_FACE_SHAPES } ?: "",
    skinType = p.skinType.takeIf { it in LOOK_SKIN_TYPES } ?: "",
    concerns = p.concerns.filter { it in LOOK_SKIN_CONCERNS }.distinct(),
    hairTexture = p.hairTexture.takeIf { it in LOOK_HAIR_TEXTURES } ?: "",
    hairLength = p.hairLength.takeIf { it in LOOK_HAIR_LENGTHS } ?: "",
    hairEffort = p.hairEffort.takeIf { it in LOOK_HAIR_EFFORTS } ?: "",
    styleGoal = p.styleGoal.takeIf { it in LOOK_STYLE_GOALS } ?: "",
    undertone = p.undertone.takeIf { it in LOOK_UNDERTONES } ?: "",
    beard = p.beard.takeIf { it in LOOK_BEARDS } ?: "",
    glasses = p.glasses,
    notes = p.notes.trim().take(300)
)

private fun LookProfile.toJson(): JsonObject = buildJsonObject {
    put("faceShape", faceShape)
    put("skinType", skinType)
    put("concerns", buildJsonArray { concerns.forEach { add(it) } })
    put("hairTexture", hairTexture)
    put("hairLength", hairLength)
    put("hairEffort", hairEffort)
    put("styleGoal", styleGoal)
    put("undertone", undertone)
    put("beard", beard)
    put("glasses", glasses)
    put("notes", notes)
}

private fun profileFrom(o: JsonObject): LookProfile = cleanLookProfile(
    LookProfile(
        faceShape = o.str("faceShape"), skinType = o.str("skinType"), concerns = stringList(o.arr("concerns")),
        hairTexture = o.str("hairTexture"), hairLength = o.str("hairLength"), hairEffort = o.str("hairEffort"),
        styleGoal = o.str("styleGoal"), undertone = o.str("undertone"), beard = o.str("beard"),
        glasses = o.safeGet("glasses") { it.contentOrNull } == "true" || o.safeGet("glasses") { it.contentOrNull } == "1",
        notes = o.str("notes")
    )
)

object LookProfileStore {
    const val KEY = "look_profile"

    fun load(tokens: Tokens): LookProfile {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return LookProfile()
        val o = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return LookProfile()
        return runCatching { profileFrom(o) }.getOrDefault(LookProfile())
    }

    fun save(tokens: Tokens, p: LookProfile): LookProfile {
        val clean = cleanLookProfile(p)
        tokens.put(KEY, clean.toJson().toString())
        return clean
    }
}

// ---- scores and analysis ---------------------------------------------------

/** Eight face/styling scores, each 0..100. [overall] weights controllable areas a little more. */
data class LookScores(
    val skin: Int = 0, val symmetry: Int = 0, val proportions: Int = 0, val jawline: Int = 0,
    val eyes: Int = 0, val smile: Int = 0, val grooming: Int = 0, val hair: Int = 0
) {
    val overall: Int
        get() = ((skin.coerceIn(0, 100) * 18 + symmetry.coerceIn(0, 100) * 14 + proportions.coerceIn(0, 100) * 12 +
            jawline.coerceIn(0, 100) * 10 + eyes.coerceIn(0, 100) * 10 + smile.coerceIn(0, 100) * 10 +
            grooming.coerceIn(0, 100) * 14 + hair.coerceIn(0, 100) * 12) / 100.0).roundToInt().coerceIn(0, 100)

    /** Ordered for bars and overview cards. */
    fun parts(): List<ScorePart> = listOf(
        ScorePart("skin", skin), ScorePart("symmetry", symmetry), ScorePart("proportions", proportions),
        ScorePart("jawline", jawline), ScorePart("eyes", eyes), ScorePart("smile", smile),
        ScorePart("grooming", grooming), ScorePart("hair", hair)
    )

    /** Lowest score category, used for the "biggest lever" hint. */
    val lowestPart: ScorePart? get() = parts().minByOrNull { it.value }
    val highestPart: ScorePart? get() = parts().maxByOrNull { it.value }

    fun sameAs(other: LookScores): Boolean = parts().map { it.value } == other.parts().map { it.value }

    internal fun toJson(): JsonObject = buildJsonObject {
        put("skin", skin.coerceIn(0, 100)); put("symmetry", symmetry.coerceIn(0, 100))
        put("proportions", proportions.coerceIn(0, 100)); put("jawline", jawline.coerceIn(0, 100))
        put("eyes", eyes.coerceIn(0, 100)); put("smile", smile.coerceIn(0, 100))
        put("grooming", grooming.coerceIn(0, 100)); put("hair", hair.coerceIn(0, 100))
    }
}

data class ScorePart(val id: String, val value: Int)

data class LookTip(
    val category: String = "style", // skin | hair | grooming | style | face
    val title: String = "",
    val text: String = "",
    val priority: Int = 2 // 1 = first step, 2 = next, 3 = extra
)

data class LookAnalysis(
    val id: String,
    val createdTs: Long,
    val date: String,
    val frontPath: String,
    val sidePath: String = "",
    val faceShape: String = "",
    val skinType: String = "",
    val undertone: String = "",
    val scores: LookScores = LookScores(),
    val summary: String = "",
    val strengths: List<String> = emptyList(),
    val tips: List<LookTip> = emptyList(),
    val hairRecommended: List<String> = emptyList(),
    val hairAvoid: List<String> = emptyList(),
    val barberTip: String = "",
    val skinTips: List<String> = emptyList(),
    val styleTips: List<String> = emptyList(),
    /** Honest overall "mog" rating for the photo, 1.0..10.0; null on older analyses. */
    val mogScore: Double? = null,
    val mogText: String = "",
    /** Detailed factual description of what is visible in the photo; lets the chat understand it without the image. */
    val visualDescription: String = ""
) {
    val overall: Int get() = scores.overall
    val cleanFaceShape: String get() = faceShape.takeIf { it in LOOK_FACE_SHAPES } ?: ""
    val cleanSkinType: String get() = skinType.takeIf { it in LOOK_SKIN_TYPES } ?: ""
    val cleanUndertone: String get() = undertone.takeIf { it in LOOK_UNDERTONES } ?: ""
}

private fun scoresFrom(o: JsonObject?): LookScores? {
    o ?: return null
    val skin = o.int("skin") ?: return null
    val symmetry = o.int("symmetry") ?: o.int("harmony") ?: return null
    val proportions = o.int("proportions") ?: return null
    val jawline = o.int("jawline") ?: return null
    val eyes = o.int("eyes") ?: return null
    val smile = o.int("smile") ?: return null
    val grooming = o.int("grooming") ?: return null
    val hair = o.int("hair") ?: return null
    return LookScores(
        skin.coerceIn(0, 100), symmetry.coerceIn(0, 100), proportions.coerceIn(0, 100), jawline.coerceIn(0, 100),
        eyes.coerceIn(0, 100), smile.coerceIn(0, 100), grooming.coerceIn(0, 100), hair.coerceIn(0, 100)
    )
}

private fun tipsFrom(a: JsonArray?): List<LookTip> = a?.mapNotNull { el ->
    val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
    val title = o.str("title").trim().take(120)
    val text = o.str("text").trim().take(420)
    if (title.isBlank() && text.isBlank()) return@mapNotNull null
    LookTip(
        category = o.str("category").trim().lowercase(Locale.ROOT).takeIf { it in setOf("skin", "hair", "grooming", "style", "face") } ?: "style",
        title = title.ifBlank { text.take(60) }, text = text, priority = (o.int("priority") ?: 2).coerceIn(1, 3)
    )
}?.distinctBy { it.title + "|" + it.text }?.take(10).orEmpty()

private fun LookAnalysis.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("createdTs", createdTs); put("date", date)
    put("frontPath", frontPath); put("sidePath", sidePath)
    put("faceShape", faceShape); put("skinType", skinType); put("undertone", undertone)
    put("scores", scores.toJson())
    put("summary", summary); put("strengths", buildJsonArray { strengths.forEach { add(it) } })
    put("tips", buildJsonArray {
        tips.forEach { t ->
            add(buildJsonObject {
                put("category", t.category); put("title", t.title); put("text", t.text); put("priority", t.priority)
            })
        }
    })
    put("hairRecommended", buildJsonArray { hairRecommended.forEach { add(it) } })
    put("hairAvoid", buildJsonArray { hairAvoid.forEach { add(it) } })
    put("barberTip", barberTip)
    put("skinTips", buildJsonArray { skinTips.forEach { add(it) } })
    put("styleTips", buildJsonArray { styleTips.forEach { add(it) } })
    mogScore?.let { put("mogScore", it) }
    if (mogText.isNotBlank()) put("mogText", mogText)
    if (visualDescription.isNotBlank()) put("visualDescription", visualDescription.take(1400))
}

private fun analysisFrom(o: JsonObject): LookAnalysis? {
    val id = o.str("id").takeIf { it.isNotBlank() } ?: return null
    val ts = o.lng("createdTs")
    val date = o.str("date").takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess } ?: return null
    val front = o.str("frontPath").takeIf { it.isNotBlank() } ?: return null
    val scores = scoresFrom(o.obj("scores")) ?: return null
    val mog = o.dbl("mogScore")?.takeIf { it in 1.0..10.0 }
    return LookAnalysis(
        id = id, createdTs = ts, date = date, frontPath = front, sidePath = o.str("sidePath"),
        faceShape = o.str("faceShape").takeIf { it in LOOK_FACE_SHAPES } ?: "",
        skinType = o.str("skinType").takeIf { it in LOOK_SKIN_TYPES } ?: "",
        undertone = o.str("undertone").takeIf { it in LOOK_UNDERTONES } ?: "",
        scores = scores, summary = o.str("summary").take(600),
        strengths = stringList(o.arr("strengths")).take(6),
        tips = tipsFrom(o.arr("tips")), hairRecommended = stringList(o.arr("hairRecommended")).take(6),
        hairAvoid = stringList(o.arr("hairAvoid")).take(4), barberTip = o.str("barberTip").take(400),
        skinTips = stringList(o.arr("skinTips")).take(6), styleTips = stringList(o.arr("styleTips")).take(6),
        mogScore = mog, mogText = if (mog != null) o.str("mogText").take(500) else "",
        visualDescription = o.str("visualDescription").take(1400)
    )
}

data class LookAnalysisUpdate(val list: List<LookAnalysis>, val dropped: List<LookAnalysis>)

/** Pending photos for the next face analysis (private files under filesDir/appearance_photos). */
data class LookDraft(val frontPath: String = "", val sidePath: String = "")

/** Pending face photos saved in the encrypted token store so a restart does not lose them. */
object LookDraftStore {
    const val KEY = "look_draft"

    fun load(tokens: Tokens): LookDraft {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return LookDraft()
        val o = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return LookDraft()
        return LookDraft(frontPath = o.str("frontPath").trim(), sidePath = o.str("sidePath").trim())
    }

    fun save(tokens: Tokens, draft: LookDraft): LookDraft {
        val clean = LookDraft(draft.frontPath.trim(), draft.sidePath.trim())
        if (clean.frontPath.isBlank() && clean.sidePath.isBlank()) {
            tokens.remove(KEY)
        } else {
            tokens.put(KEY, buildJsonObject { put("frontPath", clean.frontPath); put("sidePath", clean.sidePath) }.toString())
        }
        return clean
    }

    fun clear(tokens: Tokens) { tokens.remove(KEY) }
}

/** Local-only face photos: referenced by stored analyses, try-ons or the pending draft; everything else is cleaned up. */
object LookPhotos {
    const val DIR = "appearance_photos"

    fun dir(ctx: android.content.Context): java.io.File = java.io.File(ctx.filesDir, DIR)

    /**
     * Deletes files in [DIR] that no stored analysis, try-on, forecast, saved draft or path in [keepExtra]
     * references. Returns removed count. The saved draft always stays, also after deleting a try-on or analysis.
     */
    fun cleanup(ctx: android.content.Context, tokens: Tokens, keepExtra: Set<String> = emptySet()): Int {
        val keep = buildSet {
            LookAnalysisStore.load(tokens).forEach { a ->
                if (a.frontPath.isNotBlank()) add(a.frontPath)
                if (a.sidePath.isNotBlank()) add(a.sidePath)
            }
            LookTryOnStore.load(tokens).forEach { t -> if (t.path.isNotBlank()) add(t.path) }
            LookForecastStore.load(tokens).forEach { f ->
                if (f.path.isNotBlank()) add(f.path)
                if (f.sourcePath.isNotBlank()) add(f.sourcePath)
            }
            val draft = LookDraftStore.load(tokens)
            if (draft.frontPath.isNotBlank()) add(draft.frontPath)
            if (draft.sidePath.isNotBlank()) add(draft.sidePath)
            keepExtra.filter { it.isNotBlank() }.forEach { add(it) }
        }
        val d = dir(ctx)
        if (!d.isDirectory) return 0
        var removed = 0
        d.listFiles()?.forEach { f ->
            if (f.isFile && f.absolutePath !in keep && runCatching { f.delete() }.getOrDefault(false)) removed++
        }
        return removed
    }
}

/**
 * Analysis history in the token `look_analyses` (newest first, at most [MAX]).
 * Photos live under filesDir/appearance_photos; removed entries return their files for cleanup.
 */
object LookAnalysisStore {
    const val KEY = "look_analyses"
    const val MAX = 8

    fun load(tokens: Tokens): List<LookAnalysis> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el -> runCatching { analysisFrom(el.jsonObject) }.getOrNull() }
            .distinctBy { it.id }.sortedByDescending { it.createdTs }.take(MAX)
    }

    private fun write(tokens: Tokens, list: List<LookAnalysis>) {
        val arr = buildJsonArray { list.forEach { add(it.toJson()) } }
        tokens.put(KEY, arr.toString())
    }

    /** Adds [a] and returns the kept list plus entries dropped by the history limit. */
    fun add(tokens: Tokens, a: LookAnalysis): LookAnalysisUpdate {
        val all = (listOf(a) + load(tokens).filter { it.id != a.id }).sortedByDescending { it.createdTs }
        val kept = all.take(MAX)
        val dropped = all.drop(MAX)
        write(tokens, kept)
        return LookAnalysisUpdate(kept, dropped)
    }

    /** Removes one entry; the returned analysis holds the photo paths to delete. */
    fun remove(tokens: Tokens, id: String): Pair<List<LookAnalysis>, LookAnalysis?> {
        val old = load(tokens)
        val removed = old.firstOrNull { it.id == id }
        val next = old.filter { it.id != id }
        write(tokens, next)
        return next to removed
    }
}

/** AI hair try-on result: the generated photo stays locally under filesDir/appearance_photos. */
data class LookTryOn(val id: String, val styleId: String, val createdTs: Long, val path: String)

data class LookTryOnUpdate(val list: List<LookTryOn>, val dropped: List<LookTryOn>)

/**
 * Saved hair try-ons in the token `look_tryons` (newest first, at most [MAX]).
 * The goal photo is never edited in place; each try-on is its own local image.
 */
object LookTryOnStore {
    const val KEY = "look_tryons"
    const val MAX = 6

    fun load(tokens: Tokens): List<LookTryOn> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val styleId = o.str("styleId").takeIf { hairStyleById(it) != null } ?: return@mapNotNull null
            val path = o.str("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LookTryOn(id, styleId, o.lng("createdTs"), path)
        }.distinctBy { it.id }.sortedByDescending { it.createdTs }.take(MAX)
    }

    private fun write(tokens: Tokens, list: List<LookTryOn>) {
        val arr = buildJsonArray {
            list.forEach { t ->
                add(buildJsonObject {
                    put("id", t.id); put("styleId", t.styleId); put("createdTs", t.createdTs); put("path", t.path)
                })
            }
        }
        tokens.put(KEY, arr.toString())
    }

    /** Adds [entry] and returns the kept list plus entries dropped by the limit. */
    fun add(tokens: Tokens, entry: LookTryOn): LookTryOnUpdate {
        if (hairStyleById(entry.styleId) == null || entry.path.isBlank()) return LookTryOnUpdate(load(tokens), emptyList())
        val all = (listOf(entry) + load(tokens).filter { it.id != entry.id }).sortedByDescending { it.createdTs }
        val kept = all.take(MAX)
        val dropped = all.drop(MAX)
        write(tokens, kept)
        return LookTryOnUpdate(kept, dropped)
    }

    /** Removes one entry; the returned entry holds the image path to clean up. */
    fun remove(tokens: Tokens, id: String): Pair<List<LookTryOn>, LookTryOn?> {
        val old = load(tokens)
        val removed = old.firstOrNull { it.id == id }
        val next = old.filter { it.id != id }
        write(tokens, next)
        return next to removed
    }

    fun clear(tokens: Tokens) { tokens.remove(KEY) }
}

/** Kinds and goals of AI progress previews; [LOOK_FORECAST_MONTH_OPTIONS] are the quick choices in the UI. */
val LOOK_FORECAST_KINDS = listOf("face", "body")
val LOOK_FORECAST_GOALS = linkedMapOf(
    "face" to listOf("routine", "overall"),
    "body" to listOf("muscle", "fat", "recomp")
)
val LOOK_FORECAST_MONTH_OPTIONS = listOf(1, 3, 6, 12)
const val LOOK_FORECAST_MAX_MONTHS = 24
const val LOOK_FORECAST_MAX_NOTE = 240

/**
 * AI progress preview: a realistic illustration of how the face or physique could look after [months]
 * months, with the honest [summary] from the thinking step. The image stays locally in app files.
 */
data class LookForecast(
    val id: String, val kind: String, val months: Int, val goal: String, val createdTs: Long, val path: String,
    val note: String = "", val summary: String = "",
    /** Optional small copy of the source photo for a before/after view; blank on older entries. */
    val sourcePath: String = ""
)

data class LookForecastUpdate(val list: List<LookForecast>, val dropped: List<LookForecast>)

/**
 * Saved AI progress previews in the token `look_forecasts` (newest first, at most [MAX]).
 * Each preview is its own local image under filesDir/appearance_photos; the source photo is never edited.
 */
object LookForecastStore {
    const val KEY = "look_forecasts"
    const val MAX = 6

    fun validMonths(months: Int): Boolean = months in 1..LOOK_FORECAST_MAX_MONTHS
    fun validGoal(kind: String, goal: String): Boolean = goal in LOOK_FORECAST_GOALS[kind].orEmpty()

    fun load(tokens: Tokens): List<LookForecast> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val kind = o.str("kind").takeIf { it in LOOK_FORECAST_KINDS } ?: return@mapNotNull null
            val months = o.int("months")?.takeIf { validMonths(it) } ?: return@mapNotNull null
            val goal = o.str("goal").takeIf { validGoal(kind, it) } ?: return@mapNotNull null
            val path = o.str("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LookForecast(
                id, kind, months, goal, o.lng("createdTs"), path,
                note = o.str("note").trim().take(LOOK_FORECAST_MAX_NOTE),
                summary = o.str("summary").trim().take(600),
                sourcePath = o.str("sourcePath").trim()
            )
        }.distinctBy { it.id }.sortedByDescending { it.createdTs }.take(MAX)
    }

    private fun write(tokens: Tokens, list: List<LookForecast>) {
        val arr = buildJsonArray {
            list.forEach { f ->
                add(buildJsonObject {
                    put("id", f.id); put("kind", f.kind); put("months", f.months); put("goal", f.goal)
                    put("createdTs", f.createdTs); put("path", f.path)
                    put("note", f.note); put("summary", f.summary); put("sourcePath", f.sourcePath)
                })
            }
        }
        tokens.put(KEY, arr.toString())
    }

    /** Adds [entry] and returns the kept list plus entries dropped by the limit. */
    fun add(tokens: Tokens, entry: LookForecast): LookForecastUpdate {
        val clean = entry.copy(
            note = entry.note.trim().take(LOOK_FORECAST_MAX_NOTE), summary = entry.summary.trim().take(600),
            sourcePath = entry.sourcePath.trim()
        )
        if (clean.kind !in LOOK_FORECAST_KINDS || !validMonths(clean.months) || !validGoal(clean.kind, clean.goal) ||
            clean.path.isBlank()
        ) return LookForecastUpdate(load(tokens), emptyList())
        val all = (listOf(clean) + load(tokens).filter { it.id != clean.id }).sortedByDescending { it.createdTs }
        val kept = all.take(MAX)
        val dropped = all.drop(MAX)
        write(tokens, kept)
        return LookForecastUpdate(kept, dropped)
    }

    /** Removes one entry; the returned entry holds the image path to clean up. */
    fun remove(tokens: Tokens, id: String): Pair<List<LookForecast>, LookForecast?> {
        val old = load(tokens)
        val removed = old.firstOrNull { it.id == id }
        val next = old.filter { it.id != id }
        write(tokens, next)
        return next to removed
    }

    fun clear(tokens: Tokens) { tokens.remove(KEY) }
}

// ---- daily habits, skin diary, favorites, AI advice -----------------------

/** Checked habits per ISO date: skin routine steps (`am_*`, `pm_*`) and grooming items (`gr_*`). */
object LookHabitStore {
    const val KEY = "look_habits"
    const val MAX_DAYS = 60

    fun load(tokens: Tokens): Map<String, Set<String>> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val o = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Set<String>>()
        o.forEach { (k, v) ->
            if (runCatching { LocalDate.parse(k) }.isSuccess) {
                val ids = runCatching { stringList(v.jsonArray).filter { it.length <= 32 } }.getOrDefault(emptyList())
                if (ids.isNotEmpty()) out[k] = ids.toSet()
            }
        }
        return out.toSortedMap().entries.toList().takeLast(MAX_DAYS).associate { it.key to it.value }
    }

    fun save(tokens: Tokens, map: Map<String, Set<String>>): Map<String, Set<String>> {
        val clean = map.entries.filter { it.value.isNotEmpty() && runCatching { LocalDate.parse(it.key) }.isSuccess }
            .sortedBy { it.key }.takeLast(MAX_DAYS).associate { it.key to it.value.toSet() }
        val o = buildJsonObject { clean.forEach { (k, v) -> put(k, buildJsonArray { v.sorted().forEach { add(it) } }) } }
        tokens.put(KEY, o.toString())
        return clean
    }

    fun toggle(tokens: Tokens, date: LocalDate, id: String): Map<String, Set<String>> {
        val key = date.toString()
        val cur = load(tokens)
        val today = cur[key].orEmpty()
        val next = if (id in today) today - id else today + id
        val map = cur.toMutableMap()
        if (next.isEmpty()) map.remove(key) else map[key] = next
        return save(tokens, map)
    }

    /** Sets one habit explicitly ([done] = true/false); no-op when it already has that state. */
    fun setDone(tokens: Tokens, date: LocalDate, id: String, done: Boolean): Map<String, Set<String>> {
        val key = date.toString()
        val cur = load(tokens)
        val today = cur[key].orEmpty()
        if ((id in today) == done) return cur
        val next = if (done) today + id else today - id
        val map = cur.toMutableMap()
        if (next.isEmpty()) map.remove(key) else map[key] = next
        return save(tokens, map)
    }
}

data class SkinDiaryEntry(val date: String, val condition: Int, val note: String = "", val ts: Long = 0L)

/** In-memory draft of the skin diary editor (kept in the ViewModel so tab/section switches keep unsaved text). */
data class SkinDiaryDraft(val date: String = "", val condition: Int = 0, val note: String = "")

/** Daily skin feeling (1 = very irritated, 5 = calm and clear) with an optional short note. */
object SkinDiaryStore {
    const val KEY = "look_diary"
    const val MAX = 120
    const val MAX_NOTE = 160

    fun load(tokens: Tokens): List<SkinDiaryEntry> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val date = o.str("date").takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess } ?: return@mapNotNull null
            val c = o.int("condition")?.takeIf { it in 1..5 } ?: return@mapNotNull null
            SkinDiaryEntry(date, c, o.str("note").trim().take(MAX_NOTE), o.lng("ts"))
        }.distinctBy { it.date }.sortedBy { it.date }.takeLast(MAX)
    }

    private fun write(tokens: Tokens, list: List<SkinDiaryEntry>) {
        val arr = buildJsonArray {
            list.forEach { e ->
                add(buildJsonObject {
                    put("date", e.date); put("condition", e.condition); put("note", e.note); put("ts", e.ts)
                })
            }
        }
        tokens.put(KEY, arr.toString())
    }

    fun save(tokens: Tokens, entry: SkinDiaryEntry): List<SkinDiaryEntry> {
        val clean = entry.copy(
            condition = entry.condition.coerceIn(1, 5), note = entry.note.trim().take(MAX_NOTE)
        )
        val next = (load(tokens).filter { it.date != clean.date } + clean).sortedBy { it.date }.takeLast(MAX)
        write(tokens, next)
        return next
    }

    fun remove(tokens: Tokens, date: String): List<SkinDiaryEntry> {
        val next = load(tokens).filter { it.date != date }
        write(tokens, next)
        return next
    }
}

/** Favorite hairstyle ids, stored as a JSON array in the encrypted token store. */
object LookFavoriteStore {
    const val KEY = "look_hair_favs"

    fun load(tokens: Tokens): Set<String> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptySet()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptySet()
        return stringList(arr).filter { id -> LOOK_HAIR_STYLES.any { it.id == id } }.toSet()
    }

    fun save(tokens: Tokens, ids: Set<String>): Set<String> {
        val clean = ids.filter { id -> LOOK_HAIR_STYLES.any { it.id == id } }.toSet()
        tokens.put(KEY, buildJsonArray { clean.sorted().forEach { add(it) } }.toString())
        return clean
    }

    fun toggle(tokens: Tokens, id: String): Set<String> {
        if (LOOK_HAIR_STYLES.none { it.id == id }) return load(tokens)
        val cur = load(tokens)
        return save(tokens, if (id in cur) cur - id else cur + id)
    }
}

data class LookAdvice(
    val kind: String, // hair | skin | style
    val headline: String,
    val points: List<String>,
    val avoid: List<String>,
    val createdTs: Long = 0L,
    /** Fingerprint of the profile and latest analysis this advice was made for; blank = unknown (older data). */
    val sourceKey: String = ""
)

/** One message of the Look assistant chat. */
data class LookAiMessage(
    val role: String, // user | assistant
    val text: String,
    val changes: List<String> = emptyList(),
    val error: Boolean = false,
    /** Up to three short follow-up questions suggested by the AI. */
    val followups: List<String> = emptyList()
)

/**
 * Persists the Look assistant chat (newest last, at most [MAX] messages) in the encrypted token store.
 * Error bubbles are never stored, so a failed answer never reappears after a restart.
 */
object LookAiChatStore {
    const val KEY = "look_ai_chat"
    const val MAX = 24

    fun load(tokens: Tokens): List<LookAiMessage> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val role = o.str("role").takeIf { it == "user" || it == "assistant" } ?: return@mapNotNull null
            val text = o.str("text").trim().take(1200)
            if (text.isEmpty()) return@mapNotNull null
            LookAiMessage(
                role = role, text = text,
                changes = stringList(o.arr("changes")).map { it.take(160) }.take(12),
                followups = stringList(o.arr("followups")).map { it.take(100) }.distinct().take(3)
            )
        }.takeLast(MAX)
    }

    fun save(tokens: Tokens, messages: List<LookAiMessage>): List<LookAiMessage> {
        val clean = messages.filter { !it.error && it.text.isNotBlank() && (it.role == "user" || it.role == "assistant") }
            .map { it.copy(text = it.text.trim().take(1200), followups = it.followups.map { f -> f.trim().take(100) }.filter { f -> f.isNotEmpty() }.distinct().take(3)) }
            .takeLast(MAX)
        if (clean.isEmpty()) {
            tokens.remove(KEY)
        } else {
            val arr = buildJsonArray {
                clean.forEach { m ->
                    add(buildJsonObject {
                        put("role", m.role); put("text", m.text)
                        put("changes", buildJsonArray { m.changes.forEach { add(it) } })
                        put("followups", buildJsonArray { m.followups.forEach { add(it) } })
                    })
                }
            }
            tokens.put(KEY, arr.toString())
        }
        return clean
    }

    fun clear(tokens: Tokens) { tokens.remove(KEY) }
}

/** Stable fingerprint of the inputs used for AI advice; changes when the profile or latest analysis changes. */
fun lookAdviceSourceKey(
    kind: String, profile: LookProfile, analysis: LookAnalysis?, physique: PhysiqueAnalysis? = null
): String {
    val p = cleanLookProfile(profile)
    val profilePart = listOf(
        kind, p.faceShape, p.skinType, p.concerns.sorted().joinToString(","), p.hairTexture, p.hairLength,
        p.hairEffort, p.styleGoal, p.undertone, p.beard, p.glasses.toString(), p.notes
    ).joinToString("|")
    val analysisPart = analysis?.let { a ->
        listOf(
            a.id, a.date, a.faceShape, a.skinType, a.undertone, a.overall.toString(),
            a.hairRecommended.joinToString(","), a.hairAvoid.joinToString(","),
            a.skinTips.joinToString(";"), a.styleTips.joinToString(";"), a.summary
        ).joinToString("|")
    } ?: "-"
    val physiquePart = physique?.let { ph ->
        listOf(ph.id, ph.date, ph.overall.toString(), ph.rating?.toString() ?: "-", ph.summary).joinToString("|")
    } ?: "-"
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest((profilePart + "||" + analysisPart + "||" + physiquePart).toByteArray(Charsets.UTF_8))
    return digest.take(12).joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }
}

/** Personalized one-shot AI advice per topic, stored locally in `look_advice`. */
object LookAdviceStore {
    const val KEY = "look_advice"

    fun load(tokens: Tokens): Map<String, LookAdvice> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val o = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, LookAdvice>()
        o.forEach { (k, v) ->
            val a = runCatching { v.jsonObject }.getOrNull() ?: return@forEach
            val headline = a.str("headline").take(160)
            val points = stringList(a.arr("points")).take(8)
            if (headline.isBlank() && points.isEmpty()) return@forEach
            out[k] = LookAdvice(k, headline, points, stringList(a.arr("avoid")).take(5), a.lng("createdTs"), a.str("sourceKey").take(64))
        }
        return out
    }

    private fun write(tokens: Tokens, map: Map<String, LookAdvice>) {
        val o = buildJsonObject {
            map.forEach { (k, a) ->
                put(k, buildJsonObject {
                    put("headline", a.headline)
                    put("points", buildJsonArray { a.points.forEach { add(it) } })
                    put("avoid", buildJsonArray { a.avoid.forEach { add(it) } })
                    put("createdTs", a.createdTs)
                    put("sourceKey", a.sourceKey)
                })
            }
        }
        tokens.put(KEY, o.toString())
    }

    fun save(tokens: Tokens, advice: LookAdvice): Map<String, LookAdvice> {
        val clean = advice.copy(
            headline = advice.headline.trim().take(160),
            points = advice.points.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8),
            avoid = advice.avoid.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5),
            sourceKey = advice.sourceKey.trim().take(64)
        )
        val next = load(tokens).toMutableMap()
        next[clean.kind] = clean
        write(tokens, next)
        return next
    }

    /** Removes one advice card and rewrites the remaining entries. */
    fun remove(tokens: Tokens, kind: String): Map<String, LookAdvice> {
        val next = load(tokens).toMutableMap()
        next.remove(kind)
        if (next.isEmpty()) tokens.remove(KEY) else write(tokens, next)
        return next
    }
}

// ---------------------------------------------------------------------------
// Skin routine and tips
// ---------------------------------------------------------------------------

data class LookRoutineStep(
    val id: String, val period: String, // am | pm
    val titleEn: String, val titleDe: String,
    val bodyEn: String, val bodyDe: String,
    val custom: Boolean = false
)

data class LookCheckItem(val id: String, val titleEn: String, val titleDe: String, val bodyEn: String, val bodyDe: String)

/** User-defined routine step (own product or habit) in AM or PM, stored in the encrypted token store. */
data class LookCustomStep(val id: String, val period: String, val title: String, val note: String = "") {
    fun asRoutineStep(): LookRoutineStep = LookRoutineStep(
        id = id, period = period, titleEn = title, titleDe = title, bodyEn = note, bodyDe = note, custom = true
    )
}

object LookCustomStepStore {
    const val KEY = "look_custom_steps"
    const val MAX = 8
    const val MAX_TITLE = 60
    const val MAX_NOTE = 140

    fun load(tokens: Tokens): List<LookCustomStep> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = o.str("id").trim().takeIf { it.length in 3..32 && it.startsWith("cs_") } ?: return@mapNotNull null
            val period = o.str("period").trim().takeIf { it == "am" || it == "pm" } ?: return@mapNotNull null
            val title = o.str("title").trim().take(MAX_TITLE).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            LookCustomStep(id, period, title, o.str("note").trim().take(MAX_NOTE))
        }.distinctBy { it.id }.take(MAX)
    }

    fun clean(list: List<LookCustomStep>): List<LookCustomStep> = list.mapNotNull { step ->
        val id = step.id.trim().takeIf { it.length in 3..32 && it.startsWith("cs_") } ?: return@mapNotNull null
        val period = step.period.takeIf { it == "am" || it == "pm" } ?: "am"
        val title = step.title.trim().take(MAX_TITLE).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        LookCustomStep(id, period, title, step.note.trim().take(MAX_NOTE))
    }.distinctBy { it.id }.take(MAX)

    fun save(tokens: Tokens, steps: List<LookCustomStep>): List<LookCustomStep> {
        val clean = clean(steps)
        if (clean.isEmpty()) {
            tokens.remove(KEY)
        } else {
            val arr = buildJsonArray {
                clean.forEach { st ->
                    add(buildJsonObject {
                        put("id", st.id); put("period", st.period); put("title", st.title); put("note", st.note)
                    })
                }
            }
            tokens.put(KEY, arr.toString())
        }
        return clean
    }

    /** Adds a step (blank titles are ignored; a full list of [MAX] stays unchanged). */
    fun add(tokens: Tokens, period: String, title: String, note: String = "", nowMs: Long = System.currentTimeMillis()): List<LookCustomStep> {
        val cur = load(tokens)
        val cleanTitle = title.trim().take(MAX_TITLE)
        if (cleanTitle.isEmpty() || cur.size >= MAX) return cur
        var ts = nowMs
        while (cur.any { it.id == "cs_$ts" }) ts++
        val per = if (period == "pm") "pm" else "am"
        return save(tokens, cur + LookCustomStep("cs_$ts", per, cleanTitle, note.trim().take(MAX_NOTE)))
    }

    fun remove(tokens: Tokens, id: String): List<LookCustomStep> = save(tokens, load(tokens).filter { it.id != id })
}

fun skinRoutine(p: LookProfile, customSteps: List<LookCustomStep> = emptyList()): List<LookRoutineStep> {
    val c = p.concerns
    val steps = ArrayList<LookRoutineStep>()
    steps += LookRoutineStep(
        "am_cleanse", "am", "Gentle cleanse", "Sanft reinigen",
        "Lukewarm water and a mild cleanser. Dry or sensitive skin can rinse with water only in the morning.",
        "Lauwarmes Wasser und ein mildes Reinigungsgel. Trockene oder empfindliche Haut kann morgens nur mit Wasser spülen."
    )
    if ("pigmentation" in c || "dullness" in c) steps += LookRoutineStep(
        "am_antiox", "am", "Antioxidant serum", "Antioxidans-Serum",
        "Vitamin C or niacinamide on dry skin, then let it absorb. Start slowly if your skin is sensitive.",
        "Vitamin C oder Niacinamid auf trockener Haut, kurz einziehen lassen. Bei empfindlicher Haut langsam starten."
    )
    steps += LookRoutineStep(
        "am_moist", "am", "Moisturizer", "Feuchtigkeitspflege",
        "Light gel for oily skin, richer cream for dry skin. This protects the skin barrier.",
        "Leichtes Gel bei öliger Haut, reichhaltige Creme bei trockener Haut. Das schützt die Hautbarriere."
    )
    steps += LookRoutineStep(
        "am_spf", "am", "Sunscreen SPF 30+", "Sonnenschutz LSF 30+",
        "About two finger-lengths for face and neck. The most effective step against spots and early aging — every day, also indoors near windows.",
        "Etwa zwei Fingerlängen für Gesicht und Hals. Der wirksamste Schritt gegen Flecken und frühe Hautalterung — jeden Tag, auch am Fenster."
    )
    steps += LookRoutineStep(
        "pm_cleanse", "pm", "Evening cleanse", "Abendreinigung",
        "Remove sunscreen, sweat and dirt. No harsh scrubs and no squeaky-clean feeling.",
        "Sonnenschutz, Schweiß und Schmutz entfernen. Keine groben Peels und kein Spannungsgefühl."
    )
    if ("under_eyes" in c) steps += LookRoutineStep(
        "pm_eye", "pm", "Eye care", "Augenpflege",
        "A gentle eye cream with caffeine or peptides. Sleep and cool compresses help more than strong products.",
        "Eine sanfte Augencreme mit Koffein oder Peptiden. Schlaf und kühle Kompressen helfen mehr als starke Produkte."
    )
    if ("blemishes" in c || "pores" in c) steps += LookRoutineStep(
        "pm_blemish", "pm", "Blemish care", "Pflege bei Unreinheiten",
        "Try a gentle salicylic-acid (BHA) product 2–3 evenings per week, not every day. Do not squeeze spots.",
        "Salicylsäure (BHA) an 2–3 Abenden pro Woche, nicht täglich. Pickel nicht ausdrücken."
    )
    if ("redness" in c) steps += LookRoutineStep(
        "pm_soothe", "pm", "Calming care", "Beruhigende Pflege",
        "Niacinamide or azelaic acid can calm redness. Skip fragrances, essential oils and strong peels.",
        "Niacinamid oder Azelainsäure können Rötungen beruhigen. Duftstoffe, ätherische Öle und starke Peels meiden."
    )
    if ("fine_lines" in c || "pigmentation" in c) steps += LookRoutineStep(
        "pm_renew", "pm", "Renewing care (slow start)", "Zellerneuerung (langsam starten)",
        "A low-strength retinoid 1–2 evenings per week at first. Use very little, moisturize well and never mix with acids on the same night. Skip if pregnant or breastfeeding and ask a doctor or pharmacist first.",
        "Niedrig dosiertes Retinoid anfangs 1–2 Abende pro Woche. Sehr wenig verwenden, gut eincremen und nicht in derselben Nacht mit Säuren mischen. In Schwangerschaft und Stillzeit nicht verwenden und vorher Arzt oder Apotheke fragen."
    )
    if ("dryness" in c || p.skinType == "dry" || p.skinType == "sensitive") steps += LookRoutineStep(
        "pm_barrier", "pm", "Barrier care", "Barrierepflege",
        "Ceramides, squalane or panthenol, fragrance-free. A thin layer of ointment on very dry spots helps overnight.",
        "Ceramide, Squalan oder Panthenol, ohne Duftstoffe. Eine dünne Schicht Salbe auf sehr trockenen Stellen hilft über Nacht."
    )
    steps += LookRoutineStep(
        "pm_moist", "pm", "Moisturizer", "Feuchtigkeitspflege",
        "Lock in moisture while the skin is still slightly damp.",
        "Feuchtigkeit einschließen, solange die Haut noch leicht feucht ist."
    )
    customSteps.forEach { steps += it.asRoutineStep() }
    return steps
}

data class SkinDayProgress(val date: LocalDate, val done: Int, val total: Int) {
    val percent: Int get() = if (total <= 0) 0 else ((done * 100.0) / total).roundToInt().coerceIn(0, 100)
    val complete: Boolean get() = total > 0 && done >= total
}

/** Completion per day for the inclusive last [days] days (oldest first), based on the current routine. */
fun skinRoutineHistory(
    habits: Map<String, Set<String>>, p: LookProfile, today: LocalDate, days: Int = 7,
    customSteps: List<LookCustomStep> = emptyList()
): List<SkinDayProgress> {
    val ids = skinRoutine(p, customSteps).map { it.id }.toSet()
    val span = days.coerceIn(1, 60)
    return (span - 1 downTo 0).map { back ->
        val d = today.minusDays(back.toLong())
        SkinDayProgress(d, habits[d.toString()].orEmpty().count { it in ids }, ids.size)
    }
}

/** Non-essential habits that make a visible difference and take little time. */
fun groomingChecks(p: LookProfile): List<LookCheckItem> {
    val items = ArrayList<LookCheckItem>()
    items += LookCheckItem(
        "gr_teeth", "Brush & floss", "Zähne & Zahnseide",
        "Twice a day, two minutes, plus floss. A clean smile is one of the strongest first impressions.",
        "Zweimal täglich zwei Minuten plus Zahnseide. Ein gepflegtes Lächeln ist einer der stärksten ersten Eindrücke."
    )
    items += LookCheckItem(
        "gr_brows", "Brows tidy", "Augenbrauen pflegen",
        "Only stray hairs outside the natural line. Do not over-pluck — full brows look awake.",
        "Nur einzelne Härchen außerhalb der natürlichen Linie. Nicht überzupfen — volle Brauen wirken wach."
    )
    items += LookCheckItem(
        "gr_nails", "Clean, short nails", "Saubere, kurze Nägel",
        "Short, clean nails and cared-for cuticles. Small detail, big effect.",
        "Kurze, saubere Nägel und gepflegte Nagelhaut. Kleines Detail, große Wirkung."
    )
    if (p.beard != "none" || p.beard.isEmpty() || p.beard == "unsure") items += LookCheckItem(
        "gr_contour", "Beard / hairline contour", "Bart-/Haarlinien-Kontur",
        "Check the neckline and sideburns. A clean contour makes the whole face look sharper.",
        "Halslinie und Koteletten kontrollieren. Eine saubere Kontur lässt das ganze Gesicht klarer wirken."
    )
    items += LookCheckItem(
        "gr_posture", "Open posture", "Aufrechte Haltung",
        "Shoulders relaxed and back, chin level. Two minutes of stretching or a short walk helps.",
        "Schultern locker und hinten, Kinn waagerecht. Zwei Minuten Dehnen oder ein kurzer Spaziergang helfen."
    )
    items += LookCheckItem(
        "gr_sleep", "7–8 h sleep", "7–8 h Schlaf",
        "Sleep is when skin repairs itself. A steady bedtime beats any cream.",
        "Im Schlaf repariert sich die Haut. Eine feste Schlafenszeit wirkt besser als jede Creme."
    )
    return items
}

data class SkinTip(
    val id: String, val category: String, // protect | cleanse | treat | habit
    val titleEn: String, val titleDe: String, val textEn: String, val textDe: String,
    val concerns: List<String> = emptyList()
)

val LOOK_SKIN_TIPS: List<SkinTip> = listOf(
    SkinTip(
        "spf", "protect", "Sunscreen is the foundation", "Sonnenschutz ist die Basis",
        "UV rays cause most visible skin aging and make dark spots darker. Use SPF 30+ every morning and reapply after long sun exposure.",
        "UV-Strahlen verursachen den größten Teil sichtbarer Hautalterung und dunkeln Pigmentflecken nach. Jeden Morgen LSF 30+ und nach langer Sonne nachcremen.",
        listOf("pigmentation", "fine_lines")
    ),
    SkinTip(
        "gentle", "cleanse", "Gentle beats harsh", "Sanft schlägt aggressiv",
        "Harsh scrubs and foaming cleansers can damage the skin barrier and cause more oil or redness. Mild cleansing twice a day is enough.",
        "Grobe Peels und stark schäumende Reiniger können die Hautbarriere schädigen und mehr Öl oder Rötungen auslösen. Milde Reinigung zweimal täglich reicht.",
        listOf("redness", "dryness", "blemishes")
    ),
    SkinTip(
        "slow", "treat", "One new product at a time", "Ein neues Produkt pro Mal",
        "Introduce actives one at a time and start with 2–3 evenings per week. Wait two weeks before adding the next product, so you can tell what helps.",
        "Wirkstoffe einzeln starten, anfangs 2–3 Abende pro Woche. Zwei Wochen warten, bevor das nächste Produkt dazukommt, damit du erkennst, was hilft.",
        listOf("blemishes", "redness", "fine_lines")
    ),
    SkinTip(
        "bha", "treat", "BHA for clogged pores", "BHA bei verstopften Poren",
        "Salicylic acid (BHA) dissolves oil in pores and helps with blemishes and blackheads. Start 2–3 times per week and skip it on peeling or irritated skin.",
        "Salicylsäure (BHA) löst Öl in den Poren und hilft bei Unreinheiten und Mitessern. 2–3 Mal pro Woche starten und bei Schuppen oder Reizung pausieren.",
        listOf("blemishes", "pores")
    ),
    SkinTip(
        "niacinamide", "treat", "Niacinamide is a good all-rounder", "Niacinamid ist ein guter Allrounder",
        "2–5 % niacinamide can support the barrier, calm redness and balance oil. It fits most skin types and combines well with most routines.",
        "2–5 % Niacinamid kann die Barriere unterstützen, Rötungen beruhigen und Öl balancieren. Es passt zu den meisten Hauttypen und kombiniert sich gut.",
        listOf("oily", "redness", "pores", "dullness")
    ),
    SkinTip(
        "moisture", "treat", "Moisture for every skin type", "Feuchtigkeit für jeden Hauttyp",
        "Oily skin also needs moisturizer — dehydrated skin often produces more oil. Pick a light gel for oily skin and ceramides for dry skin.",
        "Auch ölige Haut braucht Feuchtigkeit — ausgetrocknete Haut produziert oft mehr Öl. Leichtes Gel bei öliger Haut, Ceramide bei trockener Haut.",
        listOf("dryness", "oily", "sensitive")
    ),
    SkinTip(
        "hands", "habit", "Hands off spots", "Finger weg von Pickeln",
        "Picking and squeezing makes inflammation last longer and often leaves dark marks or scars. A hydrocolloid patch helps the urge to touch.",
        "Ausdrücken verlängert die Entzündung und hinterlässt oft dunkle Flecken oder Narben. Ein Hydrokolloid-Pflaster hilft gegen den Drang, anzufassen.",
        listOf("blemishes", "pigmentation")
    ),
    SkinTip(
        "pillow", "habit", "Clean pillowcase & phone", "Sauberer Kissenbezug & Handy",
        "Oil, sweat and bacteria collect on pillowcases and phone screens. Change the pillowcase every few days and clean your phone regularly.",
        "Öl, Schweiß und Bakterien sammeln sich auf Kissenbezügen und Displays. Kissenbezug alle paar Tage wechseln und das Handy regelmäßig reinigen.",
        listOf("blemishes", "pores")
    ),
    SkinTip(
        "sleep", "habit", "Sleep is skin care", "Schlaf ist Hautpflege",
        "Skin repairs itself overnight. Seven to eight hours and a steady bedtime improve tone and under-eye shadows more than most creams.",
        "Die Haut repariert sich über Nacht. Sieben bis acht Stunden und eine feste Schlafenszeit verbessern Teint und Augenringe mehr als die meisten Cremes.",
        listOf("under_eyes", "dullness")
    ),
    SkinTip(
        "smoking", "habit", "Skip smoke and too much alcohol", "Rauch und zu viel Alkohol meiden",
        "Smoking and regular heavy drinking reduce blood flow to the skin and speed up visible aging. Less is one of the most effective free upgrades.",
        "Rauchen und regelmäßig viel Alkohol verringern die Durchblutung der Haut und beschleunigen sichtbare Alterung. Weniger ist eines der wirksamsten kostenlosen Upgrades.",
        listOf("dullness", "fine_lines")
    ),
    SkinTip(
        "diet", "habit", "Steady blood sugar helps", "Stabiler Blutzucker hilft",
        "Protein, vegetables and healthy fats at meals keep energy steady. This is not a cure for acne, but many people see calmer skin with a balanced diet.",
        "Protein, Gemüse und gesunde Fette bei den Mahlzeiten halten den Energiepegel stabil. Das heilt keine Akne, aber viele sehen mit ausgewogener Ernährung ruhigere Haut.",
        listOf("blemishes", "dullness")
    ),
    SkinTip(
        "doctor", "protect", "Know when to see a doctor", "Wann du zum Arzt solltest",
        "See a dermatologist for painful deep spots, sudden many new moles, a mole that changes colour/shape/bleeds, or skin problems that do not improve after 8–12 weeks. This app cannot diagnose skin disease.",
        "Bei schmerzhaften tiefen Knoten, plötzlich vielen neuen Muttermalen, einem Muttermal, das Farbe/Form ändert oder blutet, oder Beschwerden ohne Besserung nach 8–12 Wochen zur Dermatologin/zum Dermatologen. Die App kann keine Hauterkrankung diagnostizieren.",
        listOf("blemishes", "pigmentation")
    ),
    SkinTip(
        "retinoid", "treat", "Retinoids need patience", "Retinoide brauchen Geduld",
        "Start low, twice a week, and use moisturizer before and after. Peeling and a little redness in the first weeks are common; stop if it burns. Not in pregnancy or breastfeeding without medical advice.",
        "Niedrig starten, zweimal pro Woche, und vorher sowie nachher eincremen. Schuppen und leichte Rötung in den ersten Wochen sind normal; bei Brennen stoppen. Nicht in Schwangerschaft oder Stillzeit ohne ärztlichen Rat.",
        listOf("fine_lines", "pigmentation")
    )
)

/** Tips sorted so concerns from the profile come first; all general tips stay available. */
fun skinTipsFor(p: LookProfile): List<SkinTip> {
    val c = p.concerns.toSet()
    val extraType = when (p.skinType) { "dry" -> "dryness"; "oily", "combination" -> "oily"; "sensitive" -> "sensitive"; else -> "" }
    fun relevant(t: SkinTip) = t.concerns.any { it in c || (extraType.isNotEmpty() && it == extraType) }
    return LOOK_SKIN_TIPS.sortedWith(compareByDescending<SkinTip> { relevant(it) }.thenBy { it.id })
}

// ---------------------------------------------------------------------------
// Daily tips (Overview "Tipp des Tages")
// ---------------------------------------------------------------------------

data class DailyLookTip(
    val id: String, val category: String, val titleEn: String, val titleDe: String, val textEn: String, val textDe: String
)

val LOOK_DAILY_TIPS: List<DailyLookTip> = listOf(
    DailyLookTip("t1", "skin", "SPF first", "LSF zuerst", "Sunscreen every morning is the cheapest anti-aging step — even on cloudy days.", "Sonnenschutz jeden Morgen ist der günstigste Anti-Aging-Schritt — auch bei Wolken."),
    DailyLookTip("t2", "grooming", "The 2-minute rule", "Die 2-Minuten-Regel", "Clean nails, tidy brows, fresh breath: tiny details that change the first impression.", "Saubere Nägel, gepflegte Brauen, frischer Atem: kleine Details, die den ersten Eindruck ändern."),
    DailyLookTip("t3", "hair", "Bring a reference photo", "Referenzfoto mitbringen", "Barbers and stylists guess less when you show two photos: one front, one side.", "Friseure raten weniger, wenn du zwei Fotos zeigst: einmal vorne, einmal seitlich."),
    DailyLookTip("t4", "style", "Fit beats brand", "Passform schlägt Marke", "Well-fitting clothes look better than expensive clothes that are too tight or too loose.", "Gut sitzende Kleidung wirkt besser als teure Kleidung, die zu eng oder zu weit ist."),
    DailyLookTip("t5", "form", "Same light, same spot", "Gleiches Licht, gleicher Platz", "Progress photos only show real change when light, distance and angle stay the same.", "Fortschrittsfotos zeigen echte Veränderung nur, wenn Licht, Abstand und Winkel gleich bleiben."),
    DailyLookTip("t6", "skin", "Damp is enough", "Feucht ist genug", "Apply moisturizer to slightly damp skin — it locks in water instead of sealing dry skin.", "Feuchtigkeitscreme auf leicht feuchte Haut auftragen — so wird Wasser eingeschlossen statt trockene Haut versiegelt."),
    DailyLookTip("t7", "hair", "Cut with your texture", "Mit deiner Haarstruktur gehen", "Curly hair needs different cuts than straight hair. Work with your texture, not against it.", "Lockiges Haar braucht andere Schnitte als glattes. Arbeite mit deiner Struktur, nicht dagegen."),
    DailyLookTip("t8", "grooming", "Teeth: two minutes, twice", "Zähne: zweimal zwei Minuten", "A soft brush, two minutes, twice a day and floss once. The smile shows in every photo.", "Weiche Bürste, zweimal zwei Minuten täglich und einmal Zahnseide. Das Lächeln sieht man auf jedem Foto."),
    DailyLookTip("t9", "style", "One accent per outfit", "Ein Akzent pro Outfit", "Keep the rest calm: one strong colour or one statement piece is enough.", "Der Rest bleibt ruhig: Eine kräftige Farbe oder ein Statement-Stück reicht."),
    DailyLookTip("t10", "skin", "Do not over-wash", "Nicht zu viel waschen", "Squeaky-clean skin is often a damaged barrier. Mild cleansing twice a day is enough.", "Quietschsaubere Haut ist oft eine geschädigte Barriere. Milde Reinigung zweimal täglich reicht."),
    DailyLookTip("t11", "form", "Measure, don't guess", "Messen statt raten", "Waist, chest and arm once a month show progress that the scale hides.", "Taille, Brust und Arm einmal im Monat zeigen Fortschritt, den die Waage versteckt."),
    DailyLookTip("t12", "grooming", "Posture is free", "Haltung ist kostenlos", "Shoulders back, chin level, phone at eye height. It changes how your jawline reads.", "Schultern zurück, Kinn waagerecht, Handy auf Augenhöhe. Das verändert, wie deine Kieferlinie wirkt."),
    DailyLookTip("t13", "hair", "Less product, more roots", "Weniger Produkt, mehr Ansatz", "Use a little product on damp hair and lift the roots while drying. Volume starts at the scalp.", "Wenig Produkt in feuchtes Haar geben und den Ansatz beim Föhnen anheben. Volumen beginnt an der Kopfhaut."),
    DailyLookTip("t14", "skin", "Change the pillowcase", "Kissenbezug wechseln", "Change it every few days. Oil and sweat from hair and face stay in the fabric.", "Alle paar Tage wechseln. Öl und Schweiß aus Haar und Gesicht bleiben im Stoff."),
    DailyLookTip("t15", "style", "Colour near the face", "Farbe nah am Gesicht", "The colour closest to your face matters most. Hold fabric under your chin in daylight to test it.", "Die Farbe direkt am Gesicht zählt am meisten. Halte den Stoff im Tageslicht unter das Kinn."),
    DailyLookTip("t16", "form", "Consistency beats intensity", "Konstanz schlägt Intensität", "Three steady sessions a week and a monthly photo check show more than one hard week.", "Drei regelmäßige Einheiten pro Woche und ein monatlicher Fotocheck bringen mehr als eine harte Woche."),
    DailyLookTip("t17", "grooming", "Brows frame the eyes", "Brauen rahmen die Augen", "Only clean up stray hairs outside the natural shape. Over-plucking looks tired.", "Nur einzelne Härchen außerhalb der natürlichen Form entfernen. Überzupfen wirkt müde."),
    DailyLookTip("t18", "skin", "Sleep is the night shift", "Schlaf ist die Nachtschicht", "Seven to eight hours of sleep help your skin more than most extra creams.", "Sieben bis acht Stunden Schlaf helfen deiner Haut mehr als die meisten zusätzlichen Cremes.")
)

fun dailyLookTip(today: LocalDate): DailyLookTip {
    val idx = Math.floorMod(today.dayOfYear - 1, LOOK_DAILY_TIPS.size)
    return LOOK_DAILY_TIPS[idx]
}

fun lookHabitsDoneOn(habits: Map<String, Set<String>>, date: LocalDate): Set<String> = habits[date.toString()].orEmpty()

/** Share of the 9 important profile answers that are filled, 0..100. Notes and glasses do not count. */
fun lookProfileCompleteness(p: LookProfile): Int {
    val filled = listOf(
        p.faceShape.isNotBlank(), p.skinType.isNotBlank(), p.concerns.isNotEmpty(), p.hairTexture.isNotBlank(),
        p.hairLength.isNotBlank(), p.hairEffort.isNotBlank(), p.styleGoal.isNotBlank(), p.undertone.isNotBlank(),
        p.beard.isNotBlank()
    ).count { it }
    return filled * 100 / 9
}

/**
 * Consecutive days with the full skin routine done, ending today (or yesterday while today is still open).
 * The streak does not drop to zero in the morning before the evening steps are ticked.
 */
fun lookRoutineStreak(
    habits: Map<String, Set<String>>, p: LookProfile, today: LocalDate, customSteps: List<LookCustomStep> = emptyList()
): Int {
    val ids = skinRoutine(p, customSteps).map { it.id }.toSet()
    if (ids.isEmpty()) return 0
    fun complete(d: LocalDate) = ids.all { it in lookHabitsDoneOn(habits, d) }
    var day = if (complete(today)) today else today.minusDays(1)
    var streak = 0
    while (streak < 366 && complete(day)) {
        streak++
        day = day.minusDays(1)
    }
    return streak
}

/** Adherence of the inclusive last [days] days (from the first recorded day at most) in percent, 0..100. */
fun skinAdherence(
    habits: Map<String, Set<String>>, p: LookProfile, today: LocalDate, days: Int = 7,
    customSteps: List<LookCustomStep> = emptyList()
): Int {
    val ids = skinRoutine(p, customSteps).map { it.id }.toSet()
    if (ids.isEmpty() || habits.isEmpty()) return 0
    val first = habits.keys.minOfOrNull { it }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return 0
    val windowStart = today.minusDays((days - 1).coerceAtLeast(0).toLong())
    var start = if (first.isAfter(windowStart)) first else windowStart
    if (start.isAfter(today)) start = today
    val span = (ChronoUnit.DAYS.between(start, today).toInt() + 1).coerceAtLeast(1)
    var done = 0
    for (i in 0 until span) {
        val d = start.plusDays(i.toLong()).toString()
        done += habits[d].orEmpty().count { it in ids }
    }
    return ((done * 100.0) / (ids.size * span)).roundToInt().coerceIn(0, 100)
}

// ---------------------------------------------------------------------------
// Form progress (photos, measurements, training consistency)
// ---------------------------------------------------------------------------

data class MetricDelta(val first: Double, val latest: Double, val delta: Double)
data class FormCheck(
    val score: Int? = null,
    val trainingScore: Int? = null,
    val measurementScore: Int? = null,
    val checkinScore: Int? = null,
    val sessionsLast28: Int = 0,
    val weeklyGoal: Int = 3,
    val photosLast30: Int = 0,
    val measurementsLast60: Int = 0,
    val latestWeightKg: Double? = null,
    val weightChange30d: Double? = null,
    val measurementDeltas: Map<String, MetricDelta> = emptyMap()
)

fun measurementValue(m: Measurement, key: String): Double = when (key) {
    "waist" -> m.waistCm; "hip" -> m.hipCm; "chest" -> m.chestCm; "neck" -> m.neckCm; "arm" -> m.armCm; else -> 0.0
}

private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0

/** Parsed measurement sheet input; invalid non-blank values and dates are reported instead of silently dropped. */
data class LookMeasureInput(
    val date: String?, val waist: Double?, val hip: Double?, val chest: Double?, val neck: Double?, val arm: Double?,
    val invalidDate: Boolean, val invalidValue: Boolean, val anyValue: Boolean
) {
    val canSave: Boolean get() = date != null && !invalidDate && !invalidValue && anyValue
}

/** Parses the measurement sheet. Blank fields are skipped, non-blank values outside 20..300 cm are flagged. */
fun parseLookMeasureInput(
    dateRaw: String, waistRaw: String, hipRaw: String, chestRaw: String, neckRaw: String, armRaw: String,
    today: LocalDate = LocalDate.now()
): LookMeasureInput {
    fun parse(raw: String): Pair<Double?, Boolean> {
        val t = raw.trim()
        if (t.isEmpty()) return null to false
        val v = t.replace(',', '.').toDoubleOrNull()
        return if (v != null && v.isFinite() && v in 20.0..300.0) v to false else null to true
    }
    val waist = parse(waistRaw); val hip = parse(hipRaw); val chest = parse(chestRaw)
    val neck = parse(neckRaw); val arm = parse(armRaw)
    val date = ProgressPhotos.validDate(dateRaw, today)
    val invalidValue = listOf(waist, hip, chest, neck, arm).any { it.second }
    val any = listOf(waist, hip, chest, neck, arm).any { it.first != null }
    return LookMeasureInput(
        date = date, waist = waist.first, hip = hip.first, chest = chest.first, neck = neck.first, arm = arm.first,
        invalidDate = date == null, invalidValue = invalidValue, anyValue = any
    )
}

/** Earliest progress photo by the date it shows (backfilled photos sort by that date, not by upload time). */
fun progressPhotoOldest(photos: List<ProgressPhoto>): ProgressPhoto? =
    photos.minWithOrNull(compareBy<ProgressPhoto> { it.date }.thenBy { it.ts }.thenBy { it.id })

/** Latest progress photo by the date it shows. */
fun progressPhotoNewest(photos: List<ProgressPhoto>): ProgressPhoto? =
    photos.maxWithOrNull(compareBy<ProgressPhoto> { it.date }.thenBy { it.ts }.thenBy { it.id })

/** Latest progress photo by shown date whose image file still exists (default check: local file). */
fun progressPhotoNewestAvailable(
    photos: List<ProgressPhoto>, exists: (String) -> Boolean = { it.isNotBlank() && java.io.File(it).isFile }
): ProgressPhoto? = progressPhotoNewest(photos.filter { exists(it.path) })

/**
 * Front photo for AI try-ons and face previews: the newest saved analysis photo that still exists,
 * otherwise the pending draft front photo when it exists, otherwise blank. Never returns a missing file.
 */
fun lookFaceSourcePath(
    analyses: List<LookAnalysis>, draft: LookDraft,
    exists: (String) -> Boolean = { it.isNotBlank() && java.io.File(it).isFile }
): String {
    analyses.sortedByDescending { it.createdTs }.forEach { a -> if (exists(a.frontPath)) return a.frontPath }
    return draft.frontPath.takeIf { exists(it) }.orEmpty()
}

/**
 * Transparent form progress check: training consistency (last 28 days vs weekly goal),
 * measurement routine (completeness + regularity) and photo check-ins (last 30 days).
 * It scores the tracking habit, not how attractive a body is. Null when there is no data.
 */
fun lookFormCheck(
    measurements: List<Measurement>, body: List<Body>, workouts: List<Workout>, photos: List<ProgressPhoto>,
    today: LocalDate, workoutGoal: Int
): FormCheck {
    val goal = workoutGoal.coerceAtLeast(1)
    val from28 = today.minusDays(27).toString()
    val to = today.toString()
    val recentWorkouts = workouts.count { it.date in from28..to }
    val trainingScore = if (workouts.isEmpty()) null else ((recentWorkouts * 100.0) / (goal * 4)).roundToInt().coerceIn(0, 100)

    val measurementScore = if (measurements.isEmpty()) null else {
        val latest = measurements.maxWithOrNull(compareBy<Measurement> { it.ts }.thenBy { it.id })
        val fields = listOf("waist", "hip", "chest", "neck", "arm").count { key -> latest?.let { measurementValue(it, key) > 0.0 } == true }
        val from60 = today.minusDays(59).toString()
        val recent = measurements.count { it.date in from60..to }
        (((fields / 5.0) * 60.0) + (minOf(1.0, recent / 4.0) * 40.0)).roundToInt().coerceIn(0, 100)
    }

    val from30 = today.minusDays(29).toString()
    val photosLast30 = photos.count { it.date in from30..to }
    val checkinScore = if (photos.isEmpty()) null else {
        if (photosLast30 > 0) (30 + photosLast30 * 20).coerceAtMost(100) else 20
    }

    val parts = listOfNotNull(
        trainingScore?.let { it to 0.40 }, measurementScore?.let { it to 0.30 }, checkinScore?.let { it to 0.30 }
    )
    val score = if (parts.isEmpty()) null else (parts.sumOf { it.first * it.second } / parts.sumOf { it.second }).roundToInt().coerceIn(0, 100)

    val weights = body.filter { it.weightKg != null && it.weightKg > 0.0 }.sortedBy { it.ts }
    val latestWeight = weights.lastOrNull()?.weightKg
    val zone = ZoneId.systemDefault()
    val recentWeights = weights.filter {
        val d = Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate()
        !d.isBefore(today.minusDays(29)) && !d.isAfter(today)
    }
    val weightChange = if (recentWeights.size >= 2) round1(recentWeights.last().weightKg!! - recentWeights.first().weightKg!!) else null

    val sortedM = measurements.sortedWith(compareBy<Measurement> { it.ts }.thenBy { it.id })
    val deltas = LinkedHashMap<String, MetricDelta>()
    listOf("waist", "hip", "chest", "neck", "arm").forEach { key ->
        val vals = sortedM.mapNotNull { m -> measurementValue(m, key).takeIf { it > 0.0 } }
        if (vals.size >= 2) {
            val first = vals.first(); val last = vals.last()
            deltas[key] = MetricDelta(round1(first), round1(last), round1(last - first))
        }
    }

    return FormCheck(
        score = score, trainingScore = trainingScore, measurementScore = measurementScore, checkinScore = checkinScore,
        sessionsLast28 = recentWorkouts, weeklyGoal = goal, photosLast30 = photosLast30,
        measurementsLast60 = measurements.count { it.date in today.minusDays(59).toString()..to },
        latestWeightKg = latestWeight, weightChange30d = weightChange, measurementDeltas = deltas
    )
}

// ---------------------------------------------------------------------------
// Physique check (honest AI estimate from progress photos)
// ---------------------------------------------------------------------------

/** Tip categories the physique check may use. */
val PHYSIQUE_TIP_CATEGORIES = listOf("muscle", "training", "leaning", "nutrition", "posture", "recovery")

/** Eight physique scores, each 0..100. [overall] weights visible muscle, leanness and proportions. */
data class PhysiqueScores(
    val muscle: Int = 0, val definition: Int = 0, val shoulders: Int = 0, val chest: Int = 0,
    val arms: Int = 0, val core: Int = 0, val legs: Int = 0, val posture: Int = 0
) {
    val overall: Int
        get() = ((muscle.coerceIn(0, 100) * 20 + definition.coerceIn(0, 100) * 18 +
            shoulders.coerceIn(0, 100) * 14 + chest.coerceIn(0, 100) * 10 + arms.coerceIn(0, 100) * 10 +
            core.coerceIn(0, 100) * 12 + legs.coerceIn(0, 100) * 8 + posture.coerceIn(0, 100) * 8) / 100.0)
            .roundToInt().coerceIn(0, 100)

    /** Ordered for bars and overview cards. */
    fun parts(): List<ScorePart> = listOf(
        ScorePart("muscle", muscle), ScorePart("definition", definition), ScorePart("shoulders", shoulders),
        ScorePart("chest", chest), ScorePart("arms", arms), ScorePart("core", core),
        ScorePart("legs", legs), ScorePart("posture", posture)
    )

    internal fun toJson(): JsonObject = buildJsonObject {
        put("muscle", muscle.coerceIn(0, 100)); put("definition", definition.coerceIn(0, 100))
        put("shoulders", shoulders.coerceIn(0, 100)); put("chest", chest.coerceIn(0, 100))
        put("arms", arms.coerceIn(0, 100)); put("core", core.coerceIn(0, 100))
        put("legs", legs.coerceIn(0, 100)); put("posture", posture.coerceIn(0, 100))
    }
}

/**
 * Honest AI physique check of one progress photo: scores, 1..10 rating, summary, strengths,
 * concrete tips and a detailed visual description (used by the Look AI chat).
 */
data class PhysiqueAnalysis(
    val id: String, val createdTs: Long, val date: String, val photoPath: String,
    val scores: PhysiqueScores = PhysiqueScores(),
    /** Honest overall physique rating for the photo, 1.0..10.0; null when the model gave none. */
    val rating: Double? = null, val ratingText: String = "",
    val summary: String = "", val strengths: List<String> = emptyList(), val tips: List<LookTip> = emptyList(),
    /** Detailed factual description of what is visible in the photo. */
    val visualDescription: String = ""
) {
    val overall: Int get() = scores.overall
}

data class PhysiqueAnalysisUpdate(val list: List<PhysiqueAnalysis>, val dropped: List<PhysiqueAnalysis>)

private fun physiqueScoresFrom(o: JsonObject?): PhysiqueScores? {
    o ?: return null
    val vals = linkedMapOf(
        "muscle" to o.int("muscle"), "definition" to o.int("definition"), "shoulders" to o.int("shoulders"),
        "chest" to o.int("chest"), "arms" to o.int("arms"), "core" to o.int("core"),
        "legs" to o.int("legs"), "posture" to o.int("posture")
    )
    val present = vals.values.filterNotNull()
    if (present.size < 4) return null
    val avg = present.average().roundToInt()
    fun v(k: String) = (vals[k] ?: avg).coerceIn(0, 100)
    return PhysiqueScores(
        muscle = v("muscle"), definition = v("definition"), shoulders = v("shoulders"), chest = v("chest"),
        arms = v("arms"), core = v("core"), legs = v("legs"), posture = v("posture")
    )
}

private fun physiqueTipsFrom(a: JsonArray?): List<LookTip> = a?.mapNotNull { el ->
    val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
    val title = o.str("title").trim().take(120)
    val text = o.str("text").trim().take(420)
    if (title.isBlank() && text.isBlank()) return@mapNotNull null
    LookTip(
        category = o.str("category").trim().lowercase(Locale.ROOT).takeIf { it in PHYSIQUE_TIP_CATEGORIES } ?: "training",
        title = title.ifBlank { text.take(60) }, text = text, priority = (o.int("priority") ?: 2).coerceIn(1, 3)
    )
}?.distinctBy { it.title + "|" + it.text }?.take(10).orEmpty()

private fun PhysiqueAnalysis.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("createdTs", createdTs); put("date", date); put("photoPath", photoPath)
    put("scores", scores.toJson())
    rating?.let { put("rating", it) }
    if (ratingText.isNotBlank()) put("ratingText", ratingText.take(500))
    put("summary", summary.take(600))
    put("strengths", buildJsonArray { strengths.take(6).forEach { add(it.take(220)) } })
    put("tips", buildJsonArray {
        tips.take(10).forEach { t ->
            add(buildJsonObject {
                put("category", t.category); put("title", t.title); put("text", t.text); put("priority", t.priority)
            })
        }
    })
    if (visualDescription.isNotBlank()) put("visualDescription", visualDescription.take(1400))
}

private fun physiqueAnalysisFrom(o: JsonObject): PhysiqueAnalysis? {
    val id = o.str("id").takeIf { it.isNotBlank() } ?: return null
    val date = o.str("date").takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess } ?: return null
    val scores = physiqueScoresFrom(o.obj("scores")) ?: return null
    val rating = o.dbl("rating")?.takeIf { it in 1.0..10.0 }
    return PhysiqueAnalysis(
        id = id, createdTs = o.lng("createdTs"), date = date, photoPath = o.str("photoPath"), scores = scores,
        rating = rating, ratingText = if (rating != null) o.str("ratingText").take(500) else "",
        summary = o.str("summary").take(600),
        strengths = stringList(o.arr("strengths")).map { it.take(220) }.take(6),
        tips = physiqueTipsFrom(o.arr("tips")), visualDescription = o.str("visualDescription").take(1400)
    )
}

/**
 * Physique check history in the token `look_physique_checks` (newest first, at most [MAX]).
 * The source photo stays a normal progress photo; deleting a check never deletes that photo.
 */
object LookPhysiqueStore {
    const val KEY = "look_physique_checks"
    const val MAX = 8

    fun load(tokens: Tokens): List<PhysiqueAnalysis> {
        val raw = tokens.str(KEY)?.takeIf { it.isNotBlank() } ?: return emptyList()
        val arr = runCatching { Json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el -> runCatching { physiqueAnalysisFrom(el.jsonObject) }.getOrNull() }
            .distinctBy { it.id }.sortedByDescending { it.createdTs }.take(MAX)
    }

    private fun write(tokens: Tokens, list: List<PhysiqueAnalysis>) {
        val arr = buildJsonArray { list.forEach { add(it.toJson()) } }
        tokens.put(KEY, arr.toString())
    }

    /** Adds [a] and returns the kept list plus entries dropped by the history limit. */
    fun add(tokens: Tokens, a: PhysiqueAnalysis): PhysiqueAnalysisUpdate {
        val all = (listOf(a) + load(tokens).filter { it.id != a.id }).sortedByDescending { it.createdTs }
        val kept = all.take(MAX)
        val dropped = all.drop(MAX)
        write(tokens, kept)
        return PhysiqueAnalysisUpdate(kept, dropped)
    }

    /** Removes one entry; the returned entry holds no photo to delete (the progress photo stays). */
    fun remove(tokens: Tokens, id: String): Pair<List<PhysiqueAnalysis>, PhysiqueAnalysis?> {
        val old = load(tokens)
        val removed = old.firstOrNull { it.id == id }
        val next = old.filter { it.id != id }
        write(tokens, next)
        return next to removed
    }

    fun clear(tokens: Tokens) { tokens.remove(KEY) }
}

// ---------------------------------------------------------------------------
// Overall view and next steps
// ---------------------------------------------------------------------------

data class LookOverview(
    val overall: Int? = null,
    val faceScore: Int? = null,
    val faceDelta: Int? = null,
    val formScore: Int? = null,
    val skinScore: Int? = null,
    val skinAdherence: Int = 0,
    val strongest: String? = null,
    val focus: String? = null
)

/** Mixes the latest face analysis (55 %), form progress (25 %) and skin routine (20 %); missing parts are skipped. */
fun lookOverview(
    analyses: List<LookAnalysis>, form: FormCheck, habits: Map<String, Set<String>>, profile: LookProfile, today: LocalDate,
    customSteps: List<LookCustomStep> = emptyList()
): LookOverview {
    val sorted = analyses.sortedByDescending { it.createdTs }
    val latest = sorted.firstOrNull()
    val face = latest?.overall
    val faceDelta = if (sorted.size >= 2) sorted[0].overall - sorted[1].overall else null
    val adherence = skinAdherence(habits, profile, today, customSteps = customSteps)
    val skin = when {
        latest != null && adherence > 0 -> ((latest.scores.skin + adherence) / 2.0).roundToInt()
        latest != null -> latest.scores.skin
        adherence > 0 -> adherence
        else -> null
    }
    val parts = ArrayList<Pair<String, Int>>()
    if (face != null) parts += "face" to face
    if (form.score != null) parts += "form" to form.score
    if (skin != null) parts += "skin" to skin
    val weights = mapOf("face" to 0.55, "form" to 0.25, "skin" to 0.20)
    val overall = if (parts.isEmpty()) null else {
        (parts.sumOf { it.second * (weights[it.first] ?: 0.0) } / parts.sumOf { weights[it.first] ?: 0.0 }).roundToInt().coerceIn(0, 100)
    }
    return LookOverview(
        overall = overall, faceScore = face, faceDelta = faceDelta, formScore = form.score, skinScore = skin,
        skinAdherence = adherence,
        strongest = if (parts.size >= 2) parts.maxByOrNull { it.second }?.first else null,
        focus = if (parts.size >= 2) parts.minByOrNull { it.second }?.first else null
    )
}

/** Short action ids for the overview "next steps"; the UI maps them to localized text and sections. */
fun lookNextStepIds(
    profile: LookProfile, analyses: List<LookAnalysis>, habits: Map<String, Set<String>>, today: LocalDate,
    formPhotos: Int, measurementCount: Int, customSteps: List<LookCustomStep> = emptyList()
): List<String> {
    val out = ArrayList<String>()
    if (analyses.isEmpty()) out += "face_scan"
    if (profile.faceShape.isBlank() || profile.hairTexture.isBlank()) out += "profile"
    val done = lookHabitsDoneOn(habits, today)
    val steps = skinRoutine(profile, customSteps)
    if (steps.any { it.id !in done }) out += "skin_today"
    if (formPhotos < 2) out += "form_photo"
    if (measurementCount == 0) out += "form_measure"
    val latest = analyses.maxByOrNull { it.createdTs }
    if (analyses.size == 1) {
        out += "face_progress"
    } else if (analyses.size >= 2 && latest != null) {
        val age = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(latest.date), today) }.getOrDefault(0)
        if (age >= 30) out += "face_recheck"
    }
    if (out.size < 4 && profile.hairEffort.isBlank()) out += "hair_profile"
    return out.take(4)
}

// ---------------------------------------------------------------------------
// Hairstyle library and matching
// ---------------------------------------------------------------------------

data class HairStyle(
    val id: String, val nameEn: String, val nameDe: String,
    val descEn: String, val descDe: String,
    val barberEn: String, val barberDe: String,
    val careEn: String, val careDe: String,
    val faceShapes: List<String>, val avoidFaces: List<String>,
    val textures: List<String>, val length: String, val effort: String,
    val vibes: List<String>, val glyph: String
)

private val ALL_TEXTURES = listOf("straight", "wavy", "curly", "coily")
private val ALL_FACES = LOOK_FACE_SHAPES

val LOOK_HAIR_STYLES: List<HairStyle> = listOf(
    HairStyle(
        "textured_crop", "Textured Crop", "Textured Crop",
        "Short on the sides with a messy, textured top. Fresh, low-maintenance and easy to style.",
        "Kurz an den Seiten, oben locker und strukturiert. Frisch, pflegeleicht und schnell gestylt.",
        "Short on the sides (scissors or low fade), 4–6 cm on top with texture. Light fringe in front, not a straight line.",
        "Kurz an den Seiten (Scissor oder Low Fade), oben 4–6 cm lassen und mit Textur schneiden. Vorne leichte Fransen, die nicht zu gerade sitzen.",
        "Matte Paste or sea-salt spray on damp hair, scrunch with fingers and let it dry naturally.",
        "Matte Paste oder Meersalz-Spray in feuchtes Haar, mit den Fingern kneten und lufttrocknen lassen.",
        listOf("oval", "round", "square", "heart", "diamond"), listOf("oblong"),
        listOf("straight", "wavy", "curly"), "short", "low", listOf("clean", "modern"), "crop"
    ),
    HairStyle(
        "buzz_cut", "Buzz Cut", "Buzz Cut",
        "Very short all over. Clean, bold and zero styling time — it puts the focus on face and jawline.",
        "Rundum sehr kurz. Klar, mutig und ohne Styling-Zeit — das Gesicht und die Kieferlinie stehen im Fokus.",
        "One length all over: 3 mm on top and 1–2 mm on the sides. Ask for a soft fade on the hairline so it grows out neatly.",
        "Eine Länge überall: 3 mm oben, 1–2 mm an den Seiten. Eine weiche Fade an der Haarlinie fragen, damit es sauber herauswächst.",
        "Almost no care. Moisturize the scalp and use SPF on the head in strong sun.",
        "Fast keine Pflege. Kopfhaut eincremen und bei starker Sonne Sonnenschutz auf dem Kopf auftragen.",
        listOf("oval", "square", "diamond"), listOf("round", "heart"),
        ALL_TEXTURES, "short", "low", listOf("clean", "edgy"), "buzz"
    ),
    HairStyle(
        "crew_cut", "Crew Cut", "Crew Cut",
        "Classic short cut, slightly longer on top and tapered at the sides. Works at the office and in the gym.",
        "Klassischer Kurzhaarschnitt, oben etwas länger und an den Seiten verjüngt. Passt ins Büro und ins Gym.",
        "2–4 cm on top, tapered sides, squared or soft front. Keep the neckline natural, not too high.",
        "2–4 cm oben, verjüngte Seiten, gerade oder weiche Front. Die Halslinie natürlich halten, nicht zu hoch.",
        "A tiny amount of matte styling cream or nothing at all. Towel-dry and go.",
        "Etwas matte Stylingcreme oder gar nichts. Handtuchtrocken und los.",
        listOf("oval", "round", "square", "heart", "diamond", "oblong"), emptyList(),
        listOf("straight", "wavy"), "short", "low", listOf("clean", "classic"), "crew"
    ),
    HairStyle(
        "french_crop", "French Crop", "French Crop",
        "Short sides with a straight fringe across the forehead. Modern and forgiving on the hairline.",
        "Kurze Seiten mit gerader Fransen über der Stirn. Modern und verzeiht eine hohe Haarlinie.",
        "Fade or taper on the sides, fringe just above the brows. Blend the top into the sides, no hard shelf.",
        "Fade oder Taper an den Seiten, Franse knapp über den Brauen. Oben weich in die Seiten übergehen lassen, keine harte Kante.",
        "Blow-dry the fringe forward, finish with matte clay or texture powder.",
        "Die Franse nach vorne föhnen, mit mattem Clay oder Texturpuder fixieren.",
        listOf("oval", "oblong", "round", "heart", "diamond"), listOf("square"),
        listOf("straight", "wavy", "curly"), "short", "low", listOf("modern", "clean"), "french"
    ),
    HairStyle(
        "side_part", "Side Part", "Seitenscheitel",
        "Tidy, timeless and sharp. A clean side part adds structure and looks good with glasses or a beard.",
        "Ordentlich, zeitlos und scharf. Ein klarer Seitenscheitel gibt Struktur und passt zu Brille oder Bart.",
        "Scissor cut or taper on the sides, 5–8 cm on top. Part on the natural side, keep the front slightly swept.",
        "Scherenschnitt oder Taper an den Seiten, 5–8 cm oben. Scheitel auf der natürlichen Seite, die Front leicht seitlich kämmen.",
        "Blow-dry with a round brush or comb, set with a small amount of pomade or cream.",
        "Mit Rundbürste oder Kamm föhnen, mit wenig Pomade oder Creme fixieren.",
        listOf("oval", "round", "square", "heart", "diamond", "oblong"), emptyList(),
        listOf("straight", "wavy"), "medium", "medium", listOf("classic", "clean"), "side"
    ),
    HairStyle(
        "quiff", "Quiff", "Quiff",
        "Volume on top, swept up and back. Adds height and presence, especially with a taper on the sides.",
        "Volumen oben, nach oben und hinten gekämmt. Gibt Größe und Präsenz, besonders mit Taper an den Seiten.",
        "Tapered sides, 6–8 cm on top, shorter at the front hairline for the lift. Blend the back smoothly.",
        "Verjüngte Seiten, 6–8 cm oben, an der vorderen Haarlinie kürzer für den Auftrieb. Den Hinterkopf weich übergehen.",
        "Blow-dry upward with a brush, then a small amount of matte paste or pomade.",
        "Nach oben mit der Bürste föhnen, dann wenig matte Paste oder Pomade.",
        listOf("round", "oval", "heart", "oblong"), listOf("square"),
        listOf("straight", "wavy"), "medium", "medium", listOf("modern", "classic"), "quiff"
    ),
    HairStyle(
        "pompadour", "Pompadour", "Pompadour",
        "Big, smooth volume swept back. A statement style that needs a little styling every day.",
        "Großes, glattes Volumen nach hinten. Ein Statement-Style, der täglich etwas Styling braucht.",
        "Sides tapered but not skin-short, top 8–10 cm, front longer for the sweep. Ask for a lot of volume in the front.",
        "Seiten verjüngt, aber nicht auf Null, oben 8–10 cm, vorne länger für den Schwung. Um viel Volumen vorne bitten.",
        "Blow-dry over a round brush to lift the roots, finish with pomade or a light hairspray.",
        "Über einer Rundbürste föhnen, den Ansatz anheben, mit Pomade oder leichtem Haarspray fixieren.",
        listOf("oval", "round", "heart"), listOf("oblong", "square"),
        listOf("straight", "wavy"), "medium", "high", listOf("classic", "modern"), "pomp"
    ),
    HairStyle(
        "slick_back", "Slick Back", "Slick Back",
        "Sleek hair combed back from the forehead. Sharp with a suit, relaxed with a messy top and beard.",
        "Glatt nach hinten gekämmtes Haar. Scharf zum Anzug, lässig mit lockeren Strähnen und Bart.",
        "Taper the sides, keep 6–8 cm on top. Not too short in front, otherwise it will not stay back.",
        "Seiten verjüngen, oben 6–8 cm lassen. Vorne nicht zu kurz, sonst hält es nicht nach hinten.",
        "Towel-dry, apply a water-based pomade or gel and comb back. Re-wet to restyle the next day.",
        "Handtuchtrocken, wasserlösliche Pomade oder Gel auftragen und nach hinten kämmen. Am nächsten Tag anfeuchten und neu formen.",
        listOf("oval", "square", "diamond", "heart"), listOf("round"),
        listOf("straight", "wavy"), "medium", "medium", listOf("classic", "edgy"), "slick"
    ),
    HairStyle(
        "curtain_fringe", "Curtain Fringe", "Curtain Fringe",
        "Medium-length hair parted in the middle, falling softly to both sides. Framing and laid-back.",
        "Mittellanges Haar mit Mittelscheitel, das weich zu beiden Seiten fällt. Rahmengebend und lässig.",
        "Medium layers, fringe around brow to cheekbone length. Cut so it opens in the middle and blends into the sides.",
        "Mittellange Stufen, Franse von Brauen- bis Wangenknochenlänge. So schneiden, dass sie sich in der Mitte öffnet und in die Seiten übergeht.",
        "Blow-dry bangs to each side with a round brush, use a little sea-salt spray for texture.",
        "Die Fransen mit der Rundbürste zu den Seiten föhnen, etwas Meersalz-Spray für Textur.",
        listOf("oval", "oblong", "heart", "diamond", "round"), emptyList(),
        listOf("straight", "wavy"), "medium", "medium", listOf("soft", "modern"), "curtain"
    ),
    HairStyle(
        "middle_part", "Middle Part", "Mittelscheitel",
        "Clean, low-effort middle part. Soft, relaxed and easy to grow out.",
        "Klarer Mittelscheitel mit wenig Aufwand. Weich, lässig und wächst gut heraus.",
        "Scissor cut, 5–8 cm on top, slightly layered at the ends. Part in the middle, softer around the ears.",
        "Scherenschnitt, 5–8 cm oben, an den Spitzen leicht durchgestuft. Mittig scheiteln, um die Ohren weicher.",
        "Air-dry, smooth with a light cream. A round brush helps on straight hair.",
        "Lufttrocknen und mit leichter Creme glätten. Bei glattem Haar hilft eine Rundbürste.",
        listOf("oval", "oblong", "round", "heart"), listOf("square"),
        listOf("straight", "wavy"), "medium", "low", listOf("soft", "modern"), "middle"
    ),
    HairStyle(
        "messy_fringe", "Messy Fringe", "Messy Fringe",
        "Relaxed, textured medium cut with a loose fringe. Youthful without looking childlike.",
        "Lässiger, strukturierter Mittelschnitt mit lockerer Franse. Jung, ohne kindlich zu wirken.",
        "Layered top, taper on the sides, fringe just above or at the brows. Point-cut the ends so it falls loosely.",
        "Durchgestuftes Oberhaar, Taper an den Seiten, Franse knapp über oder an den Brauen. Spitzen mit der Schere ausdünnen, damit sie locker fallen.",
        "Scrunch in a small amount of matte clay or curl cream on almost-dry hair.",
        "Wenig mattes Clay oder Lockencreme in fast trockenes Haar kneten.",
        listOf("oval", "round", "square", "heart", "oblong"), emptyList(),
        listOf("straight", "wavy", "curly"), "medium", "medium", listOf("modern", "edgy"), "messy"
    ),
    HairStyle(
        "wolf_cut", "Wolf Cut", "Wolf Cut",
        "Shaggy layers with volume on top and textured ends. Bold, trendy and full of movement.",
        "Shaggy Stufen mit Volumen oben und strukturierten Spitzen. Mutig, angesagt und voller Bewegung.",
        "Lots of layers, shorter at the crown and longer at the bottom, curtain fringe optional. Take bulk out of heavy hair.",
        "Viele Stufen, oben kürzer und unten länger, Curtain-Fransen optional. Bei schwerem Haar Volumen herausnehmen.",
        "Blow-dry with a diffuser or let it air-dry, then define with texture spray or mousse.",
        "Mit Diffusor föhnen oder lufttrocknen, dann mit Texturspray oder Mousse definieren.",
        listOf("oval", "round", "heart", "diamond"), listOf("square"),
        listOf("straight", "wavy", "curly"), "medium", "medium", listOf("edgy", "modern"), "wolf"
    ),
    HairStyle(
        "layered_medium", "Layered Medium", "Durchgestuft mittel",
        "Shoulder-length layers that frame the face. A safe, versatile upgrade for any texture.",
        "Schulterlange Stufen, die das Gesicht rahmen. Ein sicherer, vielseitiger Upgrade für jede Struktur.",
        "Medium layers starting around the jaw or chin, blended into the length. Keep the ends light, not blunt.",
        "Mittellange Stufen ab Kinn oder Kiefer, in die Länge übergehen lassen. Spitzen leicht halten, nicht stumpf.",
        "Air-dry or blow-dry with a brush; a little leave-in conditioner or light oil on the ends.",
        "Lufttrocknen oder mit Bürste föhnen; etwas Leave-in-Conditioner oder leichtes Öl in die Spitzen.",
        listOf("oval", "round", "heart", "oblong", "square", "diamond"), emptyList(),
        ALL_TEXTURES, "medium", "low", listOf("soft", "classic"), "layer"
    ),
    HairStyle(
        "long_layers", "Long Layers", "Lange Stufen",
        "Long hair with soft layers. Calm, versatile and easy to tie back.",
        "Langes Haar mit weichen Stufen. Ruhig, vielseitig und leicht zurückzubinden.",
        "Long layers from the collarbone down, face-framing pieces around the jaw. Ask to remove weight at the ends.",
        "Lange Stufen ab Schlüsselbein, gesichtsrahmende Strähnen um den Kiefer. Am Ende um Gewichtsreduktion bitten.",
        "Use a wide comb and a light oil or serum on damp ends. Avoid heavy wax at the roots.",
        "Weiten Kamm und leichtes Öl oder Serum in feuchte Spitzen geben. Kein schweres Wachs am Ansatz.",
        listOf("oval", "round", "heart", "oblong", "square", "diamond"), emptyList(),
        ALL_TEXTURES, "long", "low", listOf("soft", "classic"), "long"
    ),
    HairStyle(
        "bun", "Bun / Top Knot", "Dutt / Top Knot",
        "Hair tied up and away from the face. Clean, practical and highlights neck and jawline.",
        "Haar zurückgebunden und vom Gesicht weg. Klar, praktisch und betont Hals und Kieferlinie.",
        "Keep enough length for a high or mid bun; ask for clean edges around the ears and neck.",
        "Genug Länge für einen hohen oder mittleren Dutt lassen; saubere Kanten um Ohren und Nacken schneiden.",
        "Brush back with a light gel or edge control. Do not pull too tight to protect the hairline.",
        "Mit leichtem Gel oder Edge-Control nach hinten kämmen. Nicht zu straff ziehen, um die Haarlinie zu schonen.",
        listOf("oval", "square", "heart", "diamond"), listOf("round"),
        ALL_TEXTURES, "long", "low", listOf("clean", "edgy"), "bun"
    ),
    HairStyle(
        "taper_fade", "Taper Fade + Top", "Taper Fade + oben",
        "Clean faded sides with length on top. Sharp, modern and works with curls or straight hair.",
        "Sauber auslaufende Seiten mit Länge oben. Scharf, modern und passt zu Locken oder glattem Haar.",
        "Taper fade on sides and neck, 4–7 cm on top. Leave the top natural, no hard line in front.",
        "Taper Fade an Seiten und Nacken, 4–7 cm oben. Oben natürlich lassen, keine harte Linie vorne.",
        "Define curls with cream or style the top with matte clay. Refresh the fade every 3–4 weeks.",
        "Locken mit Creme definieren oder oben mit mattem Clay stylen. Fade alle 3–4 Wochen auffrischen.",
        listOf("oval", "round", "square", "diamond", "oblong"), emptyList(),
        ALL_TEXTURES, "short", "medium", listOf("clean", "modern"), "fade"
    ),
    HairStyle(
        "afro_taper", "Afro Taper", "Afro Taper",
        "Natural volume on top with a tapered outline at the sides and neck. Celebrates texture, low styling time.",
        "Natürliches Volumen oben mit verjüngter Kontur an Seiten und Nacken. Betont die Struktur, wenig Styling.",
        "Keep the natural shape on top, taper the sides and neckline without cutting into the volume. Shape the outline with a trimmer.",
        "Die natürliche Form oben erhalten, Seiten und Halslinie verjüngen, ohne ins Volumen zu schneiden. Kontur mit Trimmer formen.",
        "Spray with water or leave-in conditioner daily, define with a light cream. Sleep with a satin cap to protect the shape.",
        "Täglich mit Wasser oder Leave-in befeuchten, mit leichter Creme definieren. Mit Satin-Haube schlafen, um die Form zu schützen.",
        listOf("oval", "round", "diamond", "heart", "oblong"), listOf("square"),
        listOf("coily", "curly"), "short", "low", listOf("modern", "clean"), "afro"
    ),
    HairStyle(
        "curly_crop", "Curly Crop", "Curly Crop",
        "Short cut that lets curls sit naturally on top. Fresh and effortless for wavy to coily hair.",
        "Kurzer Schnitt, der Locken oben natürlich sitzen lässt. Frisch und mühelos für welliges bis krauses Haar.",
        "Taper the sides lightly, keep 3–6 cm of curls on top. Cut curl by curl so the shape stays round, not flat.",
        "Seiten leicht verjüngen, 3–6 cm Locken oben lassen. Locke für Locke schneiden, damit die Form rund bleibt, nicht flach.",
        "Apply curl cream to damp hair and scrunch. Do not brush dry curls — it creates frizz.",
        "Lockencreme in feuchtes Haar geben und kneten. Trockene Locken nicht bürsten — das erzeugt Frizz.",
        listOf("oval", "round", "square", "heart", "diamond"), emptyList(),
        listOf("curly", "coily", "wavy"), "short", "low", listOf("modern", "soft"), "curly"
    ),
    HairStyle(
        "bob", "Bob", "Bob",
        "Classic chin- to jaw-length cut with a clean line. Polished, timeless and easy to maintain.",
        "Klassischer Schnitt auf Kinn- bis Kieferlänge mit klarer Linie. Gepflegt, zeitlos und pflegeleicht.",
        "One-length or softly graduated bob between chin and collarbone. Decide together whether it can be tucked behind the ears.",
        "Bob in einer Länge oder weich gestuft zwischen Kinn und Schlüsselbein. Gemeinsam entscheiden, ob es hinter die Ohren passt.",
        "Blow-dry smooth with a brush, use a light serum on the ends. Touch up the line every 4–6 weeks.",
        "Glatt mit der Bürste föhnen, leichtes Serum in die Spitzen. Die Linie alle 4–6 Wochen nachschneiden.",
        listOf("oval", "heart", "oblong"), listOf("round", "square"),
        listOf("straight", "wavy"), "short", "medium", listOf("classic", "clean"), "bob"
    ),
    HairStyle(
        "pixie", "Pixie", "Pixie",
        "Very short, light and expressive. Shows cheekbones and eyes and needs little styling.",
        "Sehr kurz, leicht und ausdrucksstark. Betont Wangenknochen und Augen und braucht wenig Styling.",
        "Short around the ears and neck, a little longer on top, soft piecey fringe. Keep the sides light, not bulky.",
        "Kurz um Ohren und Nacken, oben etwas länger, weiche Stückelfransen. Seiten leicht halten, nicht voluminös.",
        "Use a small amount of matte paste or texture powder on damp hair. A trim every 4–5 weeks keeps the shape.",
        "Wenig matte Paste oder Texturpuder in feuchtes Haar. Ein Schnitt alle 4–5 Wochen hält die Form.",
        listOf("oval", "heart", "diamond", "oblong"), listOf("round", "square"),
        listOf("straight", "wavy"), "short", "low", listOf("edgy", "clean"), "pixie"
    )
)

fun HairStyle.localized(lang: String, en: String, de: String): String = if (lang == "de") de else en

data class HairMatch(val style: HairStyle, val score: Int, val reasons: List<String>)

/**
 * Ranks the hair library for a profile. Score 0..98: face shape (34), texture (16), length (12),
 * effort (9) and style goal (8) on a base of 48, minus penalties for clear mismatches.
 * Reasons are stable ids ("face", "texture", "length", "effort", "goal") for localized labels.
 */
fun matchHairStyles(p: LookProfile, limit: Int? = null): List<HairMatch> {
    val clean = cleanLookProfile(p)
    var scored = LOOK_HAIR_STYLES.map { s ->
        var score = 48
        val reasons = ArrayList<String>()
        if (clean.faceShape.isNotEmpty()) {
            when (clean.faceShape) {
                in s.faceShapes -> { score += 34; reasons += "face" }
                in s.avoidFaces -> score -= 22
                else -> score += 7
            }
        }
        if (clean.hairTexture.isNotEmpty()) {
            if (clean.hairTexture in s.textures) { score += 16; reasons += "texture" } else score += 3
        }
        if (clean.hairLength.isNotEmpty() && clean.hairLength in LOOK_HAIR_LENGTHS) {
            val want = LOOK_HAIR_LENGTHS.indexOf(clean.hairLength)
            val have = LOOK_HAIR_LENGTHS.indexOf(s.length).coerceAtLeast(0)
            when {
                want == have -> { score += 12; reasons += "length" }
                abs(want - have) == 1 -> score += 5
                else -> score -= 4
            }
        }
        if (clean.hairEffort.isNotEmpty() && clean.hairEffort in LOOK_HAIR_EFFORTS) {
            val want = LOOK_HAIR_EFFORTS.indexOf(clean.hairEffort)
            val have = LOOK_HAIR_EFFORTS.indexOf(s.effort).coerceAtLeast(0)
            when {
                want == have -> { score += 9; reasons += "effort" }
                have < want -> score += 5
                want == 0 -> score -= 6 // low effort wanted, style needs high effort
                else -> score += 2
            }
        }
        if (clean.styleGoal.isNotEmpty()) {
            if (clean.styleGoal in s.vibes) { score += 8; reasons += "goal" } else score += 2
        }
        HairMatch(s, score.coerceIn(25, 98), reasons.toList())
    }
    // Stable sort keeps catalog order for ties; favorites do not change the score.
    scored = scored.sortedWith(compareByDescending<HairMatch> { it.score })
    return if (limit != null) scored.take(limit.coerceAtLeast(0)) else scored
}

fun hairStyleById(id: String): HairStyle? = LOOK_HAIR_STYLES.firstOrNull { it.id == id }

/** Matches AI haircut names (English or German, e.g. "Textured Crop", "Buzz Cut", "Fade") to library ids. */
fun matchHairNames(names: List<String>): List<HairStyle> {
    val out = LinkedHashSet<String>()
    for (raw in names) {
        val n = raw.lowercase(Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (n.isEmpty()) continue
        val direct = LOOK_HAIR_STYLES.firstOrNull { s ->
            val en = s.nameEn.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            val de = s.nameDe.lowercase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            en.isNotEmpty() && (n == en || n.contains(en) || en.contains(n)) ||
                de.isNotEmpty() && (n == de || n.contains(de) || de.contains(n))
        }
        if (direct != null) out += direct.id
    }
    return out.mapNotNull { hairStyleById(it) }
}

// ---------------------------------------------------------------------------
// Palettes and style rules
// ---------------------------------------------------------------------------

data class ColorSwatch(val hex: Long, val nameEn: String, val nameDe: String)

data class LookPalette(
    val undertone: String, val base: List<ColorSwatch>, val accent: List<ColorSwatch>, val avoid: List<ColorSwatch>,
    val ruleEn: String, val ruleDe: String
)

fun lookPalette(undertone: String): LookPalette = when (undertone) {
    "warm" -> LookPalette(
        "warm",
        listOf(
            ColorSwatch(0xFFF2E3C6, "Cream", "Creme"), ColorSwatch(0xFFB88A5A, "Camel", "Camel"),
            ColorSwatch(0xFF5B3A29, "Chocolate", "Schokobraun"), ColorSwatch(0xFF6B7746, "Olive", "Oliv")
        ),
        listOf(
            ColorSwatch(0xFFC56A4A, "Terracotta", "Terrakotta"), ColorSwatch(0xFFC9A24B, "Gold", "Gold"),
            ColorSwatch(0xFF3F6B55, "Forest", "Waldgrün"), ColorSwatch(0xFFA34E2E, "Rust", "Rost")
        ),
        listOf(
            ColorSwatch(0xFF8A97A8, "Cool grey", "Kaltgrau"), ColorSwatch(0xFFBFD9EA, "Icy blue", "Eisblau"),
            ColorSwatch(0xFFF0529C, "Neon pink", "Neonpink")
        ),
        "Warm, earthy colors make your skin glow. Keep cool grey, icy blue and neon away from the face.",
        "Warme, erdige Farben lassen deine Haut leuchten. Kaltgrau, Eisblau und Neon lieber nicht direkt am Gesicht."
    )
    "cool" -> LookPalette(
        "cool",
        listOf(
            ColorSwatch(0xFF2F3540, "Charcoal", "Anthrazit"), ColorSwatch(0xFF1E3554, "Navy", "Marineblau"),
            ColorSwatch(0xFFF5F6F8, "True white", "Reinweiß"), ColorSwatch(0xFF9AA4B2, "Cool grey", "Kaltgrau")
        ),
        listOf(
            ColorSwatch(0xFF1F6F5C, "Emerald", "Smaragd"), ColorSwatch(0xFF8F3D62, "Berry", "Beere"),
            ColorSwatch(0xFF2F5DA8, "Royal blue", "Königsblau"), ColorSwatch(0xFFC5CBD5, "Silver", "Silber")
        ),
        listOf(
            ColorSwatch(0xFFD9772E, "Orange", "Orange"), ColorSwatch(0xFFC9A227, "Mustard", "Senf"),
            ColorSwatch(0xFFD8C3A5, "Warm beige", "Warmbeige")
        ),
        "Cool, clear colors sharpen your look. Navy, white and emerald are safe anchors.",
        "Kühle, klare Farben schärfen deinen Look. Marineblau, Weiß und Smaragd sind sichere Anker."
    )
    "olive" -> LookPalette(
        "olive",
        listOf(
            ColorSwatch(0xFFF1E6CE, "Cream", "Creme"), ColorSwatch(0xFF55392A, "Chocolate", "Schokobraun"),
            ColorSwatch(0xFF22364F, "Navy", "Marineblau"), ColorSwatch(0xFF30363A, "Charcoal", "Anthrazit")
        ),
        listOf(
            ColorSwatch(0xFF6D7A42, "Olive", "Oliv"), ColorSwatch(0xFF7B2E3A, "Burgundy", "Burgund"),
            ColorSwatch(0xFFC49A3A, "Mustard", "Senf"), ColorSwatch(0xFFB55E3D, "Terracotta", "Terrakotta")
        ),
        listOf(
            ColorSwatch(0xFFF2B8C6, "Pastel pink", "Pastellrosa"), ColorSwatch(0xFFBFE0EE, "Icy blue", "Eisblau"),
            ColorSwatch(0xFF9B5DE5, "Neon violet", "Neonviolett")
        ),
        "Olive skin works with earthy tones and deep contrasts. Cream and navy are your base.",
        "Olivfarbene Haut harmoniert mit Erdtönen und tiefen Kontrasten. Creme und Marineblau sind deine Basis."
    )
    else -> LookPalette(
        "neutral",
        listOf(
            ColorSwatch(0xFFF3EFE6, "Ivory", "Elfenbein"), ColorSwatch(0xFF22364F, "Navy", "Marineblau"),
            ColorSwatch(0xFFA79684, "Taupe", "Taupe"), ColorSwatch(0xFF34383D, "Charcoal", "Anthrazit")
        ),
        listOf(
            ColorSwatch(0xFF2E6653, "Forest", "Waldgrün"), ColorSwatch(0xFF7A2E3A, "Burgundy", "Burgund"),
            ColorSwatch(0xFFB58A5E, "Camel", "Camel"), ColorSwatch(0xFF5B7896, "Slate blue", "Schieferblau")
        ),
        listOf(
            ColorSwatch(0xFFE8F03A, "Neon yellow", "Neongelb"), ColorSwatch(0xFFF0529C, "Neon pink", "Neonpink"),
            ColorSwatch(0xFF7AFFB2, "Neon mint", "Neonminze")
        ),
        "Neutral skin suits most colors. If you are unsure about your undertone, start with navy, ivory, olive and camel.",
        "Neutrale Haut passt zu den meisten Farben. Wenn du unsicher bist, starte mit Marineblau, Elfenbein, Oliv und Camel."
    )
}

data class LookOutfit(
    val id: String, val occasionEn: String, val occasionDe: String,
    val titleEn: String, val titleDe: String,
    val piecesEn: List<String>, val piecesDe: List<String>, val colors: List<ColorSwatch>
)

/**
 * Six outfit formulas that use only basics and accents from the undertone palette.
 * The pieces stay general so they work for any wardrobe; the swatches show which colours to pick.
 */
fun lookOutfits(undertone: String): List<LookOutfit> {
    val p = lookPalette(undertone)
    val b = p.base
    val a = p.accent
    return listOf(
        LookOutfit(
            "everyday", "Everyday", "Alltag", "Easy everyday", "Lockerer Alltag",
            listOf("Plain tee in a base colour", "Open overshirt or light jacket", "Straight trousers", "Clean minimal sneakers"),
            listOf("Schlichtes Shirt in einer Basisfarbe", "Offenes Hemd oder leichte Jacke", "Gerade Hose", "Saubere, schlichte Sneaker"),
            listOf(b[0], b[2], a[0])
        ),
        LookOutfit(
            "work", "Work", "Arbeit", "Smart office", "Gepflegt im Büro",
            listOf("Fine knit or button-down shirt", "Tailored trousers or dark denim", "Blazer or cardigan", "Leather shoes or clean loafers"),
            listOf("Feiner Strick oder Hemd", "Angepasste Hose oder dunkle Jeans", "Blazer oder Strickjacke", "Lederschuhe oder saubere Loafer"),
            listOf(b[1], b[0], a[1])
        ),
        LookOutfit(
            "evening", "Evening", "Abend", "Evening accent", "Abend mit Akzent",
            listOf("Dark base layer", "One accent piece (jacket, shirt or scarf)", "Minimal watch or jewellery", "Polished shoes"),
            listOf("Dunkles Basis-Teil", "Ein Akzentstück (Jacke, Hemd oder Schal)", "Schlichte Uhr oder Schmuck", "Gepflegte Schuhe"),
            listOf(b[2], a[1], b[3])
        ),
        LookOutfit(
            "weekend", "Weekend", "Wochenende", "Relaxed weekend", "Entspanntes Wochenende",
            listOf("Soft hoodie or sweater", "Chinos or relaxed trousers", "Layered tee underneath", "Everyday sneakers"),
            listOf("Weicher Hoodie oder Pullover", "Chino oder lockere Hose", "T-Shirt darunter", "Alltagssneaker"),
            listOf(b[1], b[0], a[2])
        ),
        LookOutfit(
            "date", "Date & friends", "Date & Freunde", "Smart casual", "Locker-schick",
            listOf("Well-fitting shirt or blouse", "Dark jeans or chinos", "Light knit over the shoulders or a blazer", "Clean shoes and a subtle fragrance"),
            listOf("Gut sitzendes Hemd oder Bluse", "Dunkle Jeans oder Chino", "Leichter Strick über den Schultern oder Blazer", "Saubere Schuhe und ein dezenter Duft"),
            listOf(b[0], b[2], a[0])
        ),
        LookOutfit(
            "active", "Active", "Sport", "Clean activewear", "Schlichter Sportlook",
            listOf("Breathable tee", "Training shorts or joggers", "Light jacket", "Neutral trainers"),
            listOf("Atmungsaktives Shirt", "Trainingsshorts oder Jogger", "Leichte Jacke", "Neutrale Turnschuhe"),
            listOf(b[3], a[2], b[0])
        )
    )
}

data class StyleRule(val id: String, val titleEn: String, val titleDe: String, val textEn: String, val textDe: String)

fun lookStyleRules(p: LookProfile): List<StyleRule> {
    val out = ArrayList<StyleRule>()
    out += StyleRule(
        "fit", "Fit first", "Passform zuerst",
        "Shoulders, sleeves and trouser length matter more than the label. A tailored basic beats a loose designer piece.",
        "Schultern, Ärmel und Hosenlänge zählen mehr als das Label. Ein gut sitzendes Basic schlägt ein weites Designerteil."
    )
    out += StyleRule(
        "contrast", "One accent, calm base", "Ein Akzent, ruhige Basis",
        "Use two neutral basics and one accent color or texture. Clean shoes and a well-kept belt finish the look.",
        "Zwei neutrale Basics und eine Akzentfarbe oder Textur. Saubere Schuhe und ein gepflegter Gürtel runden den Look ab."
    )
    if (p.glasses) {
        val t = when (p.faceShape) {
            "round" -> "Angular frames (square, rectangle, wayfarer) add structure to a soft face." to "Eckige Fassungen (Quadrat, Rechteck, Wayfarer) geben einem weichen Gesicht Struktur."
            "square" -> "Round or oval frames soften the jaw. Thin metal also keeps the look light." to "Runde oder ovale Fassungen mildern die Kieferlinie. Dünnes Metall wirkt zusätzlich leicht."
            "heart" -> "Thin frames with a lighter bottom or rimless styles balance a wider forehead." to "Dünne Fassungen mit leichter Unterkante oder randlose Modelle balancieren eine breitere Stirn aus."
            "oblong" -> "Wider or deeper frames break up a long face; avoid tiny narrow lenses." to "Breitere oder höhere Fassungen unterbrechen ein langes Gesicht; winzige schmale Gläser meiden."
            "diamond" -> "Cat-eye or oval frames with soft top edges highlight cheekbones." to "Cat-Eye- oder ovale Fassungen mit weicher Oberkante betonen die Wangenknochen."
            else -> "Oval and rectangular frames are flexible classics for most faces." to "Ovale und rechteckige Fassungen sind flexible Klassiker für die meisten Gesichter."
        }
        out += StyleRule("glasses", "Glasses for your face", "Brille für dein Gesicht", t.first, t.second)
    }
    if (!p.beard.isNullOrEmpty() && p.beard != "none" && p.beard != "unsure") {
        val t = when (p.faceShape) {
            "round" -> "Short stubble or a goatee with clean sides adds angles and length to a round face." to "Kurze Stoppeln oder ein Kinnbart mit sauberen Seiten geben einem runden Gesicht Kanten und Länge."
            "square" -> "Full or short beard with soft edges works well; do not square the cheek line too hard." to "Voller oder kurzer Bart mit weichen Kanten passt gut; die Wangenlinie nicht zu hart quadratisch schneiden."
            "heart" -> "Light stubble or a short beard without heavy cheek volume balances a narrower chin." to "Leichte Stoppeln oder ein kurzer Bart ohne viel Wangenvolumen gleichen ein schmaleres Kinn aus."
            "oblong" -> "A fuller beard on the sides with a shorter chin adds width; avoid a very long chin beard." to "Ein vollerer Bart an den Seiten mit kürzerem Kinn gibt Breite; einen sehr langen Kinnbart meiden."
            "diamond" -> "Stubble or a short boxed beard softens strong cheekbones and fills the jaw." to "Stoppeln oder ein kurzer getrimmter Bart mildern starke Wangenknochen und füllen die Kieferlinie."
            else -> "Short stubble or a trimmed full beard suits an oval face; keep the neckline clean." to "Kurze Stoppeln oder ein getrimmter Vollbart passen zu einem ovalen Gesicht; die Halslinie sauber halten."
        }
        out += StyleRule("beard", "Beard shape", "Bartform", t.first, t.second)
    }
    out += StyleRule(
        "details", "Small details", "Kleine Details",
        "Clean shoes, fresh nails, a non-overpowering fragrance and a phone kept away from the face during photos. Details read as care.",
        "Saubere Schuhe, gepflegte Nägel, ein dezenter Duft und das Handy beim Foto nicht direkt vors Gesicht. Details wirken wie Fürsorge."
    )
    return out
}

// ---------------------------------------------------------------------------
// Compact context lines for the main coach chat (Look profile and photo checks)
// ---------------------------------------------------------------------------

/**
 * Prompt lines about the optional Look profile and the latest AI face/physique checks for the main
 * coach chat. Photo checks are AI estimates, not facts or diagnoses; all free text is bounded.
 */
fun lookCheckContextLines(
    profile: LookProfile,
    analysis: LookAnalysis?,
    physique: PhysiqueAnalysis?,
    maxText: Int = 800
): List<String> {
    val cut = maxText.coerceIn(100, 2000)
    val lines = mutableListOf<String>()
    val bits = buildList {
        if (profile.faceShape.isNotBlank()) add("face shape ${profile.faceShape}")
        if (profile.skinType.isNotBlank()) add("skin type ${profile.skinType}")
        if (profile.concerns.isNotEmpty()) add("skin concerns ${profile.concerns.joinToString(", ")}")
        if (profile.hairTexture.isNotBlank()) {
            add("hair ${profile.hairTexture}" + if (profile.hairLength.isNotBlank()) ", ${profile.hairLength}" else "")
        }
        if (profile.hairEffort.isNotBlank()) add("hair effort ${profile.hairEffort}")
        if (profile.styleGoal.isNotBlank()) add("style goal ${profile.styleGoal}")
        if (profile.undertone.isNotBlank()) add("undertone ${profile.undertone}")
        if (profile.beard.isNotBlank()) add("beard ${profile.beard}")
        if (profile.glasses) add("glasses")
        if (profile.notes.isNotBlank()) add("notes: ${profile.notes.take(200)}")
    }
    if (bits.isNotEmpty()) lines += "look profile: " + bits.joinToString("; ")
    if (analysis != null) {
        val parts = analysis.scores.parts().joinToString(", ") { "${it.id} ${it.value}" }
        lines += "face check (AI photo estimate, ${analysis.date}): overall ${analysis.scores.overall}/100 ($parts)"
        if (analysis.mogScore != null) {
            lines += "face mog rating: ${analysis.mogScore.pnum()}/10" +
                (if (analysis.mogText.isNotBlank()) " — ${analysis.mogText.take(300)}" else "")
        }
        if (analysis.summary.isNotBlank()) lines += "face summary: ${analysis.summary.take(400)}"
        if (analysis.strengths.isNotEmpty()) lines += "face strengths: " + analysis.strengths.joinToString("; ").take(300)
        if (analysis.visualDescription.isNotBlank()) lines += "face visual description: ${analysis.visualDescription.take(cut)}"
    }
    if (physique != null) {
        val parts = physique.scores.parts().joinToString(", ") { "${it.id} ${it.value}" }
        lines += "physique check (AI photo estimate, ${physique.date}): overall ${physique.overall}/100 ($parts)"
        if (physique.rating != null) {
            lines += "physique rating: ${physique.rating.pnum()}/10" +
                (if (physique.ratingText.isNotBlank()) " — ${physique.ratingText.take(300)}" else "")
        }
        if (physique.summary.isNotBlank()) lines += "physique summary: ${physique.summary.take(400)}"
        if (physique.strengths.isNotEmpty()) lines += "physique strengths: " + physique.strengths.joinToString("; ").take(300)
        if (physique.tips.isNotEmpty()) {
            lines += "physique tips: " + physique.tips.sortedBy { it.priority }
                .joinToString("; ") { "${it.title}: ${it.text}" }.take(600)
        }
        if (physique.visualDescription.isNotBlank()) lines += "physique visual description: ${physique.visualDescription.take(cut)}"
    }
    return lines
}

// ---------------------------------------------------------------------------
// Localization helpers for data-driven content
// ---------------------------------------------------------------------------

fun isGermanLanguage(ctx: android.content.Context): Boolean =
    runCatching { ctx.resources.configuration.locales[0].language.equals("de", ignoreCase = true) }.getOrDefault(false)

fun LookRoutineStep.title(german: Boolean): String = if (german) titleDe else titleEn
fun LookRoutineStep.body(german: Boolean): String = if (german) bodyDe else bodyEn
fun LookCheckItem.title(german: Boolean): String = if (german) titleDe else titleEn
fun LookCheckItem.body(german: Boolean): String = if (german) bodyDe else bodyEn
fun SkinTip.title(german: Boolean): String = if (german) titleDe else titleEn
fun SkinTip.body(german: Boolean): String = if (german) textDe else textEn
fun DailyLookTip.title(german: Boolean): String = if (german) titleDe else titleEn
fun DailyLookTip.body(german: Boolean): String = if (german) textDe else textEn
fun HairStyle.displayName(german: Boolean): String = if (german) nameDe else nameEn
fun HairStyle.description(german: Boolean): String = if (german) descDe else descEn
fun HairStyle.barberText(german: Boolean): String = if (german) barberDe else barberEn
fun HairStyle.careText(german: Boolean): String = if (german) careDe else careEn
fun ColorSwatch.name(german: Boolean): String = if (german) nameDe else nameEn
fun LookPalette.rule(german: Boolean): String = if (german) ruleDe else ruleEn
fun StyleRule.title(german: Boolean): String = if (german) titleDe else titleEn
fun StyleRule.body(german: Boolean): String = if (german) textDe else textEn
