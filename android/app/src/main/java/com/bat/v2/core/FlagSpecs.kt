package com.bat.v2.core

import java.util.Locale

/**
 * Programmatic country flags for the server-card badge.
 *
 * The badge must not depend on flag emoji: some devices' fonts render a flag
 * emoji as its two letters ("DE") instead of a flag. So every flag here is
 * described as compact drawing data — stripes, crosses, discs, crescents,
 * stars — and drawn on a Canvas by FlagBadgeView. No images are downloaded
 * and no dependency is added.
 *
 * This file is pure Kotlin (no Android imports) so the data can be validated
 * by the JVM tests in android/tests/CoreTest.kt. The drawing itself lives in
 * FlagBadgeView, which mirrors the geometry constants used by [colorAt].
 *
 * Spec format: segments separated by ';'. The first segment is the base:
 *   h<color>[*<weight>],...   horizontal stripes
 *   v<color>[*<weight>],...   vertical stripes
 *   s<color>                  solid field
 * Later segments are layers, drawn in order:
 *   n<outer>[/<inner>]        Nordic cross (vertical bar at 32% width)
 *   x<color>[*<scale>]        full centred cross (England, Georgia, ...)
 *   p<color>[@cx,cy,size]     short centred plus (Switzerland); size = fraction of height
 *   y<color>[*<scale>]        saltire (diagonal X)
 *   d<color>[*<scale>]        diagonal band, top-left to bottom-right
 *   D<color>[*<scale>]        diagonal band, bottom-left to top-right
 *   f<color>@TL|TR|BL|BR     filled half-triangle containing that corner
 *   a<color> / z<color>       top / bottom triangle, apex at centre (Jamaica)
 *   o<color>[@cx,cy,r]        disc; cx/cy are fractions of width/height, r of height
 *   j<top>/<bottom>[@cx,cy,r] disc split horizontally (Korea, Greenland)
 *   m<color>[@cx,cy,r,dir]    crescent; dir 0 = opening right (default), 1 = opening up
 *   w<color>@x1,y1,x2,y2,x3,y3  free triangle (Bosnia)
 *   *<color>[@cx,cy,r,points] star (5 points unless stated, e.g. 6 for Israel)
 *   u<color>[@cx,cy,r]        sun: disc with rays (Argentina, Kyrgyzstan, ...)
 *   e<color>[@cx,cy,r]        ring of 12 small stars (EU, Kosovo, Cabo Verde)
 *   q<color>[@w,h]            canton (top-left rectangle)
 *   qc<color> / qp<color>     cross / plus inside the most recent canton (Greece, Tonga)
 *   k<color>                  grid of small stars inside the most recent canton (USA)
 *   U                         simplified Union Jack canton (Australia, NZ, ...)
 *   r<color>@x,y,w,h          rectangle (fractions of width/height)
 *   t<color>[@depth]          hoist triangle, apex at centre; depth = fraction of width
 *   l<color>[@width]          hoist band; width = fraction of width
 *   -<color>[@height,cy]      horizontal centre band; height = fraction of height
 *   |<color>[@width,cx]       vertical centre band; width = fraction of width
 *   g<color>[@scale]          centred diamond (Brazil)
 *   b<color>[@thickness]      border frame; thickness = fraction of height
 *   i<color>[@inset]          inset rectangle (Maldives)
 *   ><color>[*<scale>]        chevron/pall band from hoist to centre to fly (South Africa)
 * Colors are RRGGBB hex. Emblems that cannot be drawn at badge size (eagles,
 * coats of arms, text) are reduced to a disc/star/sun in the emblem's colours,
 * or omitted — the flag stays recognisable by its field and main charges.
 */
object FlagSpecs {

    /** Badge aspect ratio the geometry is tuned for: 38dp x 24dp. */
    const val ASPECT = 38f / 24f

    enum class Kind {
        NORDIC, CROSS, PLUS, SALTIRE, DIAG_DOWN, DIAG_UP, HALF, TOP_TRI, BOTTOM_TRI,
        DISC, SPLIT_DISC, CRESCENT, STAR, SUN, RING,
        CANTON, CANTON_CROSS, CANTON_PLUS, CANTON_GRID, UNION,
        RECT, TRIANGLE, TRIANGLE_FREE, LEFT_BAND, HBAND, VBAND, DIAMOND, BORDER, INSET, CHEVRON
    }

    /** One drawing layer. [color2] is 0 when unused; a..d hold kind-specific params. */
    class Layer(
        val kind: Kind, val color: Int, val color2: Int = 0,
        val a: Float = 0f, val b: Float = 0f, val c: Float = 0f, val d: Float = 0f,
        val e: Float = 0f, val f: Float = 0f,
        val text: String = ""
    )

    class Base(val horizontal: Boolean, val colors: List<Int>, val weights: List<Float>)

    class Spec(val base: Base, val layers: List<Layer>)

    private val ALIASES = mapOf(
        "UK" to "GB",   // commonly written for the United Kingdom
        "SJ" to "NO"    // Svalbard flies the Norwegian flag
    )

    /** Every code with a drawn flag, including aliases, sorted. */
    val supportedCodes: List<String> get() = (SPECS.keys + ALIASES.keys).sorted()

    fun isSupported(code: String?): Boolean = specFor(code) != null

    /** Parsed spec for [code] (case-insensitive), or null -> caller draws the code fallback. */
    fun specFor(code: String?): Spec? {
        val key = code?.trim()?.uppercase(Locale.ROOT) ?: return null
        val spec = SPECS[ALIASES[key] ?: key] ?: return null
        return CACHE.getOrPut(key) { parse(spec) }
    }

    private val CACHE = HashMap<String, Spec>()

    /** "Germany (DE)" for the badge contentDescription; just the code when unknown. */
    fun displayName(code: String): String {
        val key = code.trim().uppercase(Locale.ROOT)
        val name = when (key) {
            "EU" -> "European Union"
            "UK" -> "United Kingdom"
            "XK" -> "Kosovo"
            else -> Locale("", key).getDisplayCountry(Locale.ENGLISH)
        }
        return if (name.isNullOrBlank() || name == key) key else "$name ($key)"
    }

    /**
     * Whether the two-letter code drawn over the flag should be white (true)
     * or near-black (false), from the flag colours actually behind the text:
     * a 3x3 sample grid over the glyph area, averaged by luminance.
     */
    fun useLightText(spec: Spec): Boolean {
        var sum = luminance(colorAt(spec, 0.5f, 0.5f)) // centre counts double
        for (x in floatArrayOf(0.38f, 0.5f, 0.62f))
            for (y in floatArrayOf(0.38f, 0.5f, 0.62f))
                sum += luminance(colorAt(spec, x, y))
        return sum / 10f < 0.50f
    }

    private fun luminance(color: Int): Float {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /**
     * Approximate flag colour at ([x], [y]) in 0..1 badge coordinates.
     * Only needs to be right near the centre, where the code text sits.
     */
    fun colorAt(spec: Spec, x: Float, y: Float): Int {
        val w = ASPECT
        val px = x * w
        var color = baseColorAt(spec.base, x, y)
        for (layer in spec.layers) {
            val hit = when (layer.kind) {
                Kind.NORDIC -> {
                    val inner = layer.color2 != 0
                    val tOuter = if (inner) 0.22f else 0.16f
                    val inOuter = kotlin.math.abs(px - 0.32f * w) < tOuter / 2 || kotlin.math.abs(y - 0.5f) < tOuter / 2
                    val inInner = inner &&
                        (kotlin.math.abs(px - 0.32f * w) < 0.06f || kotlin.math.abs(y - 0.5f) < 0.06f)
                    if (inInner) layer.color2 else if (inOuter) layer.color else null
                }
                Kind.CROSS -> {
                    val t = 0.20f * layer.a
                    if (kotlin.math.abs(px - w / 2) < t / 2 || kotlin.math.abs(y - 0.5f) < t / 2) layer.color else null
                }
                Kind.PLUS -> {
                    val arm = layer.c * 0.34f
                    val dx = kotlin.math.abs(px - layer.a * w); val dy = kotlin.math.abs(y - layer.b)
                    if (dx < layer.c / 2 && dy < layer.c / 2 && (dx < arm / 2 || dy < arm / 2)) layer.color else null
                }
                Kind.SALTIRE -> {
                    val t = 0.15f * layer.a
                    if (distToSegment(px, y, 0f, 0f, w, 1f) < t / 2 ||
                        distToSegment(px, y, 0f, 1f, w, 0f) < t / 2) layer.color else null
                }
                Kind.DIAG_DOWN ->
                    if (distToSegment(px, y, 0f, 0f, w, 1f) < 0.12f * layer.a) layer.color else null
                Kind.DIAG_UP ->
                    if (distToSegment(px, y, 0f, 1f, w, 0f) < 0.12f * layer.a) layer.color else null
                Kind.CHEVRON -> {
                    val t = 0.20f * layer.a
                    if (distToSegment(px, y, 0f, 0f, 0.38f * w, 0.5f) < t / 2 ||
                        distToSegment(px, y, 0f, 1f, 0.38f * w, 0.5f) < t / 2 ||
                        distToSegment(px, y, 0.38f * w, 0.5f, w, 0.5f) < t / 2) layer.color else null
                }
                Kind.HALF -> {
                    val inside = when (layer.text) {
                        "TL" -> x + y < 1f
                        "BR" -> x + y > 1f
                        "TR" -> y < x
                        else -> y > x // BL
                    }
                    if (inside) layer.color else null
                }
                Kind.TOP_TRI -> if (y < minOf(x, 1f - x)) layer.color else null
                Kind.BOTTOM_TRI -> if (y > 1f - minOf(x, 1f - x)) layer.color else null
                Kind.DISC, Kind.SUN ->
                    if (dist(px, y, layer.a * w, layer.b) < layer.c) layer.color else null
                Kind.SPLIT_DISC ->
                    if (dist(px, y, layer.a * w, layer.b) < layer.c)
                        (if (y < layer.b) layer.color else layer.color2) else null
                Kind.CRESCENT -> {
                    val outer = dist(px, y, layer.a * w, layer.b) < layer.c
                    val cutX = if (layer.d == 1f) layer.a * w else layer.a * w + 0.38f * layer.c
                    val cutY = if (layer.d == 1f) layer.b - 0.38f * layer.c else layer.b
                    val cut = dist(px, y, cutX, cutY) < 0.82f * layer.c
                    if (outer && !cut) layer.color else null
                }
                Kind.STAR ->
                    if (dist(px, y, layer.a * w, layer.b) < layer.c * 0.58f) layer.color else null
                Kind.RING ->
                    if (kotlin.math.abs(dist(px, y, layer.a * w, layer.b) - layer.c) < 0.07f) layer.color else null
                Kind.CANTON -> if (x < layer.a && y < layer.b) layer.color else null
                Kind.CANTON_GRID -> null // sparse dots; the canton colour underneath decides
                Kind.UNION -> if (x < layer.a && y < layer.b) {
                    // simplified: red cross centre, white around it, blue field
                    val lx = x / layer.a; val ly = y / layer.b
                    when {
                        kotlin.math.abs(lx - 0.5f) < 0.10f || kotlin.math.abs(ly - 0.5f) < 0.14f -> 0xFFC8102E.toInt()
                        kotlin.math.abs(lx - 0.5f) < 0.17f || kotlin.math.abs(ly - 0.5f) < 0.24f -> 0xFFFFFFFF.toInt()
                        else -> 0xFF012169.toInt()
                    }
                } else null
                Kind.CANTON_CROSS -> {
                    val t = 0.20f * layer.b
                    if (x < layer.a && y < layer.b &&
                        (kotlin.math.abs(px - layer.a * w / 2) < t / 2 ||
                            kotlin.math.abs(y - layer.b / 2) < t / 2)) layer.color else null
                }
                Kind.CANTON_PLUS -> {
                    val size = 0.68f * layer.b; val arm = size * 0.34f
                    val dx = kotlin.math.abs(px - layer.a * w / 2); val dy = kotlin.math.abs(y - layer.b / 2)
                    if (dx < size / 2 && dy < size / 2 && (dx < arm / 2 || dy < arm / 2)) layer.color else null
                }
                Kind.RECT ->
                    if (x >= layer.a && x < layer.a + layer.c && y >= layer.b && y < layer.b + layer.d)
                        layer.color else null
                Kind.TRIANGLE_FREE -> {
                    fun sign(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
                        (x1 - x3) * (y2 - y3) - (x2 - x3) * (y1 - y3)
                    val d1 = sign(x, y, layer.a, layer.b, layer.c, layer.d)
                    val d2 = sign(x, y, layer.c, layer.d, layer.e, layer.f)
                    val d3 = sign(x, y, layer.e, layer.f, layer.a, layer.b)
                    val hasNeg = d1 < 0 || d2 < 0 || d3 < 0
                    val hasPos = d1 > 0 || d2 > 0 || d3 > 0
                    if (!(hasNeg && hasPos)) layer.color else null
                }
                Kind.TRIANGLE ->
                    if (x < layer.a * (1f - kotlin.math.abs(2f * y - 1f))) layer.color else null
                Kind.LEFT_BAND -> if (x < layer.a) layer.color else null
                Kind.HBAND -> if (kotlin.math.abs(y - layer.b) < layer.a / 2) layer.color else null
                Kind.VBAND -> if (kotlin.math.abs(x - layer.b) < layer.a / 2) layer.color else null
                Kind.DIAMOND -> {
                    val v = kotlin.math.abs(px - w / 2) / (layer.a * w / 2) +
                        kotlin.math.abs(y - 0.5f) / (layer.a / 2)
                    if (v < 1f) layer.color else null
                }
                Kind.BORDER ->
                    if (px < layer.a || px > w - layer.a || y < layer.a || y > 1f - layer.a) layer.color else null
                Kind.INSET ->
                    if (x > layer.a && x < 1f - layer.a && y > layer.a * 1.2f && y < 1f - layer.a * 1.2f)
                        layer.color else null
            }
            if (hit != null) color = hit
        }
        return color
    }

    private fun baseColorAt(base: Base, x: Float, y: Float): Int {
        if (base.colors.size == 1) return base.colors[0]
        val pos = if (base.horizontal) y else x
        val total = base.weights.sum()
        var acc = 0f
        for (i in base.colors.indices) {
            acc += base.weights[i] / total
            if (pos < acc || i == base.colors.lastIndex) return base.colors[i]
        }
        return base.colors.last()
    }

    private fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2; val dy = y1 - y2
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun distToSegment(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1; val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - x1) * dx + (py - y1) * dy) / len2).coerceIn(0f, 1f)
        return dist(px, py, x1 + t * dx, y1 + t * dy)
    }

    // ---- parsing -----------------------------------------------------------

    /** Parse one spec string. Throws IllegalArgumentException on malformed data. */
    fun parse(spec: String): Spec {
        val segments = spec.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        require(segments.isNotEmpty()) { "empty flag spec" }
        val base = parseBase(segments[0])
        val layers = ArrayList<Layer>()
        var cantonW = 0.5f
        var cantonH = 0.5f
        for (seg in segments.drop(1)) {
            val layer = parseLayer(seg, cantonW, cantonH)
            if (layer.kind == Kind.CANTON || layer.kind == Kind.UNION) {
                cantonW = layer.a; cantonH = layer.b
            }
            layers.add(layer)
        }
        return Spec(base, layers)
    }

    /** Every built-in spec must parse; returns the list of problems (empty = all good). */
    fun validateAll(): List<String> {
        val problems = ArrayList<String>()
        for ((code, spec) in SPECS) {
            try {
                val parsed = parse(spec)
                if (parsed.base.colors.isEmpty()) problems.add("$code: no base colours")
                if (code.length != 2 || !code.all { it in 'A'..'Z' }) problems.add("$code: bad code")
            } catch (e: Exception) {
                problems.add("$code: ${e.message}")
            }
        }
        return problems
    }

    private fun parseBase(seg: String): Base = when (seg[0]) {
        's' -> Base(true, listOf(color(seg.substring(1))), listOf(1f))
        'h', 'v' -> {
            val parts = seg.substring(1).split(',')
            val colors = ArrayList<Int>(); val weights = ArrayList<Float>()
            for (part in parts) {
                val star = part.indexOf('*')
                if (star >= 0) {
                    colors.add(color(part.substring(0, star)))
                    weights.add(part.substring(star + 1).toFloat())
                } else {
                    colors.add(color(part)); weights.add(1f)
                }
            }
            require(colors.isNotEmpty()) { "stripes need colours: $seg" }
            Base(seg[0] == 'h', colors, weights)
        }
        else -> throw IllegalArgumentException("flag spec must start with h/v/s: $seg")
    }

    private fun parseLayer(seg: String, cantonW: Float, cantonH: Float): Layer {
        // split "body@params"
        val at = seg.indexOf('@')
        val body = if (at >= 0) seg.substring(0, at) else seg
        val params = if (at >= 0) seg.substring(at + 1).split(',').map { it.trim() } else emptyList()
        fun p(i: Int, default: Float): Float = params.getOrNull(i)?.toFloatOrNull() ?: default
        fun scale(): Float {
            val star = body.indexOf('*')
            return if (star >= 0) body.substring(star + 1).toFloat() else 1f
        }
        fun bodyColor(from: Int): Int {
            val star = body.indexOf('*')
            return color(body.substring(from, if (star >= 0) star else body.length))
        }
        return when {
            seg.startsWith("qc") -> Layer(Kind.CANTON_CROSS, color(body.substring(2)), a = cantonW, b = cantonH)
            seg.startsWith("qp") -> Layer(Kind.CANTON_PLUS, color(body.substring(2)), a = cantonW, b = cantonH)
            else -> when (seg[0]) {
                'n' -> {
                    val parts = body.substring(1).split('/')
                    Layer(Kind.NORDIC, color(parts[0]),
                        color2 = if (parts.size > 1) color(parts[1]) else 0)
                }
                'x' -> Layer(Kind.CROSS, bodyColor(1), a = scale())
                'y' -> Layer(Kind.SALTIRE, bodyColor(1), a = scale())
                'd' -> Layer(Kind.DIAG_DOWN, bodyColor(1), a = scale())
                'D' -> Layer(Kind.DIAG_UP, bodyColor(1), a = scale())
                '>' -> Layer(Kind.CHEVRON, bodyColor(1), a = scale())
                'p' -> Layer(Kind.PLUS, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.62f))
                'f' -> Layer(Kind.HALF, color(body.substring(1)),
                    text = params.getOrNull(0) ?: throw IllegalArgumentException("half needs corner: $seg"))
                'a' -> Layer(Kind.TOP_TRI, color(body.substring(1)))
                'z' -> Layer(Kind.BOTTOM_TRI, color(body.substring(1)))
                'o' -> Layer(Kind.DISC, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.30f))
                'j' -> {
                    val parts = body.substring(1).split('/')
                    require(parts.size == 2) { "split disc needs two colours: $seg" }
                    Layer(Kind.SPLIT_DISC, color(parts[0]), color2 = color(parts[1]),
                        a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.30f))
                }
                'm' -> Layer(Kind.CRESCENT, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.30f), d = p(3, 0f))
                'w' -> Layer(Kind.TRIANGLE_FREE, color(body.substring(1)),
                    a = p(0, 0f), b = p(1, 0f), c = p(2, 0f), d = p(3, 0f), e = p(4, 0f), f = p(5, 0f))
                '*' -> Layer(Kind.STAR, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.24f), d = p(3, 5f))
                'u' -> Layer(Kind.SUN, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.30f))
                'e' -> Layer(Kind.RING, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f), c = p(2, 0.34f))
                'q' -> Layer(Kind.CANTON, color(body.substring(1)),
                    a = p(0, 0.5f), b = p(1, 0.5f))
                'k' -> Layer(Kind.CANTON_GRID, color(body.substring(1)), a = cantonW, b = cantonH)
                'U' -> Layer(Kind.UNION, 0xFF012169.toInt(), a = p(0, 0.5f), b = p(1, 0.5f))
                'r' -> Layer(Kind.RECT, color(body.substring(1)),
                    a = p(0, 0f), b = p(1, 0f), c = p(2, 0f), d = p(3, 0f))
                't' -> Layer(Kind.TRIANGLE, color(body.substring(1)), a = p(0, 0.42f))
                'l' -> Layer(Kind.LEFT_BAND, color(body.substring(1)), a = p(0, 0.18f))
                '-' -> Layer(Kind.HBAND, color(body.substring(1)), a = p(0, 0.16f), b = p(1, 0.5f))
                '|' -> Layer(Kind.VBAND, color(body.substring(1)), a = p(0, 0.16f), b = p(1, 0.5f))
                'g' -> Layer(Kind.DIAMOND, color(body.substring(1)), a = p(0, 0.9f))
                'b' -> Layer(Kind.BORDER, color(body.substring(1)), a = p(0, 0.10f))
                'i' -> Layer(Kind.INSET, color(body.substring(1)), a = p(0, 0.18f))
                else -> throw IllegalArgumentException("unknown flag layer: $seg")
            }
        }
    }

    private fun color(hex: String): Int {
        require(hex.length == 6 && hex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) {
            "bad colour: $hex"
        }
        return (0xFF shl 24) or hex.toInt(16)
    }

    // ---- the flags ---------------------------------------------------------
    // Colours are the familiar flag colours, simplified where a badge-sized
    // rendering cannot carry detail. Grouped by region for maintenance.

    private val SPECS: Map<String, String> = mapOf(
        // Europe
        "AD" to "v10069F,FEDD00,D50032",
        "AL" to "sDA291C;g000000@0.42",
        "AM" to "hD90012,0033A0,F2A800",
        "AT" to "hC8102E,FFFFFF,C8102E",
        "AX" to "s005EB8;nFFCC00/D21034",
        "AZ" to "h00B5E2,EF3340,509E2F;mFFFFFF@0.5,0.5,0.20;*FFFFFF@0.61,0.5,0.11",
        "BA" to "s002395;wFECB00@0.45,0,1,0,1,1;*FFFFFF@0.53,0.15,0.09;*FFFFFF@0.67,0.40,0.09;*FFFFFF@0.81,0.65,0.09;*FFFFFF@0.95,0.90,0.09",
        "BE" to "v000000,FDDA24,EF3340",
        "BG" to "hFFFFFF,00966E,D62612",
        "BY" to "hD22730*2,007C30;lFFFFFF@0.16",
        "CH" to "sDA291C;pFFFFFF",
        "CY" to "sFFFFFF;oD57800@0.5,0.46,0.26",
        "CZ" to "hFFFFFF,D7141A;t11457E@0.5",
        "DE" to "h000000,DD0000,FFCC00",
        "DK" to "sC8102E;nFFFFFF",
        "EE" to "h0072CE,000000,FFFFFF",
        "ES" to "hAA151B,F1BF00*2,AA151B;oAA151B@0.36,0.5,0.13",
        "EU" to "s003399;eFFCC00",
        "FI" to "sFFFFFF;n002F6C",
        "FO" to "sFFFFFF;n005EB8/D21034",
        "FR" to "v0055A4,FFFFFF,EF4135",
        "GB" to "s012169;yFFFFFF;yC8102E*0.45;xFFFFFF*1.5;xC8102E*0.9",
        "GE" to "sFFFFFF;xDA291C*0.55;*DA291C@0.25,0.25,0.10;*DA291C@0.75,0.25,0.10;*DA291C@0.25,0.75,0.10;*DA291C@0.75,0.75,0.10",
        "GG" to "sFFFFFF;xE8112D*0.8;pF9DD16@0.5,0.5,0.42",
        "GI" to "hFFFFFF*2,DA291C",
        "GR" to "h0D5EAF,FFFFFF,0D5EAF,FFFFFF,0D5EAF,FFFFFF,0D5EAF,FFFFFF,0D5EAF;q0D5EAF@0.37,0.56;qcFFFFFF",
        "HR" to "hE8112D,FFFFFF,171796",
        "HU" to "hCD2A3E,FFFFFF,436F4D",
        "IE" to "v169B62,FFFFFF,FF883E",
        "IM" to "sCF142B;*FFFFFF@0.5,0.5,0.30",
        "IS" to "s02529C;nFFFFFF/D72828",
        "IT" to "v009246,FFFFFF,CE2B37",
        "JE" to "sFFFFFF;yDA291C",
        "LI" to "h002780,CE1126;*FFCC00@0.22,0.25,0.13",
        "LT" to "hFDB913,006A44,C1272D",
        "LU" to "hEF3340,FFFFFF,00A2E1",
        "LV" to "h9E3039*2,FFFFFF,9E3039*2",
        "MC" to "hCE1126,FFFFFF",
        "MD" to "v0046AE,FFD200,CC092F",
        "ME" to "sC40308;bD3AE3B;oD3AE3B@0.5,0.5,0.24",
        "MK" to "sD20000;uFFE600@0.5,0.5,0.42",
        "MT" to "hFFFFFF,CF142B;*A7A9AC@0.16,0.24,0.11",
        "NL" to "hAE1C28,FFFFFF,21468B",
        "NO" to "sBA0C2F;nFFFFFF/00205B",
        "PL" to "hFFFFFF,DC143C",
        "PT" to "v046A38*2,DA291C*3;oFFE900@0.4,0.5,0.22",
        "RO" to "v002B7F,FCD116,CE1126",
        "RS" to "hC6363C,0C4076,FFFFFF;oFCD116@0.38,0.5,0.12",
        "RU" to "hFFFFFF,0039A6,D52B1E",
        "SE" to "s006AA7;nFECC00",
        "SI" to "hFFFFFF,005DA4,ED1C24",
        "SK" to "hFFFFFF,0B4EA2,EE1C25",
        "SM" to "hFFFFFF,5EB6E4",
        "UA" to "h005BBB,FFD500",
        "VA" to "vFFE000,FFFFFF",
        "XK" to "s244AA5;gD0A650@0.46;eFFFFFF@0.5,0.5,0.40",

        // Asia and the Middle East
        "AE" to "h00732F,FFFFFF,000000;lFF0000@0.28",
        "AF" to "v000000,D32011,007A36;oFFFFFF@0.5,0.5,0.16",
        "BH" to "vFFFFFF*2,CE1126*3;tFFFFFF@0.45",
        "BD" to "s006A4E;oF42A41@0.45,0.5,0.32",
        "BN" to "sF7E017;DFFFFFF*1.3;D000000*0.8;oCF1126@0.5,0.5,0.15",
        "BT" to "sFFD520;fFF671F@TL;oFFFFFF@0.5,0.5,0.20",
        "CN" to "sDE2910;*FFDE00@0.20,0.26,0.17;*FFDE00@0.36,0.12,0.08;*FFDE00@0.40,0.26,0.08;*FFDE00@0.40,0.40,0.08;*FFDE00@0.36,0.52,0.08",
        "HK" to "sDE2910;*FFFFFF@0.5,0.5,0.30",
        "ID" to "hE70011,FFFFFF",
        "IL" to "h0038B8,FFFFFF*3,0038B8;*0038B8@0.5,0.5,0.20,6",
        "IN" to "hFF9933,FFFFFF,138808;o000080@0.5,0.5,0.15;oFFFFFF@0.5,0.5,0.09",
        "IQ" to "hCE1126,FFFFFF,000000;r007A3D@0.38,0.44,0.24,0.12",
        "IR" to "h239F40,FFFFFF,DA0000;oDA0000@0.5,0.5,0.14",
        "JO" to "h000000,FFFFFF,007A3D;tCE1126@0.42;*FFFFFF@0.16,0.5,0.10",
        "JP" to "sFFFFFF;oBC002D",
        "KG" to "sE8112D;uFFEF00@0.5,0.5,0.32",
        "KH" to "h032EA1,E00025*2,032EA1;gFFFFFF@0.34",
        "KP" to "h024FA2,FFFFFF,ED1C27*3,FFFFFF,024FA2;oFFFFFF@0.28,0.5,0.26;*ED1C27@0.28,0.5,0.16",
        "KR" to "sFFFFFF;jCD2E3A/0047A0@0.5,0.5,0.30",
        "KW" to "h007A3D,FFFFFF,CE1126;t000000@0.35",
        "KZ" to "s00AFCA;lFEC50C@0.14;uFEC50C@0.56,0.42,0.24",
        "LA" to "hCE1126,002868*2,CE1126;oFFFFFF@0.5,0.5,0.28",
        "LB" to "hED1C24,FFFFFF*2,ED1C24;g007A3D@0.38",
        "LK" to "v00534E,EB7400,8D153A*4;bFFBE29@0.07;oFFBE29@0.66,0.5,0.18",
        "MM" to "hFECB00,34B233,EA2839;*FFFFFF@0.5,0.5,0.28",
        "MN" to "vDA2032,0066B3,DA2032;*FFD900@0.16,0.5,0.16",
        "MO" to "s00785E;*FFFFFF@0.5,0.46,0.26",
        "MV" to "sD21034;i007E3A@0.16;mFFFFFF@0.5,0.5,0.24",
        "MY" to "hCC0001,FFFFFF,CC0001,FFFFFF,CC0001,FFFFFF,CC0001;q010066@0.5,0.57;mFFCC00@0.17,0.28,0.20;*FFCC00@0.34,0.28,0.13",
        "NP" to "sDC143C;b003893@0.09;*FFFFFF@0.36,0.34,0.14;oFFFFFF@0.36,0.70,0.13",
        "OM" to "hFFFFFF,EF3340,009639;lEF3340@0.28",
        "PH" to "h0038A8,CE1126;tFFFFFF@0.42;uFCD116@0.17,0.5,0.13",
        "PK" to "vFFFFFF,01411C*3;mFFFFFF@0.62,0.5,0.28;*FFFFFF@0.74,0.34,0.12",
        "PS" to "h000000,FFFFFF,007A3D;tEE1C25@0.4",
        "QA" to "vFFFFFF*2,8A1538*3;tFFFFFF@0.45",
        "SA" to "s165D31;rFFFFFF@0.22,0.34,0.56,0.15;rFFFFFF@0.30,0.64,0.40,0.06",
        "SG" to "hEF3340,FFFFFF;mFFFFFF@0.16,0.25,0.17;*FFFFFF@0.32,0.16,0.07;*FFFFFF@0.40,0.28,0.07;*FFFFFF@0.32,0.38,0.07",
        "SY" to "hCE1126,FFFFFF,000000;*007A3D@0.40,0.5,0.11;*007A3D@0.60,0.5,0.11",
        "TH" to "hA51931,F4F5F8,2D2A4A*2,F4F5F8,A51931",
        "TJ" to "hCC0000*2,FFFFFF,006600*2;oF8C300@0.5,0.5,0.13",
        "TL" to "sDC241F;tFFC72C@0.55;t000000@0.38;*FFFFFF@0.16,0.5,0.12",
        "TM" to "s00843D;lB22234@0.20;mFFFFFF@0.64,0.42,0.24;*FFFFFF@0.78,0.30,0.09",
        "TR" to "sE30A17;mFFFFFF@0.44,0.5,0.32;*FFFFFF@0.65,0.5,0.15",
        "TW" to "sFE0000;q000095@0.5,0.5;uFFFFFF@0.25,0.25,0.16",
        "UZ" to "h0099B5,FFFFFF,1EB53A;mFFFFFF@0.14,0.17,0.12",
        "VN" to "sDA251D;*FFFF00@0.5,0.5,0.28",
        "YE" to "hCE1126,FFFFFF,000000",

        // Americas
        "AG" to "h000000,0072C6,FFFFFF,FCD116,CE1126;uFCD116@0.5,0.16,0.13",
        "AR" to "h74ACDF,FFFFFF,74ACDF;uF6B40E@0.5,0.5,0.17",
        "BB" to "v00267F,FFC72C,00267F;*000000@0.5,0.5,0.20",
        "BO" to "hD52B1E,F9E300,007934",
        "BR" to "s009739;gFEDD00@0.92;o012169@0.5,0.5,0.30;*FFFFFF@0.5,0.56,0.10",
        "BS" to "h00ABC9,FFC72C,00ABC9;t000000@0.42",
        "BZ" to "hD52B1E,003F87*3,D52B1E;oFFFFFF@0.5,0.5,0.30",
        "CA" to "vFF0000,FFFFFF*2,FF0000;*FF0000@0.5,0.5,0.28",
        "CL" to "hFFFFFF,D52B1E;q0039A6@0.36,0.5;*FFFFFF@0.18,0.25,0.14",
        "CO" to "hFCD116*2,003893,CE1126",
        "CR" to "h002B7F,FFFFFF,CE1126*2,FFFFFF,002B7F",
        "CU" to "h002A8F,FFFFFF,002A8F,FFFFFF,002A8F;tCF142B@0.4;*FFFFFF@0.15,0.5,0.12",
        "DM" to "s006B3F;xFCD116*0.9;x000000*0.6;xFFFFFF*0.3;oD41C30@0.5,0.5,0.24",
        "DO" to "s002D62;rCE1126@0.5,0,0.5,0.5;rCE1126@0,0.5,0.5,0.5;xFFFFFF*0.8",
        "EC" to "hFFDD00*2,034EA2,ED1C24",
        "GL" to "hFFFFFF,D00C33;jD00C33/FFFFFF@0.32,0.5,0.30",
        "GT" to "v4997D0,FFFFFF,4997D0",
        "GY" to "s009E49;tFFFFFF@0.85;tFCD116@0.78;t000000@0.60;tCE1126@0.45",
        "HN" to "h00BCE4,FFFFFF,00BCE4;*00BCE4@0.5,0.5,0.13",
        "HT" to "v00209F,D21034;rFFFFFF@0.35,0.30,0.30,0.40",
        "JM" to "s000000;a009B3A;z009B3A;yFED100",
        "KN" to "s009E49;fCE1126@BR;DFCD116*1.2;D000000*0.85;*FFFFFF@0.38,0.62,0.09;*FFFFFF@0.62,0.38,0.09",
        "MX" to "v006847,FFFFFF,CE1126;o8A6D3B@0.5,0.5,0.15",
        "NI" to "h0067C6,FFFFFF,0067C6;gFCD116@0.30",
        "PA" to "sFFFFFF;rD21034@0.5,0,0.5,0.5;r005293@0,0.5,0.5,0.5;*005293@0.25,0.25,0.13;*D21034@0.75,0.75,0.13",
        "PE" to "vD91023,FFFFFF,D91023",
        "PR" to "hED0000,FFFFFF,ED0000,FFFFFF,ED0000;t0050A4@0.4;*FFFFFF@0.15,0.5,0.12",
        "PY" to "hD52B1E,FFFFFF,0038A8;oFCD116@0.5,0.5,0.13",
        "SR" to "h377E3F,FFFFFF,B40A2D*2,FFFFFF,377E3F;*ECC81D@0.5,0.5,0.16",
        "SV" to "h0F47AF,FFFFFF,0F47AF",
        "TT" to "sCE1126;dFFFFFF*1.3;d000000*0.9",
        "US" to "hB22234,FFFFFF,B22234,FFFFFF,B22234,FFFFFF,B22234;q3C3B6E@0.42,0.54;kFFFFFF",
        "UY" to "hFFFFFF,0038A8,FFFFFF,0038A8,FFFFFF,0038A8,FFFFFF,0038A8,FFFFFF;qFFFFFF@0.36,0.44;uFCD116@0.18,0.22,0.14",
        "VC" to "v0072C6,FCD116*2,009E60;g009E60@0.28",
        "VE" to "hFCE300,00247D,CF142B;*FFFFFF@0.40,0.5,0.10;*FFFFFF@0.50,0.44,0.10;*FFFFFF@0.60,0.5,0.10",

        // Africa
        "AO" to "hCC092F,000000;*F7D116@0.5,0.5,0.20",
        "BF" to "hEF2B2D,009E49;*FCD116@0.5,0.5,0.18",
        "BI" to "s1EB53A;aCE1126;zCE1126;yFFFFFF;oFFFFFF@0.5,0.5,0.26;*CE1126@0.5,0.5,0.14",
        "BJ" to "hFCD116,E8112D;l008751@0.4",
        "BW" to "h75AADB*3,FFFFFF,000000*2,FFFFFF,75AADB*3",
        "CD" to "s00A3E0;DF7D618*1.2;DCE1021*0.85;*F7D618@0.20,0.25,0.16",
        "CF" to "h003082,FFFFFF,289728,FFCE00;|D21034@0.16;*FFCE00@0.18,0.14,0.10",
        "CG" to "s009543;fFCD116@BR;DDC241F",
        "CI" to "vF77F00,FFFFFF,009E60",
        "CM" to "v007A5E,CE1126,FCD116;*FCD116@0.5,0.5,0.16",
        "CV" to "h003893*3,FFFFFF,F7D116,CF2027,FFFFFF,003893;eF7D116@0.32,0.40,0.26",
        "DJ" to "h6AB2E7,12AD2B;tFFFFFF@0.42;*D21034@0.16,0.5,0.12",
        "DZ" to "v006233,FFFFFF;mD21034@0.5,0.5,0.30;*D21034@0.58,0.5,0.14",
        "EG" to "hCE1126,FFFFFF,000000;oC09300@0.5,0.5,0.13",
        "ER" to "h12AD2B,EF3340,4189DD;tEF3340@0.5",
        "ET" to "h078930,FCDD09,DA121A;o0F47AF@0.5,0.5,0.30;*FCDD09@0.5,0.5,0.16",
        "GA" to "h009E60,FCD116,3A75C4",
        "GH" to "hCE1126,FCD116,006B3F;*000000@0.5,0.5,0.20",
        "GM" to "hCE1126*2,FFFFFF,0C1C8C*2,FFFFFF,3A7728*2",
        "GN" to "vCE1126,FCD116,009460",
        "GQ" to "h3E9A00,FFFFFF,E32118;t0073CE@0.38",
        "GW" to "hFCD116,009E49;lCE1126@0.36;*000000@0.18,0.5,0.13",
        "KE" to "h000000*3,FFFFFF,922529*3,FFFFFF,006600*3;o922529@0.5,0.5,0.26;rFFFFFF@0.485,0.28,0.03,0.44",
        "KM" to "hFFC72C,FFFFFF,CE1126,3A75C4;t3D8E33@0.42;mFFFFFF@0.16,0.5,0.16",
        "LR" to "hBF0A30,FFFFFF,BF0A30,FFFFFF,BF0A30,FFFFFF,BF0A30;q002868@0.42,0.54;*FFFFFF@0.21,0.27,0.16",
        "LS" to "h001489,FFFFFF,009543;*000000@0.5,0.5,0.16",
        "LY" to "hE70013,000000*2,239E46;mFFFFFF@0.46,0.5,0.22;*FFFFFF@0.58,0.5,0.11",
        "MA" to "sC1272D;*006233@0.5,0.5,0.26",
        "MG" to "hFC3D32,007E3A;lFFFFFF@0.33",
        "ML" to "v14B53A,FCD116,CE1126",
        "MR" to "hCE1126,00A95C*3,CE1126;mFFC72C@0.5,0.56,0.26,1;*FFC72C@0.5,0.30,0.12",
        "MU" to "hEA2839,1A206D,FFD500,00A551",
        "MW" to "h000000,CE1126,339E35;uCE1126@0.5,0.17,0.15",
        "MZ" to "h009A44,000000,FCE100,EF3340;tEF3340@0.4;*FCE100@0.15,0.5,0.12",
        "NA" to "s003580;f009A44@BR;DFFFFFF*1.25;DD21034*0.9;uFFCE00@0.20,0.28,0.16",
        "NE" to "hE05206,FFFFFF,0DB02B;oE05206@0.5,0.5,0.16",
        "NG" to "v008751,FFFFFF,008751",
        "RW" to "h00A1DE*2,FAD201,20603D;uE5BE01@0.82,0.25,0.14",
        "SC" to "v003F87,FCD116,D62828,FFFFFF,007A3D",
        "SD" to "hD21034,FFFFFF,000000;t007229@0.38",
        "SL" to "h1EB53A,FFFFFF,0072C6",
        "SN" to "v00853F,FDEF42,E31B23;*00853F@0.5,0.5,0.16",
        "SO" to "s4189DD;*FFFFFF@0.5,0.5,0.26",
        "SS" to "h000000,FFFFFF,DA121A,FFFFFF,078930;t0F47AF@0.42;*FCDD09@0.15,0.5,0.12",
        "ST" to "h12AD2B,FFCE00,12AD2B;tD21034@0.38;*000000@0.55,0.5,0.11;*000000@0.72,0.5,0.11",
        "SZ" to "h3E5EB9,FCDD09,B10C0C*2,FCDD09,3E5EB9",
        "TD" to "v002654,FECB00,C60C30",
        "TG" to "h006A4E,FFCE00,006A4E,FFCE00,006A4E;qD21034@0.42,0.6;*FFFFFF@0.21,0.3,0.14",
        "TN" to "sE70013;oFFFFFF@0.5,0.5,0.34;mE70013@0.48,0.5,0.24;*E70013@0.58,0.5,0.12",
        "TZ" to "s1EB53A;f00A3DD@BR;DFCD116*1.25;D000000*0.9",
        "UG" to "h000000,FCDC04,D90000,000000,FCDC04,D90000;oFFFFFF@0.5,0.5,0.28",
        "ZA" to "hDE3831*2,FFFFFF,002395;tFFB612@0.50;t000000@0.42;>007A4D",
        "ZM" to "s198A00;rEF7D00@0.72,0.45,0.09,0.55;rDE2010@0.81,0.45,0.09,0.55;r000000@0.90,0.45,0.09,0.55;*EF7D00@0.85,0.24,0.13",
        "ZW" to "h319208,FDEB00,DE2010,000000,DE2010,FDEB00,319208;tFFFFFF@0.38;*DE2010@0.14,0.5,0.12",

        // Oceania
        "AU" to "s00247D;U;*FFFFFF@0.25,0.75,0.16;*FFFFFF@0.75,0.22,0.09;*FFFFFF@0.82,0.45,0.09;*FFFFFF@0.75,0.68,0.09;*FFFFFF@0.68,0.45,0.08;*FFFFFF@0.78,0.82,0.08",
        "FJ" to "s68BFE5;U;rFFFFFF@0.66,0.28,0.18,0.44",
        "FM" to "s75B2DD;*FFFFFF@0.5,0.24,0.11;*FFFFFF@0.5,0.76,0.11;*FFFFFF@0.36,0.5,0.11;*FFFFFF@0.64,0.5,0.11",
        "KI" to "hCE1126*2,FFFFFF,003F87;uFCD116@0.5,0.34,0.20",
        "MH" to "s003893;DFF671F*1.1;DFFFFFF*0.55;*FFFFFF@0.22,0.30,0.16",
        "NR" to "s002B7F;-FFC72C@0.10;*FFFFFF@0.28,0.68,0.14",
        "NZ" to "s00247D;U;*CC142B@0.75,0.22,0.10;*CC142B@0.82,0.45,0.10;*CC142B@0.75,0.68,0.10;*CC142B@0.68,0.45,0.09",
        "PG" to "sCE1126;f000000@TL;*FFFFFF@0.25,0.62,0.10;*FFFFFF@0.25,0.82,0.10;*FFFFFF@0.36,0.72,0.10;uFCD116@0.72,0.35,0.18",
        "PW" to "s4AADD6;oFFDE00@0.42,0.5,0.32",
        "SB" to "s0051BA;f215B33@BL;dFCD116*0.7;*FFFFFF@0.16,0.22,0.09;*FFFFFF@0.30,0.22,0.09;*FFFFFF@0.16,0.40,0.09;*FFFFFF@0.30,0.40,0.09;*FFFFFF@0.23,0.31,0.09",
        "TO" to "sC10000;qFFFFFF@0.5,0.5;qpC10000",
        "TV" to "s5B92E5;U;*FFCC00@0.72,0.30,0.09;*FFCC00@0.82,0.50,0.09;*FFCC00@0.72,0.70,0.09",
        "VU" to "hD21034,009543;tFCD116@0.48;t000000@0.40;*FCD116@0.15,0.5,0.12",
        "WS" to "sCE1126;q00247D@0.5,0.5;*FFFFFF@0.25,0.25,0.13"
    )
}
