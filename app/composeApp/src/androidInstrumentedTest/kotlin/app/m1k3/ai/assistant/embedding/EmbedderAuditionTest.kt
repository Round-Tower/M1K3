package app.m1k3.ai.assistant.embedding

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.m1k3.ai.assistant.eval.EmbedSet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Scores question sets (EmbedSet) through an embedder the app does not hold yet: the results are read with
 * tools/eval/android/floor.py. Skipped unless the folder "embed-audition" in the app's own files (put there with run-as)
 * holds model.litertlm; every set.json in it, but the results, is scored to set.out.json.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8.
 */
@RunWith(AndroidJUnit4::class)
class EmbedderAuditionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.filesDir, "embed-audition")
    private val model = File(dir, "model.litertlm")

    @Test
    fun scoreEverySet() =
        runBlocking {
            assumeTrue("no embedder in $dir", model.isFile)
            val engine = LiteRtEmbeddingEngine("embeddinggemma-2-text-270m-int4", { model }, File(dir, "cache"))
            val opening = System.nanoTime()
            engine.loadModel().getOrThrow()
            Log.i(TAG, "opened in ${(System.nanoTime() - opening) / 1_000_000} ms")
            val words = List(100) { "tomato" }.joinToString(" ")
            engine.embed(words).getOrThrow()
            val timed = System.nanoTime()
            repeat(5) { assertEquals(768, engine.embed(words).getOrThrow().size) }
            Log.i(TAG, "a hundred words: ${(System.nanoTime() - timed) / 5_000_000} ms")
            val vector = engine.embed("where do I live", EmbeddingTaskType.QUERY).getOrThrow()
            assertTrue("not a unit vector", abs(vector.sumOf { (it * it).toDouble() } - 1) < 0.01)
            for (set in dir.listFiles { file -> file.name.endsWith(".json") && !file.name.endsWith(".out.json") }.orEmpty().sorted()) {
                val result = EmbedSet.parse(set.readText()).score(engine.modelName, { text, task -> engine.embed(text, task).getOrThrow() }, engine::cosineSimilarity)
                File(dir, set.nameWithoutExtension + ".out.json").writeText(result.toJson())
                Log.i(TAG, "scored ${set.name}")
            }
            engine.unloadModel()
        }

    private companion object {
        const val TAG = "EmbedderAudition"
    }
}
