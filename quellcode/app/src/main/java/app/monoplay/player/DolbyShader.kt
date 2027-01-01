package app.monoplay.player

/** Rechnet Bilder in Dolby Vision Profil 5 in normale Farben (BT.709) um. */
object DolbyShader {
    const val VERTEX = """#version 300 es
uniform mat4 crop;
out vec2 uv;
void main() {
  vec2 pos = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
  gl_Position = vec4(pos, 0.0, 1.0);
  uv = (crop * vec4(pos * 0.5 + 0.5, 0.0, 1.0)).xy;
}
"""

    private const val HEAD = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
#extension GL_EXT_YUV_target : require
precision highp float;
precision highp int;
uniform highp __samplerExternal2DY2YEXT frame;
"""

    const val BODY = """
in vec2 uv;
out vec4 color;
uniform float pivots[24];
uniform vec2 limits[3];
uniform vec4 coeffs[24];
uniform vec4 mmr[144];
uniform mat3 toLms;
uniform vec3 offset;
uniform mat3 toRgb;
uniform float maxPq;

const float M1 = 0.1593017578125, M2 = 78.84375, C1 = 0.8359375, C2 = 18.8515625, C3 = 18.6875;
const float WHITE = 0.0203; // 203 von 10000 Nits werden zu Weiß.
const float WHITE_PQ = 0.5806888810;

vec3 fromPq(vec3 v) {
  v = pow(max(v, 0.0), vec3(1.0 / M2));
  return pow(max(v - C1, 0.0) / (C2 - C3 * v), vec3(1.0 / M1));
}
float toPq(float v) {
  v = pow(max(v, 0.0), M1);
  return pow((C1 + C2 * v) / (1.0 + C3 * v), M2);
}

float reshape(int c, vec3 sig) {
  float s = sig[c];
  int i = 0;
  while (i < 7 && s >= pivots[c * 8 + i]) i++;
  vec4 k = coeffs[c * 8 + i];
  int order = int(k.w + 0.5);
  if (order == 0) {
    s = (k.z * s + k.y) * s + k.x;
  } else {
    vec4 cross = vec4(sig.xxy * sig.yzz, sig.x * sig.y * sig.z);
    vec3 a = sig;
    vec4 b = cross;
    s = k.x;
    for (int o = 0; o < order; o++) {
      int at = (c * 8 + i) * 6 + o * 2;
      s += dot(mmr[at].xyz, a) + dot(mmr[at + 1], b);
      a *= sig;
      b *= cross;
    }
  }
  return clamp(s, limits[c].x, limits[c].y);
}

// Helle Stellen sanft stauchen statt abschneiden (BT.2390).
vec3 tone(vec3 v) {
  float top = max(max(v.r, v.g), v.b);
  if (top <= 1e-7 || maxPq <= WHITE_PQ) return v / WHITE;
  float e = min(toPq(top) / maxPq, 1.0);
  float goal = WHITE_PQ / maxPq;
  float knee = 1.5 * goal - 0.5;
  if (e > knee) {
    float t = (e - knee) / (1.0 - knee);
    float t2 = t * t, t3 = t2 * t;
    e = (2.0 * t3 - 3.0 * t2 + 1.0) * knee + (t3 - 2.0 * t2 + t) * (1.0 - knee) + (-2.0 * t3 + 3.0 * t2) * goal;
  }
  return v * (fromPq(vec3(e * maxPq)).x / top / WHITE);
}

void main() {
  vec3 sig = clamp(texture(frame, uv).xyz, 0.0, 1.0);
  vec3 v = vec3(reshape(0, sig), reshape(1, sig), reshape(2, sig));
  vec3 rgb = toRgb * fromPq(toLms * (v - offset * (1024.0 / 1023.0)));
  rgb = tone(max(rgb, 0.0));
  rgb = mat3(1.660491, -0.124550, -0.018151, -0.587641, 1.132900, -0.100579, -0.072850, -0.008349, 1.118730) * rgb;
  // Farben außerhalb von BT.709 etwas entsättigen, damit kein Kanal hart abreißt.
  float y = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  float low = min(min(rgb.r, rgb.g), rgb.b);
  if (low < 0.0 && y > 0.0) rgb = mix(rgb, vec3(y), low / (low - y));
  color = vec4(pow(clamp(rgb, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
}
"""
    const val FRAGMENT = HEAD + BODY

    /** Für Treiber, die beim Bild keine Angabe zur Genauigkeit annehmen. */
    val FRAGMENT_PLAIN = FRAGMENT.replace("uniform highp __", "uniform __")
}
