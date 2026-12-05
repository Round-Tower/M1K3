package app.m1k3.ai.assistant.avatar

import app.m1k3.ai.domain.avatar.FoxClip
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The shipped fox carries every clip the app asks for, each moving every bone. A clip that is
 * missing falls back to Survey without a word, and one that moves only some bones leaves the
 * rest wherever the last clip put them during a fade.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Sit and Lie were appended to fox.glb by `tools/companion/merge_clips.py`.
 * Confidence: 0.85
 */
class FoxAssetTest {
    private val gltf by lazy {
        val bytes = File("src/androidMain/assets/companions/fox.glb").readBytes()
        val head = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, head.getInt(0), "a binary glTF")
        val jsonLength = head.getInt(12)
        Json.parseToJsonElement(String(bytes, 20, jsonLength, Charsets.UTF_8)).jsonObject
    }

    private val animations by lazy {
        gltf["animations"]!!.jsonArray.associate { anim ->
            val o = anim.jsonObject
            o["name"]!!.jsonPrimitive.content to o["channels"]!!.jsonArray.size
        }
    }

    @Test
    fun `every clip the app plays is in the file`() {
        val missing = FoxClip.entries.map { it.modelName }.filterNot { it in animations }
        assertTrue(missing.isEmpty(), "fox.glb lacks $missing (has ${animations.keys})")
    }

    @Test
    fun `every clip moves the whole skeleton`() {
        val joints =
            gltf["skins"]!!
                .jsonArray[0]
                .jsonObject["joints"]!!
                .jsonArray.size
        // Translation, rotation and scale for every joint, as the Khronos clips have.
        animations.forEach { (name, channels) -> assertEquals(joints * 3, channels, "clip $name") }
    }
}
