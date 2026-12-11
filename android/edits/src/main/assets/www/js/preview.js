/* Video önizleme: WebGL ile dışa aktarma hattının (Media3) aynısını taklit eder
   — kadraj/odak, döndürme, yakınlaştırma, Ken Burns, geçişler, LUT filtresi, vinyet, gren, bulanıklık;
   yazılar ve kararmalar 2B katmanda çizilir. */
'use strict';

const VS = `attribute vec2 a; varying vec2 p; void main(){ p = a; gl_Position = vec4(a.x, -a.y, 0., 1.); }`;
const FS = `precision mediump float;
varying vec2 p;
uniform sampler2D src, lut;
uniform mat3 M;            // çıkış (-1..1, y aşağı) -> kaynak uv
uniform float useLut, vig, grain, blur, seed;
uniform vec2 res, texel;
vec3 lookup(vec3 c){
  c = clamp(c, 0., 1.) * 32.;
  float r0 = floor(c.r), r1 = min(r0 + 1., 32.), fr = c.r - r0;
  float x = (c.b + .5) / 33.;
  vec3 a = texture2D(lut, vec2(x, (r0 * 33. + c.g + .5) / 1089.)).rgb;
  vec3 b = texture2D(lut, vec2(x, (r1 * 33. + c.g + .5) / 1089.)).rgb;
  return mix(a, b, fr);
}
float rnd(vec2 q){ return fract(sin(dot(q, vec2(12.9898, 78.233)) + seed) * 43758.5453); }
void main(){
  vec2 uv = (M * vec3(p, 1.)).xy;
  if (uv.x < 0. || uv.x > 1. || uv.y < 0. || uv.y > 1.) { gl_FragColor = vec4(0., 0., 0., 1.); return; }
  vec3 c;
  if (blur > .01) {
    vec3 s = vec3(0.); float w = 0.;
    for (int i = -3; i <= 3; i++) for (int j = -3; j <= 3; j++) {
      vec2 o = vec2(float(i), float(j));
      float k = exp(-dot(o, o) / 8.);
      s += texture2D(src, clamp(uv + o * texel * blur * 4., 0., 1.)).rgb * k; w += k;
    }
    c = s / w;
  } else c = texture2D(src, uv).rgb;
  if (useLut > .5) c = lookup(c);
  if (vig > .01) {
    vec2 px = (p * .5) * res;
    float d = length(px) / (length(res) * .62);
    float a = clamp((d - .45) / .55, 0., 1.) * min(1., vig) * 230. / 255.;
    c *= 1. - a;
  }
  if (grain > .01) {
    float n = rnd(floor((p * .5 + .5) * res / max(1., res.y / 900.)));
    float g = n + (rnd(p + .37) - .5) * .0;
    vec3 ov = mix(2. * c * g, 1. - 2. * (1. - c) * (1. - g), step(.5, c));
    c = mix(c, ov, .27 * min(1., grain));
  }
  gl_FragColor = vec4(c, 1.);
}`;

class Preview {
  constructor(frame, opt) {
    this.frame = frame;
    this.cv = document.createElement('canvas');
    this.ov = document.createElement('canvas');
    frame.appendChild(this.cv); frame.appendChild(this.ov);
    const gl = this.gl = this.cv.getContext('webgl', { preserveDrawingBuffer: !!(opt && opt.keep), alpha: false, antialias: false });
    const sh = (t, s) => { const x = gl.createShader(t); gl.shaderSource(x, s); gl.compileShader(x); if (!gl.getShaderParameter(x, gl.COMPILE_STATUS)) console.error(gl.getShaderInfoLog(x)); return x; };
    const pr = this.pr = gl.createProgram();
    gl.attachShader(pr, sh(gl.VERTEX_SHADER, VS)); gl.attachShader(pr, sh(gl.FRAGMENT_SHADER, FS));
    gl.linkProgram(pr); gl.useProgram(pr);
    const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    const loc = gl.getAttribLocation(pr, 'a'); gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    this.u = {}; ['src', 'lut', 'M', 'useLut', 'vig', 'grain', 'blur', 'seed', 'res', 'texel'].forEach(n => this.u[n] = gl.getUniformLocation(pr, n));
    this.tex = this.mkTex(); this.lutTex = this.mkTex();
    gl.uniform1i(this.u.src, 0); gl.uniform1i(this.u.lut, 1);
    this.luts = {}; this.curLut = null;
    this.W = 1; this.H = 1;
  }
  mkTex() {
    const gl = this.gl, t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([0, 0, 0, 255]));
    return t;
  }
  size(w, h) {
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    this.frame.style.width = w + 'px'; this.frame.style.height = h + 'px';
    const W = Math.round(w * dpr), H = Math.round(h * dpr);
    if (this.cv.width !== W || this.cv.height !== H) { this.cv.width = W; this.cv.height = H; this.ov.width = W; this.ov.height = H; }
    this.W = W; this.H = H;
  }
  /* görünüm ayarları; LUT görseli yüklenene kadar filtre uygulanmaz */
  lutFor(look) {
    const L = lookKey(look);
    if (!L) return null;
    let e = this.luts[L];
    if (!e) {
      e = this.luts[L] = { ok: false, img: new Image() };
      e.img.onload = () => {
        const gl = this.gl; e.tex = this.mkTex();
        gl.bindTexture(gl.TEXTURE_2D, e.tex);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, e.img);
        e.ok = true; this.onLut && this.onLut();
      };
      e.img.src = '/lut.png?l=' + encodeURIComponent(L);
    }
    return e.ok ? e : null;
  }

  /* Bir kareyi çiz: P = proje, c = klip, el = görüntü/video, local = klip içi zaman, ts = proje zamanı */
  draw(P, T, c, el, local, ts) {
    const gl = this.gl;
    gl.viewport(0, 0, this.W, this.H);
    let sw = 0, sh = 0;
    if (el) { sw = el.videoWidth || el.naturalWidth || 0; sh = el.videoHeight || el.naturalHeight || 0; }
    if (!c || !el || !sw || (el.readyState !== undefined && el.readyState < 2)) {
      if (!this.hasFrame) { gl.clearColor(0, 0, 0, 1); gl.clear(gl.COLOR_BUFFER_BIT); }
      this.overlay(P, T, c, local, ts);
      return;
    }
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, this.tex);
    try { gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, el); this.hasFrame = true; } catch (e) { return; }
    const M = sourceMatrix(P, T, c, sw, sh, local, ts, this.W / this.H);
    gl.uniformMatrix3fv(this.u.M, false, M);
    const lk = c.look || {};
    const lut = this.lutFor(lk);
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D, lut ? lut.tex : this.lutTex);
    gl.uniform1f(this.u.useLut, lut ? 1 : 0);
    gl.uniform1f(this.u.vig, lk.vig || 0);
    gl.uniform1f(this.u.grain, lk.grain || 0);
    gl.uniform1f(this.u.blur, lk.blur || 0);
    gl.uniform1f(this.u.seed, Math.floor(ts * 30) % 97);
    gl.uniform2f(this.u.res, this.W, this.H);
    gl.uniform2f(this.u.texel, 1 / sw, 1 / sh);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    this.overlay(P, T, c, local, ts);
  }

  /* yazılar, kararmalar, flaşlar, sinema bantları — VideoExport.Overlay ile aynı mantık */
  overlay(P, T, c, local, ts) {
    const g = this.ov.getContext('2d'), w = this.ov.width, h = this.ov.height;
    g.clearRect(0, 0, w, h);
    if (!T || !T.clips.length) return;
    let white = 0, black = 0;
    if (c) {
      if (c.tr === 'fade' && local < c.trDur && c.start > 0) black = 255 * Math.max(0, 1 - local / c.trDur);
      if (c.tr === 'flash' && local < c.trDur && c.start > 0) white = 255 * Math.max(0, 1 - local / c.trDur);
      const nx = T.clips[c.idx + 1];
      if (nx) {
        const toEnd = c.start + c.length - ts;
        if (nx.tr === 'fade' && toEnd < nx.trDur) black = Math.max(black, 255 * (1 - toEnd / nx.trDur));
        if (nx.tr === 'flash' && toEnd < nx.trDur * 0.5) white = Math.max(white, 255 * (1 - toEnd / (nx.trDur * 0.5)));
      }
    }
    (P.fx || []).forEach(f => { if (f.type !== 'flash') return; const d = ts - f.t; if (d >= 0 && d < 0.25) white = Math.max(white, 170 * (1 - d / 0.25)); });
    const fi = P.fadeIn || 0, fo = P.fadeOut || 0;
    if (fi > 0 && ts < fi) black = Math.max(black, 255 * (1 - ts / fi));
    if (fo > 0 && ts > T.total - fo) black = Math.max(black, 255 * Math.min(1, (ts - (T.total - fo)) / fo));
    if (P.letterbox) {
      let bar = Math.max(0, (h - w / 2.35) / 2);
      if (w < h) bar = h * 0.1;
      g.fillStyle = '#000'; g.fillRect(0, 0, w, bar); g.fillRect(0, h - bar, w, bar);
    }
    (P.texts || []).forEach(o => drawText(g, o, ts, w, h));
    if (white > 0) { g.fillStyle = `rgba(255,255,255,${Math.min(1, white / 255)})`; g.fillRect(0, 0, w, h); }
    if (black > 0) { g.fillStyle = `rgba(0,0,0,${Math.min(1, black / 255)})`; g.fillRect(0, 0, w, h); }
  }
}

/* filtre/ayar anahtarı (Looks.Params ile aynı alanlar); kimlik ise boş döner */
function lookKey(l) {
  if (!l) return '';
  const k = ['f', 'i', 'exp', 'con', 'sat', 'vib', 'warm', 'tint', 'hl', 'sh', 'fade'];
  const o = {}; let id = (!l.f || l.f === 'yok' || l.i === 0);
  k.forEach(x => { if (l[x] != null && l[x] !== '') o[x] = l[x]; if (x !== 'f' && x !== 'i' && l[x]) id = false; });
  if (id) return '';
  return JSON.stringify(o);
}

/* zaman çizelgesi hesapları (VideoExport.parse ile aynı) */
function computeTimeline(P) {
  const T = { clips: [], total: 0 };
  let pos = 0;
  (P.clips || []).forEach((c, i) => {
    const k = Object.assign({}, c);
    k.idx = i;
    k.speed = clamp(c.speed || 1, 0.1, 8);
    k.in = c.in || 0;
    k.out = c.out != null ? c.out : k.in + (c.dur || 3);
    k.trDur = c.trDur != null ? c.trDur : 0.5;
    k.length = c.type === 'image' ? (c.dur || 3) : Math.max(0.05, (k.out - k.in) / k.speed);
    k.start = pos; pos += k.length;
    T.clips.push(k);
  });
  T.total = pos;
  return T;
}
function clipAtT(T, ts) {
  for (const c of T.clips) if (ts < c.start + c.length) return c;
  return T.clips[T.clips.length - 1];
}
function outAspect(P) {
  switch (P.aspect) {
    case '16:9': return 16 / 9; case '1:1': return 1; case '4:5': return 0.8; case '21:9': return 2.35;
    case 'orig': { const c = (P.clips || [])[0]; return c && c.srcW ? c.srcW / c.srcH : 9 / 16; }
    default: return 9 / 16;
  }
}
const ease = u => 0.5 - 0.5 * Math.cos(Math.PI * u);

/* Motion (Ken Burns, geçiş yakınlaşmaları, ritim efektleri) — NDC, y yukarı */
function motion(P, c, ts) {
  const local = ts - c.start, u = clamp(local / Math.max(0.01, c.length), 0, 1);
  let s = 1, tx = 0, ty = 0, rot = 0;
  switch (c.kb) {
    case 'in': s *= 1 + 0.12 * ease(u); break;
    case 'out': s *= 1.12 - 0.12 * ease(u); break;
    case 'left': s *= 1.1; tx += 0.09 * (1 - 2 * u); break;
    case 'right': s *= 1.1; tx -= 0.09 * (1 - 2 * u); break;
  }
  if (c.tr === 'zoom' && local < c.trDur) s *= 1 + 0.35 * Math.pow(1 - local / c.trDur, 2);
  if (c.tr === 'spin' && local < c.trDur) { s *= 1 + 0.2 * Math.pow(1 - local / c.trDur, 2); rot = -25 * Math.pow(1 - local / c.trDur, 3); }
  (P.fx || []).forEach(f => {
    const d = ts - f.t;
    if (d < 0 || d > 0.35) return;
    if (f.type === 'zoom') s *= 1 + 0.07 * Math.exp(-d * 14);
    else if (f.type === 'shake') { const a = 0.025 * Math.exp(-d * 10); tx += a * Math.sin(d * 90); ty += a * Math.cos(d * 70); s *= 1.05; }
  });
  return { s, tx, ty, rot };
}

/* çıkış koordinatından kaynak doku koordinatına giden afin dönüşüm (mat3, sütun öncelikli) */
function sourceMatrix(P, T, c, sw, sh, local, ts, outAR) {
  const fill = P.fit !== 'fit';
  const rot = ((c.rot || 0) % 360 + 360) % 360;
  const rw = rot === 90 || rot === 270 ? sh : sw, rh = rot === 90 || rot === 270 ? sw : sh;
  const srcAr = rw / rh;
  // odak kırpması (yalnız doldur modunda)
  let left = -1, cw = 2, top = 1, ch = 2;
  if (fill && (c.focusX || c.focusY)) {
    cw = 2 * Math.min(1, outAR / srcAr); ch = 2 * Math.min(1, srcAr / outAR);
    const fx = clamp(c.focusX || 0, -1, 1), fy = clamp(c.focusY || 0, -1, 1);
    left = -1 + (2 - cw) * (fx + 1) / 2; top = 1 - (2 - ch) * (fy + 1) / 2;
    if (!(cw < 1.999 || ch < 1.999)) { left = -1; cw = 2; top = 1; ch = 2; }
  }
  const arC = srcAr * (cw / 2) / (ch / 2), rx = arC / outAR;
  let kx, ky;
  if (fill) { if (rx > 1) { kx = rx; ky = 1; } else { kx = 1; ky = 1 / rx; } }
  else { if (rx > 1) { kx = 1; ky = 1 / rx; } else { kx = rx; ky = 1; } }
  const z = c.zoom > 1.001 ? Math.min(4, c.zoom) : 1;
  const m = motion(P, c, ts);
  const cr = Math.cos(-m.rot * Math.PI / 180), sr = Math.sin(-m.rot * Math.PI / 180);
  const f = (px, py) => {
    // 1) hareket matrisini geri al (NDC y yukarı)
    let qx = px, qy = -py;
    qx = (qx - m.tx) / m.s; qy = (qy - m.ty) / m.s;
    const ax = qx * cr - qy * sr, ay = qx * sr + qy * cr;   // Android postRotate: saat yönünde (y yukarı uzayda negatif açı)
    qx = ax; qy = -ay;                                        // y aşağıya dön
    // 2) merkez yakınlaştırma
    qx /= z; qy /= z;
    // 3) sunum (doldur/sığdır)
    const cx = qx / kx, cy = qy / ky;
    // 4) kırpma penceresi (döndürülmüş kaynak NDC, y aşağı)
    let x = left + (cx + 1) / 2 * cw, y = -top + (cy + 1) / 2 * ch;
    // 5) döndürmeyi ve aynalamayı geri al
    let sx, sy;
    if (rot === 90) { sx = y; sy = -x; } else if (rot === 180) { sx = -x; sy = -y; } else if (rot === 270) { sx = -y; sy = x; } else { sx = x; sy = y; }
    if (c.flip) sx = -sx;
    return [(sx + 1) / 2, (sy + 1) / 2];
  };
  const o = f(0, 0), a = f(1, 0), b = f(0, 1);
  return new Float32Array([a[0] - o[0], a[1] - o[1], 0, b[0] - o[0], b[1] - o[1], 0, o[0], o[1], 1]);
}

/* yazı çizimi — VideoExport.Overlay.drawText ile aynı */
const FONTS = { bold: '900 {s}px sans-serif', serif: 'bold {s}px serif', mono: 'bold {s}px monospace', hand: 'bold {s}px casual, cursive', condensed: 'bold {s}px sans-serif-condensed, sans-serif', light: '300 {s}px sans-serif', script: '{s}px cursive' };
function cssColor(s, a) {
  s = s || '#FFFFFF';
  let r = 255, g = 255, b = 255, al = 1;
  if (/^#[0-9a-f]{8}$/i.test(s)) { r = parseInt(s.substr(1, 2), 16); g = parseInt(s.substr(3, 2), 16); b = parseInt(s.substr(5, 2), 16); al = parseInt(s.substr(7, 2), 16) / 255; }
  else if (/^#[0-9a-f]{6}$/i.test(s)) { r = parseInt(s.substr(1, 2), 16); g = parseInt(s.substr(3, 2), 16); b = parseInt(s.substr(5, 2), 16); }
  return `rgba(${r},${g},${b},${al * (a == null ? 1 : a)})`;
}
function drawText(g, o, ts, w, h) {
  const st = o.start || 0, en = o.end != null ? o.end : st + 3;
  if (ts < st || ts > en) return;
  let text = o.t || '';
  if (!text) return;
  const local = ts - st, left = en - ts, anim = o.anim || 'fade';
  const size = (o.size || 0.06) * h;
  let alpha = 1, scale = 1, dy = 0, chars = 1e9;
  const ai = 0.35;
  switch (anim) {
    case 'fade': alpha = Math.min(1, Math.min(local / ai, left / ai)); break;
    case 'pop': { const u = Math.min(1, local / 0.4); scale = u < 1 ? 0.5 + 0.6 * Math.sin(u * Math.PI * 0.75) / Math.sin(Math.PI * 0.75) * (1 - 0.15 * u) : 1; alpha = Math.min(1, Math.min(local / 0.15, left / 0.2)); break; }
    case 'slide': { const u = Math.min(1, local / 0.45); dy = (1 - (1 - Math.pow(1 - u, 3))) * size * 1.2; alpha = Math.min(1, Math.min(local / 0.3, left / 0.3)); break; }
    case 'type': chars = Math.floor(local * (o.cps || 18)); alpha = Math.min(1, left / 0.3); break;
  }
  if (alpha <= 0) return;
  if (chars < text.length) text = text.substring(0, Math.max(0, chars));
  g.save();
  g.font = (FONTS[o.font || 'bold'] || FONTS.bold).replace('{s}', size.toFixed(1));
  g.textBaseline = 'alphabetic';
  const lines = text.split('\n');
  const asc = size * 0.93, desc = size * 0.24, lh = (asc + desc) * 1.05;
  let maxW = 0; lines.forEach(l => { maxW = Math.max(maxW, g.measureText(l).width); });
  const cx = (o.x != null ? o.x : 0.5) * w, cy = (o.y != null ? o.y : 0.8) * h + dy, bh = lh * lines.length;
  g.translate(cx, cy); g.scale(scale, scale); g.translate(-cx, -cy);
  const bg = o.bg || 'none', pad = size * 0.35;
  if (bg !== 'none') {
    g.fillStyle = cssColor(o.bgColor || '#000000B3', alpha);
    const x0 = cx - maxW / 2 - pad, y0 = cy - bh / 2 - pad * 0.6, ww = maxW + 2 * pad, hh = bh + pad * 1.2;
    const rad = bg === 'pill' ? hh / 2 : size * 0.22;
    g.beginPath();
    if (g.roundRect) g.roundRect(x0, y0, ww, hh, rad); else g.rect(x0, y0, ww, hh);
    g.fill();
  }
  const align = o.align || 'center';
  let y = cy - bh / 2 + asc + (lh - (asc + desc)) / 2;
  lines.forEach(l => {
    const lw = g.measureText(l).width;
    const x = align === 'left' ? cx - maxW / 2 : align === 'right' ? cx + maxW / 2 - lw : cx - lw / 2;
    if (o.shadow !== false) { g.shadowColor = `rgba(0,0,0,${0.67 * alpha})`; g.shadowBlur = size * 0.24; g.shadowOffsetY = size * 0.05; } else g.shadowColor = 'transparent';
    if ((o.stroke || 0) > 0) {
      g.lineJoin = 'round'; g.lineWidth = size * 0.14 * o.stroke;
      g.strokeStyle = cssColor(o.strokeColor || '#000000', alpha);
      g.strokeText(l, x, y);
      g.shadowColor = 'transparent';
    }
    if (o.grad) { const gr = g.createLinearGradient(x, y - asc, x, y + desc); gr.addColorStop(0, cssColor(o.color, alpha)); gr.addColorStop(1, cssColor(o.color2 || '#FFD54A', alpha)); g.fillStyle = gr; }
    else g.fillStyle = cssColor(o.color || '#FFFFFF', alpha);
    g.fillText(l, x, y);
    y += lh;
  });
  g.restore();
}
