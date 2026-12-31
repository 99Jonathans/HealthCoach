package com.example.healthcoach.data

import android.content.Context
import com.example.healthcoach.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resolves food items named by the AI (e.g. "Migros Bio Joghurt Natur") to real product data instead of
 * logging guessed calories. Sources in order: remembered products (confirmed earlier), the user's own food
 * history, Open Food Facts, Swiss retailer / web pages (Coop, Migros, Denner, ...) and the AI estimate.
 * Web pages are only searched for branded products (brand or store named); generic foods such as fruit,
 * vegetables or homemade dishes use history and the checked AI estimate, so they are fast and never get a
 * random web hit. The user confirms the match in the app before anything is written to the diary.
 */
const val LOOKUP_SOURCE_CACHE = "cache"
const val LOOKUP_SOURCE_HISTORY = "history"
const val LOOKUP_SOURCE_OFF = "off"
const val LOOKUP_SOURCE_WEB = "web"
const val LOOKUP_SOURCE_ESTIMATE = "estimate"

/** Food item the AI wants to log (no final macros — they come from the lookup). */
data class LookupQuery(
    val desc: String, val brand: String = "", val store: String = "", val grams: Int = 0,
    val estKcal: Double = 0.0, val estProtein: Double = 0.0, val estCarbs: Double = 0.0, val estFat: Double = 0.0,
    /** checked per-100 g estimate from the AI; preferred over the portion values above when present */
    val estPer100: Per100Estimate? = null
)

/** One possible product with values per 100 g. */
data class LookupCandidate(
    val name: String, val brand: String = "", val store: String = "", val source: String, val sourceLabel: String = "",
    val kcal100: Double, val protein100: Double, val carbs100: Double, val fat100: Double,
    val fiber100: Double = 0.0, val sugar100: Double = 0.0, val sodium100: Double = 0.0,
    val servingG: Int = 0, val score: Double = 0.0, val detail: String = ""
) {
    val displayName: String
        get() {
            // A remembered web product keeps its source label, so its long page title stays shortened.
            val webTitle = source == LOOKUP_SOURCE_WEB || (source == LOOKUP_SOURCE_CACHE && sourceLabel == LOOKUP_SOURCE_WEB)
            val title = if (webTitle) FoodLookup.shortTitle(name) else name.trim()
            return listOf(
                title,
                brand.trim().takeIf { it.isNotBlank() && !name.contains(it, ignoreCase = true) }?.let { "($it)" } ?: ""
            ).filter { it.isNotBlank() }.joinToString(" ")
        }
}

/** A resolved item waiting for the user's confirmation. Macros already belong to [grams]. */
data class FoodMatch(
    val query: LookupQuery, val date: String, val meal: String, val planned: Boolean,
    val chosen: LookupCandidate, val alternatives: List<LookupCandidate>,
    val grams: Int, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
    val fiber: Double = 0.0, val sugar: Double = 0.0, val sodium: Double = 0.0,
    /** name of the dish this ingredient belongs to ("" for a standalone product) */
    val dishName: String = "",
    /** shared key of all ingredients of the same dish inside one AI reply ("" for standalone products) */
    val dishKey: String = "",
    /** short note of the AI nutrition review shown in the confirmation card ("" when everything is fine) */
    val aiNote: String = "",
    /** true when the AI review replaced the looked-up product values with a corrected estimate */
    val aiCorrected: Boolean = false
) {
    /** Chosen candidate first, then the alternatives (for "other product" cycling). */
    val all: List<LookupCandidate> get() = (listOf(chosen) + alternatives).distinct()
    val displayName: String get() = chosen.displayName
    val chosenIndex: Int get() = all.indexOfFirst { it === chosen }.let { if (it < 0) 0 else it }
    val isDishItem: Boolean get() = dishKey.isNotBlank()
}

/** Nutrition values read from a web page (per 100 g). */
data class WebNutrition(
    val kcal100: Double, val protein100: Double, val carbs100: Double, val fat100: Double,
    val fiber100: Double = 0.0, val sugar100: Double = 0.0, val sodium100: Double = 0.0
)

object FoodLookup {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) HealthCoach/1.0"
    private val webClient by lazy {
        Http.client.newBuilder().callTimeout(9, TimeUnit.SECONDS).connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS).build()
    }

    /** Known stores: canonical display name -> search-friendly domain. */
    private val STORES = listOf(
        "Coop" to "coop.ch", "Migros" to "migros.ch", "Denner" to "denner.ch", "Aldi" to "aldi-suisse.ch",
        "Lidl" to "lidl.ch", "Volg" to "volg.ch", "Landi" to "landi.ch", "Spar" to "spar.ch", "Manor" to "manor.ch"
    )

    private val STOP = setOf(
        "der", "die", "das", "ein", "eine", "einen", "einem", "einer", "mit", "und", "oder", "von", "vom", "aus", "im", "in", "am",
        "an", "zu", "zum", "zur", "für", "fuer", "ohne", "the", "a", "an", "of", "with", "and", "or", "for", "g", "gr", "gramm", "grams",
        "kg", "ml", "l", "stück", "stueck", "stk", "packung", "pkg", "dose", "x"
    )

    fun normalize(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val plain = n.replace(Regex("\\p{M}+"), "").replace("ß", "ss")
        return plain.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private fun tokens(s: String): List<String> = normalize(s).split(' ').filter { it.length >= 2 && it !in STOP }

    /** Canonical store name if [text] mentions a known Swiss retailer, else "". */
    fun canonicalStore(text: String): String {
        val n = normalize(text)
        if (n.isBlank()) return ""
        return STORES.firstOrNull { (name, _) -> Regex("(^| )${normalize(name).replace(" ", " ?")}( |$)").containsMatchIn(n) }?.first ?: ""
    }

    fun retailerDomain(storeOrHost: String): String? {
        val c = canonicalStore(storeOrHost)
        return STORES.firstOrNull { it.first == c }?.second
    }

    private fun tokenMatch(word: String, token: String): Boolean =
        word == token || (word.length >= 4 && token.length >= 4 && (token.contains(word) || word.contains(token)))

    /**
     * Similarity of a free-text query and a candidate name (0..1): share of query words found in the
     * candidate (also compound words like "joghurt" in "biojoghurt"), bonus for the full query, small
     * penalty for extra unrelated candidate words.
     */
    fun nameScore(query: String, name: String): Double {
        val qt = tokens(query)
        val nt = tokens(name)
        if (qt.isEmpty() || nt.isEmpty()) return 0.0
        val qn = normalize(query)
        val nn = normalize(name)
        var matched = 0.0
        for (t in qt) {
            if (nt.any { tokenMatch(t, it) }) matched += 1.0
        }
        val base = matched / qt.size
        val full = if (qn.length >= 3 && nn.contains(qn)) 1.0 else 0.0
        val extra = nt.count { t -> qt.none { it == t } }.coerceAtMost(4) * 0.04
        return (base * 0.8 + full * 0.2 - extra).coerceIn(0.0, 1.0)
    }

    /** Normalized key of a brand or store name (known retailer names become their canonical form). */
    private fun queryKey(raw: String): String = normalize(canonicalStore(raw).ifBlank { raw })

    /** True when the brand/store [key] appears in the candidate name or metadata (not for copied web brands). */
    private fun mentions(c: LookupCandidate, key: String, useBrand: Boolean): Boolean {
        if (key.isBlank()) return false
        return listOfNotNull(c.name, c.store, c.brand.takeIf { useBrand }).any { normalize(it).contains(key) }
    }

    /** Ranks a candidate against the AI query: name match, brand/store match and a source prior. */
    fun scoreCandidate(q: LookupQuery, c: LookupCandidate): Double {
        val queryAll = listOf(q.desc, q.brand, q.store).filter { it.isNotBlank() }.joinToString(" ")
        val candAll = listOf(c.name, c.brand, c.store).filter { it.isNotBlank() }.joinToString(" ")
        val nScore = nameScore(queryAll, candAll)
        val direct = nameScore(q.desc, c.name)
        val brandQ = queryKey(q.brand)
        val storeQ = queryKey(q.store)
        val isWeb = c.source == LOOKUP_SOURCE_WEB
        val brandHit = mentions(c, brandQ, useBrand = !isWeb)
        val storeHit = mentions(c, storeQ, useBrand = !isWeb)
        val prior = when (c.source) {
            LOOKUP_SOURCE_CACHE -> 0.14; LOOKUP_SOURCE_HISTORY -> 0.12; LOOKUP_SOURCE_WEB -> 0.07
            LOOKUP_SOURCE_OFF -> 0.05; else -> 0.0
        }
        val brandAdj = when {
            c.source == LOOKUP_SOURCE_ESTIMATE -> -0.5
            brandQ.isBlank() && storeQ.isBlank() -> 0.0
            brandHit || storeHit -> 0.12
            else -> -0.08
        }
        return 0.6 * nScore + 0.4 * direct + prior + brandAdj
    }

    /**
     * True when query word [q] is named by candidate word [c]: exact, or [q] is a compound whose base
     * word at the end is [c] ("biojoghurt" -> "joghurt"). A shorter query never matches a longer compound
     * ("apfel" must not cover "apfelmus").
     */
    private fun wordCoveredBy(q: String, c: String): Boolean {
        if (q == c) return true
        if (c.length < 4 || q.length <= c.length) return false
        return q.endsWith(c) && q.length - c.length >= 2
    }

    /**
     * True when every query word is covered by a candidate word (name, brand or store) and at least one
     * word is covered by the product name itself. Adjacent query words may join to one candidate compound
     * ("Vollkorn Brot" -> "Vollkornbrot").
     */
    private fun coversQuery(qt: List<String>, allTokens: List<String>, nameTokens: List<String>): Boolean {
        val n = qt.size
        // dp[i][u]: words before i are covered; u = 1 when the product name covered at least one of them.
        val dp = Array(n + 1) { BooleanArray(2) }
        dp[0][0] = true
        for (i in 0 until n) {
            for (used in 0..1) {
                if (!dp[i][used]) continue
                for (c in allTokens) {
                    if (!wordCoveredBy(qt[i], c)) continue
                    val hitName = c in nameTokens
                    dp[i + 1][if (used == 1 || hitName) 1 else 0] = true
                }
                val joined = StringBuilder(qt[i])
                for (j in i + 1 until minOf(n, i + 4)) {
                    joined.append(qt[j])
                    val word = joined.toString()
                    val hit = allTokens.firstOrNull { it == word } ?: continue
                    val hitName = hit in nameTokens
                    dp[j + 1][if (used == 1 || hitName) 1 else 0] = true
                }
            }
        }
        return dp[n][1]
    }

    /** Qualifiers that do not change what a packaged product is (allowed as extra name words). */
    private val NEUTRAL_WORDS = setOf(
        "bio", "natur", "nature", "naturell", "natural", "naturlich", "pur", "pure", "original",
        "classic", "classico", "klassisch", "klassik", "fein", "feine", "feiner", "mild", "milde",
        "milder", "zart", "zarte", "extra", "premium", "frisch", "frische", "frischer", "tradition",
        "traditionell", "qualitat", "qualitaet", "beste", "best", "geschnitten", "ungeschnitten",
        "ganze", "ganzer", "ganzes"
    )

    /** Query words plus joined adjacent words (up to 4), e.g. ["vollkorn", "brot", "vollkornbrot"]. */
    private fun joinedQueryWords(qt: List<String>): List<String> {
        val out = qt.toMutableList()
        for (i in qt.indices) {
            val sb = StringBuilder(qt[i])
            for (j in i + 1 until minOf(qt.size, i + 4)) {
                sb.append(qt[j])
                out += sb.toString()
            }
        }
        return out
    }

    /**
     * True when an extra word of a packaged product name is still explained by the query: covered by a
     * query word or joined query phrase, a piece of a longer query compound, a brand/store word, a number
     * or a neutral qualifier. Other extra words ("Chips", "Himbeere", "sauce") describe another product.
     */
    private fun explainsNameToken(c: String, qt: List<String>, joined: List<String>, brandWords: Set<String>): Boolean {
        if (c in NEUTRAL_WORDS || c in brandWords) return true
        if (c.any { it.isDigit() }) return true
        if (qt.any { wordCoveredBy(it, c) } || joined.any { wordCoveredBy(it, c) }) return true
        return c.length >= 4 && joined.any { it.contains(c) }
    }

    /**
     * True only for a close product match: every meaningful word of the queried product must be covered
     * by the candidate name/brand/store (also across compound spellings), and the candidate must not name
     * a different brand or store than the query. Packaged products (Open Food Facts) must not add unrelated
     * words that describe a different product ("Himbeere Apfel", "Apfel Chips", "sauce tomate"). Weak
     * search hits (one shared word, another product, a recipe page) and all estimates return false, so they
     * never replace a good AI estimate.
     */
    fun isStrongMatch(q: LookupQuery, c: LookupCandidate): Boolean {
        if (c.source == LOOKUP_SOURCE_ESTIMATE) return false
        val qt = tokens(q.desc)
        val nameTokens = tokens(c.name)
        val allTokens = tokens(listOf(c.name, c.brand, c.store).joinToString(" "))
        if (qt.isEmpty() || nameTokens.isEmpty() || allTokens.isEmpty()) return false
        if (!coversQuery(qt, allTokens, nameTokens)) return false
        val isWeb = c.source == LOOKUP_SOURCE_WEB || (c.source == LOOKUP_SOURCE_CACHE && c.sourceLabel.equals(LOOKUP_SOURCE_WEB, ignoreCase = true))
        // Packaged products, confirmed products and history entries must not add unrelated words that name
        // another product ("Apfel Chips", "Himbeere Apfel", "Apfelmus" are not a plain apple).
        if (!isWeb && (c.source == LOOKUP_SOURCE_OFF || c.source == LOOKUP_SOURCE_CACHE || c.source == LOOKUP_SOURCE_HISTORY)) {
            val joined = joinedQueryWords(qt)
            val brandWords = tokens(
                listOf(q.brand, q.store, c.brand, c.store, canonicalStore(q.desc), canonicalStore(c.name)).joinToString(" ")
            ).toSet()
            if (nameTokens.any { !explainsNameToken(it, qt, joined, brandWords) }) return false
        }
        val brandQ = queryKey(q.brand)
        val storeQ = queryKey(q.store)
        val brandHit = mentions(c, brandQ, useBrand = !isWeb)
        val storeHit = mentions(c, storeQ, useBrand = !isWeb)
        // A named brand that the candidate contradicts (another brand or shop) is not the same product.
        if (brandQ.isNotBlank() && !brandHit && (c.store.isNotBlank() || (!isWeb && c.brand.isNotBlank()))) return false
        // A named shop that the candidate contradicts (another shop or another retailer brand) is not it.
        if (storeQ.isNotBlank() && !storeHit && (c.store.isNotBlank() || (!isWeb && canonicalStore(c.brand).isNotBlank()))) return false
        // A web page whose title names another known shop than the query is a different product/source.
        if (isWeb) {
            val namedStore = canonicalStore(c.name)
            if (namedStore.isNotBlank()) {
                if (storeQ.isNotBlank() && !storeHit && namedStore != storeQ) return false
                if (storeQ.isBlank() && brandQ.isNotBlank() && !brandHit && namedStore != canonicalStore(q.brand)) return false
            }
        }
        return true
    }

    /**
     * Sorts, de-duplicates and scores the candidates. Well-matching real products come first and replace
     * the AI estimate; weak real hits stay behind the estimate only as selectable alternatives.
     */
    fun rankCandidates(q: LookupQuery, pool: List<LookupCandidate>, max: Int = 5): List<LookupCandidate> {
        val scored = pool.filter { it.name.isNotBlank() }
            .map { it.copy(score = scoreCandidate(q, it)) }
            .filter { it.source == LOOKUP_SOURCE_ESTIMATE || it.kcal100 > 0.0 || it.protein100 > 0.0 }
            .sortedByDescending { it.score }
        val seen = HashSet<String>()
        val real = mutableListOf<LookupCandidate>()
        var estimate: LookupCandidate? = null
        for (c in scored) {
            if (c.source == LOOKUP_SOURCE_ESTIMATE) {
                if (estimate == null) estimate = c
                continue
            }
            val key = normalize(c.name) + "|" + normalize(c.brand) + "|" + normalize(c.store)
            if (!seen.add(key)) continue
            real += c
        }
        val (strong, weak) = real.partition { isStrongMatch(q, it) }
        val ordered = when {
            strong.isNotEmpty() -> strong + listOfNotNull(estimate) + weak
            estimate != null -> listOf(estimate) + weak
            else -> weak
        }
        return ordered.take(max)
    }

    /** History row -> per-100 g candidate (only when the logged grams are known); [label] is the localized source badge. */
    fun fromHistory(f: Food, label: String): LookupCandidate? {
        if (f.planned || f.grams <= 0 || f.kcal <= 0) return null
        val k = 100.0 / f.grams
        return LookupCandidate(
            name = f.text, source = LOOKUP_SOURCE_HISTORY, sourceLabel = label,
            kcal100 = f.kcal * k, protein100 = f.protein * k, carbs100 = f.carbs * k, fat100 = f.fat * k,
            fiber100 = f.fiber * k, sugar100 = f.sugar * k, sodium100 = f.sodium * k, servingG = f.grams
        )
    }

    fun fromCached(p: CachedProduct): LookupCandidate = LookupCandidate(
        name = p.name, brand = p.brand, store = p.store, source = LOOKUP_SOURCE_CACHE, sourceLabel = p.source,
        kcal100 = p.kcal100, protein100 = p.protein100, carbs100 = p.carbs100, fat100 = p.fat100,
        fiber100 = p.fiber100, sugar100 = p.sugar100, sodium100 = p.sodium100, servingG = p.servingG
    )

    fun fromProduct(p: Product): LookupCandidate {
        val brand = p.brand.trim()
        val clean = p.name.removeSuffix(" ($brand)").trim().ifBlank { p.name }
        val detected = canonicalStore(brand)
        return LookupCandidate(
            name = clean, brand = brand, store = detected,
            source = LOOKUP_SOURCE_OFF, sourceLabel = "Open Food Facts",
            kcal100 = p.kcal100, protein100 = p.protein100, carbs100 = p.carbs100, fat100 = p.fat100,
            fiber100 = p.fiber100, sugar100 = p.sugar100, sodium100 = p.sodium100, servingG = p.servingG ?: 0
        )
    }

    /**
     * Last-resort candidate from the AI's estimate. Per-100 g values are used directly when present,
     * otherwise the portion values are converted; both are checked and repaired by [NutritionEstimate].
     * [label] is the localized source badge shown on the confirmation card.
     */
    fun estimateCandidate(q: LookupQuery, label: String): LookupCandidate? {
        val portion = NutritionEstimate.fromPortion(q.grams, q.estKcal, q.estProtein, q.estCarbs, q.estFat)
        val per = NutritionEstimate.combine(q.estPer100, portion) ?: return null
        return LookupCandidate(
            name = q.desc.ifBlank { q.brand }, brand = q.brand, store = canonicalStore(q.store).ifBlank { canonicalStore(q.brand) },
            source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = label,
            kcal100 = per.kcal, protein100 = per.protein, carbs100 = per.carbs, fat100 = per.fat,
            fiber100 = per.fiber, sugar100 = per.sugar, sodium100 = per.sodium
        )
    }

    /**
     * Applies the fast AI nutrition review to the confirmation items. Estimate items take the reviewed
     * per-100 g values (also when ok); real products are changed only when the review found a clear
     * problem and supplied corrected values: those become a corrected AI estimate (chosen) while the
     * looked-up product stays selectable under "Other product". A problem without values only adds a note.
     */
    fun applyReviews(
        items: List<FoodMatch>, reviews: List<NutritionReview?>, estimateLabel: String, genericIssue: String
    ): List<FoodMatch> {
        if (items.isEmpty() || reviews.isEmpty()) return items
        val out = items.toMutableList()
        for (i in out.indices) {
            val r = reviews.getOrNull(i) ?: continue
            val m = out[i]
            val isEstimate = m.chosen.source == LOOKUP_SOURCE_ESTIMATE
            if (isEstimate) {
                val note = if (!r.ok) r.issue.ifBlank { genericIssue }.take(120) else ""
                val next = r.fix?.let { withEstimate(m, it) } ?: m
                out[i] = next.copy(aiNote = note)
            } else if (!r.ok) {
                val note = r.issue.ifBlank { genericIssue }.take(120)
                val fix = r.fix
                if (fix != null) {
                    val corrected = LookupCandidate(
                        name = m.query.desc.ifBlank { m.chosen.name }, brand = m.query.brand, store = m.query.store,
                        source = LOOKUP_SOURCE_ESTIMATE, sourceLabel = estimateLabel,
                        kcal100 = fix.kcal, protein100 = fix.protein, carbs100 = fix.carbs, fat100 = fix.fat,
                        fiber100 = fix.fiber, sugar100 = fix.sugar, sodium100 = fix.sodium
                    )
                    val base = m.copy(alternatives = (m.alternatives + m.chosen).distinct())
                    out[i] = recalc(base, m.grams, corrected).copy(aiNote = note, aiCorrected = true)
                } else {
                    out[i] = m.copy(aiNote = note)
                }
            }
        }
        return out
    }

    /** Replaces an estimate with refined per-100 g values (from the dedicated estimator pass) and rescales it. */
    fun withEstimate(m: FoodMatch, per: Per100Estimate): FoodMatch {
        val c = m.chosen.copy(
            source = LOOKUP_SOURCE_ESTIMATE, kcal100 = per.kcal, protein100 = per.protein,
            carbs100 = per.carbs, fat100 = per.fat,
            fiber100 = per.fiber, sugar100 = per.sugar, sodium100 = per.sodium
        )
        return recalc(m, m.grams, c)
    }

    /** Scales the chosen candidate to [grams] and returns the updated match. */
    fun recalc(m: FoodMatch, grams: Int, chosen: LookupCandidate): FoodMatch {
        val g = grams.coerceIn(1, 5000)
        val f = g / 100.0
        fun s(v: Double) = (v * f).round1().coerceAtLeast(0.0)
        return m.copy(
            chosen = chosen, grams = g, kcal = s(chosen.kcal100), protein = s(chosen.protein100),
            carbs = s(chosen.carbs100), fat = s(chosen.fat100), fiber = s(chosen.fiber100),
            sugar = s(chosen.sugar100), sodium = s(chosen.sodium100)
        )
    }

    /**
     * Switches the match to another candidate. The alternative list keeps its order (the previous choice
     * goes to the end), so "other product" cycles through every candidate instead of only two.
     */
    fun select(m: FoodMatch, candidate: LookupCandidate): FoodMatch = recalc(
        m.copy(alternatives = (m.alternatives + m.chosen).filter { it != candidate }.distinct()), m.grams, candidate
    )

    /** Shortens a long web page title for the confirmation card and diary (cut at a word boundary). */
    fun shortTitle(title: String, max: Int = 60): String {
        val clean = title.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= max) return clean
        val cut = clean.take((max - 1).coerceAtLeast(1)).trimEnd()
        val boundary = cut.lastIndexOf(' ').takeIf { it >= max / 2 } ?: cut.length
        val head = cut.take(boundary).trimEnd(' ', '-', '–', '—', '|', '·', ',', ';', ':', '.')
        return (head.ifBlank { cut }).trimEnd() + "…"
    }

    private fun decodeEntities(s: String): String = s.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")

    private fun getText(url: String, maxChars: Int = 400_000): String? = runCatching {
        webClient.newCall(
            Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "de-CH,de;q=0.9,en;q=0.6").build()
        ).execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.body?.string().orEmpty().take(maxChars).ifBlank { null }
        }
    }.getOrNull()

    /** Top result links from DuckDuckGo's HTML search page. Empty on any error or block. */
    suspend fun webResultLinks(query: String, max: Int = 3): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val html = getText("https://html.duckduckgo.com/html/?q=${URLEncoder.encode(query, "UTF-8")}&kl=ch-de") ?: return@runCatching emptyList()
            val out = LinkedHashSet<String>()
            val re = Regex("""class="result__a"[^>]*href="([^"]+)"|href="([^"]+)"[^>]*class="result__a"""")
            for (m in re.findAll(html)) {
                val raw = decodeEntities(m.groupValues[1].ifBlank { m.groupValues[2] })
                val url = if (raw.contains("uddg=")) {
                    val enc = Regex("uddg=([^&]+)").find(raw)?.groupValues?.get(1).orEmpty()
                    runCatching { URLDecoder.decode(enc, "UTF-8") }.getOrDefault("")
                } else raw
                if (url.startsWith("http") && !url.contains("duckduckgo.com")) out += url
                if (out.size >= max) break
            }
            out.toList()
        }.getOrDefault(emptyList())
    }.let { it }

    /**
     * Reads per-100 g values from a product page text (German/English/French labels). Returns null when no
     * complete and plausible nutrition block is found.
     */
    fun parseNutritionFromText(text: String): WebNutrition? {
        val t = text.replace('\u00A0', ' ').replace(Regex("[ \\t]+"), " ")
        fun num(raw: String): Double? = raw.replace(',', '.').toDoubleOrNull()
        val number = """(\d+(?:[.,]\d+)?)"""
        val unit = """(?:g|gramm|grams)"""
        /**
         * Reads "Fett 7,5 g" (label first) or "7,5 g Fett" (value first) from the same line and returns
         * (value, position). It never crosses a line break or another word, so prose like
         * "7,5 g Fett und 59,5 g Kohlenhydrate" cannot borrow the next nutrient's value.
         */
        fun nutrient(labels: String): Pair<Double, Int>? {
            val label = "(?:$labels)"
            val after = Regex("""(?i)(?<![\p{L}])$label(?![\p{L}])[ \t]*(?:\([^)]{0,12}\)[ \t]*)?[:=]?[ \t]*$number[ \t]*$unit\b""")
            val before = Regex("""(?i)(?<![\d.,])$number[ \t]*$unit[ \t]+$label(?![\p{L}])""")
            val m = after.find(t) ?: before.find(t) ?: return null
            return num(m.groupValues[1])?.let { it to m.range.first }
        }
        // Sodium/salt labels often use mg instead of g; return grams for both units.
        fun nutrientGrams(labels: String): Double? {
            val label = "(?:$labels)"
            val anyUnit = """(g|gramm|grams|mg|milligramm|milligrams)"""
            val after = Regex("""(?i)(?<![\p{L}])$label(?![\p{L}])[ \t]*(?:\([^)]{0,12}\)[ \t]*)?[:=]?[ \t]*$number[ \t]*$anyUnit\b""")
            val before = Regex("""(?i)(?<![\d.,])$number[ \t]*$anyUnit[ \t]+$label(?![\p{L}])""")
            val m = after.find(t) ?: before.find(t) ?: return null
            val v = num(m.groupValues[1]) ?: return null
            val u = m.groupValues[2].lowercase(Locale.ROOT)
            return if (u.startsWith("mg") || u.startsWith("milligram")) v / 1000.0 else v
        }
        val fat = nutrient("Fett(?:gehalt)?|Fat|Mati[èe]res grasses|Lipides") ?: return null
        val carbs = nutrient("Kohlenhydrat(?:e|en)?|Carbohydrates?|Glucides") ?: return null
        val protein = nutrient("Eiwei(?:ss|ß)|Protein|Prot[ée]ines") ?: return null
        if (fat.first !in 0.0..100.0 || carbs.first !in 0.0..100.0 || protein.first !in 0.0..100.0) return null
        val calc = protein.first * 4 + carbs.first * 4 + fat.first * 9

        // Some nutrition tables have a second column "je 100 kcal" (per 100 kcal). "100 kcal" right after
        // je/pro/per/each is a column header, not the energy of the food, so skip it.
        fun isReferenceColumn(start: Int, value: Int): Boolean {
            if (value != 100) return false
            val before = t.substring(maxOf(0, start - 12), start).lowercase(Locale.ROOT)
            return Regex("""(?:^|[^\p{L}])(?:je|pro|per|each|/)\s*$""").containsMatchIn(before)
        }
        val kcalCandidates = Regex("""(?i)(\d{2,4})[ \t]*kcal\b""").findAll(t).mapNotNull { m ->
            val v = m.groupValues[1].toIntOrNull()?.takeIf { it in 20..900 } ?: return@mapNotNull null
            if (isReferenceColumn(m.range.first, v)) null else v.toDouble() to m.range.first
        }.toList()
        val kjCandidates = Regex("""(?i)(\d{3,5})[ \t]*kJ\b""").findAll(t).mapNotNull { m ->
            val v = m.groupValues[1].toIntOrNull()?.takeIf { it in 80..3800 }?.toDouble() ?: return@mapNotNull null
            v / 4.184 to m.range.first
        }.toList()
        val energyCandidates = kcalCandidates.ifEmpty { kjCandidates }
        if (energyCandidates.isEmpty()) return null
        // Prefer the energy value next to the parsed macros (the nutrition table), not a portion or
        // comparison value elsewhere on the page. A small Atwater penalty resolves close candidates
        // (e.g. a "je 100 kcal" column or a comparison line directly below the table).
        val anchors = listOf(fat.second, carbs.second, protein.second)
        val kcal = energyCandidates
            .minByOrNull { (value, pos) -> anchors.minOf { abs(pos - it) } + 100.0 * abs(calc / value - 1.0) }!!.first
        if (calc > 0 && (calc < kcal * 0.3 || calc > kcal * 2.6)) return null
        fun near(labels: String): Double? = nutrient(labels)?.first
        val fiber = near("Ballaststoff(?:e|en)?|Fiber|Fibres alimentaires")?.takeIf { it in 0.0..100.0 } ?: 0.0
        val sugar = near("(?:davon|dont)[ \\t]+Zucker|Zucker|Sugars?|Sucres")?.takeIf { it in 0.0..100.0 } ?: 0.0
        val salt = nutrientGrams("Salz|Salt|Sel")?.takeIf { it in 0.0..30.0 }
        val sodiumMg = nutrientGrams("Natrium|Sodium")?.takeIf { it in 0.0..60.0 }?.let { it * 1000.0 }
            ?: salt?.let { it * 400.0 } ?: 0.0
        return WebNutrition(kcal, protein.first, carbs.first, fat.first, fiber, sugar, sodiumMg)
    }

    /** Search terms for the full web query: product, brand and shop (when not already in the product). */
    internal fun webSearchTerms(q: LookupQuery): String = listOfNotNull(
        q.desc.takeIf { it.isNotBlank() },
        q.brand.takeIf { it.isNotBlank() && !q.desc.contains(it, ignoreCase = true) },
        q.store.takeIf { it.isNotBlank() && !q.desc.contains(it, ignoreCase = true) && !q.brand.contains(it, ignoreCase = true) }
    ).joinToString(" ")

    /**
     * Search terms for the general web fallback. The shop name and retailer brands are dropped so blocked
     * or missing retailer pages still find independent nutrition pages for the product.
     */
    internal fun webFallbackTerms(q: LookupQuery): String = listOfNotNull(
        q.desc.takeIf { it.isNotBlank() },
        q.brand.takeIf { it.isNotBlank() && !q.desc.contains(it, ignoreCase = true) && canonicalStore(it).isBlank() }
    ).joinToString(" ")

    private suspend fun webCandidates(q: LookupQuery): List<LookupCandidate> = withContext(Dispatchers.IO) {
        val store = canonicalStore(q.store).ifBlank { canonicalStore(q.brand) }
        val domain = retailerDomain(store)
        suspend fun run(terms: String, site: String, onlyStore: Boolean, maxLinks: Int): List<LookupCandidate> {
            val query = "$terms nährwerte 100 g$site"
            val links = webResultLinks(query, maxLinks)
            val out = mutableListOf<LookupCandidate>()
            for (url in links) {
                val host = runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
                if (onlyStore && domain != null && host.isNotEmpty() && !host.endsWith(domain)) continue
                val html = getText(url) ?: continue
                val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
                    ?.let { htmlToText(it, 120) }?.trim().orEmpty()
                if (title.isBlank()) continue
                val n = parseNutritionFromText(htmlToText(html, 30_000)) ?: continue
                val candidate = LookupCandidate(
                    name = title, brand = "", store = canonicalStore(host),
                    source = LOOKUP_SOURCE_WEB, sourceLabel = host,
                    kcal100 = n.kcal100, protein100 = n.protein100, carbs100 = n.carbs100, fat100 = n.fat100,
                    fiber100 = n.fiber100, sugar100 = n.sugar100, sodium100 = n.sodium100, detail = host
                )
                // Only a page that clearly describes the queried product may replace the AI estimate.
                if (!isStrongMatch(q, candidate)) continue
                out += candidate
                if (out.size >= 2) break
            }
            return out
        }
        runCatching {
            if (domain != null) {
                val retailer = run(webSearchTerms(q), " site:$domain", onlyStore = true, maxLinks = 3)
                if (retailer.isNotEmpty()) return@runCatching retailer
                // Retailer pages often block automated requests (HTTP 403): use independent nutrition pages.
                run(webFallbackTerms(q), "", onlyStore = false, maxLinks = 4)
            } else {
                run(webSearchTerms(q), "", onlyStore = false, maxLinks = 3)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * True when the query names a brand or a shop. Only packaged products profit from a web page lookup;
     * generic foods (apple, oats, homemade dishes) use history and the AI estimate instead.
     */
    fun wantsWebLookup(q: LookupQuery): Boolean =
        q.brand.isNotBlank() || q.store.isNotBlank() || canonicalStore(q.desc).isNotBlank()

    /**
     * Main entry: resolves [q] to a [FoodMatch] with ranked candidates (chosen first). Never throws on
     * network errors; falls back to history/cache or the AI estimate.
     */
    suspend fun resolve(ctx: Context, dao: HealthDao, q: LookupQuery, date: String, meal: String, planned: Boolean): FoodMatch {
        val pool = mutableListOf<LookupCandidate>()
        // Cached AI estimates are not confirmed products: never let them hide Open Food Facts results.
        runCatching { dao.allCachedProducts() }.getOrDefault(emptyList())
            .filter { it.source != LOOKUP_SOURCE_ESTIMATE }
            .forEach { pool += fromCached(it) }
        runCatching {
            val since = LocalDate.now().minusDays(119).toString()
            dao.foodSince(since).filter { !it.planned && it.grams > 0 && it.kcal > 0 }
                .groupBy { normalize(it.text) }.values
                .forEach { list -> list.maxByOrNull { it.id }?.let { f -> fromHistory(f, ctx.getString(R.string.lookup_source_history))?.let { pool += it } } }
        }
        val online = runCatching { Net.isOnline(ctx) }.getOrDefault(false)
        // A confirmed or already logged product is the best match; skip the extra network search then.
        val localStrong = pool.any { isStrongMatch(q, it) }
        if (online && !localStrong && normalize(q.desc).isNotBlank()) {
            val search = listOfNotNull(
                q.desc,
                q.brand.takeIf { it.isNotBlank() && !q.desc.contains(it, ignoreCase = true) },
                q.store.takeIf { it.isNotBlank() && !q.desc.contains(it, ignoreCase = true) && !q.brand.contains(it, ignoreCase = true) }
            ).joinToString(" ")
            runCatching { OpenFoodFacts.search(search) }.getOrDefault(emptyList()).forEach { pool += fromProduct(it) }
        }
        // Web pages only help branded/packaged products and only when no local product (cache, history,
        // Open Food Facts) matches well and the user did not turn web lookup off in Settings.
        val webEnabled = runCatching { val t = Tokens(ctx); !t.has("web_lookup") || t.long("web_lookup") != 0L }.getOrDefault(true)
        val needWeb = online && webEnabled && wantsWebLookup(q) && pool.none { isStrongMatch(q, it) }
        val web = if (needWeb) runCatching { webCandidates(q) }.getOrDefault(emptyList()) else emptyList()
        estimateCandidate(q, ctx.getString(R.string.lookup_source_estimate))?.let { pool += it }
        pool += web
        val ranked = rankCandidates(q, pool, 5)
        val chosen = ranked.firstOrNull() ?: LookupCandidate(
            name = q.desc.ifBlank { q.brand.ifBlank { ctx.getString(R.string.data_food_fallback_name) } }, brand = q.brand,
            source = LOOKUP_SOURCE_ESTIMATE, kcal100 = 0.0, protein100 = 0.0, carbs100 = 0.0, fat100 = 0.0
        )
        val grams = q.grams.takeIf { it > 0 } ?: chosen.servingG.takeIf { it > 0 } ?: 100
        val base = FoodMatch(
            query = q, date = date, meal = meal, planned = planned, chosen = chosen, alternatives = ranked.drop(1),
            grams = grams, kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0
        )
        return recalc(base, grams, chosen)
    }

    /** Stores a confirmed product (values per 100 g) so the next lookup finds it instantly. */
    suspend fun remember(ctx: Context, dao: HealthDao, c: LookupCandidate) {
        if (c.kcal100 <= 0.0 && c.protein100 <= 0.0) return
        // An AI estimate must never turn into a "confirmed" cached product that blocks real database hits.
        if (c.source == LOOKUP_SOURCE_ESTIMATE) return
        val name = c.name.trim().take(70)
        if (name.isBlank()) return
        val now = System.currentTimeMillis()
        val existing = runCatching { dao.allCachedProducts() }.getOrDefault(emptyList())
            .firstOrNull {
                normalize(it.name) == normalize(name) && normalize(it.brand) == normalize(c.brand) &&
                    normalize(it.store) == normalize(c.store)
            }
        // Keep the original source (web, estimate, history, ...) when a remembered product is confirmed again.
        val source = if (c.source == LOOKUP_SOURCE_CACHE) c.sourceLabel.ifBlank { c.source } else c.source
        val row = CachedProduct(
            id = existing?.id ?: 0, name = name, brand = c.brand.trim().take(40), store = c.store.trim().take(30),
            source = source.take(20), kcal100 = c.kcal100.coerceIn(0.0, 1000.0), protein100 = c.protein100.coerceIn(0.0, 100.0),
            carbs100 = c.carbs100.coerceIn(0.0, 100.0), fat100 = c.fat100.coerceIn(0.0, 100.0),
            fiber100 = c.fiber100.coerceIn(0.0, 100.0), sugar100 = c.sugar100.coerceIn(0.0, 100.0),
            sodium100 = c.sodium100.coerceIn(0.0, 30000.0), servingG = c.servingG.coerceIn(0, 2000), lastUsedTs = now
        )
        runCatching { dao.restoreCachedProducts(listOf(row)) }
    }
}
