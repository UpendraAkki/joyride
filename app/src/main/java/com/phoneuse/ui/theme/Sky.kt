package com.phoneuse.ui.theme

import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The app's sky: soft light folding slowly, seen through ribbed glass that can go flat. The light is drawn very small
 * (96 by 208) and at most 20 times a second, since it is soft and slow; the ribs bend that small picture at the screen's
 * size, which is cheap. Phones before Android 13 have no shaders of their own: they get the same light as a still picture.
 */

/** The light, in a picture of [LW] by [LH]. Whole numbers only in the hash, so every graphics chip agrees. */
private const val LIGHT = """
uniform float2 R; uniform float T; uniform float Q;
float md(float x){return x-289.*floor((x+.5)/289.);}
float h(float2 p){float a=md(p.x);a=md((34.*a+1.)*a)+md(p.y);a=md(a);return md((34.*a+1.)*a)/289.;}
float n(float2 p){float2 i=floor(p);float2 f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);
  return mix(mix(h(i),h(i+float2(1,0)),f.x),mix(h(i+float2(0,1)),h(i+float2(1,1)),f.x),f.y);}
float fb(float2 p){float a=.55;float s=0.;for(int i=0;i<3;i++){s+=a*n(p);p=p*2.03+float2(17.1,9.2);a*=.42;}return s;}
half4 main(float2 at){
  float2 u=float2(at.x/R.x,1.-at.y/R.y);float D=max(Q,0.);float t=T*.05;float2 q=float2(u.x*1.05,u.y*1.75);
  float2 w=float2(fb(q+float2(t,1.7)),fb(q+float2(4.2,-t)));float f=fb(q*.9+w*2.1+t*.5);
  float y=u.y+(f-.42)*.62+(w.x-.42)*.3;
  float3 a=mix(float3(.63,.86,1.),float3(.20,.50,1.),smoothstep(-.02,.30,y));a=mix(a,float3(.075,.22,.78),smoothstep(.26,.58,y));a=mix(a,float3(.03,.07,.33),smoothstep(.52,.95,y));
  float da=(y-.06)/.10;a=mix(a,float3(1.,.70,.74),.66*exp(-da*da));
  float3 b=mix(float3(1.,.97,.97),float3(.86,.93,1.),smoothstep(.0,.30,y));b=mix(b,float3(.56,.77,1.),smoothstep(.28,.66,y));b=mix(b,float3(.27,.53,.98),smoothstep(.62,1.08,y));
  float db=(y-.16)/.13;b=mix(b,float3(1.,.74,.71),.8*exp(-db*db));
  float3 c=mix(a,b,D);
  float s=sin((u.x*.75+u.y*.95+w.y*1.9)*7.+f*4.);float l=smoothstep(.35,1.,s);float k=1.-smoothstep(-1.,.2,s);
  c+=mix(float3(.10,.24,.42),float3(.13,.11,.10),D)*l*(.35+.65*(1.-u.y));c*=1.-k*mix(.30*smoothstep(.12,.45,u.y),.05,D);
  c*=mix(float3(1.),mix(float3(.30,.32,.44),float3(.82),smoothstep(.02,.62,u.y)),max(-Q,0.));
  return half4(half3(clamp(c,0.,1.)),1.);
}"""

/** The glass over it: the light bent by [N] ribs, [G] of the way from flat, with a grain too fine to see. */
private const val RIBS = """
uniform shader S; uniform float2 R; uniform float G; uniform float N;
float gr(float2 p){return fract(52.9829*fract(dot(p,float2(.06711,.00584))));}
half4 main(float2 at){
  float2 u=at/R;float x=u.x*N;float f=fract(x)-.5;float2 v=u;
  v.x=mix(u.x,(floor(x)+.5)/N+f*abs(f)*1.24*15./N,G);v.y-=G*f*f*.10;
  float3 c=S.eval(clamp(v,float2(.002),float2(.998))*R).rgb;
  float e=smoothstep(.34,.5,abs(f));c*=1.-G*e*.20;c+=G*.13*(1.-smoothstep(.0,.16,abs(f+.27)))*(1.-.6*u.y);
  c+=(gr(at)-.5)*.012;return half4(half3(clamp(c,0.,1.)),1.);
}"""

private const val LW = 96
private const val LH = 208

/** How often the light moves on: it is slow, and a still picture costs nothing. */
private const val LIGHT_MS = 50L

/**
 * The sky behind a page. [day]: 0 is the night the demo opens in, 1 the light theme's day, -1 the dark theme's dimmed
 * night. [ribs]: how ribbed the glass in front is, 0 flat. Both are read while drawing only. With [moving] off, or the
 * phone's animations off, it stands still.
 */
@Composable
fun Sky(day: () -> Float, ribs: () -> Float, modifier: Modifier = Modifier, moving: Boolean = true) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LiveSky(day, ribs, moving, modifier) else StillSky(day, ribs, modifier)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiveSky(day: () -> Float, ribs: () -> Float, moving: Boolean, modifier: Modifier) {
    val light = remember { RuntimeShader(LIGHT) }
    val glass = remember { RuntimeShader(RIBS) }
    val brush = remember(light) { ShaderBrush(light) }
    val time = remember { mutableFloatStateOf(6f) }
    LaunchedEffect(moving) {
        if (!moving || motionOff()) return@LaunchedEffect
        val begun = time.floatValue
        val start = withFrameNanos { it }
        while (true) {
            delay(LIGHT_MS)
            withFrameNanos { time.floatValue = begun + (it - start) / 1e9f }
        }
    }
    Layout(
        content = {
            Spacer(
                Modifier.drawBehind {
                    light.setFloatUniform("R", LW.toFloat(), LH.toFloat())
                    light.setFloatUniform("T", time.floatValue)
                    light.setFloatUniform("Q", day())
                    drawRect(brush)
                },
            )
        },
        modifier = modifier.graphicsLayer {
            if (size.width < 1f || size.height < 1f) return@graphicsLayer
            glass.setFloatUniform("R", size.width, size.height)
            glass.setFloatUniform("G", ribs())
            glass.setFloatUniform("N", ribCount(size.width / density))
            renderEffect = RenderEffect.createRuntimeShaderEffect(glass, "S").asComposeRenderEffect()
            clip = true
        },
    ) { items, constraints ->
        val small = items.single().measure(Constraints.fixed(LW, LH))
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        layout(w, h) {
            small.placeWithLayer(0, 0) {
                // Drawn small, then stretched as one picture.
                compositingStrategy = CompositingStrategy.Offscreen
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = w / LW.toFloat()
                scaleY = h / LH.toFloat()
            }
        }
    }
}

private fun ribCount(widthDp: Float): Float = (15f * (widthDp / 420f).coerceAtLeast(1f)).roundToInt().toFloat()

@Composable
private fun StillSky(day: () -> Float, ribs: () -> Float, modifier: Modifier) {
    val night = rememberStill(StillKind.NIGHT)
    val bright = rememberStill(StillKind.DAY)
    val dim = rememberStill(StillKind.DIM)
    Spacer(
        modifier.drawBehind {
            val d = day()
            drawRect(Color(0xFF14389A))
            night?.let { stretch(it, 1f) }
            if (d > 0f) bright?.let { stretch(it, d.coerceAtMost(1f)) }
            if (d < 0f) dim?.let { stretch(it, (-d).coerceAtMost(1f)) }
            val g = ribs()
            if (g > 0.01f) {
                val n = ribCount(size.width / density)
                val w = size.width / n
                for (i in 0 until n.toInt()) {
                    drawRect(Color.White, androidx.compose.ui.geometry.Offset(i * w + w * 0.14f, 0f), androidx.compose.ui.geometry.Size(w * 0.18f, size.height), alpha = 0.10f * g)
                    drawRect(Color(0xFF04103C), androidx.compose.ui.geometry.Offset(i * w + w * 0.9f, 0f), androidx.compose.ui.geometry.Size(w * 0.1f, size.height), alpha = 0.12f * g)
                }
            }
        },
    )
}

/**
 * Fills this element with the app's quiet sky: the same light, still, and pale enough to read on. Only for the root of a
 * window: its pages are clear and stand on that one sky, so no edge shows where a page begins.
 */
@Composable
fun Modifier.skyBackdrop(): Modifier {
    val c = pu
    val picture = rememberStill(if (c.dark) StillKind.APP_DARK else StillKind.APP_LIGHT)
    return drawBehind {
        drawRect(c.bg)
        picture?.let { stretch(it, 1f) }
    }
}

private fun DrawScope.stretch(picture: ImageBitmap, alpha: Float) = drawImage(
    picture, srcSize = IntSize(picture.width, picture.height), dstOffset = IntOffset.Zero,
    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Low,
)

@Composable
private fun rememberStill(kind: StillKind): ImageBitmap? {
    var picture by remember(kind) { mutableStateOf(SkyStills.made[kind]) }
    LaunchedEffect(kind) { if (picture == null) picture = withContext(Dispatchers.Default) { SkyStills.of(kind) } }
    return picture
}

internal enum class StillKind { NIGHT, DAY, DIM, APP_LIGHT, APP_DARK }

/** The same light worked out once on the processor, for where nothing moves: a few milliseconds and 20 KB each. */
internal object SkyStills {
    private const val W = 48
    private const val H = 104
    val made = java.util.concurrent.ConcurrentHashMap<StillKind, ImageBitmap>()

    fun of(kind: StillKind): ImageBitmap = made.getOrPut(kind) {
        val pixels = IntArray(W * H)
        for (y in 0 until H) for (x in 0 until W) pixels[y * W + x] = pixel(kind, (x + 0.5f) / W, 1f - (y + 0.5f) / H)
        Bitmap.createBitmap(pixels, W, H, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** One pixel, [ux] from the left and [uy] from the bottom. */
    fun pixel(kind: StillKind, ux: Float, uy: Float): Int {
        val day = when (kind) {
            StillKind.NIGHT -> 0f
            StillKind.DAY, StillKind.APP_LIGHT -> 1f
            StillKind.DIM, StillKind.APP_DARK -> -1f
        }
        val c = light(ux, uy, 8f, day)
        when (kind) {
            StillKind.APP_LIGHT -> veil(c, LightPu.bg, 0.40f + 0.38f * smooth(1f, 0.45f, uy))
            StillKind.APP_DARK -> veil(c, DarkPu.bg, 0.45f + 0.35f * smooth(1f, 0.45f, uy))
            else -> Unit
        }
        fun byte(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (byte(c[0]) shl 16) or (byte(c[1]) shl 8) or byte(c[2])
    }

    private fun veil(c: FloatArray, over: Color, part: Float) {
        c[0] = mix(c[0], over.red, part)
        c[1] = mix(c[1], over.green, part)
        c[2] = mix(c[2], over.blue, part)
    }

    private fun mix(a: Float, b: Float, p: Float) = a + (b - a) * p
    private fun smooth(from: Float, to: Float, v: Float): Float = ((v - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    private fun md(x: Float) = x - 289f * floor((x + 0.5f) / 289f)
    private fun hash(x: Float, y: Float): Float {
        var a = md(x)
        a = md(md((34f * a + 1f) * a) + md(y))
        return md((34f * a + 1f) * a) / 289f
    }

    private fun noise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        fun ease(f: Float) = f * f * f * (f * (f * 6f - 15f) + 10f)
        val fx = ease(x - ix)
        return mix(mix(hash(ix, iy), hash(ix + 1, iy), fx), mix(hash(ix, iy + 1), hash(ix + 1, iy + 1), fx), ease(y - iy))
    }

    private fun folds(px: Float, py: Float): Float {
        var x = px
        var y = py
        var a = 0.55f
        var s = 0f
        repeat(3) {
            s += a * noise(x, y)
            x = x * 2.03f + 17.1f
            y = y * 2.03f + 9.2f
            a *= 0.42f
        }
        return s
    }

    /** The shader's sum ([LIGHT]), step by step. */
    private fun light(ux: Float, uy: Float, time: Float, day: Float): FloatArray {
        val d = day.coerceAtLeast(0f)
        val t = time * 0.05f
        val qx = ux * 1.05f
        val qy = uy * 1.75f
        val wx = folds(qx + t, qy + 1.7f)
        val wy = folds(qx + 4.2f, qy - t)
        val f = folds(qx * 0.9f + wx * 2.1f + t * 0.5f, qy * 0.9f + wy * 2.1f + t * 0.5f)
        val y = uy + (f - 0.42f) * 0.62f + (wx - 0.42f) * 0.3f
        val s = sin((ux * 0.75f + uy * 0.95f + wy * 1.9f) * 7f + f * 4f)
        val glow = smooth(0.35f, 1f, s) * (0.35f + 0.65f * (1f - uy))
        val shade = 1f - smooth(0.2f, -1f, s) * mix(0.30f * smooth(0.12f, 0.45f, uy), 0.05f, d)
        val dusk = 0.66f * exp(-((y - 0.06f) / 0.10f).let { it * it })
        val dawn = 0.8f * exp(-((y - 0.16f) / 0.13f).let { it * it })
        return FloatArray(3) { i ->
            var a = mix(NIGHT[0][i], NIGHT[1][i], smooth(-0.02f, 0.30f, y))
            a = mix(a, NIGHT[2][i], smooth(0.26f, 0.58f, y))
            a = mix(a, NIGHT[3][i], smooth(0.52f, 0.95f, y))
            a = mix(a, NIGHT[4][i], dusk)
            var b = mix(DAY[0][i], DAY[1][i], smooth(0f, 0.30f, y))
            b = mix(b, DAY[2][i], smooth(0.28f, 0.66f, y))
            b = mix(b, DAY[3][i], smooth(0.62f, 1.08f, y))
            b = mix(b, DAY[4][i], dawn)
            val c = (mix(a, b, d) + mix(GLOW[0][i], GLOW[1][i], d) * glow) * shade
            c * mix(1f, mix(DIMMED[i], 0.82f, smooth(0.02f, 0.62f, uy)), (-day).coerceAtLeast(0f))
        }
    }

    private val NIGHT = arrayOf(floatArrayOf(.63f, .86f, 1f), floatArrayOf(.20f, .50f, 1f), floatArrayOf(.075f, .22f, .78f), floatArrayOf(.03f, .07f, .33f), floatArrayOf(1f, .70f, .74f))
    private val DAY = arrayOf(floatArrayOf(1f, .97f, .97f), floatArrayOf(.86f, .93f, 1f), floatArrayOf(.56f, .77f, 1f), floatArrayOf(.27f, .53f, .98f), floatArrayOf(1f, .74f, .71f))
    private val GLOW = arrayOf(floatArrayOf(.10f, .24f, .42f), floatArrayOf(.13f, .11f, .10f))
    private val DIMMED = floatArrayOf(.30f, .32f, .44f)
}
