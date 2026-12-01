package com.example.lut

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object BuiltInLuts {

    private const val LUT_SIZE = 17

    val all: List<CubeLut3D> by lazy {
        listOf(
            generateLut(
                id = "cinematic_teal_orange",
                name = "Cinematic Teal Orange",
                category = "Cinema",
                description = "Crisp cyan-teal shadows paired with warm tungsten skin & highlight separation"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val shadowW = (1f - luma).pow(1.6f)
                val highW = luma.pow(1.4f)
                val sr = smoothCurve(r, 1.14f, 0.01f) - shadowW * 0.07f + highW * 0.09f
                val sg = smoothCurve(g, 1.08f, 0.0f) + shadowW * 0.03f + highW * 0.02f
                val sb = smoothCurve(b, 1.06f, 0.02f) + shadowW * 0.11f - highW * 0.08f
                triple(sr, sg, sb)
            },
            generateLut(
                id = "kodak_film",
                name = "Kodak Film Inspired",
                category = "Film Stock",
                description = "Rich golden midtones, organic red-amber warmth, and smooth print contrast"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val satBoost = 1.12f
                var rr = luma + (r - luma) * satBoost
                var gg = luma + (g - luma) * satBoost
                var bb = luma + (b - luma) * satBoost
                rr = smoothCurve(rr, 1.18f, 0.015f) + 0.03f * luma
                gg = smoothCurve(gg, 1.14f, 0.01f) + 0.01f * luma
                bb = smoothCurve(bb, 1.10f, 0.02f) - 0.035f * luma.pow(0.8f)
                triple(rr, gg, bb)
            },
            generateLut(
                id = "fuji_film",
                name = "Fuji Film Inspired",
                category = "Film Stock",
                description = "Luminous emerald greens, clean pastel skies, and crisp magenta-neutral skin"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val shadowW = (1f - luma).pow(1.8f)
                var rr = smoothCurve(r, 1.12f, 0.008f) - shadowW * 0.03f
                var gg = smoothCurve(g, 1.15f, 0.012f) + 0.025f * (1f - abs(g - 0.5f))
                var bb = smoothCurve(b, 1.13f, 0.018f) + shadowW * 0.04f
                // Slight emerald shift in foliage
                if (g > r && g > b) {
                    gg += 0.03f
                    bb += 0.015f
                }
                triple(rr, gg, bb)
            },
            generateLut(
                id = "warm_film",
                name = "Warm Film",
                category = "Atmosphere",
                description = "Sun-kissed amber midtones with soft lifted blacks"
            ) { r, g, b ->
                val rr = smoothCurve(r, 1.06f, 0.03f) + 0.045f
                val gg = smoothCurve(g, 1.04f, 0.025f) + 0.015f
                val bb = smoothCurve(b, 1.02f, 0.02f) - 0.04f
                triple(rr, gg, bb)
            },
            generateLut(
                id = "cool_film",
                name = "Cool Film",
                category = "Atmosphere",
                description = "Nordic slate-blue shadows and crisp steel highlights"
            ) { r, g, b ->
                val rr = smoothCurve(r, 1.08f, 0.015f) - 0.045f
                val gg = smoothCurve(g, 1.07f, 0.02f) + 0.005f
                val bb = smoothCurve(b, 1.10f, 0.03f) + 0.055f
                triple(rr, gg, bb)
            },
            generateLut(
                id = "moody_cinematic",
                name = "Moody Cinematic",
                category = "Cinema",
                description = "Deep charcoal shadows, muted greens, and dramatic low-key contrast"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val muted = 0.72f
                val rm = luma + (r - luma) * muted
                val gm = luma + (g - luma) * muted
                val bm = luma + (b - luma) * muted
                val rr = smoothCurve(rm * 0.94f, 1.28f, 0.025f)
                val gg = smoothCurve(gm * 0.95f, 1.26f, 0.025f)
                val bb = smoothCurve(bm * 0.98f, 1.24f, 0.03f)
                triple(rr, gg, bb)
            },
            generateLut(
                id = "natural_skin",
                name = "Natural Skin",
                category = "Portrait",
                description = "Balanced Rec.709 color with gentle highlight roll-off for true skin tones"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val skinMask = exp(-((r - g) - 0.14f).pow(2) * 18f) * if (r > b) 1f else 0.2f
                val rr = softShoulder(r, 1.05f) + skinMask * 0.015f
                val gg = softShoulder(g, 1.04f) + skinMask * 0.008f
                val bb = softShoulder(b, 1.03f)
                val sat = 1.03f - 0.06f * luma.pow(2f)
                triple(
                    luma + (rr - luma) * sat,
                    luma + (gg - luma) * sat,
                    luma + (bb - luma) * sat
                )
            },
            generateLut(
                id = "soft_portrait",
                name = "Soft Portrait",
                category = "Portrait",
                description = "Creamy pastel contrast, luminous skin, and gentle matte shadow lift"
            ) { r, g, b ->
                val rr = smoothCurve(r, 0.92f, 0.045f) + 0.025f
                val gg = smoothCurve(g, 0.92f, 0.042f) + 0.015f
                val bb = smoothCurve(b, 0.90f, 0.048f) + 0.008f
                triple(rr, gg, bb)
            },
            generateLut(
                id = "vintage_film",
                name = "Vintage Film",
                category = "Film Stock",
                description = "Faded 1970s celluloid warmth with matte green-yellow shadows"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val rm = luma + (r - luma) * 0.80f
                val gm = luma + (g - luma) * 0.82f
                val bm = luma + (b - luma) * 0.72f
                val shadowW = (1f - luma).pow(1.4f)
                val rr = smoothCurve(rm, 0.98f, 0.065f) + 0.03f * luma
                val gg = smoothCurve(gm, 0.98f, 0.068f) + 0.02f * shadowW
                val bb = smoothCurve(bm, 0.94f, 0.055f) - 0.045f * luma
                triple(rr, gg, bb)
            },
            generateLut(
                id = "documentary",
                name = "Documentary",
                category = "Cinema",
                description = "Neutral-punchy contrast with crisp micro-clarity and realistic saturation"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val rr = smoothCurve(luma + (r - luma) * 0.94f, 1.16f, 0.01f)
                val gg = smoothCurve(luma + (g - luma) * 0.94f, 1.16f, 0.01f)
                val bb = smoothCurve(luma + (b - luma) * 0.95f, 1.15f, 0.012f)
                triple(rr, gg, bb)
            },
            generateLut(
                id = "wedding_film",
                name = "Wedding Film",
                category = "Portrait",
                description = "Airy Fuji 400H inspired bright whites, soft ivory highlights, and clean greens"
            ) { r, g, b ->
                val rr = smoothCurve(r * 1.03f, 0.96f, 0.035f) + 0.015f
                val gg = smoothCurve(g * 1.03f, 0.97f, 0.035f) + 0.012f
                val bb = smoothCurve(b * 1.02f, 0.96f, 0.04f) + 0.018f
                triple(rr, gg, bb)
            },
            generateLut(
                id = "night_cinema",
                name = "Night Cinema",
                category = "Atmosphere",
                description = "Deep indigo shadow floor with rich neon highlight retention"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val shadowW = (1f - luma).pow(2f)
                val rr = smoothCurve(r, 1.24f, 0.01f) - shadowW * 0.04f + luma.pow(2f) * 0.04f
                val gg = smoothCurve(g, 1.22f, 0.012f) + shadowW * 0.01f
                val bb = smoothCurve(b, 1.25f, 0.02f) + shadowW * 0.09f
                triple(rr, gg, bb)
            },
            generateLut(
                id = "golden_hour",
                name = "Golden Hour",
                category = "Atmosphere",
                description = "Luminous amber sunset glow with warm honeyed highlights"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val rr = smoothCurve(r, 1.10f, 0.02f) + 0.06f * (0.4f + 0.6f * luma)
                val gg = smoothCurve(g, 1.08f, 0.018f) + 0.025f * (0.4f + 0.6f * luma)
                val bb = smoothCurve(b, 1.04f, 0.015f) - 0.065f * luma.pow(0.7f)
                triple(rr, gg, bb)
            },
            generateLut(
                id = "desaturated_film",
                name = "Desaturated Film",
                category = "Cinema",
                description = "Bleach-bypass silver retention with gritty high contrast and muted chroma"
            ) { r, g, b ->
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val sat = 0.42f
                val rr = smoothCurve(luma + (r - luma) * sat, 1.32f, 0.015f)
                val gg = smoothCurve(luma + (g - luma) * sat, 1.32f, 0.015f)
                val bb = smoothCurve(luma + (b - luma) * sat, 1.30f, 0.02f)
                triple(rr, gg, bb)
            },
            generateLut(
                id = "classic_hollywood",
                name = "Classic Hollywood Inspired",
                category = "Classic",
                description = "Rich silver-screen monochrome contrast with subtle warm selenium tint"
            ) { r, g, b ->
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val c = smoothCurve(luma, 1.35f, 0.025f)
                triple(c * 1.02f + 0.01f, c * 0.99f, c * 0.94f)
            }
        )
    }

    val categories: List<String> = listOf("All", "Cinema", "Film Stock", "Portrait", "Atmosphere", "Classic", "Imported", "Favorites")

    private fun generateLut(
        id: String,
        name: String,
        category: String,
        description: String,
        transform: (Float, Float, Float) -> FloatArray
    ): CubeLut3D {
        val n = LUT_SIZE
        val data = FloatArray(n * n * n * 3)
        val denom = (n - 1).toFloat()
        var idx = 0
        for (bIdx in 0 until n) {
            val b = bIdx / denom
            for (gIdx in 0 until n) {
                val g = gIdx / denom
                for (rIdx in 0 until n) {
                    val r = rIdx / denom
                    val rgb = transform(r, g, b)
                    data[idx++] = rgb[0].coerceIn(0f, 1f)
                    data[idx++] = rgb[1].coerceIn(0f, 1f)
                    data[idx++] = rgb[2].coerceIn(0f, 1f)
                }
            }
        }
        return CubeLut3D(
            id = id,
            name = name,
            category = category,
            description = description,
            size = n,
            data = data,
            isBuiltIn = true
        )
    }

    private fun smoothCurve(x: Float, contrast: Float, shadowLift: Float): Float {
        val c = x.coerceIn(0f, 1f)
        val s = 0.5f + (c - 0.5f) * contrast
        val shoulder = if (s > 0.78f) 0.78f + (s - 0.78f) * 0.65f else s
        return (shadowLift + shoulder * (1f - shadowLift)).coerceIn(0f, 1f)
    }

    private fun softShoulder(x: Float, contrast: Float): Float {
        val c = x.coerceIn(0f, 1f)
        val mid = 0.5f + (c - 0.5f) * contrast
        return min(1f, max(0f, if (mid > 0.8f) 0.8f + (mid - 0.8f) * 0.7f else mid))
    }

    private fun triple(r: Float, g: Float, b: Float): FloatArray = floatArrayOf(r, g, b)
}
