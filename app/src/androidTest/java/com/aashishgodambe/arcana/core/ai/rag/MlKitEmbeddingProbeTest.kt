package com.aashishgodambe.arcana.core.ai.rag

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aashishgodambe.arcana.MainActivity
import com.aashishgodambe.arcana.core.data.database.ArcanaDatabase
import com.aashishgodambe.arcana.core.data.importer.HobbyDbCsvImporter
import com.aashishgodambe.arcana.core.data.importer.model.ImportResult
import com.aashishgodambe.arcana.core.data.repository.CollectibleRepositoryImpl
import com.aashishgodambe.arcana.core.domain.model.Collectible
import com.aashishgodambe.arcana.core.domain.model.FunkoPop
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.embedding.Content
import com.google.mlkit.genai.embedding.EmbeddingGeneration
import com.google.mlkit.genai.embedding.EmbeddingModel
import com.google.mlkit.genai.embedding.EmbeddingRequest
import com.google.mlkit.genai.embedding.ImagePart
import com.google.mlkit.genai.embedding.Modality
import com.google.mlkit.genai.embedding.Part
import com.google.mlkit.genai.embedding.TaskConfig
import com.google.mlkit.genai.embedding.TextPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/**
 * Capability probe for **ML Kit GenAI Embedding** (`genai-embedding:1.0.0-alpha1`, the AICore-provided
 * Embedding Gemma that Google's Jetpacker sample uses). Answers, on the real device, before any app code
 * depends on it:
 *
 * 1. Is it foreground-gated like Nano (ErrorCode 30)? — decides whether [EmbeddingIndexWorker] can index.
 * 2. Model metadata: dimension, modalities (IMAGE?), token limit, signature, deprecation dates; latency.
 * 3. **Text A/B** — the Week-11 semantic fixtures ranked over all 504 items by ML Kit vs the side-loaded
 *    LiteRT EmbeddingGemma, same document shape, same hit rule, pure embedding ranking (no router).
 * 4. **Visual** — owned eval photos vs catalog images (HobbyDB Image URL) of a candidate gallery.
 *
 * Probe only: logs a report, asserts nothing beyond "a model exists". Run with
 * `installDebug + installDebugAndroidTest + am instrument` (never connectedAndroidTest — it wipes the
 * side-loaded LiteRT model). Logcat tag `EmbedProbe`.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MlKitEmbeddingProbeTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    /** a — headless (no Activity resumed): the WorkManager situation. */
    @Test
    fun a_headless_embedding() = runBlocking {
        val model = firstModelOrNull() ?: return@runBlocking
        val r = runCatching { embedText(model, "Spider-Man from Marvel, a Funko Pop", TaskConfig.RetrievalDocument()) }
        r.onSuccess { Log.i(TAG, "HEADLESS embed OK · dim=${it.size} → background indexing is possible") }
            .onFailure { Log.w(TAG, "HEADLESS embed FAILED → foreground-gated? ${it.javaClass.simpleName}: ${it.message}") }
        model.close()
    }

    /** b — capability + latency, foregrounded. */
    @Test
    fun b_capabilities_and_latency() = foreground {
        val models = EmbeddingGeneration.getEmbeddingModels()
        Log.i(TAG, "models on device: ${models.size}")
        assumeTrue("no ML Kit embedding model on this device", models.isNotEmpty())
        models.forEachIndexed { i, m ->
            val status = m.checkStatus()
            Log.i(TAG, "[$i] status=${statusName(status)}")
            if (status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING) download(m)
            Log.i(TAG, "[$i] status(after)=${statusName(m.checkStatus())}")
            Log.i(TAG, "[$i] metadata=${runCatching { m.getMetadata() }.getOrElse { "ERR ${it.message}" }}")
            Log.i(TAG, "[$i] signature=${runCatching { m.getModelSignature() }.getOrElse { "ERR ${it.message}" }}")
            Log.i(TAG, "[$i] tokenLimit=${runCatching { m.getTokenLimit() }.getOrElse { "ERR ${it.message}" }}")
            Log.i(TAG, "[$i] deprecated=${runCatching { m.isDeprecated() }.getOrElse { "ERR ${it.message}" }}")

            val warm = timed { m.warmup() }
            Log.i(TAG, "[$i] warmup=${warm}ms")
            val first = timed { embedText(m, "Vhagar from House of the Dragon", TaskConfig.RetrievalDocument()) }
            val lat = (1..20).map { n -> timed { embedText(m, "query number $n about a Funko Pop", TaskConfig.RetrievalQuery()) } }.sorted()
            Log.i(TAG, "[$i] text embed: first=${first}ms · p50=${lat[10]}ms · p90=${lat[18]}ms · max=${lat.last()}ms")

            // Matryoshka check: does a 256-truncated vector rank like the full one? (cos(full) vs cos(256))
            val a = embedText(m, "dragons", TaskConfig.RetrievalQuery())
            val b = embedText(m, "Vhagar from House of the Dragon, a Funko Pop", TaskConfig.RetrievalDocument())
            val c = embedText(m, "Batman from DC Comics, a Funko Pop", TaskConfig.RetrievalDocument())
            Log.i(TAG, "[$i] MRL: full dragons·Vhagar=${f(EmbeddingMath.cosine(a, b))} dragons·Batman=${f(EmbeddingMath.cosine(a, c))} · " +
                "256: ${f(EmbeddingMath.cosine(EmbeddingMath.truncate(a, 256), EmbeddingMath.truncate(b, 256)))} / " +
                "${f(EmbeddingMath.cosine(EmbeddingMath.truncate(a, 256), EmbeddingMath.truncate(c, 256)))}")
            m.close()
        }
    }

    /** c — text A/B over the full 504 collection vs the side-loaded LiteRT encoder. */
    @Test
    fun c_text_ab_vs_litert() = foreground {
        val model = firstModelOrNull() ?: return@foreground
        val items = loadCollection()
        val queries = loadSemanticFixtures()
        Log.i(TAG, "text A/B · ${items.size} items · ${queries.size} semantic queries")

        val docTexts = items.map { CollectionDocument.of(it) }
        val t0 = SystemClock.elapsedRealtime()
        val mlkitDocs = docTexts.map { embedText(model, it, TaskConfig.RetrievalDocument()) }
        val mlkitIndexMs = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "ML Kit index: ${items.size} docs in ${mlkitIndexMs}ms (${mlkitIndexMs / items.size}ms/doc)")
        score("MLKIT full", items, queries, mlkitDocs) { embedText(model, it, TaskConfig.RetrievalQuery()) }
        score("MLKIT 256 ", items, queries, mlkitDocs.map { EmbeddingMath.truncate(it, 256) }) {
            EmbeddingMath.truncate(embedText(model, it, TaskConfig.RetrievalQuery()), 256)
        }
        model.close()

        val litert = EmbeddingGemmaEncoder(ctx.applicationContext)
        if (!litert.isModelAvailable()) { Log.w(TAG, "LiteRT EmbeddingGemma not side-loaded — no baseline column"); return@foreground }
        val t1 = SystemClock.elapsedRealtime()
        val liteDocs = docTexts.map { EmbeddingMath.truncate(litert.embedDocument(it)!!, EmbeddingMath.SHIPPING_DIMENSION) }
        Log.i(TAG, "LiteRT index: ${items.size} docs in ${SystemClock.elapsedRealtime() - t1}ms")
        score("LITERT 256", items, queries, liteDocs) {
            EmbeddingMath.truncate(litert.embedQuery(it)!!, EmbeddingMath.SHIPPING_DIMENSION)
        }
    }

    /** d — visual: owned eval photos → nearest catalog image in a candidate gallery. */
    @Test
    fun d_visual_photo_to_catalog() = foreground {
        val model = firstModelOrNull() ?: return@foreground
        val modalities = runCatching { model.getMetadata()?.supportedModalities }.getOrNull().orEmpty()
        Log.i(TAG, "modalities=$modalities (IMAGE=${Modality.IMAGE})")
        if (Modality.IMAGE !in modalities) { Log.w(TAG, "VISUAL: model is text-only on this device — skipping"); return@foreground }

        val items = loadCollection().filterIsInstance<FunkoPop>()
        val photos = loadPhotoFixtures().filter { it.owned }
        // The photographed item(s) for each owned pop number, plus a fixed-seed random set of distractors.
        val targets = items.filter { p -> photos.any { it.popNumber == p.popNumber && it.matches(p) } }
        // `-e gallery all` → the whole 504-item collection, image-only (the honest gallery size; ~20 min).
        val full = InstrumentationRegistry.getArguments().getString("gallery") == "all"
        val distractors = if (full) items - targets.toSet() else (items - targets.toSet()).shuffled(Random(11)).take(DISTRACTORS)
        val gallery = (targets + distractors).filter { it.imageUrl != null }
        Log.i(TAG, "VISUAL gallery: ${targets.size} targets + ${distractors.size} distractors · ${photos.size} owned photos · full=$full")

        // Save/resume: AICore quota-throttles after ~420 image embeds (then ~1 per 4 min), so every vector is
        // persisted as it's computed, keyed by model signature, and a run stops cleanly once it has spent its
        // throttle budget (`-e maxThrottleMin N`, default 10). Re-running resumes from the cache.
        val signature = runCatching { model.getModelSignature() }.getOrNull() ?: "unknown"
        val cache = VectorCache(java.io.File(ctx.filesDir, "embed_probe/$signature.tsv"))
        throttleBudgetMs = (InstrumentationRegistry.getArguments().getString("maxThrottleMin")?.toLongOrNull() ?: 10L) * 60_000L
        Log.i(TAG, "VISUAL cache: ${cache.size} vectors already saved (${cache.file.absolutePath}) · throttle budget ${throttleBudgetMs / 60_000} min")

        var imgMs = 0L
        var embeds = 0
        val galleryVecs = try {
            gallery.mapIndexedNotNull { i, p ->
                val url = p.imageUrl!!
                val needImg = !cache.has("g:img:$url")
                val needBoth = !full && !cache.has("g:both:$url")
                val bmp = if (needImg || needBoth) (fetch(url) ?: return@mapIndexedNotNull null) else null
                val t = SystemClock.elapsedRealtime()
                val img = cache.getOrPut("g:img:$url") { embeds++; embedParts(model, listOf(ImagePart(bmp!!)), TaskConfig.RetrievalDocument()) }
                val both = if (full) img else cache.getOrPut("g:both:$url") {
                    embeds++; embedParts(model, listOf(TextPart(CollectionDocument.of(p)), ImagePart(bmp!!)), TaskConfig.RetrievalDocument())
                }
                imgMs += SystemClock.elapsedRealtime() - t
                if (i % 50 == 0) Log.i(TAG, "  gallery progress ${i}/${gallery.size} · cache=${cache.size}")
                Triple(p, img, both)
            }
        } catch (e: ThrottleBudgetSpent) {
            Log.w(TAG, "VISUAL PAUSED: throttle budget spent after $embeds new embeds · ${cache.size} vectors saved · re-run to resume")
            return@foreground
        }
        Log.i(TAG, "VISUAL gallery embedded: ${galleryVecs.size}/${gallery.size} items · $embeds new embeds this run · " +
            "${if (embeds == 0) 0 else (imgMs - throttleWaitMs) / embeds}ms/embed (excl. throttle) · throttle: $throttleHits BUSY hits, ${throttleWaitMs / 1000}s waited")

        var top1Img = 0; var top5Img = 0; var top1Both = 0; var top5Both = 0
        for (ph in photos) {
            val q = try {
                cache.getOrPut("q:${ph.photo}") {
                    val bmp = assets.open(ph.photo).use { BitmapFactory.decodeStream(it) }
                    embedParts(model, listOf(ImagePart(bmp)), TaskConfig.RetrievalQuery())
                }
            } catch (e: ThrottleBudgetSpent) {
                Log.w(TAG, "VISUAL PAUSED during photo queries · ${cache.size} vectors saved · re-run to resume")
                return@foreground
            }
            val byImg = galleryVecs.sortedByDescending { EmbeddingMath.cosine(q, it.second) }.map { it.first }
            val byBoth = galleryVecs.sortedByDescending { EmbeddingMath.cosine(q, it.third) }.map { it.first }
            val hit = { p: FunkoPop -> p.popNumber == ph.popNumber && ph.matches(p) }
            if (hit(byImg.first())) top1Img++; if (byImg.take(5).any(hit)) top5Img++
            if (hit(byBoth.first())) top1Both++; if (byBoth.take(5).any(hit)) top5Both++
            Log.i(TAG, "  ${ph.photo.padEnd(24)} ${ph.mode.padEnd(9)} want=#${ph.popNumber.padEnd(4)} img#1=${byImg.first().name.take(28)} " +
                "rank=${byImg.indexOfFirst(hit) + 1} · img+text rank=${byBoth.indexOfFirst(hit) + 1}")
        }
        val n = photos.size
        Log.i(TAG, "VISUAL (gallery=${galleryVecs.size}) image-only top-1 $top1Img/$n top-5 $top5Img/$n · image+text top-1 $top1Both/$n top-5 $top5Both/$n")
    }

    /** e � embed every photo fixture (incl. the unowned ones) into the cache, for offline false-match analysis. */
    @Test
    fun e_embed_all_photo_queries() = foreground {
        val model = firstModelOrNull() ?: return@foreground
        val signature = runCatching { model.getModelSignature() }.getOrNull() ?: "unknown"
        val cache = VectorCache(java.io.File(ctx.filesDir, "embed_probe/$signature.tsv"))
        throttleBudgetMs = 60_000L
        assets.open("eval/photo_fixtures.tsv").bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.drop(1)
            .map { it.substringBefore("\t").trim() }
            .forEach { photo ->
                cache.getOrPut("q:$photo") {
                    val bmp = assets.open(photo).use { BitmapFactory.decodeStream(it) }
                    embedParts(model, listOf(ImagePart(bmp)), TaskConfig.RetrievalQuery())
                }
            }
        Log.i(TAG, "photo queries cached � ${cache.size} vectors")
        model.close()
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun score(
        label: String, items: List<Collectible>, queries: List<Pair<String, List<String>>>,
        docs: List<FloatArray>, embedQuery: suspend (String) -> FloatArray,
    ) {
        var top1 = 0; var topk = 0
        for ((q, targets) in queries) {
            val qv = embedQuery(q)
            val ranked = docs.indices.sortedByDescending { EmbeddingMath.cosine(qv, docs[it]) }.take(5).map { items[it] }
            val match = { c: Collectible -> targets.any { t -> t in c.name.lowercase() || t in c.series.joinToString(" ").lowercase() } }
            val h1 = match(ranked.first()); val hk = ranked.any(match)
            if (h1) top1++; if (hk) topk++
            Log.i(TAG, "  $label [${if (h1) "OK " else if (hk) "~k " else "XX "}] ${q.padEnd(30)} #1=${ranked.first().name.take(30)}")
        }
        Log.i(TAG, "TEXT $label: top-1 $top1/${queries.size} · top-5 $topk/${queries.size}")
    }

    private suspend fun firstModelOrNull(): EmbeddingModel? {
        val m = runCatching { EmbeddingGeneration.getEmbeddingModels().firstOrNull() }
            .onFailure { Log.w(TAG, "getEmbeddingModels threw: ${it.message}", it) }.getOrNull()
        if (m == null) Log.w(TAG, "no ML Kit embedding model available")
        assumeTrue("no ML Kit embedding model on this device", m != null)
        return m
    }

    private suspend fun embedText(m: EmbeddingModel, text: String, task: TaskConfig): FloatArray =
        embedParts(m, listOf(TextPart(text)), task)

    /**
     * AICore quota-throttles bulk use: after ~100–150 back-to-back image embeds it throws ErrorCode 9
     * (BUSY / "out of usage quota") rather than queueing. Back off and retry, and count it — the throttle
     * profile is itself a finding for how a real indexer must pace.
     */
    private suspend fun embedParts(m: EmbeddingModel, parts: List<Part>, task: TaskConfig): FloatArray {
        var backoff = 5_000L
        repeat(8) { attempt ->
            try {
                embedCalls++
                return m.generateEmbedding(EmbeddingRequest(Content(parts), task)).embedding.vector
            } catch (e: GenAiException) {
                if (e.errorCode != GenAiException.ErrorCode.BUSY) throw e
                if (attempt == 7) throw ThrottleBudgetSpent()   // still throttled after all retries → pause, keep cache
                if (throttleWaitMs + backoff > throttleBudgetMs) throw ThrottleBudgetSpent()
                throttleHits++; throttleWaitMs += backoff
                Log.w(TAG, "BUSY (quota) after $embedCalls calls · backing off ${backoff / 1000}s (hit #$throttleHits)")
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(120_000L)
            }
        }
        error("unreachable")
    }

    private var embedCalls = 0
    private var throttleHits = 0
    private var throttleWaitMs = 0L
    private var throttleBudgetMs = Long.MAX_VALUE

    private class ThrottleBudgetSpent : RuntimeException()

    /** Append-only TSV of `key \t f1,f2,…` in the app's files dir — survives test reinstalls (not connectedAndroidTest). */
    private class VectorCache(val file: java.io.File) {
        private val map = HashMap<String, FloatArray>()

        init {
            file.parentFile?.mkdirs()
            if (file.exists()) file.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) runCatching { map[line.substring(0, tab)] = line.substring(tab + 1).split(',').map { it.toFloat() }.toFloatArray() }
            }
        }

        val size get() = map.size
        fun has(key: String) = key in map

        suspend fun getOrPut(key: String, compute: suspend () -> FloatArray): FloatArray =
            map[key] ?: compute().also { v ->
                map[key] = v
                file.appendText("$key\t${v.joinToString(",")}\n")
            }
    }

    private suspend fun download(m: EmbeddingModel) {
        withTimeoutOrNull(8 * 60_000L) { m.download().collect { Log.i(TAG, "download · $it") } }
            ?: Log.w(TAG, "download did not finish in 8 min")
    }

    private fun foreground(block: suspend () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.moveToState(Lifecycle.State.RESUMED)
            runBlocking { block() }
        }
    }

    private suspend fun loadCollection(): List<Collectible> {
        val db = Room.inMemoryDatabaseBuilder(ctx, ArcanaDatabase::class.java).build()
        try {
            val repo = CollectibleRepositoryImpl(db, db.collectibleDao(), db.funkoMetadataDao(), db.seriesDao(), db.valueSnapshotDao())
            val parsed = assets.open(CSV_FIXTURE).use { HobbyDbCsvImporter.parse(it) } as ImportResult.Success
            repo.importFrom(parsed.items)
            return repo.allCollectibles()
        } finally { db.close() }
    }

    private fun lines(path: String) = assets.open(path).bufferedReader().readLines()
        .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.drop(1).map { it.split("\t") }

    private fun loadSemanticFixtures() = lines(QUERY_FIXTURE).filter { it.size >= 4 && it[2].trim() == "semantic" }
        .map { it[0].trim() to it[3].split("|").map { t -> t.trim().lowercase() } }

    private data class Photo(val photo: String, val popNumber: String, val franchise: String, val character: String, val owned: Boolean, val mode: String) {
        /** Same corroboration idea as the cascade: number + (character or franchise) in name/series. */
        fun matches(p: FunkoPop): Boolean {
            val hay = (p.name + " " + p.series.joinToString(" ")).lowercase()
            return listOf(character, franchise).filter { it.isNotBlank() }.any { it.lowercase() in hay }
        }
    }

    private fun loadPhotoFixtures() = lines(PHOTO_FIXTURE).filter { it.size >= 9 }
        .map { Photo(it[0].trim(), it[2].trim(), it[3].trim(), it[4].trim(), it[6].trim() == "yes", it[8].trim()) }

    private suspend fun fetch(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            (URL(url).openConnection() as HttpURLConnection).run {
                connectTimeout = 10_000; readTimeout = 15_000
                inputStream.use { BitmapFactory.decodeStream(it) }
            }
        }.onFailure { Log.w(TAG, "fetch failed $url: ${it.message}") }.getOrNull()
    }

    private inline fun timed(block: () -> Unit): Long {
        val t = SystemClock.elapsedRealtime(); block(); return SystemClock.elapsedRealtime() - t
    }

    private fun f(x: Float) = "%.3f".format(x)

    private fun statusName(s: Int) = when (s) {
        FeatureStatus.UNAVAILABLE -> "UNAVAILABLE"; FeatureStatus.DOWNLOADABLE -> "DOWNLOADABLE"
        FeatureStatus.DOWNLOADING -> "DOWNLOADING"; FeatureStatus.AVAILABLE -> "AVAILABLE"; else -> "?$s"
    }

    private companion object {
        const val TAG = "EmbedProbe"
        const val CSV_FIXTURE = "collectibles_2026-07-03.csv"
        const val QUERY_FIXTURE = "eval/query_fixtures.tsv"
        const val PHOTO_FIXTURE = "eval/photo_fixtures.tsv"
        const val DISTRACTORS = 60
    }
}
