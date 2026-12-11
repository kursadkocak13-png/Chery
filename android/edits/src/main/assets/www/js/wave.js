/* Dalga formu bileşeni: tepe değerleri, seçim, yakınlaştırma, oynatma imleci */
'use strict';

const PeakWait = {};
Bus.on('peaks', d => {
  const bin = atob(d.data), n = bin.length;
  const u8 = new Uint8Array(n);
  for (let i = 0; i < n; i++) u8[i] = bin.charCodeAt(i);
  const f = new Float32Array(u8.buffer);
  const list = PeakWait[d.what] || [];
  delete PeakWait[d.what];
  list.forEach(cb => cb(f, d.dur));
});
function loadPeaks(what, buckets) {
  return new Promise(res => { (PeakWait[what] = PeakWait[what] || []).push((f, dur) => res({ peaks: f, dur })); A.peaks(what, buckets); });
}

class Wave {
  constructor(host, o) {
    this.o = Object.assign({ color: '#8b5cf6', color2: '#ff3d7f', select: false, mini: false }, o || {});
    this.host = host;
    host.classList.add('wave');
    if (this.o.mini) host.classList.add('mini');
    this.cv = document.createElement('canvas');
    host.appendChild(this.cv);
    this.peaks = null; this.dur = 0; this.t = 0;
    this.v0 = 0; this.v1 = 1;          // görünen aralık (0..1)
    this.sel = null;                    // [a, b] saniye
    this.ptrs = new Map();
    this._bind();
    new ResizeObserver(() => this.draw()).observe(host);
  }
  set(peaks, dur) { this.peaks = peaks; this.dur = dur || 0; this.v0 = 0; this.v1 = 1; this.draw(); }
  setTime(t) { this.t = t; if (this.follow && this.dur && (t / this.dur > this.v1 || t / this.dur < this.v0)) { const w = this.v1 - this.v0; this.v0 = clamp(t / this.dur - w * 0.1, 0, 1 - w); this.v1 = this.v0 + w; } this.draw(); }
  setSel(s) { this.sel = s; this.draw(); this.o.onSel && this.o.onSel(s); }
  zoom(f, at) {
    const w = this.v1 - this.v0, nw = clamp(w / f, 0.004, 1);
    const c = at == null ? (this.dur ? this.t / this.dur : 0.5) : at;
    const rel = (c - this.v0) / w;
    this.v0 = clamp(c - rel * nw, 0, 1 - nw); this.v1 = this.v0 + nw;
    this.draw();
  }
  x2t(x) { const r = this.host.getBoundingClientRect(); return clamp((this.v0 + (x - r.left) / r.width * (this.v1 - this.v0)) * this.dur, 0, this.dur); }
  t2x(t) { const r = this.host.getBoundingClientRect(); return ((t / (this.dur || 1)) - this.v0) / (this.v1 - this.v0) * r.width; }
  _bind() {
    const h = this.host;
    let mode = null, sx = 0, st = 0, pinch = null, edge = null;
    h.addEventListener('pointerdown', e => {
      h.setPointerCapture(e.pointerId);
      this.ptrs.set(e.pointerId, e.clientX);
      if (this.ptrs.size === 2) {
        const xs = [...this.ptrs.values()];
        pinch = { d: Math.abs(xs[0] - xs[1]) || 1, v0: this.v0, v1: this.v1, c: (xs[0] + xs[1]) / 2 };
        mode = 'pinch'; return;
      }
      sx = e.clientX; st = this.x2t(e.clientX); mode = 'down'; edge = null;
      if (this.o.select && this.sel) {
        const xa = this.t2x(this.sel[0]), xb = this.t2x(this.sel[1]), r = h.getBoundingClientRect();
        if (Math.abs(e.clientX - r.left - xa) < 18) edge = 0; else if (Math.abs(e.clientX - r.left - xb) < 18) edge = 1;
        if (edge != null) mode = 'edge';
      }
    });
    h.addEventListener('pointermove', e => {
      if (!this.ptrs.has(e.pointerId)) return;
      this.ptrs.set(e.pointerId, e.clientX);
      if (mode === 'pinch' && this.ptrs.size === 2) {
        const xs = [...this.ptrs.values()], d = Math.abs(xs[0] - xs[1]) || 1;
        const r = h.getBoundingClientRect(), w0 = pinch.v1 - pinch.v0;
        const nw = clamp(w0 * pinch.d / d, 0.004, 1);
        const cf = pinch.v0 + (pinch.c - r.left) / r.width * w0;          // parmakların altındaki nokta
        const nc = ((xs[0] + xs[1]) / 2 - r.left) / r.width;
        this.v0 = clamp(cf - nc * nw, 0, 1 - nw); this.v1 = this.v0 + nw;
        this.draw(); return;
      }
      if (mode === 'edge') {
        const t = this.x2t(e.clientX), s = this.sel.slice();
        s[edge] = t; if (s[0] > s[1]) { s.reverse(); edge = 1 - edge; }
        this.setSel(s); return;
      }
      if (mode === 'down' && Math.abs(e.clientX - sx) > 8) mode = this.o.select ? 'sel' : 'scrub';
      if (mode === 'sel') this.setSel([Math.min(st, this.x2t(e.clientX)), Math.max(st, this.x2t(e.clientX))]);
      if (mode === 'scrub') { this.t = this.x2t(e.clientX); this.draw(); this.o.onSeek && this.o.onSeek(this.t); }
    });
    const up = e => {
      if (!this.ptrs.has(e.pointerId)) return;
      this.ptrs.delete(e.pointerId);
      if (mode === 'down') {
        const t = this.x2t(e.clientX);
        if (this.o.select && this.sel && (t < this.sel[0] || t > this.sel[1])) this.setSel(null);
        this.t = t; this.draw(); this.o.onSeek && this.o.onSeek(t);
      }
      if (mode === 'sel' && this.sel && this.sel[1] - this.sel[0] < 0.02) this.setSel(null);
      if (this.ptrs.size === 0) mode = null;
    };
    h.addEventListener('pointerup', up);
    h.addEventListener('pointercancel', up);
  }
  draw() {
    const cv = this.cv, r = this.host.getBoundingClientRect(), dpr = window.devicePixelRatio || 1;
    if (!r.width) return;
    const W = Math.round(r.width * dpr), H = Math.round(r.height * dpr);
    if (cv.width !== W || cv.height !== H) { cv.width = W; cv.height = H; }
    const g = cv.getContext('2d');
    g.clearRect(0, 0, W, H);
    const mid = H / 2, amp = H * 0.46;
    // seçim arka planı
    if (this.sel && this.dur) {
      const a = this.t2x(this.sel[0]) * dpr, b = this.t2x(this.sel[1]) * dpr;
      g.fillStyle = 'rgba(139,92,246,.22)'; g.fillRect(a, 0, b - a, H);
      g.fillStyle = '#b79bff'; g.fillRect(a - dpr, 0, 2 * dpr, H); g.fillRect(b - dpr, 0, 2 * dpr, H);
      g.beginPath(); g.arc(a, H - 10 * dpr, 6 * dpr, 0, 7); g.arc(b, H - 10 * dpr, 6 * dpr, 0, 7); g.fill();
    }
    if (!this.o.mini) { g.fillStyle = 'rgba(255,255,255,.06)'; g.fillRect(0, mid, W, dpr); }
    if (this.peaks) {
      const p = this.peaks, nb = p.length / 2;
      const grad = g.createLinearGradient(0, 0, W, 0);
      grad.addColorStop(0, this.o.color); grad.addColorStop(1, this.o.color2);
      const played = this.dur ? this.t2x(this.t) * dpr : 0;
      for (let pass = 0; pass < 2; pass++) {
        g.save();
        g.beginPath();
        if (pass === 0) g.rect(0, 0, Math.max(0, played), H); else g.rect(played, 0, W - played, H);
        g.clip();
        g.fillStyle = pass === 0 ? grad : 'rgba(170,165,200,.42)';
        const step = Math.max(1, Math.floor(dpr));
        for (let x = 0; x < W; x += step) {
          const f0 = this.v0 + (x / W) * (this.v1 - this.v0), f1 = this.v0 + ((x + step) / W) * (this.v1 - this.v0);
          let i0 = Math.floor(f0 * nb), i1 = Math.max(i0 + 1, Math.floor(f1 * nb));
          let mn = 0, mx = 0;
          for (let i = i0; i < i1 && i < nb; i++) { if (p[2 * i] < mn) mn = p[2 * i]; if (p[2 * i + 1] > mx) mx = p[2 * i + 1]; }
          mn = Math.max(-1, mn); mx = Math.min(1, mx);
          const y0 = mid - mx * amp, y1 = mid - mn * amp;
          g.fillRect(x, y0, step, Math.max(dpr, y1 - y0));
        }
        g.restore();
      }
      if (!this.o.mini && this.dur) {
        const x = this.t2x(this.t) * dpr;
        g.fillStyle = '#fff'; g.fillRect(x - dpr, 0, 2 * dpr, H);
      }
      // zaman çizgisi işaretleri (yakınlaşınca)
      if (!this.o.mini && this.dur && this.v1 - this.v0 < 0.999) {
        g.fillStyle = 'rgba(255,255,255,.35)';
        g.fillRect(this.v0 * W, H - 3 * dpr, (this.v1 - this.v0) * W, 3 * dpr);
      }
    }
  }
}
