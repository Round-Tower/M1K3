package app.m1k3.ai.assistant.avatar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.avatar.CrtTreatment
import kotlin.math.PI
import kotlin.math.sin

private val Phosphor = Color(0xFFE8E8E8) // white phosphor: the site's ink, as on the iPhone app
private val PhosphorDeep = Color(0xFF8A8A8A) // the glow's floor, the site's dim ink

/**
 * The white-phosphor CRT skin, drawn *over* the [Companion3DView]
 * TextureView: repeating scanlines (semi-transparent black darkens the fox
 * beneath), an edge vignette, a faint additive phosphor bloom at centre, a
 * slow drifting hum-bar, and a mains flicker — all breathing with the
 * [CrtTreatment] the avatar's activity dials.
 *
 * On first mount it plays a CRT **power-on**: a fade-up from black plus a
 * bright band that sweeps down the tube. Pure texture — it never samples the
 * fox (a separate render surface), so there is no chromatic-aberration pass;
 * the aberration lives in the additive glow instead.
 *
 * The 60 fps clock is read inside the [Canvas] draw lambda, so it forces a
 * redraw but never a recomposition.
 *
 * MurphySig: kev+claude-opus-4-8 / confidence 0.78 / 2026-08-23
 * Rationale: overlay texture is the only CRT pass a separate SurfaceView/
 * TextureView permits without rendering the fox to an offscreen target;
 * bloom for the tube glow lives in Filament, the tube *feel* lives here.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — amber became white phosphor to
 * match the iPhone app (scanlines, vignette 0.38, a 5% white band), and the
 * centre glow dropped from 22% to 8% because white adds up faster than amber.
 * Confidence 0.6: the fox has not been seen on a phone with these values.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — Kev: "perhaps we need to look at
 * lowering overdraw ... perhaps we can use some Compose Shaders". On Android 13+
 * the tube is one AGSL shader ([CRT_AGSL]) drawn twice, a darkening pass and a
 * light pass, instead of five to seven gradient fills over the face every frame;
 * older phones keep the brushes below ([drawCrtBrushes]). Same picture by
 * construction (the same terms, the light now added after all the darkening);
 * a shader that fails to compile falls back to the brushes. Confidence 0.65:
 * seen on an emulator, not on the Pixel.
 */
@Composable
fun CrtOverlay(
    treatment: CrtTreatment,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    var elapsed by remember { mutableStateOf(0.0) }
    // The tube's clock stops while [animate] is off and picks up where it left
    // off: a frozen face behind text being read, not a restart each time.
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        val resumeFrom = elapsed
        var start = -1L
        while (true) {
            withFrameNanos { now ->
                if (start < 0) start = now
                elapsed = resumeFrom + (now - start) / 1_000_000_000.0
            }
        }
    }

    val powerOn = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        powerOn.animateTo(1f, tween(durationMillis = 750, easing = FastOutSlowInEasing))
    }

    // Android 13+: one shader, two passes. Null below 13 or if AGSL refuses it.
    val shaders = remember { crtShaders() }

    Canvas(modifier = modifier) {
        val t = elapsed
        val on = powerOn.value
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        if (shaders != null) {
            drawCrtShaders(shaders, treatment, t.toFloat(), on)
        } else {
            drawCrtBrushes(treatment, t, on)
        }
    }
}

/** The tube as two AGSL passes: everything that darkens (scanlines, vignette, flicker, power-on), then everything that glows. */
private class CrtShaders(
    val dark: RuntimeShader,
    val light: RuntimeShader,
)

private fun crtShaders(): CrtShaders? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching { CrtShaders(RuntimeShader(CRT_AGSL), RuntimeShader(CRT_AGSL)) }
        .onFailure { logger.w(it) { "CRT shader refused; drawing with brushes" } }
        .getOrNull()
}

private fun DrawScope.drawCrtShaders(
    shaders: CrtShaders,
    treatment: CrtTreatment,
    t: Float,
    on: Float,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    for ((shader, lightPass) in listOf(shaders.dark to 0f, shaders.light to 1f)) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("t", t)
        shader.setFloatUniform("lineHeight", 3f * density)
        shader.setFloatUniform("scan", treatment.scanlineStrength)
        shader.setFloatUniform("glow", treatment.phosphorGlow)
        shader.setFloatUniform("hz", treatment.flickerHz)
        shader.setFloatUniform("on", on)
        shader.setFloatUniform("lightPass", lightPass)
    }
    // Darkening: black at (1 - what survives), so the fox beneath keeps that share of its light.
    drawRect(brush = ShaderBrush(shaders.dark))
    // Light: added on top, as the brushes' Plus blend did.
    drawRect(brush = ShaderBrush(shaders.light), blendMode = BlendMode.Plus)
}

/** The tube drawn with brushes: Android 12 and older, or when the shader is refused. */
private fun DrawScope.drawCrtBrushes(
    treatment: CrtTreatment,
    t: Double,
    on: Float,
) {
    run {
        val w = size.width
        val h = size.height

        // Mains flicker — a small brightness dip oscillating at the tube's hum.
        val flickerPhase = sin(2.0 * PI * treatment.flickerHz * t).toFloat()
        val flickerDip = 0.04f * (0.5f + 0.5f * flickerPhase)

        // --- additive phosphor bloom (centre), lifted by activity ---
        val glow = treatment.phosphorGlow * on
        drawRect(
            brush =
                Brush.radialGradient(
                    colors =
                        listOf(
                            Phosphor.copy(alpha = 0.08f * glow),
                            PhosphorDeep.copy(alpha = 0.04f * glow),
                            Color.Transparent,
                        ),
                    center = Offset(w / 2f, h * 0.46f),
                    radius = maxOf(w, h) * 0.62f,
                ),
            blendMode = BlendMode.Plus,
        )

        // --- scanlines: a repeating soft dark line every ~3px ---
        val lineHeight = 3f * density
        drawRect(
            brush =
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.5f to Color.Black.copy(alpha = treatment.scanlineStrength),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = lineHeight,
                    tileMode = TileMode.Repeated,
                ),
        )

        // --- hum-bar: a faint bright band drifting slowly down the tube ---
        val barY = ((t * 0.08) % 1.0).toFloat() * h
        val barH = h * 0.14f
        drawRect(
            brush =
                Brush.verticalGradient(
                    colors =
                        listOf(
                            Color.Transparent,
                            Phosphor.copy(alpha = 0.05f * on),
                            Color.Transparent,
                        ),
                    startY = barY,
                    endY = barY + barH,
                ),
            topLeft = Offset(0f, barY),
            size = Size(w, barH),
            blendMode = BlendMode.Plus,
        )

        // --- vignette: darken the edges into the bezel ---
        drawRect(
            brush =
                Brush.radialGradient(
                    0.55f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = 0.38f),
                    center = Offset(w / 2f, h / 2f),
                    radius = maxOf(w, h) * 0.72f,
                ),
        )

        // --- flicker dip over the whole tube ---
        if (flickerDip > 0f) {
            drawRect(color = Color.Black.copy(alpha = flickerDip))
        }

        // --- power-on: fade up from black + a bright sweep band ---
        if (on < 1f) {
            drawRect(color = Color.Black.copy(alpha = 1f - on))
            val sweepY = on * h
            val sweepH = h * 0.06f
            drawRect(
                brush =
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Phosphor.copy(alpha = 0.22f), Color.Transparent),
                        startY = sweepY - sweepH,
                        endY = sweepY + sweepH,
                    ),
                topLeft = Offset(0f, sweepY - sweepH),
                size = Size(w, sweepH * 2f),
                blendMode = BlendMode.Plus,
            )
        }
    }
}

private val logger = Logger.withTag("CrtOverlay")

/**
 * The tube in AGSL: the same terms as [drawCrtBrushes]. `lightPass` 0 returns
 * black at the alpha that darkens the fox to what the scanline, vignette,
 * flicker and power-on leave of it; 1 returns the light to add (the centre
 * glow, the hum bar and the power-on sweep), premultiplied for a Plus blend.
 */
private const val CRT_AGSL = """
uniform float2 size;
uniform float t;
uniform float lineHeight;
uniform float scan;
uniform float glow;
uniform float hz;
uniform float on;
uniform float lightPass;

const float PHOSPHOR = 0.9098;
const float PHOSPHOR_DEEP = 0.5412;

half4 main(float2 p) {
    float w = size.x;
    float h = size.y;
    if (lightPass > 0.5) {
        // Centre glow: 8% phosphor at the middle, 4% deep phosphor halfway, nothing at the edge.
        float r = length(p - float2(w * 0.5, h * 0.46)) / (max(w, h) * 0.62);
        float bloom = r < 0.5
            ? mix(0.08 * PHOSPHOR, 0.04 * PHOSPHOR_DEEP, r / 0.5)
            : mix(0.04 * PHOSPHOR_DEEP, 0.0, clamp((r - 0.5) / 0.5, 0.0, 1.0));
        bloom *= glow * on;
        // Hum bar: a band 14% of the height drifting down, brightest in its middle.
        float barY = fract(t * 0.08) * h;
        float u = (p.y - barY) / (h * 0.14);
        float hum = (u >= 0.0 && u <= 1.0) ? (1.0 - abs(u * 2.0 - 1.0)) * 0.05 * PHOSPHOR * on : 0.0;
        // Power-on sweep: a bright band travelling down while the tube warms.
        float sweep = 0.0;
        if (on < 1.0) {
            float v = abs(p.y - on * h) / (h * 0.06);
            sweep = v < 1.0 ? (1.0 - v) * 0.22 * PHOSPHOR : 0.0;
        }
        float light = bloom + hum + sweep;
        return half4(light, light, light, light);
    }
    // Scanlines: a soft dark line every lineHeight pixels, darkest in its middle.
    float f = fract(p.y / lineHeight);
    float scanA = scan * (1.0 - abs(f * 2.0 - 1.0));
    // Vignette: clear to 55% of the radius, 38% black at the edge and beyond.
    float rv = length(p - float2(w * 0.5, h * 0.5)) / (max(w, h) * 0.72);
    float vignetteA = 0.38 * clamp((rv - 0.55) / 0.45, 0.0, 1.0);
    // Mains flicker and the power-on fade from black.
    float flicker = 0.04 * (0.5 + 0.5 * sin(6.2831853 * hz * t));
    float kept = (1.0 - scanA) * (1.0 - vignetteA) * (1.0 - flicker) * on;
    return half4(0.0, 0.0, 0.0, 1.0 - kept);
}
"""
