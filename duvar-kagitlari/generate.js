/* Duvar kağıdı üretici – 3 tasarım × 6 renk.
 * Çalıştırma: node duvar-kagitlari/generate.js   (Playwright + Chromium gerekir)
 * Çıktı: duvar-kagitlari/jpg/<tasarım>-<renk>.jpg  (1440×3200, 20:9 telefonlar)
 * Rastgelelik tohumludur: her çalıştırmada aynı görseller üretilir. */
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const W = 1440, H = 3200;
const COLORS = {
  okyanus: '#35b8ff', kirmizi: '#ff4d5e', zumrut: '#3ddc97',
  amber: '#ffb020', ametist: '#a78bfa', buz: '#dfe7f5',
};

// Tarayıcıda çalışan çizim kodu
function draw(design, accent, W, H) {
  const c = document.createElement('canvas');
  c.width = W; c.height = H;
  const g = c.getContext('2d');

  let seed = 1234567;
  const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff; };
  const hex = (a) => { const n = parseInt(accent.slice(1), 16); return `rgba(${n >> 16},${(n >> 8) & 255},${n & 255},${a})`; };

  function background(cx, cy) {
    const bg = g.createRadialGradient(cx, cy, 0, cx, cy, H * 0.8);
    bg.addColorStop(0, '#111a2b');
    bg.addColorStop(0.45, '#080c15');
    bg.addColorStop(1, '#020305');
    g.fillStyle = bg;
    g.fillRect(0, 0, W, H);
    const glow = g.createRadialGradient(cx, cy, 0, cx, cy, W * 0.9);
    glow.addColorStop(0, hex(0.16));
    glow.addColorStop(1, hex(0));
    g.fillStyle = glow;
    g.fillRect(0, 0, W, H);
  }

  // Gradyan bantlaşmasını önlemek için ince gren
  function grain() {
    const img = g.getImageData(0, 0, W, H);
    const d = img.data;
    for (let i = 0; i < d.length; i += 4) {
      const n = (rnd() - 0.5) * 6;
      d[i] += n; d[i + 1] += n; d[i + 2] += n;
    }
    g.putImageData(img, 0, 0);
  }

  if (design === 'kadran') {
    const cx = W / 2, cy = H * 0.56, R = W * 0.4;
    background(cx, cy);
    const a0 = Math.PI * 0.75, a1 = Math.PI * 2.25;
    // Nokta ızgarası
    g.fillStyle = 'rgba(255,255,255,0.045)';
    for (let y = 40; y < H; y += 56) for (let x = 40; x < W; x += 56) { g.beginPath(); g.arc(x, y, 2.2, 0, 7); g.fill(); }
    // Dış halkalar
    g.lineCap = 'round';
    g.strokeStyle = 'rgba(255,255,255,0.06)';
    g.lineWidth = 38;
    g.beginPath(); g.arc(cx, cy, R, a0, a1); g.stroke();
    g.lineWidth = 3;
    g.strokeStyle = 'rgba(255,255,255,0.08)';
    g.beginPath(); g.arc(cx, cy, R + 70, a0, a1); g.stroke();
    g.beginPath(); g.arc(cx, cy, R * 0.62, 0, Math.PI * 2); g.stroke();
    // Değer yayı (parlayan)
    const v = 0.66, av = a0 + (a1 - a0) * v;
    const arcGrad = g.createLinearGradient(cx - R, cy + R, cx + R, cy - R);
    arcGrad.addColorStop(0, hex(0.15));
    arcGrad.addColorStop(1, hex(1));
    g.save();
    g.shadowColor = accent; g.shadowBlur = 80;
    g.strokeStyle = arcGrad; g.lineWidth = 38;
    g.beginPath(); g.arc(cx, cy, R, a0, av); g.stroke();
    g.restore();
    // Çentikler
    for (let i = 0; i <= 80; i++) {
      const a = a0 + (a1 - a0) * i / 80;
      const major = i % 10 === 0, mid = i % 5 === 0;
      const r1 = R - 50, r2 = r1 - (major ? 56 : mid ? 34 : 20);
      g.strokeStyle = (a <= av) ? hex(major ? 1 : 0.8) : `rgba(255,255,255,${major ? 0.5 : 0.22})`;
      g.lineWidth = major ? 8 : mid ? 5 : 3;
      g.beginPath();
      g.moveTo(cx + Math.cos(a) * r1, cy + Math.sin(a) * r1);
      g.lineTo(cx + Math.cos(a) * r2, cy + Math.sin(a) * r2);
      g.stroke();
    }
    // İbre
    g.save();
    g.translate(cx, cy); g.rotate(av);
    g.shadowColor = '#ff6a3d'; g.shadowBlur = 40;
    const ng = g.createLinearGradient(0, 0, R - 66, 0);
    ng.addColorStop(0, 'rgba(255,106,61,0)'); ng.addColorStop(1, '#ff6a3d');
    g.fillStyle = ng;
    g.beginPath(); g.moveTo(R * 0.3, -8); g.lineTo(R - 66, -3); g.lineTo(R - 66, 3); g.lineTo(R * 0.3, 8); g.closePath(); g.fill();
    g.restore();
    // Göbek
    const hub = g.createRadialGradient(cx, cy, 0, cx, cy, R * 0.3);
    hub.addColorStop(0, '#1a2436'); hub.addColorStop(1, '#070a11');
    g.fillStyle = hub;
    g.beginPath(); g.arc(cx, cy, R * 0.3, 0, 7); g.fill();
    g.strokeStyle = hex(0.5); g.lineWidth = 4;
    g.beginPath(); g.arc(cx, cy, R * 0.3, 0, 7); g.stroke();
  }

  if (design === 'gece-yolu') {
    const hy = H * 0.46, vx = W / 2;
    // Gökyüzü
    const sky = g.createLinearGradient(0, 0, 0, hy);
    sky.addColorStop(0, '#02040a'); sky.addColorStop(1, '#0d1526');
    g.fillStyle = sky; g.fillRect(0, 0, W, hy);
    const halo = g.createRadialGradient(vx, hy, 0, vx, hy, W * 0.9);
    halo.addColorStop(0, hex(0.35)); halo.addColorStop(0.35, hex(0.08)); halo.addColorStop(1, hex(0));
    g.fillStyle = halo; g.fillRect(0, 0, W, H);
    // Yıldızlar
    for (let i = 0; i < 260; i++) {
      const x = rnd() * W, y = rnd() * hy * 0.9, r = rnd() * 2.4 + 0.4;
      g.fillStyle = `rgba(255,255,255,${0.15 + rnd() * 0.6})`;
      g.beginPath(); g.arc(x, y, r, 0, 7); g.fill();
    }
    // Uzak dağ silüetleri
    for (let layer = 0; layer < 2; layer++) {
      g.fillStyle = layer ? '#05080f' : '#0a1020';
      g.beginPath(); g.moveTo(0, hy);
      let x = 0;
      while (x <= W) { g.lineTo(x, hy - 40 - rnd() * (layer ? 110 : 190)); x += 80 + rnd() * 120; }
      g.lineTo(W, hy); g.closePath(); g.fill();
    }
    // Zemin
    const ground = g.createLinearGradient(0, hy, 0, H);
    ground.addColorStop(0, '#05070c'); ground.addColorStop(1, '#000');
    g.fillStyle = ground; g.fillRect(0, hy, W, H - hy);
    // Yol
    const roadW = W * 1.5;
    g.fillStyle = '#0b0f18';
    g.beginPath(); g.moveTo(vx - 8, hy); g.lineTo(vx + 8, hy); g.lineTo(vx + roadW / 2, H); g.lineTo(vx - roadW / 2, H); g.closePath(); g.fill();
    // Kenar çizgileri ve ışık izleri
    const trail = (side, color, width, spread) => {
      g.save();
      g.shadowColor = color; g.shadowBlur = 50;
      const lg = g.createLinearGradient(0, hy, 0, H);
      lg.addColorStop(0, 'rgba(0,0,0,0)'); lg.addColorStop(0.25, color); lg.addColorStop(1, color);
      g.strokeStyle = lg; g.lineWidth = width; g.lineCap = 'round';
      g.beginPath(); g.moveTo(vx + side * 4, hy + 6);
      g.quadraticCurveTo(vx + side * spread * 0.25, hy + (H - hy) * 0.45, vx + side * spread, H + 40);
      g.stroke(); g.restore();
    };
    trail(-1, 'rgba(255,255,255,0.35)', 8, roadW / 2);
    trail(1, 'rgba(255,255,255,0.35)', 8, roadW / 2);
    trail(-1, accent, 22, W * 0.42);
    trail(-1, hex(0.6), 10, W * 0.36);
    trail(1, '#ff3b4a', 18, W * 0.3);
    // Orta şerit kesikleri
    for (let i = 0; i < 14; i++) {
      const t0 = Math.pow(i / 14, 2.2), t1 = Math.pow((i + 0.45) / 14, 2.2);
      const y0 = hy + (H - hy) * t0, y1 = hy + (H - hy) * t1;
      const w0 = 2 + 34 * t0, w1 = 2 + 34 * t1;
      g.fillStyle = `rgba(255,255,255,${0.15 + 0.5 * t0})`;
      g.beginPath(); g.moveTo(vx - w0 / 2, y0); g.lineTo(vx + w0 / 2, y0); g.lineTo(vx + w1 / 2, y1); g.lineTo(vx - w1 / 2, y1); g.closePath(); g.fill();
    }
  }

  if (design === 'hiz') {
    background(W * 0.3, H * 0.35);
    // Elmas ızgara deseni
    g.strokeStyle = 'rgba(255,255,255,0.035)'; g.lineWidth = 2;
    const s = 90;
    for (let k = -H; k < W + H; k += s) {
      g.beginPath(); g.moveTo(k, 0); g.lineTo(k + H * 0.6, H); g.stroke();
      g.beginPath(); g.moveTo(k, 0); g.lineTo(k - H * 0.6, H); g.stroke();
    }
    // Hız çizgileri
    const ang = -Math.PI / 3.2, dx = Math.cos(ang), dy = Math.sin(ang);
    g.lineCap = 'round';
    for (let i = 0; i < 170; i++) {
      const x = rnd() * W * 1.4 - W * 0.2, y = rnd() * H * 1.2;
      const len = 200 + rnd() * 1100, wdt = 2 + rnd() * rnd() * 22;
      const bright = rnd() < 0.18;
      const lg = g.createLinearGradient(x, y, x + dx * len, y + dy * len);
      const col = bright ? accent : (rnd() < 0.5 ? hex(0.5) : 'rgba(255,255,255,0.35)');
      lg.addColorStop(0, 'rgba(0,0,0,0)'); lg.addColorStop(0.85, col); lg.addColorStop(1, 'rgba(255,255,255,0.9)');
      g.save();
      if (bright) { g.shadowColor = accent; g.shadowBlur = 30; }
      g.globalAlpha = 0.25 + rnd() * 0.75;
      g.strokeStyle = lg; g.lineWidth = wdt;
      g.beginPath(); g.moveTo(x, y); g.lineTo(x + dx * len, y + dy * len); g.stroke();
      g.restore();
    }
    // Alt kararma (ikonlar okunaklı kalsın)
    const fade = g.createLinearGradient(0, H * 0.6, 0, H);
    fade.addColorStop(0, 'rgba(0,0,0,0)'); fade.addColorStop(1, 'rgba(0,0,0,0.55)');
    g.fillStyle = fade; g.fillRect(0, 0, W, H);
  }

  grain();
  return c.toDataURL('image/jpeg', 0.9);
}

(async () => {
  const out = path.join(__dirname, 'jpg');
  fs.mkdirSync(out, { recursive: true });
  const browser = await chromium.launch();
  const page = await browser.newPage();
  const designs = process.argv.slice(2).length ? process.argv.slice(2) : ['kadran', 'gece-yolu', 'hiz'];
  for (const d of designs) {
    for (const [name, color] of Object.entries(COLORS)) {
      const url = await page.evaluate(`(${draw.toString()})(${JSON.stringify(d)}, ${JSON.stringify(color)}, ${W}, ${H})`);
      const file = path.join(out, `${d}-${name}.jpg`);
      fs.writeFileSync(file, Buffer.from(url.split(',')[1], 'base64'));
      console.log(file, Math.round(fs.statSync(file).size / 1024) + ' KB');
    }
  }
  await browser.close();
})();
