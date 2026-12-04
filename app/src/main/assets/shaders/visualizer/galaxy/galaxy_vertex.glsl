#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aStarData;

uniform mat4 uMvp;
uniform float uTime;
uniform float uEnergy;
uniform float uSubBass;
uniform float uBass;
uniform float uLowMid;
uniform float uMid;
uniform float uHighMid;
uniform float uTreble;
uniform float uBeat;
uniform float uFlux;
uniform float uVocal;
uniform float uVocalTone;
uniform vec4 uWordAge[2];
uniform vec4 uWordAmp[2];
uniform float uViewportHeight;
uniform float uReducedMotion;

out vec3 vStarColorWeights;
out float vBrightness;
out float vVerticalPosition;
out vec2 vVoice;

// Every word ripple at distance x from where words start; ripples run on at speed and are width wide.
float wordRipples(float x, float speed, float width) {
    vec4 d0 = (x - uWordAge[0] * speed) / width;
    vec4 d1 = (x - uWordAge[1] * speed) / width;
    return dot(exp(-d0 * d0), uWordAmp[0]) + dot(exp(-d1 * d1), uWordAmp[1]);
}

void main() {
    float baseSize = aStarData.x;
    float colorBand = aStarData.y;
    float phase = aStarData.z;
    float radius = length(aPosition.xy);
    float motion = 1.0 - uReducedMotion;

    vec3 position = aPosition;
    float spiralWave = sin(radius * 3.2 - uTime * 1.35 + phase);
    float spatialResponse = motion * (0.015 + uMid * 0.028 + uLowMid * 0.020 + uTreble * 0.022);
    position.z += spiralWave * spatialResponse * smoothstep(0.12, 3.2, radius);

    float fullPulse = uSubBass * 0.065 + uBass * 0.050 + uBeat * 0.055 + uFlux * 0.035;
    float reducedPulse = uBass * 0.009 + uEnergy * 0.006;
    float radialScale = 1.0 + mix(fullPulse, reducedPulse, uReducedMotion);
    position.xy *= radialScale;

    // Every word sends a bright ring out along the arms, and a singing voice makes the arms sway.
    float rings = wordRipples(radius, 2.7, 0.45);
    float voiceSway = sin(radius * 5.5 - uTime * motion * 2.6 + phase) * uVocal * 0.05 * smoothstep(0.1, 2.4, radius);
    position.z += motion * (rings * 0.14 + voiceSway);

    vec4 clipPosition = uMvp * vec4(position, 1.0);
    gl_Position = clipPosition;
    vVerticalPosition = clamp(clipPosition.y / max(clipPosition.w, 0.0001) * 0.5 + 0.5, 0.0, 1.0);

    float transient = uTreble * 0.55 + uBeat * 0.85 + uFlux * 0.50 + rings * 0.90;
    float twinkle = 0.5 + 0.5 * sin(uTime * motion * 3.8 + phase);
    float twinkleAmount = mix(0.18, 0.05, uReducedMotion);
    float audioSize = 1.0 + transient * mix(0.68, 0.18, uReducedMotion) + uSubBass * 0.25;
    float perspectiveScale = 7.5 / max(2.0, clipPosition.w);
    float densityScale = clamp(uViewportHeight / 850.0, 0.85, 1.8);
    gl_PointSize = clamp(
        baseSize * audioSize * perspectiveScale * densityScale,
        2.0,
        mix(12.0, 6.0, uReducedMotion)
    );

    float primaryWeight = 1.0 - step(0.5, colorBand);
    float secondaryWeight = step(0.5, colorBand) * (1.0 - step(1.5, colorBand));
    float tertiaryWeight = step(1.5, colorBand);
    vStarColorWeights = vec3(primaryWeight, secondaryWeight, tertiaryWeight);

    float coreLift = 1.0 - smoothstep(0.0, 1.15, radius);
    vBrightness = 0.48
        + coreLift * 0.45
        + uEnergy * 0.32
        + uSubBass * 0.25
        + uTreble * 0.25
        + uBeat * mix(0.42, 0.10, uReducedMotion)
        + uVocal * 0.22
        + rings * 0.80
        + twinkle * twinkleAmount;
    vVoice = vec2(clamp(rings * 0.90 + uVocal * 0.35, 0.0, 1.0), uVocalTone);
}
