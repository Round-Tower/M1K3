//
//  Tube.metal
//  M1K3App
//
//  The Tube skin's screen pass (TubeEffect.swift), run by RealityKit after it renders the companion:
//  1. tubeBright: the bright parts of the frame, at quarter resolution, past a soft threshold.
//  2. (MPSImageGaussianBlur blurs that, in Swift.)
//  3. tubeComposite: the frame, greyed to one phosphor, plus the blurred glow, a faint lit glass,
//     the flicker and the power-on sweep. The scanlines are the SwiftUI CRTOverlay's, on top.
//  The look's numbers live in TubeLook (M1K3Avatar) and arrive as TubeUniforms.
//
//  Colour is premultiplied: light added where the frame is clear (the glow, the glass) raises alpha
//  with it, so it shows over whatever the view sits on.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.6 (compiles; the look and its cost are
//  verify-by-launch on the iPhone and Mac). Prior: none (new file).
//

#include <metal_stdlib>
using namespace metal;

// Mirrors TubeUniforms in TubeEffect.swift field for field: six 4-byte scalars, 24 bytes.
struct TubeUniforms {
    float bloomStrength;
    float bloomThreshold;
    float brightness;   // the flicker, 1 − depth … 1
    float reveal;       // the power-on sweep, 0 … 1
    float glassGlow;
    uint monochrome;
};

constant half3 kLuma = half3(0.2126h, 0.7152h, 0.0722h);
// A white phosphor, a touch cool (P4).
constant half3 kPhosphor = half3(0.93h, 0.97h, 1.0h);

kernel void tubeBright(
    texture2d<half, access::sample> source [[texture(0)]],
    texture2d<half, access::write> bright [[texture(1)]],
    constant TubeUniforms &u [[buffer(0)]],
    uint2 gid [[thread_position_in_grid]])
{
    if (gid.x >= bright.get_width() || gid.y >= bright.get_height()) { return; }
    constexpr sampler linear(filter::linear, address::clamp_to_edge);
    float2 size = float2(bright.get_width(), bright.get_height());
    float2 texel = 1.0 / size;
    float2 uv = (float2(gid) + 0.5) * texel;
    // Four bilinear taps cover the 4×4 source block behind this quarter-res pixel.
    float2 q = texel * 0.25;
    half4 c = source.sample(linear, uv + float2(-q.x, -q.y))
            + source.sample(linear, uv + float2( q.x, -q.y))
            + source.sample(linear, uv + float2(-q.x,  q.y))
            + source.sample(linear, uv + float2( q.x,  q.y));
    c *= 0.25h;
    half luma = dot(c.rgb, kLuma);
    half knee = half(smoothstep(u.bloomThreshold, u.bloomThreshold + 0.25, float(luma)));
    half3 rgb = u.monochrome != 0 ? luma * kPhosphor : c.rgb;
    bright.write(half4(rgb * knee, 1.0h), gid);
}

kernel void tubeComposite(
    texture2d<half, access::sample> source [[texture(0)]],
    texture2d<half, access::sample> glow [[texture(1)]],
    texture2d<half, access::write> target [[texture(2)]],
    constant TubeUniforms &u [[buffer(0)]],
    uint2 gid [[thread_position_in_grid]])
{
    if (gid.x >= target.get_width() || gid.y >= target.get_height()) { return; }
    constexpr sampler linear(filter::linear, address::clamp_to_edge);
    float2 size = float2(target.get_width(), target.get_height());
    float2 uv = (float2(gid) + 0.5) / size;

    // Sampled at the target's coordinates, so a source of another size can't read out of bounds.
    half4 src = source.sample(linear, uv);
    half3 rgb = u.monochrome != 0 ? dot(src.rgb, kLuma) * kPhosphor : src.rgb;
    half3 bloom = glow.sample(linear, uv).rgb * half(u.bloomStrength);

    // The lit glass: brightest in the middle, gone by the corners.
    float2 centred = (uv - 0.5) * float2(size.x / size.y, 1.0);
    float r = length(centred) * 1.4;
    half glass = half(u.glassGlow * saturate(1.0 - r * r));

    half3 light = bloom + glass * kPhosphor;
    half3 colour = (rgb + light) * half(u.brightness);
    half alpha = max(src.a, saturate(max(max(light.r, light.g), light.b)));

    // Power-on: the picture opens from a bright line across the middle.
    if (u.reveal < 1.0) {
        float dy = abs(uv.y - 0.5) * 2.0;
        float open = max(u.reveal, 0.004);
        half shown = half(1.0 - smoothstep(open, open + 0.02, dy));
        float d = (dy - open) / 0.015; // squared by hand: pow() of a negative base is undefined in MSL
        half edge = half(exp(-d * d) * (1.0 - u.reveal));
        colour = colour * shown + edge * kPhosphor;
        alpha = max(alpha * shown, edge);
    }

    target.write(half4(colour, alpha), gid);
}
