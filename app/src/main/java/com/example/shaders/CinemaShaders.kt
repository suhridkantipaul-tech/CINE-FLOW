package com.example.shaders

import android.opengl.GLES30
import android.util.Log

object CinemaShaders {

    const val FULLSCREEN_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform mat4 uTexMatrix;
out vec2 vTexCoord;
out vec2 vRawUv;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vRawUv = aTexCoord;
    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
}
"""

    // Pass 1: OES Camera Frame -> Upright 2D RGBA with Lens Focal FOV Simulation + Distortion + Chromatic Aberration
    const val OES_PREPROCESS_FRAGMENT = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform samplerExternalOES uCameraTex;
uniform mat4 uTexMatrix;
uniform float uZoomCrop;
uniform float uDistortion;
uniform float uChromaticAberration;
in vec2 vRawUv;
out vec4 fragColor;

vec2 applyLensWarp(vec2 uv, float zoom, float dist) {
    vec2 centered = (uv - 0.5) / max(zoom, 1.0);
    float r2 = dot(centered, centered);
    centered *= (1.0 + dist * r2 * 1.8);
    return centered + 0.5;
}

void main() {
    vec2 warpedUv = applyLensWarp(vRawUv, uZoomCrop, uDistortion);
    vec2 dir = warpedUv - 0.5;
    float caOffset = uChromaticAberration * 0.008 * length(dir);

    vec2 uvR = clamp(warpedUv + dir * caOffset, 0.0, 1.0);
    vec2 uvG = clamp(warpedUv, 0.0, 1.0);
    vec2 uvB = clamp(warpedUv - dir * caOffset, 0.0, 1.0);

    vec2 stR = (uTexMatrix * vec4(uvR, 0.0, 1.0)).xy;
    vec2 stG = (uTexMatrix * vec4(uvG, 0.0, 1.0)).xy;
    vec2 stB = (uTexMatrix * vec4(uvB, 0.0, 1.0)).xy;

    float r = texture(uCameraTex, stR).r;
    float g = texture(uCameraTex, stG).g;
    float b = texture(uCameraTex, stB).b;
    fragColor = vec4(r, g, b, 1.0);
}
"""

    // Pass 2: Edge-aware segmentation mask refinement + foreground protection
    const val MASK_REFINE_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uMaskTex;
uniform sampler2D uSceneTex;
uniform vec2 uTexelSize;
uniform float uEdgeFeathering;
uniform float uForegroundProtection;
uniform float uBlurTransition;
uniform float uSubjectSeparation;
in vec2 vRawUv;
out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    // Flip Y because ML Kit SegmentationMask buffer row 0 is top of upright image
    vec2 mUv = vec2(vRawUv.x, 1.0 - vRawUv.y);
    float centerL = luma(texture(uSceneTex, vRawUv).rgb);

    float radius = mix(1.0, 4.0, uEdgeFeathering);
    float sumW = 0.0;
    float sumM = 0.0;
    float maxNeighbor = 0.0;

    for (int dy = -2; dy <= 2; dy++) {
        for (int dx = -2; dx <= 2; dx++) {
            vec2 offset = vec2(float(dx), float(dy)) * uTexelSize * radius;
            float m = texture(uMaskTex, clamp(mUv + offset, 0.0, 1.0)).r;
            float sL = luma(texture(uSceneTex, clamp(vRawUv + offset, 0.0, 1.0)).rgb);
            float colorDist = abs(sL - centerL);
            float spatialW = exp(-float(dx * dx + dy * dy) * 0.25);
            float rangeW = exp(-colorDist * mix(10.0, 32.0, uSubjectSeparation));
            float w = spatialW * rangeW;
            sumM += m * w;
            sumW += w;
            maxNeighbor = max(maxNeighbor, m);
        }
    }

    float refined = sumW > 0.0001 ? (sumM / sumW) : texture(uMaskTex, mUv).r;
    // Foreground protection gently expands solid foreground core to avoid hair/shoulder halos
    float protectedMask = mix(refined, max(refined, maxNeighbor * 0.9), uForegroundProtection * 0.45);
    float edgeLow = mix(0.22, 0.06, uBlurTransition);
    float edgeHigh = mix(0.72, 0.92, uBlurTransition);
    float alpha = smoothstep(edgeLow, edgeHigh, protectedMask);
    fragColor = vec4(alpha, alpha, alpha, 1.0);
}
"""

    // Pass 3: Directional / Vogel-Disk Bokeh Shader with Style & Specular Highlight Boost
    const val BOKEH_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uSceneTex;
uniform sampler2D uMaskTex;
uniform vec2 uTexelSize;
uniform float uBlurRadius;
uniform float uBackgroundSoftness;
uniform float uHighlightSoftness;
uniform int uBokehStyle; // 0=Circular, 1=Soft, 2=Creamy, 3=Anamorphic, 4=Vintage, 5=Dreamy
uniform int uPassIndex;
in vec2 vRawUv;
out vec4 fragColor;

const float GOLDEN_ANGLE = 2.39996323;

void main() {
    float centerMask = texture(uMaskTex, vRawUv).r;
    vec3 centerColor = texture(uSceneTex, vRawUv).rgb;

    // Fast skip for solid foreground interior pixels to protect edges and save GPU cycles
    if (centerMask > 0.96) {
        fragColor = vec4(centerColor, 1.0);
        return;
    }

    float maxPx = mix(4.0, 26.0, uBlurRadius) * mix(0.75, 1.25, uBackgroundSoftness);
    vec2 aspectScale = vec2(1.0, 1.0);
    if (uBokehStyle == 3) {
        // Anamorphic 2:1 elliptical vertical stretch bokeh
        aspectScale = vec2(0.55, 1.45);
    }

    int taps = 20;
    vec3 acc = vec3(0.0);
    float wSum = 0.0;
    float rotOffset = float(uPassIndex) * 1.0471975;

    for (int i = 0; i < 20; i++) {
        float fi = float(i) + 0.5;
        float rNorm = sqrt(fi / float(taps));
        float theta = fi * GOLDEN_ANGLE + rotOffset;
        vec2 dir = vec2(cos(theta), sin(theta)) * aspectScale;
        vec2 sampleUv = clamp(vRawUv + dir * rNorm * maxPx * uTexelSize, 0.0, 1.0);

        float sampleMask = texture(uMaskTex, sampleUv).r;
        // Weight down foreground pixels so they don't bleed halo onto background
        float bgWeight = 1.0 - smoothstep(0.35, 0.85, sampleMask);

        float shapeWeight = 1.0;
        if (uBokehStyle == 1 || uBokehStyle == 2) {
            // Soft / Creamy Gaussian core weighting
            shapeWeight = exp(-rNorm * rNorm * (uBokehStyle == 2 ? 1.4 : 2.2));
        } else if (uBokehStyle == 4) {
            // Vintage Helios-style outer ring weighting
            shapeWeight = mix(0.55, 1.35, smoothstep(0.5, 1.0, rNorm));
        } else if (uBokehStyle == 5) {
            // Dreamy soft core + luminous spread
            shapeWeight = exp(-rNorm * 0.9);
        }

        vec3 col = texture(uSceneTex, sampleUv).rgb;
        float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
        float highlightBoost = 1.0 + pow(max(luma - 0.55, 0.0) * 2.2, 2.0) * uHighlightSoftness * 3.5;

        float w = max(bgWeight, 0.04) * shapeWeight * highlightBoost;
        acc += col * w;
        wSum += w;
    }

    vec3 blurred = wSum > 0.0001 ? (acc / wSum) : centerColor;
    fragColor = vec4(blurred, 1.0);
}
"""

    // Pass 4: Foreground/Background Composite + Clean LOG Recording (attachment 0) + Preview Monitoring LUT/Grading (attachment 1)
    const val COMPOSITE_GRADE_LUT_LENS_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uSceneTex;
uniform sampler2D uBokehTex;
uniform sampler2D uMaskTex;
uniform highp sampler3D uLutTex;

uniform vec2 uTexelSize;
uniform float uTime;

// Bokeh / Depth
uniform float uBokehEnabled;
uniform float uBokehIntensity;
uniform float uDepthIntensity;

// LOG & Monitoring Separation
uniform float uLogMode;
uniform float uLogMonitorRec709;
uniform float uLogSplitCompare;
uniform float uLogSplitPos;
uniform float uBypassCompare;

// LUT
uniform float uLutEnabled;
uniform float uLutIntensity;
uniform float uLutSize;

// Color Grading
uniform float uExposure;
uniform float uContrast;
uniform float uSaturation;
uniform float uTemperature;
uniform float uTint;
uniform float uHighlights;
uniform float uShadows;
uniform float uWhites;
uniform float uBlacks;
uniform float uVibrance;
uniform float uSharpness;
uniform float uFade;
uniform float uVignette;

// Lens Optical Effects
uniform float uAnamorphicFlare;
uniform float uBloom;
uniform float uHalation;
uniform float uDiffusion;
uniform float uHighlightGlow;
uniform float uFilmGrain;

in vec2 vRawUv;
layout(location = 0) out vec4 fragRecord;
layout(location = 1) out vec4 fragPreview;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 encodeCineLog(vec3 col) {
    vec3 c = clamp(col, 0.0, 1.0);
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    vec3 gamutCompressed = mix(vec3(luma), c, 0.82);
    // Logarithmic highlight rolloff + lifted shadow floor [0.075 .. 0.920]
    float denom = log(9.0);
    return clamp(0.075 + 0.845 * (log(1.0 + 8.0 * gamutCompressed) / denom), 0.0, 1.0);
}

vec3 decodeCineLogToRec709(vec3 logCol) {
    vec3 u = clamp((logCol - 0.075) / 0.845, 0.0, 1.0);
    vec3 lin = clamp((pow(vec3(9.0), u) - 1.0) / 8.0, 0.0, 1.0);
    float luma = dot(lin, vec3(0.2126, 0.7152, 0.0722));
    vec3 restored = clamp(mix(vec3(luma), lin, 1.18), 0.0, 1.0);
    // Filmic Rec.709 display curve
    vec3 sCurve = restored * restored * (3.0 - 2.0 * restored);
    return clamp(mix(restored, sCurve, 0.35), 0.0, 1.0);
}

vec3 applyGradingAndLut(vec3 inputCol, float baseLuma) {
    vec3 col = inputCol;

    // 1. Exposure + WB Temperature / Tint
    float expMul = pow(2.0, uExposure);
    col *= expMul;
    col.r *= (1.0 + uTemperature * 0.18 + uTint * 0.06);
    col.g *= (1.0 - uTint * 0.12);
    col.b *= (1.0 - uTemperature * 0.18 + uTint * 0.06);
    col = clamp(col, 0.0, 1.0);

    // 2. Tone regions (Shadows, Highlights, Blacks, Whites)
    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
    float shadowW = pow(1.0 - luma, 2.0);
    float highW = pow(luma, 2.0);
    float toneShift = uShadows * 0.24 * shadowW +
                      uHighlights * 0.24 * highW +
                      uBlacks * 0.14 * pow(1.0 - luma, 3.0) +
                      uWhites * 0.14 * pow(luma, 3.0);
    col = clamp(col + toneShift, 0.0, 1.0);

    // 3. Contrast
    col = clamp(0.5 + (col - 0.5) * (1.0 + uContrast * 0.85), 0.0, 1.0);

    // 4. Vibrance & Saturation
    float maxC = max(col.r, max(col.g, col.b));
    float minC = min(col.r, min(col.g, col.b));
    float chroma = maxC - minC;
    float luma2 = dot(col, vec3(0.2126, 0.7152, 0.0722));
    float satFactor = (1.0 + uSaturation) + uVibrance * (1.0 - chroma) * 0.8;
    col = clamp(mix(vec3(luma2), col, satFactor), 0.0, 1.0);

    // 5. Real 3D LUT trilinear GPU lookup
    if (uLutEnabled > 0.5 && uLutIntensity > 0.001) {
        float scale = (uLutSize - 1.0) / uLutSize;
        float offset = 0.5 / uLutSize;
        vec3 lutCoord = clamp(col, 0.0, 1.0) * scale + offset;
        vec3 lutColor = texture(uLutTex, lutCoord).rgb;
        col = mix(col, lutColor, clamp(uLutIntensity, 0.0, 1.0));
    }

    // 6. Optical Lens Effects: Bloom, Diffusion, Halation, Anamorphic Flare
    if (uBloom > 0.01 || uHighlightGlow > 0.01 || uHalation > 0.01 || uDiffusion > 0.01) {
        vec3 glowAcc = vec3(0.0);
        for (int i = -2; i <= 2; i++) {
            vec2 off1 = vec2(float(i) * 3.0 * uTexelSize.x, 0.0);
            vec2 off2 = vec2(0.0, float(i) * 3.0 * uTexelSize.y);
            glowAcc += texture(uSceneTex, clamp(vRawUv + off1, 0.0, 1.0)).rgb;
            glowAcc += texture(uSceneTex, clamp(vRawUv + off2, 0.0, 1.0)).rgb;
        }
        glowAcc /= 10.0;
        float glowLuma = dot(glowAcc, vec3(0.2126, 0.7152, 0.0722));
        float brightMask = smoothstep(0.55, 0.98, glowLuma);

        col += glowAcc * brightMask * (uBloom * 0.35 + uHighlightGlow * 0.30);
        col = mix(col, max(col, glowAcc), uDiffusion * 0.25);
        col += vec3(1.0, 0.28, 0.08) * brightMask * uHalation * 0.28;
    }

    if (uAnamorphicFlare > 0.01) {
        vec3 streak = vec3(0.0);
        for (int i = -4; i <= 4; i++) {
            vec2 off = vec2(float(i) * 9.0 * uTexelSize.x, 0.0);
            vec3 s = texture(uSceneTex, clamp(vRawUv + off, 0.0, 1.0)).rgb;
            float sl = dot(s, vec3(0.2126, 0.7152, 0.0722));
            streak += s * smoothstep(0.82, 1.0, sl);
        }
        streak /= 9.0;
        col += streak * vec3(0.45, 0.72, 1.0) * uAnamorphicFlare * 0.45;
    }

    // 7. Film Fade (lifted blacks)
    if (uFade > 0.005) {
        float lift = uFade * 0.14;
        col = lift + col * (1.0 - lift);
    }

    // 8. Film Grain
    if (uFilmGrain > 0.005) {
        float n = hash12(vRawUv * vec2(1280.0, 720.0) + fract(uTime * 17.3)) - 0.5;
        float grainWeight = 1.0 - abs(baseLuma - 0.5) * 0.9;
        col += n * uFilmGrain * 0.14 * grainWeight;
    }

    // 9. Vignette
    if (uVignette > 0.005) {
        vec2 centered = vRawUv - 0.5;
        float dist = length(centered) * 1.4142;
        float vig = clamp(1.0 - uVignette * 0.78 * dist * dist, 0.12, 1.0);
        col *= vig;
    }

    return clamp(col, 0.0, 1.0);
}

void main() {
    vec3 sharp = texture(uSceneTex, vRawUv).rgb;

    // Subtle unsharp mask on foreground/scene before composite
    if (uSharpness > 0.01) {
        vec3 n = texture(uSceneTex, vRawUv + vec2(0.0, uTexelSize.y)).rgb;
        vec3 s = texture(uSceneTex, vRawUv - vec2(0.0, uTexelSize.y)).rgb;
        vec3 e = texture(uSceneTex, vRawUv + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 w = texture(uSceneTex, vRawUv - vec2(uTexelSize.x, 0.0)).rgb;
        vec3 blur4 = (n + s + e + w) * 0.25;
        sharp = clamp(sharp + (sharp - blur4) * uSharpness * 1.4, 0.0, 1.0);
    }

    vec3 baseCol = sharp;
    if (uBokehEnabled > 0.5) {
        vec3 bokeh = texture(uBokehTex, vRawUv).rgb;
        float fgMask = texture(uMaskTex, vRawUv).r;
        float blendAmt = clamp(uBokehIntensity * mix(0.65, 1.15, uDepthIntensity), 0.0, 1.0);
        vec3 bgMixed = mix(sharp, bokeh, blendAmt);
        baseCol = mix(bgMixed, sharp, fgMask);
    }

    float baseLuma = dot(baseCol, vec3(0.2126, 0.7152, 0.0722));

    if (uLogMode > 0.5) {
        // Recording pipeline ALWAYS receives clean, flat LOG footage (never baked with monitoring LUT)
        vec3 logClean = encodeCineLog(baseCol);
        fragRecord = vec4(logClean, 1.0);

        // Preview Monitoring Pipeline (separated from recording!)
        vec3 monitorCol;
        if (uBypassCompare > 0.5) {
            monitorCol = logClean;
        } else {
            vec3 monitorBase = uLogMonitorRec709 > 0.5 ? decodeCineLogToRec709(logClean) : logClean;
            if (uLogMonitorRec709 > 0.5 || uLutEnabled > 0.5) {
                monitorCol = applyGradingAndLut(monitorBase, baseLuma);
            } else {
                monitorCol = logClean;
            }
        }

        if (uLogSplitCompare > 0.5 && uBypassCompare < 0.5) {
            if (abs(vRawUv.x - uLogSplitPos) < 0.0025) {
                monitorCol = vec3(0.957, 0.635, 0.380); // CineAmber divider
            } else if (vRawUv.x < uLogSplitPos) {
                monitorCol = logClean;
            }
        }
        fragPreview = vec4(monitorCol, 1.0);
    } else {
        vec3 graded = applyGradingAndLut(baseCol, baseLuma);
        fragRecord = vec4(graded, 1.0);
        fragPreview = vec4(uBypassCompare > 0.5 ? baseCol : graded, 1.0);
    }
}
"""

    // Pass 5: Blit Final Frame to Preview (with optional Focus Peaking overlay) or Clean Video Encoder Surface
    const val BLIT_OUTPUT_FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uFinalTex;
uniform vec2 uTexelSize;
uniform float uFocusPeaking;
in vec2 vTexCoord;
out vec4 fragColor;

float lumaAt(vec2 uv) {
    vec3 c = texture(uFinalTex, clamp(uv, 0.0, 1.0)).rgb;
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    vec3 col = texture(uFinalTex, clamp(vTexCoord, 0.0, 1.0)).rgb;

    if (uFocusPeaking > 0.5) {
        float tl = lumaAt(vTexCoord + vec2(-uTexelSize.x,  uTexelSize.y));
        float tc = lumaAt(vTexCoord + vec2(0.0,           uTexelSize.y));
        float tr = lumaAt(vTexCoord + vec2( uTexelSize.x,  uTexelSize.y));
        float ml = lumaAt(vTexCoord + vec2(-uTexelSize.x,  0.0));
        float mr = lumaAt(vTexCoord + vec2( uTexelSize.x,  0.0));
        float bl = lumaAt(vTexCoord + vec2(-uTexelSize.x, -uTexelSize.y));
        float bc = lumaAt(vTexCoord + vec2(0.0,          -uTexelSize.y));
        float br = lumaAt(vTexCoord + vec2( uTexelSize.x, -uTexelSize.y));

        float gx = -tl - 2.0 * ml - bl + tr + 2.0 * mr + br;
        float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
        float edge = sqrt(gx * gx + gy * gy);
        if (edge > 0.36) {
            col = mix(col, vec3(0.18, 0.85, 0.76), clamp((edge - 0.36) * 3.0, 0.0, 0.9));
        }
    }

    fragColor = vec4(col, 1.0);
}
"""

    fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val info = GLES30.glGetProgramInfoLog(program)
            Log.e("CinemaShaders", "Program link failed: $info")
            GLES30.glDeleteProgram(program)
            throw RuntimeException("Shader link error: $info")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val info = GLES30.glGetShaderInfoLog(shader)
            Log.e("CinemaShaders", "Shader compile failed: $info")
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Shader compile error: $info")
        }
        return shader
    }
}
