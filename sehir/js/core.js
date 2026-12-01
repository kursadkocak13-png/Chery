/* Liman Şehri – çekirdek: sabitler, yardımcılar, çarpışma ızgarası, yol ağı */
(function () {
  'use strict';

  const G = (window.G = {});

  // ---------- Şehir ölçüleri ----------
  G.N = 9;              // her kenarda blok sayısı
  G.CELL = 84;          // iki yol ekseni arası
  G.ROAD = 16;          // yol genişliği (iki şerit + kenar)
  G.LANE = 3.6;         // şerit ekseni ile yol ekseni arası
  G.WALK = 4;           // kaldırım genişliği
  G.SIZE = G.N * G.CELL;
  G.OFF = -G.SIZE / 2;  // şehir merkezi orijinde

  // ---------- Yardımcılar ----------
  G.clamp = (v, a, b) => (v < a ? a : v > b ? b : v);
  G.lerp = (a, b, t) => a + (b - a) * t;
  G.wrap = a => { while (a > Math.PI) a -= 2 * Math.PI; while (a < -Math.PI) a += 2 * Math.PI; return a; };
  G.damp = (a, b, k, dt) => a + (b - a) * (1 - Math.exp(-k * dt));
  G.dist2 = (ax, az, bx, bz) => (ax - bx) * (ax - bx) + (az - bz) * (az - bz);
  G.rng = seed => () => {
    seed |= 0; seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  G.rand = Math.random;
  G.pick = (arr, r = Math.random) => arr[Math.floor(r() * arr.length)];
  G.fmtMoney = n => '$' + Math.round(n).toLocaleString('tr-TR');

  // Yol ekseni dünya koordinatı (k = 0..N)
  G.axis = k => G.OFF + k * G.CELL;
  // Bir noktanın en yakın yol ekseni indeksi
  G.nearAxis = v => G.clamp(Math.round((v - G.OFF) / G.CELL), 0, G.N);
  G.onRoad = (x, z) => {
    const ax = Math.abs(x - G.axis(G.nearAxis(x)));
    const az = Math.abs(z - G.axis(G.nearAxis(z)));
    return (ax < G.ROAD / 2 || az < G.ROAD / 2) && Math.abs(x) < G.SIZE / 2 + 8 && Math.abs(z) < G.SIZE / 2 + 8;
  };

  // ---------- Çarpışma: binalar ve sabit engeller (eksen hizalı kutular) ----------
  const GRID = 24;
  const cells = new Map();
  G.colliders = [];
  const ckey = (i, j) => i * 10007 + j;
  G.addCollider = (minX, minZ, maxX, maxZ, h = 10, tag = '') => {
    const c = { minX, minZ, maxX, maxZ, h, tag };
    const id = G.colliders.push(c) - 1;
    for (let i = Math.floor(minX / GRID); i <= Math.floor(maxX / GRID); i++) {
      for (let j = Math.floor(minZ / GRID); j <= Math.floor(maxZ / GRID); j++) {
        const k = ckey(i, j);
        if (!cells.has(k)) cells.set(k, []);
        cells.get(k).push(id);
      }
    }
    return c;
  };
  const seen = new Set();
  G.nearColliders = (x, z, r, out) => {
    out.length = 0;
    seen.clear();
    for (let i = Math.floor((x - r) / GRID); i <= Math.floor((x + r) / GRID); i++) {
      for (let j = Math.floor((z - r) / GRID); j <= Math.floor((z + r) / GRID); j++) {
        const l = cells.get(ckey(i, j));
        if (!l) continue;
        for (const id of l) if (!seen.has(id)) { seen.add(id); out.push(G.colliders[id]); }
      }
    }
    return out;
  };

  /** Dairesel cismi kutulardan dışarı iter. Dönüş: en büyük itme {nx, nz, depth} veya null */
  const tmp = [];
  const hit = { nx: 0, nz: 0, depth: 0 };
  G.pushOut = (p, r) => {
    G.nearColliders(p.x, p.z, r + 1, tmp);
    let best = null;
    for (const c of tmp) {
      const cx = G.clamp(p.x, c.minX, c.maxX);
      const cz = G.clamp(p.z, c.minZ, c.maxZ);
      let dx = p.x - cx, dz = p.z - cz;
      let d2 = dx * dx + dz * dz;
      if (d2 >= r * r) continue;
      let d = Math.sqrt(d2);
      if (d < 1e-4) {
        // merkez kutunun içinde: en kısa kenardan çıkar
        const l = p.x - c.minX, rr = c.maxX - p.x, t = p.z - c.minZ, b = c.maxZ - p.z;
        const m = Math.min(l, rr, t, b);
        if (m === l) { dx = -1; dz = 0; d = -l; } else if (m === rr) { dx = 1; dz = 0; d = -rr; }
        else if (m === t) { dx = 0; dz = -1; d = -t; } else { dx = 0; dz = 1; d = -b; }
        const depth = r - d;
        p.x += dx * depth; p.z += dz * depth;
        if (!best || depth > best.depth) { hit.nx = dx; hit.nz = dz; hit.depth = depth; best = hit; }
        continue;
      }
      const nx = dx / d, nz = dz / d, depth = r - d;
      p.x += nx * depth; p.z += nz * depth;
      if (!best || depth > best.depth) { hit.nx = nx; hit.nz = nz; hit.depth = depth; best = hit; }
    }
    return best;
  };

  /** İki nokta arasında bina var mı (kamera ve polis görüşü için). Varsa ilk kesişme oranı (0..1), yoksa 1. */
  G.rayFrac = (ax, az, bx, bz, minH = 0) => {
    const dx = bx - ax, dz = bz - az;
    const len = Math.hypot(dx, dz);
    G.nearColliders((ax + bx) / 2, (az + bz) / 2, len / 2 + 1, tmp);
    let best = 1;
    for (const c of tmp) {
      if (c.h < minH) continue;
      let t0 = 0, t1 = 1;
      const slab = (o, d, mn, mx) => {
        if (Math.abs(d) < 1e-9) return o >= mn && o <= mx;
        let a = (mn - o) / d, b = (mx - o) / d;
        if (a > b) { const s = a; a = b; b = s; }
        t0 = Math.max(t0, a); t1 = Math.min(t1, b);
        return t0 <= t1;
      };
      if (slab(ax, dx, c.minX, c.maxX) && slab(az, dz, c.minZ, c.maxZ) && t0 < best) best = t0;
    }
    return best;
  };

  // ---------- Yol ağı: kavşaklar (i, j), i,j ∈ 0..N ----------
  G.node = (i, j) => ({ x: G.axis(i), z: G.axis(j) });
  G.neighbors = (i, j) => {
    const out = [];
    if (i > 0) out.push([i - 1, j]);
    if (i < G.N) out.push([i + 1, j]);
    if (j > 0) out.push([i, j - 1]);
    if (j < G.N) out.push([i, j + 1]);
    return out;
  };
  G.nearestNode = (x, z) => [G.nearAxis(x), G.nearAxis(z)];

  /** Izgara üzerinde kavşaktan kavşağa en kısa yol (Manhattan; binalar yol üstünde olmadığından basit) */
  G.route = (fromX, fromZ, toX, toZ) => {
    let [i, j] = G.nearestNode(fromX, fromZ);
    const [ti, tj] = G.nearestNode(toX, toZ);
    const path = [[i, j]];
    // önce uzun ekseni kat et: daha doğal görünür
    const xFirst = Math.abs(ti - i) >= Math.abs(tj - j);
    const stepX = () => { while (i !== ti) { i += Math.sign(ti - i); path.push([i, j]); } };
    const stepZ = () => { while (j !== tj) { j += Math.sign(tj - j); path.push([i, j]); } };
    if (xFirst) { stepX(); stepZ(); } else { stepZ(); stepX(); }
    return path;
  };

  /** Rastgele bir yol noktası: şerit ortası, yön ile */
  G.randomLanePoint = (r = Math.random) => {
    const horiz = r() < 0.5;
    const k = Math.floor(r() * (G.N + 1));
    const seg = Math.floor(r() * G.N);
    const t = 0.25 + r() * 0.5;
    const dir = r() < 0.5 ? 1 : -1;
    if (horiz) {
      // x boyunca giden yol (z sabit)
      const i0 = dir > 0 ? seg : seg + 1, i1 = i0 + dir;
      return { from: [i0, k], to: [i1, k] , t };
    }
    const j0 = dir > 0 ? seg : seg + 1, j1 = j0 + dir;
    return { from: [k, j0], to: [k, j1], t };
  };

  /** Segment (kavşak a → b) üzerinde sağ şeridin dünya noktası; t: 0..1 */
  G.lanePos = (a, b, t, out = {}) => {
    const A = G.node(a[0], a[1]), B = G.node(b[0], b[1]);
    const dx = Math.sign(B.x - A.x), dz = Math.sign(B.z - A.z);
    // sağ = ileri yönün saat yönünde 90°: (dx, dz) → (-dz, dx) (y yukarı, sağ el kuralı)
    const rx = -dz, rz = dx;
    out.x = A.x + (B.x - A.x) * t + rx * G.LANE;
    out.z = A.z + (B.z - A.z) * t + rz * G.LANE;
    out.heading = Math.atan2(dx, dz);
    return out;
  };

  // ---------- Kalıcı kayıt ----------
  G.save = {
    get(k, d) { try { const v = localStorage.getItem('ls.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
    set(k, v) { try { localStorage.setItem('ls.' + k, JSON.stringify(v)); } catch (e) { /* yok say */ } },
  };

  G.isTouch = (window.matchMedia && matchMedia('(pointer: coarse)').matches) || 'ontouchstart' in window;
  G.isAndroidApp = typeof window.AndroidGame !== 'undefined';
})();
