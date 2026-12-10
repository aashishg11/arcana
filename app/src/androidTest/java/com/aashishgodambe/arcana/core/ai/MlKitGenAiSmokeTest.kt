package com.aashishgodambe.arcana.core.ai

import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aashishgodambe.arcana.MainActivity
import com.aashishgodambe.arcana.core.ai.cascade.NanoMultimodalDescriber
import com.aashishgodambe.arcana.core.ai.model.InferenceLocation
import com.aashishgodambe.arcana.core.ai.model.InferenceResult
import com.aashishgodambe.arcana.core.ai.model.RoutingHint
import com.aashishgodambe.arcana.core.ai.summary.MlKitCollectionSummarizer
import com.aashishgodambe.arcana.core.ai.writing.MlKitListingWriter
import com.aashishgodambe.arcana.core.domain.model.FunkoPop
import com.aashishgodambe.arcana.core.domain.model.ListDelta
import com.aashishgodambe.arcana.core.domain.model.WeeklyDeltas
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test of every feature on the shared `genai-common` library, through the production
 * classes. Run it after any ML Kit GenAI bump: one artifact can move `genai-common` under all the others,
 * which compiles fine but may only break at runtime. Needs a Nano device, foregrounded and unlocked.
 * No cloud calls (the Gemini path is forced on-device).
 */
@RunWith(AndroidJUnit4::class)
class MlKitGenAiSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext

    @Test
    fun summarization() = foreground {
        val deltas = WeeklyDeltas(
            totalDeltaCents = 13_500,
            lists = listOf(
                ListDelta("Marvel", 210_000, 225_000),
                ListDelta("Star Wars", 98_000, 95_000),
                ListDelta("Freddy Funko", 140_000, 141_500),
                ListDelta("Animation", 60_000, 60_000),
            ),
        )
        check("SUMMARY") { MlKitCollectionSummarizer(ctx).summarize(deltas) }
    }

    @Test
    fun rewriting() = foreground {
        val item = FunkoPop(
            localId = 1, name = "Fire Nation Aang", brand = "Funko", imageUrl = null,
            estimatedValueCents = 1000, lastKnownValueCents = null, quantity = 1,
            itemCondition = "Mint", packagingCondition = "Mint", series = listOf("Avatar: The Last Airbender"),
            productionTags = emptyList(), dateAdded = java.time.LocalDate.of(2023, 1, 1), pricePaidCents = null,
            storageLocation = null, upc = "0", popNumber = "4", exclusiveTo = null, isNftRedeemable = false,
        )
        check("REWRITE") { MlKitListingWriter(ctx).draft(item) }
    }

    @Test
    fun prompt_multimodal() = foreground {
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bmp = instrumentation.context.assets.open("mysterio473.jpg").use { BitmapFactory.decodeStream(it, null, opts) }!!
        val text = NanoMultimodalDescriber().describe(bmp) {}
        Log.i(TAG, "PROMPT → $text")
        assertNotNull("describer returned null (see NanoDescriber logs)", text)
        assertFalse("shared capture bitmap was recycled", bmp.isRecycled)
    }

    @Test
    fun firebase_on_device() = foreground {
        check("FIREBASE") {
            HybridGeminiService().generateText("In one sentence, what is a Funko Pop?", RoutingHint.OnlyOnDevice)
        }
    }

    /** Retries only while a feature is still provisioning; any other error fails with its cause. */
    private suspend fun check(label: String, run: () -> Flow<InferenceResult>) {
        var last: InferenceResult? = null
        for (attempt in 1..10) {
            val results = run().toList()
            last = results.last()
            val error = (last as? InferenceResult.Error)?.cause
            Log.i(TAG, "$label attempt $attempt · streamed=${results.count { it is InferenceResult.Streaming }} · $last")
            val provisioning = error?.message?.let { "not ready" in it || "setting up" in it } == true
            if (!provisioning) break
            delay(15_000)
        }
        (last as? InferenceResult.Error)?.let { throw AssertionError("$label failed", it.cause) }
        val ok = last as InferenceResult.Success
        assertTrue("$label returned no text", ok.fullText.isNotBlank())
        assertEquals(InferenceLocation.OnDevice, ok.metadata.executedOn)
    }

    private fun foreground(block: suspend () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.moveToState(Lifecycle.State.RESUMED)
            runBlocking { block() }
        }
    }

    private companion object {
        const val TAG = "GenAiSmoke"
    }
}
