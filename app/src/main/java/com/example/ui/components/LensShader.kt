package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * AGSL (Android 13+) port of the "Liquid Glass Kit" fragment shader (liquid-glass.js), drawn as a pill lens.
 *
 *  - Edge profile: t = clamp(distInsideEdge / rim, 0, 1); m = 1 - sqrt(1 - (1 - t)^2)  (1 at the edge, 0 by `rim`)
 *  - Edge direction n: finite differences of a slightly rounder copy of the shape, so the bend flows around corners
 *  - THE BEND: content is looked up at (centre + localPos / zoom) + (-n * m * rim * bend)
 *  - Rainbow fringe: red / green / blue use the offset scaled by (1 - disp), 1, (1 + disp); default dispersion is 0.10
 *  - Highlight: thin bright line on the edge facing the light + a fainter one on the opposite edge, with the colour
 *    channels split by the same dispersion so the rim itself shows a subtle rainbow
 *  - The shape edge is anti-aliased over 1 px
 *
 * It samples THIS layer (the tab icons / labels) and the Haze glass body underneath supplies the refracted backdrop.
 * Haze 2.1 has no dispersion setting, so this is where the 0.10 rainbow comes from.
 * Not ported: the kit's "tame bright spots" step (it exists to keep text readable over a bright background, and would
 * grey out the white tab icons) and the drop shadow (it would be clipped by the layer).
 */
private const val LENS_AGSL = """
uniform shader content;
uniform float2 center;     // lens centre in layer pixels
uniform float2 halfSize;   // half width / half height in pixels
uniform float radius;      // corner radius in pixels (half height = pill)
uniform float rim;         // width of the curved edge in pixels
uniform float bend;        // how strongly the edge bends light
uniform float disp;        // rainbow split, 0 = none
uniform float zoom;        // magnification in the middle
uniform float shine;       // edge highlight strength
uniform float2 light;      // light position in layer pixels

float sdBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

// red, green and blue bend by slightly different amounts: subtle rainbow fringe with valid premultiplied alpha
half4 look(float2 at, float2 off) {
    half4 a = content.eval(at + off * (1.0 - disp));
    half4 b = content.eval(at + off);
    half4 c = content.eval(at + off * (1.0 + disp));
    half alpha = half(clamp((float(a.a) + float(b.a) + float(c.a)) / 3.0, 0.0, 1.0));
    return half4(
        half(min(float(a.r), float(alpha))),
        half(min(float(b.g), float(alpha))),
        half(min(float(c.b), float(alpha))),
        alpha
    );
}

float rimLight(float dist, float band, float s) {
    float d = abs(dist);
    float edge = exp(-d / 1.4);
    return clamp(s * (edge * 0.65 + band * 0.12) * shine + edge * 0.04, 0.0, 1.0);
}

half4 main(float2 coord) {
    float2 lp = coord - center;
    float minH = min(halfSize.x, halfSize.y);
    float r = min(radius, minH);
    float d = sdBox(lp, halfSize, r);
    if (d > 1.0) {
        return content.eval(coord);
    }
    float dist = -d;                                         // how far inside the edge we are
    float rimW = max(4.0, min(rim, minH * 0.9));
    float t = clamp(dist / rimW, 0.0, 1.0);
    float m = 1.0 - sqrt(max(0.0, 1.0 - (1.0 - t) * (1.0 - t)));   // 1 at the edge, 0 past the rim

    // which way the edge faces, from a rounder copy of the shape so corners bend smoothly
    float sr = min(max(r, rimW * 1.2), minH);
    float2 n = float2(
        sdBox(lp + float2(1.0, 0.0), halfSize, sr) - sdBox(lp - float2(1.0, 0.0), halfSize, sr),
        sdBox(lp + float2(0.0, 1.0), halfSize, sr) - sdBox(lp - float2(0.0, 1.0), halfSize, sr));
    n = n / max(length(n), 0.0001);

    float2 off = -n * m * rimW * bend;                      // THE BEND: look inward, most at the edge
    float2 at = center + lp / zoom;                          // a little magnification in the middle
    half4 col = look(at, off);

    // highlight: the edge facing the light catches it, the opposite edge glows a little
    float2 L = light - center;
    L = length(L) > 1.0 ? normalize(L) : float2(-0.6, -0.8);
    float s1 = pow(max(dot(n, L), 0.0), 5.0);
    float s2 = pow(max(dot(n, -L), 0.0), 5.0) * 0.4;
    float s = s1 + s2;
    float shift = clamp(disp * 4.5, 0.0, 1.2);               // subtle per-channel edge offset (~0.45px at 0.10)
    float hr = rimLight(dist - shift, exp(-abs(dist - shift) / (rimW * 0.32)), s);
    float hg = rimLight(dist, exp(-abs(dist) / (rimW * 0.32)), s);
    float hb = rimLight(dist + shift, exp(-abs(dist + shift) / (rimW * 0.32)), s);
    float ha = max(hr, max(hg, hb));

    half a = half(clamp(float(col.a) + ha, 0.0, 1.0));
    half3 rgb = half3(min(float(col.r) + hr, float(a)), min(float(col.g) + hg, float(a)), min(float(col.b) + hb, float(a)));
    half4 glassCol = half4(rgb, a);

    float w = clamp(0.5 - d, 0.0, 1.0);                      // 1 px anti-aliased shape edge
    return mix(content.eval(coord), glassCol, half(w));
}
"""

/**
 * Puts the refracting glass lens (kit shader above) over THIS layer's content (the tab icons / labels). All values are
 * lambdas that are only read while drawing, so a moving lens never recomposes. Defaults:
 * bend 1.4, rainbow 0.10, zoom 1.06, shine 0.9. Below Android 13 it does nothing (the Haze glass body still shows).
 *
 * @param rimPx width of the curved edge in pixels (pass e.g. 14.dp.toPx() for compact nav pills)
 */
fun Modifier.glassLens(
    centerX: () -> Float,
    centerY: () -> Float,
    halfWidth: () -> Float,
    halfHeight: () -> Float,
    strength: () -> Float,
    rimPx: Float,
    bend: Float = 1.4f,
    dispersion: Float = 0.10f,
    zoom: Float = 1.06f,
    shine: Float = 0.9f
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    return composed {
        val caps = com.example.ui.theme.rememberDeviceCapabilities()
        if (!caps.canUseAgsl) return@composed this
        val shader = remember { runCatching { RuntimeShader(LENS_AGSL) }.getOrNull() } ?: return@composed this
        graphicsLayer {
            val s = strength().coerceIn(0f, 1f)
            if (s <= 0.001f) {
                renderEffect = null
            } else {
                val cx = centerX()
                val cy = centerY()
                val hw = halfWidth().coerceAtLeast(1f)
                val hh = halfHeight().coerceAtLeast(1f)
                shader.setFloatUniform("center", cx, cy)
                shader.setFloatUniform("halfSize", hw, hh)
                shader.setFloatUniform("radius", hh)                       // pill: corner radius = half height
                shader.setFloatUniform("rim", rimPx)
                shader.setFloatUniform("bend", bend * s)
                shader.setFloatUniform("disp", dispersion)
                shader.setFloatUniform("zoom", 1f + (zoom - 1f) * s)
                shader.setFloatUniform("shine", shine * s)
                shader.setFloatUniform("light", cx - 60f, cy - 80f)        // light from the top-left, like the kit default
                renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            }
        }
    }
}

/**
 * The lens' glass edge, drawn on top with Brushes: a soft specular bloom and a thin chrome rim (bright top-left and
 * bottom-right corners, clear in between). There is deliberately NO painted rainbow here: the colour fringing is made
 * by the dispersion in [LENS_AGSL], from the content itself. It never takes touches.
 */
@Composable
fun LensRim(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val h = size.height
        val w = size.width
        val corner = CornerRadius(h / 2f, h / 2f)

        // specular bloom in the upper-left, like light hitting a glass ball
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.26f), Color.Transparent),
                center = Offset(w * 0.28f, h * 0.18f),
                radius = w * 0.5f
            ),
            cornerRadius = corner
        )

        // chrome rim
        val rim = 1.6.dp.toPx()
        drawRoundRect(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.95f),
                    0.30f to Color.White.copy(alpha = 0.10f),
                    0.60f to Color.White.copy(alpha = 0.14f),
                    1f to Color.White.copy(alpha = 0.85f)
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            ),
            topLeft = Offset(rim / 2f, rim / 2f),
            size = Size(w - rim, h - rim),
            cornerRadius = CornerRadius(h / 2f - rim / 2f, h / 2f - rim / 2f),
            style = Stroke(width = rim)
        )
    }
}
