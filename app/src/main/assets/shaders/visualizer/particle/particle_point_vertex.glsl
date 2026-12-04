#version 300 es
precision highp float;

uniform highp sampler2D uState;
uniform float uAspect, uEnergy, uBeat, uBright, uViewportHeight;
uniform float uSubBass, uBass, uFlux, uEmission;
uniform float uTime, uMotion, uVocal;
uniform vec4 uWordAge[2];
uniform vec4 uWordAmp[2];
uniform int uSimSize;

out float vGlow;
out float vHot;
out float vVoice;

// Every word ripple at distance x from the centre; ripples run outward at speed and are width wide.
float wordRipples(float x, float speed, float width) {
  vec4 d0 = (x - uWordAge[0] * speed) / width;
  vec4 d1 = (x - uWordAge[1] * speed) / width;
  return dot(exp(-d0 * d0), uWordAmp[0]) + dot(exp(-d1 * d1), uWordAmp[1]);
}

void main() {
  int id = gl_VertexID;
  ivec2 tc = ivec2(id % uSimSize, id / uSimSize);
  vec4 s = texelFetch(uState, tc, 0);
  vec2 p = s.xy;
  float life = s.z;
  float seed = s.w;

  // The voice moves the light where it is drawn rather than the simulated particles, so it swells
  // and settles back without disturbing the flow. Each word sends a ring of the voice's color out
  // from the centre, and a singing voice sways the beams like plucked strings.
  float rings = wordRipples(length(p), 0.75, 0.11);
  bool spine = fract(seed * 13.37) < 0.70;
  float along = abs(spine ? p.y : p.x);
  float sway = sin(along * 8.0 - uTime * 4.5 + (spine ? 0.0 : 1.9)) * uVocal * 0.05
    * smoothstep(0.02, 0.4, along);
  p += (spine ? vec2(sway, 0.0) : vec2(0.0, sway)) * uMotion;
  p *= 1.0 + rings * 0.06 * uMotion;

  gl_Position = vec4(p.x / uAspect, p.y, 0.0, 1.0);

  float dpiScale = clamp(uViewportHeight / 850.0, 0.55, 1.25);
  float transientBoost = uBeat * 1.2 + uFlux * 0.7 + uBass * 0.5 + uVocal * 0.5 + rings * 1.4;
  float basePoint = 3.8 + 1.2 * uEnergy + transientBoost;
  float sizeMultiplier = 0.65 + 0.55 * fract(seed * 19.17);
  gl_PointSize = clamp(basePoint * sizeMultiplier * dpiScale, 1.5, 9.0);

  float fadeInOut = smoothstep(0.0, 0.4, life) * (1.0 - smoothstep(3.6, 5.2, life));
  // Occasional glints keep the field from reading as a uniform haze.
  float sparkle = 0.50 + 0.50 * fract(seed * 11.7) + step(0.92, fract(seed * 17.31)) * 1.6;
  vGlow = uBright * (0.65 + 0.95 * uEnergy + 1.2 * uBeat + 0.6 * uSubBass + 0.5 * uVocal + 1.1 * rings)
    * fadeInOut * sparkle;
  // White-hot core energy, kept inside the lifetime fade and refresh-rate emission envelope.
  vHot = 0.65 * clamp(0.6 + 0.8 * uBeat + 0.5 * uBass, 0.4, 1.8) * fadeInOut * uEmission;
  vVoice = clamp(rings + uVocal * 0.45, 0.0, 1.0);
}