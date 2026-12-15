/* Koçak Drive gösterge (kadran) ekranı.
 * Tam ekran harita (gidiş yönü yukarı) üstüne yarı saydam kadranlar çizilir.
 * Sol: hız, sağ: devir + motor sıcaklığı + depo + anlık tüketim. 10 tema, 3 sürüş modu. */
(() => {
  'use strict';
  const qs = new URLSearchParams(location.search);
  const PREVIEW = qs.has('preview'), TEST = qs.has('test');
  const $ = id => document.getElementById(id);
  const cv = $('cv'), g = cv.getContext('2d');
  const mapEl = $('map'), mapIn = $('mapIn'), car = $('car');
  let W = 0, H = 0, DPR = 1;
  const TANK_L = 51;            // Tiggo 7 yakıt deposu (litre)

  // ---- temalar: yalnızca renk değil; yüzey, ibre, çentik, yazı ve harita tonu değişir
  const TH = {
    neon:   { face: 'glass',  arc: 'glow',  needle: null,      font: 200, tick: 'line' },
    spor:   { face: 'carbon', arc: 'solid', needle: 'sport',   font: 800, tick: 'line', col: '#ff2d4a' },
    klasik: { face: 'chrome', arc: 'thin',  needle: 'classic', font: 300, tick: 'line' },
    luks:   { face: 'lux',    arc: 'thin',  needle: 'thin',    font: 300, tick: 'fine', col: '#d9b46a' },
    retro:  { face: 'retro',  arc: 'seg',   needle: null,      font: 700, tick: 'none', col: '#ffb020', mono: true },
    hud:    { face: 'hud',    arc: 'seg',   needle: null,      font: 300, tick: 'dash', col: '#3cf2ff' },
    gece:   { face: 'night',  arc: 'glow',  needle: 'thin',    font: 200, tick: 'line', col: '#6aa8ff' },
    pist:   { layout: 'pist', font: 800, col: '#ff7a1a' },
    minimal:{ layout: 'minimal', font: 200 },
    harita: { layout: 'map', font: 700 }
  };
  const MODE = { eco: { n: 'ECO', col: '#2fd189', s: 'VERİMLİ SÜRÜŞ' }, normal: { n: 'NORMAL', col: null, s: 'DENGELİ' }, sport: { n: 'SPORT', col: '#ff2d4a', s: 'TAM PERFORMANS' } };

  let theme = { theme: 'neon', color: '#00e0ff', map: true, media: true, limitOn: true, limit: 120, up: true, mode: 'normal' };
  try { const t = JSON.parse(localStorage.getItem('kd.theme')); if (t) Object.assign(theme, t); } catch (e) { }
  const th = () => TH[theme.theme] || TH.neon;
  const mode = () => MODE[theme.mode] ? theme.mode : 'normal';
  function accent() { const m = MODE[mode()].col; return m || th().col || theme.color || '#00e0ff'; }

  const st = { speed: -1, shown: 0, heading: 0, mapRot: 0, lat: null, lon: null, lastDrive: 0, media: null, trip: 0,
    rpm: 0, rpmShown: 0, obdRpm: null, obdT: 0, obdSpeed: null, coolant: null, fuel: null, lph: null, ambient: null,
    accel: 0, liters: 0, km: 0, sweep: 0 };
  let route = null, prog = null;
  const obdFresh = () => Date.now() - st.obdT < 3000;

  // ---- yerel olaylar
  const handlers = {
    theme(t) {
      if (!t) return;
      const oldMode = mode(), oldTheme = theme.theme;
      Object.assign(theme, t);
      if (mode() !== oldMode) splash(); else if (theme.theme !== oldTheme) st.sweep = 1.4;
      layout();
    },
    drive(d) {
      if (!d) return;
      const now = Date.now();
      const v = obdFresh() && st.obdSpeed != null ? st.obdSpeed : d.speed;
      if (st.lastDrive && v > 0) { const km = v * (now - st.lastDrive) / 3600000; st.trip += km; }
      if (st.speed >= 0 && v >= 0 && st.lastDrive) st.accel = st.accel * .6 + .4 * ((v - st.speed) / 3.6 / Math.max(.2, (now - st.lastDrive) / 1000));
      st.speed = v; st.lastDrive = now;
      if (d.speed > 3 && d.heading != null) st.heading = d.heading;
      if (d.lat || d.lon) { st.lat = d.lat; st.lon = d.lon; if (route) prog = Nav.progress(route, st.lat, st.lon, prog ? prog.idx : null); moveMap(); navUi(); }
    },
    obd(o) {
      if (!o || o.state !== 'data') return;
      const now = Date.now(), dt = st.obdT ? Math.min(2, (now - st.obdT) / 1000) : 0;
      st.obdT = now;
      if (o.rpm != null) st.obdRpm = o.rpm;
      if (o.speed != null) { st.obdSpeed = o.speed; st.speed = o.speed; st.km += o.speed * dt / 3600; }
      if (o.coolant != null) st.coolant = o.coolant;
      if (o.fuel != null) st.fuel = o.fuel;
      if (o.ambient != null) st.ambient = o.ambient;
      if (o.lph != null) { st.lph = o.lph; st.liters += o.lph * dt / 3600; }
    },
    media(m) { st.media = m; },
    route(r) { route = r || null; prog = null; drawRoute(); if (route && st.lat != null) prog = Nav.progress(route, st.lat, st.lon, null); navUi(); }
  };
  window.__native = { emit(ev, d) { try { handlers[ev] && handlers[ev](d); } catch (e) { console.error(e); } } };

  function splash() {
    const m = MODE[mode()], s = $('splash');
    $('sp-t').textContent = m.n; $('sp-s').textContent = m.s;
    s.classList.remove('go'); void s.offsetWidth; s.classList.add('go');
    st.sweep = 1.6;   // ibreler bir tur atar (motor çalıştırma efekti)
  }

  // ---- harita
  let map = null, line = null, dest = null, lastSet = 0, carX = 0, carY = 0;
  function ensureMap() {
    if (map || !window.L) return;
    map = L.map(mapIn, { zoomControl: false, attributionControl: false, dragging: false, scrollWheelZoom: false, doubleClickZoom: false, touchZoom: false, keyboard: false, boxZoom: false, zoomSnap: .25 })
      .setView([41.0082, 28.9784], 15);
    L.tileLayer(NAV_TILES.url, NAV_TILES.opt).addTo(map);
    drawRoute();
  }
  function drawRoute() {
    if (!map) return;
    if (line) { line.remove(); line = null; } if (dest) { dest.remove(); dest = null; }
    if (!route) return;
    line = L.polyline(route.coords, { color: accent(), weight: 11, opacity: .9 }).addTo(map);
    dest = L.circleMarker([route.to.lat, route.to.lon], { radius: 12, color: '#fff', weight: 3, fillColor: '#ff3d7f', fillOpacity: 1 }).addTo(map);
  }
  function moveMap() {
    if (!map || st.lat == null) return;
    $('mwait').style.display = 'none';
    const sp = Math.max(0, st.speed);
    const z = sp > 100 ? 15 : sp > 60 ? 15.75 : sp > 25 ? 16.5 : 17;
    const now = Date.now();
    if (now - lastSet > 450) { map.setView([st.lat, st.lon], z, { animate: true, duration: .5 }); lastSet = now; }
  }
  function navUi() {
    const on = !!(route && prog) && !TEST;
    $('turn').classList.toggle('on', on);
    $('eta').classList.toggle('on', on);
    if (!on) return;
    $('t-ar').textContent = prog.next.arrow;
    $('t-d').textContent = Nav.fmtDist(prog.toNext);
    $('t-x').textContent = prog.next.text;
    $('e-r').textContent = Nav.fmtDist(prog.remain);
    $('e-t').textContent = Nav.fmtTime(prog.eta);
    $('e-a').textContent = Nav.fmtEta(prog.eta);
  }

  // ---- yerleşim
  let L0 = {};
  function layout() {
    DPR = Math.min(2, window.devicePixelRatio || 1);
    W = window.innerWidth; H = window.innerHeight;
    cv.width = Math.round(W * DPR); cv.height = Math.round(H * DPR);
    document.body.dataset.t = theme.theme; document.body.dataset.m = mode();
    document.body.style.setProperty('--ac', accent());
    $('carp').setAttribute('fill', accent());
    const t = th();
    const r = Math.min(H * .45, W * .19);
    L0 = { kind: t.layout || 'dials', r, lx: Math.max(r * 1.08, W * .2), cy: H * .52 };
    L0.rx = W - L0.lx;
    // araç simgesi: haritanın ortasında, biraz aşağıda (ileriyi daha çok gösterir)
    carX = W / 2; carY = H * (t.layout === 'map' ? .64 : .6);
    const show = theme.map !== false && !TEST;
    mapEl.classList.toggle('off', !show);
    if (show) {
      const D = Math.ceil(2 * Math.hypot(Math.max(carX, W - carX), Math.max(carY, H - carY))) + 8;
      Object.assign(mapIn.style, { width: D + 'px', height: D + 'px', left: (carX - D / 2) + 'px', top: (carY - D / 2) + 'px' });
      Object.assign(car.style, { left: carX + 'px', top: carY + 'px' });
      ensureMap();
      if (map) { map.invalidateSize(false); moveMap(); }
      if (line) line.setStyle({ color: accent() });
    }
    navUi();
  }
  window.addEventListener('resize', layout);

  // ---- çizim yardımcıları
  const rad = d => d * Math.PI / 180;
  const A0 = 135, SW = 270;
  let FONT = 'system-ui, Roboto, sans-serif';
  function font(px, w) { g.font = (w || 600) + ' ' + Math.round(px) + 'px ' + FONT; }
  function txt(s, x, y, px, col, w, al) { font(px, w); g.fillStyle = col; g.textAlign = al || 'center'; g.textBaseline = 'middle'; g.fillText(s, x, y); }
  function hexA(h, a) { const n = parseInt(h.slice(1), 16); return 'rgba(' + (n >> 16 & 255) + ',' + (n >> 8 & 255) + ',' + (n & 255) + ',' + a + ')'; }
  const ang = (f, m) => rad(m ? A0 + SW - SW * f : A0 + SW * f);
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  function rrect(x, y, w, h, r) { g.beginPath(); if (g.roundRect) g.roundRect(x, y, w, h, r); else g.rect(x, y, w, h); }
  function panel(x, y, w, h, r) { rrect(x, y, w, h, r); g.fillStyle = 'rgba(4,6,10,.72)'; g.fill(); g.strokeStyle = 'rgba(255,255,255,.1)'; g.lineWidth = 1.5; g.stroke(); }

  // karbon fiber deseni
  let carbon = null;
  function carbonPat() {
    if (carbon) return carbon;
    const c = document.createElement('canvas'); c.width = c.height = 12; const x = c.getContext('2d');
    x.fillStyle = '#0b0c0e'; x.fillRect(0, 0, 12, 12);
    const gr1 = x.createLinearGradient(0, 0, 6, 6); gr1.addColorStop(0, '#24272c'); gr1.addColorStop(1, '#111316');
    const gr2 = x.createLinearGradient(6, 0, 12, 6); gr2.addColorStop(0, '#15171a'); gr2.addColorStop(1, '#2a2d33');
    x.fillStyle = gr1; x.fillRect(0, 0, 6, 6); x.fillRect(6, 6, 6, 6);
    x.fillStyle = gr2; x.fillRect(6, 0, 6, 6); x.fillRect(0, 6, 6, 6);
    return (carbon = g.createPattern(c, 'repeat'));
  }

  /** Kadran yüzeyi (haritanın üstünde yarı saydam) */
  function face(cx, cy, r) {
    const f = th().face, ac = accent();
    g.save();
    if (f === 'carbon') {
      g.beginPath(); g.arc(cx, cy, r * 1.06, 0, 7); g.globalAlpha = .9; g.fillStyle = carbonPat(); g.fill(); g.globalAlpha = 1;
      const sh = g.createRadialGradient(cx, cy - r * .4, r * .1, cx, cy, r * 1.06); sh.addColorStop(0, 'rgba(255,255,255,.08)'); sh.addColorStop(1, 'rgba(0,0,0,.5)');
      g.fillStyle = sh; g.fill();
      g.setLineDash([r * .03, r * .025]); g.lineWidth = r * .012; g.strokeStyle = hexA(ac, .8);
      g.beginPath(); g.arc(cx, cy, r * 1.03, 0, 7); g.stroke(); g.setLineDash([]);
    } else if (f === 'chrome') {
      const fc = g.createRadialGradient(cx, cy, r * .1, cx, cy, r); fc.addColorStop(0, 'rgba(18,20,26,.9)'); fc.addColorStop(1, 'rgba(4,5,8,.75)');
      g.beginPath(); g.arc(cx, cy, r * 1.02, 0, 7); g.fillStyle = fc; g.fill();
      const cr = g.createLinearGradient(cx - r, cy - r, cx + r, cy + r);
      cr.addColorStop(0, '#f4f6f8'); cr.addColorStop(.3, '#6c727c'); cr.addColorStop(.5, '#e6e9ee'); cr.addColorStop(.72, '#4a4f57'); cr.addColorStop(1, '#c9ced6');
      g.beginPath(); g.arc(cx, cy, r * 1.06, 0, 7); g.lineWidth = r * .07; g.strokeStyle = cr; g.stroke();
    } else if (f === 'lux') {
      const fc = g.createRadialGradient(cx, cy, 0, cx, cy, r * 1.05); fc.addColorStop(0, 'rgba(22,17,10,.85)'); fc.addColorStop(1, 'rgba(6,5,3,.55)');
      g.beginPath(); g.arc(cx, cy, r * 1.05, 0, 7); g.fillStyle = fc; g.fill();
      g.lineWidth = 2; g.strokeStyle = hexA('#d9b46a', .9); g.beginPath(); g.arc(cx, cy, r * 1.05, 0, 7); g.stroke();
      g.lineWidth = 1; g.strokeStyle = hexA('#d9b46a', .45); g.beginPath(); g.arc(cx, cy, r * 1.0, 0, 7); g.stroke();
    } else if (f === 'retro') {
      rrect(cx - r * 1.08, cy - r * 1.02, r * 2.16, r * 2.0, r * .12); g.fillStyle = 'rgba(8,5,0,.82)'; g.fill();
      g.strokeStyle = hexA(ac, .35); g.lineWidth = 2; g.stroke();
      // tarama çizgileri
      g.globalAlpha = .07; g.fillStyle = ac; for (let y = cy - r; y < cy + r * .98; y += 4) g.fillRect(cx - r * 1.05, y, r * 2.1, 1); g.globalAlpha = 1;
    } else if (f === 'hud') {
      g.beginPath(); for (let i = 0; i < 6; i++) { const a = rad(60 * i + 30); g[i ? 'lineTo' : 'moveTo'](cx + Math.cos(a) * r * 1.1, cy + Math.sin(a) * r * 1.1); } g.closePath();
      g.fillStyle = 'rgba(0,14,20,.55)'; g.fill(); g.strokeStyle = hexA(ac, .55); g.lineWidth = 1.5; g.stroke();
      g.setLineDash([2, 6]); g.strokeStyle = hexA(ac, .35); g.beginPath(); g.arc(cx, cy, r * .62, 0, 7); g.stroke(); g.setLineDash([]);
    } else if (f === 'night') {
      const fc = g.createRadialGradient(cx, cy - r * .3, 0, cx, cy, r * 1.08); fc.addColorStop(0, 'rgba(18,30,64,.85)'); fc.addColorStop(1, 'rgba(3,6,16,.5)');
      g.beginPath(); g.arc(cx, cy, r * 1.08, 0, 7); g.fillStyle = fc; g.fill();
      g.shadowColor = ac; g.shadowBlur = r * .2; g.strokeStyle = hexA(ac, .35); g.lineWidth = 2; g.stroke();
    } else { // cam (neon)
      const fc = g.createRadialGradient(cx, cy, r * .2, cx, cy, r * 1.08); fc.addColorStop(0, 'rgba(3,5,10,.86)'); fc.addColorStop(.8, 'rgba(3,5,10,.6)'); fc.addColorStop(1, 'rgba(3,5,10,.25)');
      g.beginPath(); g.arc(cx, cy, r * 1.08, 0, 7); g.fillStyle = fc; g.fill();
      g.strokeStyle = 'rgba(255,255,255,.1)'; g.lineWidth = 1.5; g.beginPath(); g.arc(cx, cy, r * 1.02, 0, 7); g.stroke();
    }
    g.restore();
  }

  /** Ana kadran (hız veya devir) */
  function gauge(cx, cy, r, v, max, col, o) {
    const t = th(), f = clamp(v / max, 0, 1), m = o.mirror;
    g.save(); g.lineCap = 'round';
    // iz
    const aw = t.arc === 'thin' ? r * .035 : t.arc === 'solid' ? r * .1 : r * .085, ar = t.arc === 'thin' ? r * .96 : r * .93;
    if (t.arc === 'seg') {
      const N = 54, gap = SW / N;
      for (let i = 0; i < N; i++) {
        const a1 = A0 + i * gap + gap * .18, a2 = A0 + (i + 1) * gap - gap * .18, fi = (i + .5) / N, lit = m ? fi > 1 - f : fi < f;
        const red = o.red != null && (m ? 1 - fi : fi) * max >= o.red;
        g.beginPath(); g.arc(cx, cy, ar, rad(a1), rad(a2)); g.lineCap = 'butt'; g.lineWidth = r * .1;
        g.strokeStyle = lit ? (red ? '#ff3048' : col) : 'rgba(255,255,255,.07)';
        if (lit) { g.shadowColor = col; g.shadowBlur = r * .06; } else g.shadowBlur = 0;
        g.stroke();
      }
      g.shadowBlur = 0;
    } else {
      g.beginPath(); g.arc(cx, cy, ar, rad(A0), rad(A0 + SW)); g.strokeStyle = 'rgba(255,255,255,.08)'; g.lineWidth = aw; g.stroke();
      if (o.band) { // ECO bölgesi
        const b1 = ang(o.band[0] / max, m), b2 = ang(o.band[1] / max, m);
        g.beginPath(); g.arc(cx, cy, ar - aw * 1.2, Math.min(b1, b2), Math.max(b1, b2)); g.strokeStyle = 'rgba(47,209,137,.6)'; g.lineWidth = r * .022; g.lineCap = 'butt'; g.stroke(); g.lineCap = 'round';
      }
      if (o.red != null) {
        const a1 = ang(o.red / max, m), a2 = ang(1, m);
        g.beginPath(); g.arc(cx, cy, ar + aw * .9, Math.min(a1, a2), Math.max(a1, a2)); g.strokeStyle = 'rgba(255,40,60,.85)'; g.lineWidth = r * .022; g.lineCap = 'butt'; g.stroke(); g.lineCap = 'round';
      }
      if (f > .001) {
        g.beginPath();
        if (m) g.arc(cx, cy, ar, ang(f, true), rad(A0 + SW)); else g.arc(cx, cy, ar, rad(A0), ang(f));
        if (t.arc === 'glow') {
          const gr = g.createLinearGradient(cx - r, cy, cx + r, cy); gr.addColorStop(m ? 1 : 0, hexA(col, .25)); gr.addColorStop(m ? 0 : 1, col);
          g.strokeStyle = gr; g.shadowColor = col; g.shadowBlur = r * (mode() === 'sport' ? .28 : .18);
        } else { g.strokeStyle = col; g.shadowColor = col; g.shadowBlur = t.arc === 'thin' ? r * .08 : r * .05; }
        g.lineWidth = aw; g.stroke(); g.shadowBlur = 0;
      }
    }
    // çentikler ve rakamlar
    const step = o.step, major = o.major, n = Math.round(max / step);
    for (let i = 0; i <= n; i++) {
      const s = i * step, a = ang(s / max, m), big = Math.abs(s / major - Math.round(s / major)) < 1e-6, lit = s <= v + 1e-6;
      const red = o.red != null && s >= o.red - 1e-6;
      if (t.tick !== 'none') {
        if (t.tick === 'fine' && !big) { g.lineWidth = 1; } else g.lineWidth = big ? r * .02 : r * .01;
        const r1 = r * (big ? .76 : .81), r2 = r * .86;
        g.beginPath(); g.moveTo(cx + Math.cos(a) * r1, cy + Math.sin(a) * r1); g.lineTo(cx + Math.cos(a) * r2, cy + Math.sin(a) * r2);
        if (t.tick === 'dash') g.setLineDash([3, 3]);
        g.strokeStyle = red ? '#ff3048' : lit ? 'rgba(255,255,255,.95)' : 'rgba(255,255,255,' + (big ? .45 : .2) + ')';
        g.lineCap = 'butt'; g.stroke(); g.setLineDash([]);
      }
      if (big) {
        const lr = t.tick === 'none' ? r * .74 : r * .65;
        txt(String(o.label ? o.label(s) : s), cx + Math.cos(a) * lr, cy + Math.sin(a) * lr, r * (t.face === 'lux' ? .085 : .095),
          red ? '#ff5a6a' : lit ? (t.face === 'lux' ? '#f3dca6' : '#fff') : '#7d8798', t.mono ? 700 : 600);
      }
    }
    // ibre
    if (t.needle) {
      const a = ang(f, m), nl = t.needle === 'thin' ? .88 : .9;
      const nc = t.needle === 'classic' ? '#ff6a1a' : t.needle === 'thin' ? (t.face === 'lux' ? '#f3dca6' : col) : col;
      const wd = t.needle === 'thin' ? .016 : .032;
      g.shadowColor = nc; g.shadowBlur = r * .12;
      g.beginPath(); g.moveTo(cx + Math.cos(a) * r * nl, cy + Math.sin(a) * r * nl);
      g.lineTo(cx + Math.cos(a + 1.57) * r * wd, cy + Math.sin(a + 1.57) * r * wd);
      g.lineTo(cx - Math.cos(a) * r * .14, cy - Math.sin(a) * r * .14);
      g.lineTo(cx + Math.cos(a - 1.57) * r * wd, cy + Math.sin(a - 1.57) * r * wd);
      g.closePath(); g.fillStyle = nc; g.fill(); g.shadowBlur = 0;
      const hub = g.createRadialGradient(cx - r * .02, cy - r * .02, 0, cx, cy, r * .07);
      hub.addColorStop(0, t.needle === 'classic' ? '#e9edf2' : '#3a4250'); hub.addColorStop(1, '#0d1016');
      g.beginPath(); g.arc(cx, cy, r * .065, 0, 7); g.fillStyle = hub; g.fill(); g.strokeStyle = hexA(nc, .8); g.lineWidth = 1.5; g.stroke();
    }
    g.restore();
  }

  /** Parçalı çubuk gösterge (motor sıcaklığı, depo) */
  function bars(cx, y, w, r, f, label, lo, hi, col, warn) {
    txt(label, cx, y - r * .08, r * .075, warn ? '#ff5a6a' : '#fff', 700);
    const n = 8, gap = w * .03, sw = (w - gap * (n - 1)) / n, x0 = cx - w / 2, h = r * .035;
    for (let i = 0; i < n; i++) {
      const on = f != null && (i + .5) / n <= clamp(f, 0, 1);
      g.fillStyle = on ? (warn ? '#ff3048' : col) : 'rgba(255,255,255,.12)';
      if (on) { g.shadowColor = g.fillStyle; g.shadowBlur = 6; }
      g.fillRect(x0 + i * (sw + gap), y, sw, h); g.shadowBlur = 0;
    }
    txt(lo, x0 - r * .04, y + h / 2, r * .055, '#8592a8', 700);
    txt(hi, x0 + w + r * .04, y + h / 2, r * .055, warn ? '#ff5a6a' : '#8592a8', 700);
  }

  /** Küçük yay göstergesi (motor sıcaklığı, depo) */
  function mini(cx, cy, r, a1, a2, f, col, lo, hi, icon, warn) {
    g.save(); g.lineCap = 'round';
    g.beginPath(); g.arc(cx, cy, r, rad(Math.min(a1, a2)), rad(Math.max(a1, a2))); g.strokeStyle = 'rgba(255,255,255,.12)'; g.lineWidth = r * .07; g.stroke();
    if (f != null) {
      const e = a1 + (a2 - a1) * clamp(f, 0, 1);
      g.beginPath(); g.arc(cx, cy, r, rad(Math.min(a1, e)), rad(Math.max(a1, e))); g.strokeStyle = warn ? '#ff3048' : col; g.shadowColor = g.strokeStyle; g.shadowBlur = 8; g.stroke(); g.shadowBlur = 0;
    }
    const p = (a, rr) => [cx + Math.cos(rad(a)) * rr, cy + Math.sin(rad(a)) * rr];
    let q = p(a1, r * 1.16); txt(lo, q[0], q[1], r * .13, '#8592a8', 700);
    q = p(a2, r * 1.16); txt(hi, q[0], q[1], r * .13, warn ? '#ff5a6a' : '#8592a8', 700);
    q = p((a1 + a2) / 2, r * .8); txt(icon, q[0], q[1], r * .15, warn ? '#ff5a6a' : '#cfd8e8', 600);
    g.restore();
  }

  function clock() { const d = new Date(); return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); }
  function cut(s, px, maxW, w) { font(px, w || 600); if (g.measureText(s).width <= maxW) return s; while (s.length > 1 && g.measureText(s + '…').width > maxW) s = s.slice(0, -1); return s + '…'; }
  function mediaLine(x, y, maxW, px, al) {
    const m = st.media;
    if (!theme.media || !m || !m.title) return;
    txt((m.playing ? '♪ ' : '❚❚ ') + cut(m.title + (m.artist ? ' — ' + m.artist : ''), px, maxW), x, y, px, '#d6deea', 600, al);
  }
  const overLimit = () => theme.limitOn && st.speed > theme.limit;
  const noSpeed = () => st.speed < 0 && !st.demoOn && st.sweep <= 0;
  const YON = ['K', 'KD', 'D', 'GD', 'G', 'GB', 'B', 'KB'];
  const num = (v, d) => v.toFixed(d).replace('.', ',');

  // ---- yakıt hesapları
  function consumption() {     // {v, unit} anlık tüketim
    if (st.lph == null) return null;
    if (st.shown > 8) return { v: clamp(st.lph / st.shown * 100, 0, 40), u: 'L/100 km' };
    return { v: st.lph, u: 'L/sa' };
  }
  function avgL100() { return st.km > 2 && st.liters > 0 ? st.liters / st.km * 100 : null; }
  function range() { if (st.fuel == null) return null; return st.fuel / 100 * TANK_L / (avgL100() || 7.8) * 100; }

  /** Devir: OBD varsa gerçek, yoksa hızdan tahmin (7 ileri çift kavrama şanzıman varsayımı) */
  const KMH_PER_1000 = [7.5, 13, 20, 28, 36, 44, 52];
  let gear = 1;
  function estRpm(v, acc) {
    if (v < 3) { gear = 1; return 850; }
    const sp = mode() === 'sport', eco = mode() === 'eco';
    const up = acc > .4 || sp ? (sp ? 4200 : 3000) : (eco ? 1800 : 2100), down = sp ? 2400 : eco ? 1150 : 1300;
    let r = v / KMH_PER_1000[gear - 1] * 1000;
    while (r > up && gear < 7) { gear++; r = v / KMH_PER_1000[gear - 1] * 1000; }
    while (r < down && gear > 1) { gear--; r = v / KMH_PER_1000[gear - 1] * 1000; }
    return Math.max(900, r + Math.max(0, acc) * 400);
  }

  // ---- sol: hız kadranı
  function speedDial(cx, cy, r, col) {
    const t = th(), lim = overLimit(), blink = lim && Math.floor(Date.now() / 400) % 2;
    face(cx, cy, r);
    const max = mode() === 'sport' || theme.theme === 'spor' ? 240 : 220;
    gauge(cx, cy, r, st.vShown, max, blink ? '#ff3030' : col, { step: 10, major: 20 });
    const nd = !!t.needle;
    const big = noSpeed() ? '--' : String(Math.round(st.vShown));
    txt(big, cx, cy + (nd ? r * .3 : -r * .06), r * (nd ? .28 : .44), blink ? '#ff3030' : '#fff', mode() === 'sport' ? 800 : t.font);
    txt('km/h', cx, cy + (nd ? r * .48 : r * .24), r * .09, '#8592a8', 600);
    // sürüş modu rozeti
    const m = MODE[mode()], bw = r * .52, by = cy + (nd ? r * .6 : r * .42);
    rrect(cx - bw / 2, by - r * .07, bw, r * .14, r * .07); g.fillStyle = hexA(accent(), .2); g.fill(); g.strokeStyle = accent(); g.lineWidth = 1.5; g.stroke();
    txt((mode() === 'eco' ? '🍃 ' : mode() === 'sport' ? '⚡ ' : '') + m.n, cx, by + 1, r * .085, '#fff', 800);
    // alt boşluk: mod bilgisi
    const y2 = cy + r * .84;
    if (mode() === 'eco') {
      const c = consumption(), ref = 8, f = c ? clamp(1 - c.v / (ref * 2), 0, 1) : null;
      const w = r * .7; g.fillStyle = 'rgba(255,255,255,.1)'; g.fillRect(cx - w / 2, y2 - r * .1, w, r * .03);
      if (f != null) { g.fillStyle = f > .5 ? '#2fd189' : f > .3 ? '#ffb020' : '#ff5a36'; g.fillRect(cx - w / 2, y2 - r * .1, w * f, r * .03); }
      txt('verimlilik', cx, y2 + r * .02, r * .07, '#8592a8', 600);
    } else if (mode() === 'sport') {
      const G = st.accel / 9.81;
      txt((G >= 0 ? '+' : '') + num(G, 2) + ' G', cx, y2 - r * .06, r * .1, Math.abs(G) > .3 ? accent() : '#fff', 800);
      txt('ivme', cx, y2 + r * .05, r * .07, '#8592a8', 600);
    } else {
      const rg = range();
      txt(rg != null ? 'Menzil ' + Math.round(rg) + ' km' : 'Yolculuk ' + num(st.trip, 1) + ' km', cx, y2 - r * .03, r * .085, '#cfd8e8', 600);
    }
    if (noSpeed()) txt('GPS bekleniyor', cx, cy - r * .42, r * .075, '#ffb020', 600);
    if (lim) txt('HIZ SINIRI ' + theme.limit, cx, cy - r * .42, r * .08, '#ff3030', 800);
  }

  // ---- sağ: devir + sıcaklık + depo + tüketim
  function rpmDial(cx, cy, r, col) {
    const t = th(), k = st.rShown / 1000, real = obdFresh() && st.obdRpm != null;
    const shift = mode() === 'sport' && st.rShown > 5500 && Math.floor(Date.now() / 120) % 2;
    face(cx, cy, r);
    if (shift) { g.save(); g.beginPath(); g.arc(cx, cy, r * 1.1, 0, 7); g.strokeStyle = '#ff2030'; g.lineWidth = r * .04; g.shadowColor = '#ff2030'; g.shadowBlur = r * .3; g.stroke(); g.restore(); }
    gauge(cx, cy, r, k, 7, k >= 6 ? '#ff3048' : col, { mirror: true, step: .5, major: 1, red: 6, band: mode() === 'eco' ? [1, 2.5] : null });
    const nd = !!t.needle;
    // ibreli temalarda rakam göbeğin üstünde, diğerlerinde ortada
    txt(nd ? num(k, 1) : String(Math.round(st.rShown / 50) * 50), cx, cy - r * (nd ? .36 : .2), r * (nd ? .19 : .26), '#fff', mode() === 'sport' ? 800 : t.font);
    txt(nd ? '×1000 rpm' : 'rpm' + (real ? '' : ' · tahmini'), cx, cy - r * (nd ? .22 : .04), r * .065, '#8592a8', 600);
    // motor sıcaklığı (sol) ve depo (sağ): parçalı çubuklar
    const demo = st.demoOn || PREVIEW && !real;
    const cool = st.coolant != null ? st.coolant : demo ? 89 : null;
    const fuel = st.fuel != null ? st.fuel : demo ? 64 : null;
    bars(cx - r * .28, cy + r * .3, r * .3, r, cool == null ? null : (cool - 50) / 80, '🌡 ' + (cool == null ? '--' : Math.round(cool) + '°C'), 'C', 'H', col, cool != null && cool > 110);
    bars(cx + r * .28, cy + r * .3, r * .3, r, fuel == null ? null : fuel / 100, '⛽ ' + (fuel == null ? '%--' : '%' + Math.round(fuel)), 'E', 'F', col, fuel != null && fuel < 12);
    // anlık tüketim (alt boşluk)
    let c = consumption();
    if (!c && demo) c = { v: 3 + st.rShown / 900, u: 'L/100 km' };
    txt(c ? num(c.v, 1) + ' ' + c.u : (real ? '-- L/100 km' : 'OBD ile yakıt bilgisi'), cx, cy + r * .78, r * .085, c ? '#fff' : '#8592a8', 700);
    const avg = avgL100();
    txt(avg ? 'ort. ' + num(avg, 1) + ' L/100 km' : 'anlık tüketim', cx, cy + r * .89, r * .062, '#8592a8', 600);
  }

  function topInfo() {
    const mx = W / 2;
    txt(clock(), mx, H * .05, H * .055, '#eaf2ff', 600);
    const extra = st.ambient != null ? '  ·  ' + Math.round(st.ambient) + '°C dışarı' : '';
    txt(YON[Math.round(st.heading / 45) % 8] + extra, mx, H * .105, H * .03, '#8592a8', 600);
    if (!(route && prog)) mediaLine(mx, H * .955, W * .3, H * .032);
  }

  function drawDials() {
    const { r, lx, rx, cy } = L0, col = accent();
    speedDial(lx, cy, r, col);
    rpmDial(rx, cy, r, col);
    topInfo();
  }

  // ---- PİST teması: yarış tipi vites ışıkları ve dijital paneller
  function drawPist() {
    const col = accent(), k = st.rShown;
    // vites ışıkları
    const n = 16, lw = W * .5, x0 = W / 2 - lw / 2, ly = H * .06, cr = Math.min(lw / n / 2.6, H * .022);
    for (let i = 0; i < n; i++) {
      const th2 = 1500 + i * 300, on = k >= th2, c = i < 7 ? '#2fd189' : i < 12 ? '#ffb020' : '#ff3048';
      const flash = k > 6200 && Math.floor(Date.now() / 90) % 2;
      g.beginPath(); g.arc(x0 + (i + .5) * lw / n, ly, cr, 0, 7);
      g.fillStyle = flash ? '#3a7bff' : on ? c : 'rgba(255,255,255,.08)'; if (on) { g.shadowColor = g.fillStyle; g.shadowBlur = 14; } g.fill(); g.shadowBlur = 0;
    }
    // devir çubuğu
    const bx = W * .18, bw = W * .64, by = H * .11, bh = H * .03, f = clamp(k / 7000, 0, 1);
    rrect(bx, by, bw, bh, bh / 2); g.fillStyle = 'rgba(0,0,0,.65)'; g.fill();
    const gr = g.createLinearGradient(bx, 0, bx + bw, 0); gr.addColorStop(0, hexA(col, .4)); gr.addColorStop(.8, col); gr.addColorStop(.86, '#ff3048'); gr.addColorStop(1, '#ff3048');
    rrect(bx, by, Math.max(bh, bw * f), bh, bh / 2); g.fillStyle = gr; g.fill();
    for (let i = 1; i < 7; i++) txt(String(i), bx + bw * i / 7, by + bh * 1.9, H * .026, '#8592a8', 700);
    // sol panel: hız
    const pw = W * .25, ph = H * .62, py = H * .24;
    panel(W * .03, py, pw, ph, H * .04);
    txt(noSpeed() ? '--' : String(Math.round(st.vShown)), W * .03 + pw / 2, py + ph * .42, ph * .46, overLimit() ? '#ff3030' : '#fff', 800);
    txt('km/h', W * .03 + pw / 2, py + ph * .72, ph * .07, '#8592a8', 700);
    txt(MODE[mode()].n, W * .03 + pw / 2, py + ph * .88, ph * .08, col, 900);
    // sağ panel: devir, sıcaklık, depo, tüketim
    const qx = W * .72;
    panel(qx, py, pw, ph, H * .04);
    txt(String(Math.round(k / 50) * 50), qx + pw / 2, py + ph * .17, ph * .17, '#fff', 800);
    txt('rpm' + (obdFresh() && st.obdRpm != null ? '' : ' · tahmini'), qx + pw / 2, py + ph * .3, ph * .055, '#8592a8', 700);
    const demo = st.demoOn || PREVIEW;
    const rows = [
      ['🌡 Motor', st.coolant != null ? st.coolant : demo ? 89 : null, v => Math.round(v) + '°C', v => (v - 50) / 80, v => v > 110],
      ['⛽ Depo', st.fuel != null ? st.fuel : demo ? 64 : null, v => '%' + Math.round(v), v => v / 100, v => v < 12],
      ['💧 Tüketim', consumption() ? consumption().v : demo ? 3 + k / 900 : null, v => num(v, 1) + ' L', v => v / 20, v => v > 15]
    ];
    rows.forEach((rw, i) => {
      const y = py + ph * (.44 + i * .18), x1 = qx + pw * .08, w = pw * .84;
      txt(rw[0], x1, y, ph * .055, '#cfd8e8', 600, 'left');
      txt(rw[1] == null ? '--' : rw[2](rw[1]), x1 + w, y, ph * .06, '#fff', 800, 'right');
      g.fillStyle = 'rgba(255,255,255,.1)'; g.fillRect(x1, y + ph * .05, w, ph * .02);
      if (rw[1] != null) { g.fillStyle = rw[4](rw[1]) ? '#ff3048' : col; g.fillRect(x1, y + ph * .05, w * clamp(rw[3](rw[1]), 0, 1), ph * .02); }
    });
    txt(clock(), W / 2, H * .92, H * .05, '#eaf2ff', 700);
    if (!(route && prog)) mediaLine(W / 2, H * .97, W * .3, H * .028);
  }

  // ---- MİNİMAL
  function drawMinimal() {
    const col = accent(), lim = overLimit();
    const pw = W * .27, ph = H * .74, py = H * .14;
    panel(W * .03, py, pw, ph, H * .05);
    const x = W * .03 + pw / 2;
    txt(noSpeed() ? '--' : String(Math.round(st.vShown)), x, py + ph * .4, ph * .45, lim && Math.floor(Date.now() / 400) % 2 ? '#ff3030' : '#fff', 200);
    txt('km/h · ' + MODE[mode()].n, x, py + ph * .7, ph * .06, col, 700);
    const bw = pw * .8, bx = x - bw / 2;
    g.fillStyle = 'rgba(255,255,255,.1)'; g.fillRect(bx, py + ph * .8, bw, 4);
    g.fillStyle = col; g.fillRect(bx, py + ph * .8, bw * clamp(st.vShown / 200, 0, 1), 4);
    g.fillStyle = 'rgba(255,255,255,.1)'; g.fillRect(bx, py + ph * .86, bw, 3);
    g.fillStyle = st.rShown > 6000 ? '#ff3048' : '#cfd8e8'; g.fillRect(bx, py + ph * .86, bw * clamp(st.rShown / 7000, 0, 1), 3);
    txt(Math.round(st.rShown / 50) * 50 + ' rpm', bx + bw, py + ph * .92, ph * .045, '#8592a8', 600, 'right');
    const qx = W * .7;
    panel(qx, py, pw, ph, H * .05);
    const demo = st.demoOn || PREVIEW, c = consumption();
    const items = [['Motor', st.coolant != null ? Math.round(st.coolant) + '°C' : demo ? '89°C' : '--'], ['Depo', st.fuel != null ? '%' + Math.round(st.fuel) : demo ? '%64' : '--'],
      ['Tüketim', c ? num(c.v, 1) + ' ' + c.u : demo ? '6,2 L/100 km' : '--'], ['Menzil', range() != null ? Math.round(range()) + ' km' : demo ? '412 km' : '--']];
    items.forEach((it, i) => { const y = py + ph * (.14 + i * .22); txt(it[0], qx + pw * .1, y, ph * .05, '#8592a8', 600, 'left'); txt(it[1], qx + pw * .1, y + ph * .08, ph * .085, '#fff', 300, 'left'); });
    topInfo();
  }

  // ---- HARİTA (tam ekran, köşelerde küçük göstergeler)
  function drawMapOverlay() {
    const col = accent(), lim = overLimit(), r = H * .16, cx = r * 1.3, cy = H - r * 1.3;
    const bub = (x, val, unit, f, c) => {
      g.beginPath(); g.arc(x, cy, r, 0, 7); g.fillStyle = 'rgba(5,7,12,.88)'; g.fill();
      g.beginPath(); g.arc(x, cy, r, rad(A0), rad(A0 + SW)); g.strokeStyle = 'rgba(255,255,255,.1)'; g.lineWidth = r * .1; g.lineCap = 'round'; g.stroke();
      g.beginPath(); g.arc(x, cy, r, rad(A0), rad(A0 + SW * clamp(f, 0, 1))); g.strokeStyle = c; g.stroke();
      txt(val, x, cy - r * .06, r * .62, '#fff', 700); txt(unit, x, cy + r * .5, r * .18, '#8592a8', 600);
    };
    bub(cx, noSpeed() ? '--' : String(Math.round(st.vShown)), 'km/h', st.vShown / 220, lim ? '#ff3030' : col);
    bub(W - cx, num(st.rShown / 1000, 1), '×1000 rpm', st.rShown / 7000, st.rShown > 6000 ? '#ff3048' : col);
    const demo = st.demoOn || PREVIEW;
    const chips = [st.coolant != null ? '🌡 ' + Math.round(st.coolant) + '°C' : demo ? '🌡 89°C' : null, st.fuel != null ? '⛽ %' + Math.round(st.fuel) : demo ? '⛽ %64' : null, MODE[mode()].n];
    chips.filter(Boolean).forEach((c, i) => { const x = W - H * .04, y = H * (.06 + i * .075); txt(c, x, y, H * .04, i === 2 ? col : '#fff', 700, 'right'); });
    txt(clock(), H * .04, H * .07, H * .065, '#fff', 600, 'left');
  }

  function drawTest(t) {
    g.fillStyle = '#000'; g.fillRect(0, 0, W, H);
    const c = 'hsl(' + (t / 20 % 360) + ',100%,55%)';
    g.strokeStyle = c; g.lineWidth = 8; g.strokeRect(4, 4, W - 8, H - 8);
    txt('KOÇAK DRIVE — GÖSTERGE TESTİ', W / 2, H * .38, H * .1, c, 800);
    txt(W + ' × ' + H + ' piksel · ' + clock(), W / 2, H * .55, H * .07, '#fff', 500);
    txt('Bu yazıyı görüyorsanız göstergeye çizebiliyoruz. Ana ekrandan “Temayı burada aç”a basın.', W / 2, H * .7, H * .045, '#8592a8', 500);
  }

  // ---- döngü
  let last = performance.now();
  function frame(t) {
    const dt = Math.min(.1, (t - last) / 1000); last = t;
    if ((PREVIEW || TEST) && (!st.lastDrive || Date.now() - st.lastDrive > 5000) && st.speed < 1) {
      // önizlemede GPS yoksa tanıtım amaçlı hız salınımı
      st.demo = (st.demo || 0) + dt; st.demoOn = true;
      const v = 70 + 55 * Math.sin(st.demo * .45), a = 55 * .45 * Math.cos(st.demo * .45) / 3.6;
      st.shown = v; st.heading = (st.demo * 12) % 360; st.rpm = estRpm(v, a / 9.81 * 3);
    } else {
      st.demoOn = false;
      const k = mode() === 'sport' ? 6 : mode() === 'eco' ? 2.5 : 4;
      st.shown += (Math.max(0, st.speed) - st.shown) * Math.min(1, dt * k);
      st.rpm = obdFresh() && st.obdRpm != null ? st.obdRpm : (st.speed < 0 ? 0 : estRpm(st.shown, st.accel));
    }
    st.rpmShown += (st.rpm - st.rpmShown) * Math.min(1, dt * 5);
    // ibre süpürme efekti (mod/tema değişimi ve açılış)
    st.vShown = st.shown; st.rShown = st.rpmShown;
    if (st.sweep > 0) {
      const p = 1 - st.sweep / 1.6, s = Math.sin(clamp(p, 0, 1) * Math.PI);
      st.vShown = st.shown + (220 - st.shown) * s; st.rShown = st.rpmShown + (7000 - st.rpmShown) * s;
      st.sweep -= dt;
    }
    // harita dönüşü: en kısa yoldan yumuşak
    const want = theme.up !== false ? st.heading : 0;
    const dd = ((want - st.mapRot + 540) % 360) - 180;
    st.mapRot = (st.mapRot + dd * Math.min(1, dt * 3) + 360) % 360;
    mapIn.style.transform = 'rotate(' + (-st.mapRot) + 'deg)';
    car.style.transform = 'rotate(' + (st.heading - st.mapRot) + 'deg)';

    FONT = th().mono ? '"Courier New", ui-monospace, monospace' : 'system-ui, Roboto, sans-serif';
    g.setTransform(DPR, 0, 0, DPR, 0, 0);
    g.clearRect(0, 0, W, H);
    if (TEST) drawTest(t);
    else if (L0.kind === 'map') drawMapOverlay();
    else if (L0.kind === 'minimal') drawMinimal();
    else if (L0.kind === 'pist') drawPist();
    else drawDials();
    requestAnimationFrame(frame);
  }
  layout();
  st.sweep = 1.6;   // açılışta ibreler bir tur atar
  requestAnimationFrame(frame);
})();
