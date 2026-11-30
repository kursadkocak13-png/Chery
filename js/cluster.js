/* Dijital gösterge paneli (kadran) – 1920x720 mantıksal çözünürlük, canvas ile çizilir. */
(function () {
  'use strict';

  const W = 1920, H = 720;
  const START = Math.PI * 0.75;          // 135°
  const SWEEP = Math.PI * 1.5;           // 270°

  function fmtTime(s) {
    if (!isFinite(s) || s < 0) s = 0;
    const m = Math.floor(s / 60), ss = Math.floor(s % 60);
    return m + ':' + String(ss).padStart(2, '0');
  }

  function roundRect(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.arcTo(x + w, y, x + w, y + h, r);
    ctx.arcTo(x + w, y + h, x, y + h, r);
    ctx.arcTo(x, y + h, x, y, r);
    ctx.arcTo(x, y, x + w, y, r);
    ctx.closePath();
  }

  class Cluster {
    constructor(canvas, vehicle, media) {
      this.canvas = canvas;
      this.ctx = canvas.getContext('2d');
      this.v = vehicle;
      this.media = media;
      this.speedNeedle = 0;
      this.rpmNeedle = 0;
      this.resize();
      window.addEventListener('resize', () => this.resize());
    }

    resize() {
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const rect = this.canvas.getBoundingClientRect();
      const scale = (rect.width || W) / W;
      this.canvas.width = Math.round(W * scale * dpr);
      this.canvas.height = Math.round(H * scale * dpr);
      this.ctx.setTransform(scale * dpr, 0, 0, scale * dpr, 0, 0);
    }

    // ---------- Ana çizim ----------
    draw(dt) {
      const ctx = this.ctx, v = this.v;
      // İbre yumuşatma
      this.speedNeedle += (v.speed - this.speedNeedle) * Math.min(1, dt * 10);
      this.rpmNeedle += (v.rpm - this.rpmNeedle) * Math.min(1, dt * 10);

      const accent = v.modeInfo.color;

      // Arka plan
      const bg = ctx.createRadialGradient(W / 2, H / 2, 100, W / 2, H / 2, 1100);
      bg.addColorStop(0, '#0d1422');
      bg.addColorStop(1, '#03050a');
      ctx.fillStyle = bg;
      ctx.fillRect(0, 0, W, H);

      this.gauge(400, 390, 300, this.speedNeedle, 220, 20, 10, accent, 'km/h', null);
      this.gauge(1520, 390, 300, this.rpmNeedle / 1000, 8, 1, 0.5, accent, 'x1000 r/min', 6.5);

      this.insideSpeed(400, 390, accent);
      this.insideRpm(1520, 390, accent);
      this.center(accent);
      this.topBar(accent);
    }

    gauge(cx, cy, r, value, max, major, minor, accent, unit, redFrom) {
      const ctx = this.ctx;
      const frac = Math.max(0, Math.min(1, value / max));
      const ang = START + SWEEP * frac;

      // Dış halka
      ctx.lineCap = 'round';
      ctx.lineWidth = 14;
      ctx.strokeStyle = 'rgba(255,255,255,0.06)';
      ctx.beginPath(); ctx.arc(cx, cy, r, START, START + SWEEP); ctx.stroke();

      // Kırmızı bölge
      if (redFrom != null) {
        ctx.strokeStyle = 'rgba(255,60,80,0.55)';
        ctx.beginPath();
        ctx.arc(cx, cy, r, START + SWEEP * (redFrom / max), START + SWEEP);
        ctx.stroke();
      }

      // Dolum yayı
      const grad = ctx.createLinearGradient(cx - r, cy, cx + r, cy);
      grad.addColorStop(0, accent + '33');
      grad.addColorStop(1, accent);
      ctx.strokeStyle = grad;
      ctx.shadowColor = accent;
      ctx.shadowBlur = 18;
      ctx.beginPath(); ctx.arc(cx, cy, r, START, Math.max(START + 0.001, ang)); ctx.stroke();
      ctx.shadowBlur = 0;

      // Çentikler ve rakamlar
      ctx.lineCap = 'butt';
      for (let t = 0; t <= max + 1e-6; t += minor) {
        const a = START + SWEEP * (t / max);
        const isMajor = Math.abs(t / major - Math.round(t / major)) < 1e-6;
        const r1 = r - 26, r2 = r1 - (isMajor ? 22 : 11);
        const red = redFrom != null && t >= redFrom;
        ctx.strokeStyle = red ? '#ff4d5e' : (isMajor ? '#e8eefc' : 'rgba(232,238,252,0.4)');
        ctx.lineWidth = isMajor ? 4 : 2;
        ctx.beginPath();
        ctx.moveTo(cx + Math.cos(a) * r1, cy + Math.sin(a) * r1);
        ctx.lineTo(cx + Math.cos(a) * r2, cy + Math.sin(a) * r2);
        ctx.stroke();
        if (isMajor) {
          const rt = r2 - 30;
          ctx.fillStyle = red ? '#ff4d5e' : '#c9d3ea';
          ctx.font = '600 26px system-ui, sans-serif';
          ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
          ctx.fillText(String(Math.round(t)), cx + Math.cos(a) * rt, cy + Math.sin(a) * rt);
        }
      }

      // İbre
      ctx.save();
      ctx.translate(cx, cy);
      ctx.rotate(ang);
      ctx.shadowColor = '#ff6a3d'; ctx.shadowBlur = 16;
      const ng = ctx.createLinearGradient(r * 0.35, 0, r - 20, 0);
      ng.addColorStop(0, 'rgba(255,106,61,0)');
      ng.addColorStop(1, '#ff6a3d');
      ctx.fillStyle = ng;
      ctx.beginPath();
      ctx.moveTo(r * 0.35, -4); ctx.lineTo(r - 18, -1.5); ctx.lineTo(r - 18, 1.5); ctx.lineTo(r * 0.35, 4);
      ctx.closePath(); ctx.fill();
      ctx.restore();
      ctx.shadowBlur = 0;

      // Birim
      ctx.fillStyle = 'rgba(201,211,234,0.6)';
      ctx.font = '500 20px system-ui, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(unit, cx, cy + r * 0.78);
    }

    insideSpeed(cx, cy, accent) {
      const ctx = this.ctx, v = this.v;
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillStyle = '#ffffff';
      ctx.font = '700 120px system-ui, sans-serif';
      ctx.fillText(String(Math.round(v.speed)), cx, cy - 10);
      ctx.fillStyle = accent;
      ctx.font = '600 22px system-ui, sans-serif';
      ctx.fillText(v.mode, cx, cy + 70);
      // Yakıt çubuğu
      this.bar(cx - 100, cy + 120, 200, v.fuel, v.fuel < 0.12 ? '#ff4d5e' : '#e8eefc', 'E', 'F');
      this.fuelIcon(cx - 128, cy + 120, v.fuel < 0.12 ? '#ffb020' : 'rgba(201,211,234,0.7)');
    }

    insideRpm(cx, cy, accent) {
      const ctx = this.ctx, v = this.v;
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      // Vites
      const g = v.gear === 'D' ? 'D' + v.gearNum : v.gear;
      ctx.fillStyle = '#ffffff';
      ctx.font = '700 110px system-ui, sans-serif';
      ctx.fillText(g, cx, cy - 10);
      ctx.fillStyle = 'rgba(201,211,234,0.7)';
      ctx.font = '600 22px system-ui, sans-serif';
      ctx.fillText(Math.round(this.rpmNeedle / 10) * 10 + ' rpm', cx, cy + 70);
      // Hararet çubuğu
      const frac = Math.max(0, Math.min(1, (v.coolant - 40) / 90));
      this.bar(cx - 100, cy + 120, 200, frac, v.coolant > 115 ? '#ff4d5e' : '#e8eefc', 'C', 'H');
      this.tempIcon(cx + 126, cy + 120, v.coolant < 50 ? '#35b8ff' : 'rgba(201,211,234,0.7)');
    }

    bar(x, y, w, frac, color, l, r) {
      const ctx = this.ctx, segs = 10, gap = 4;
      const sw = (w - gap * (segs - 1)) / segs;
      for (let i = 0; i < segs; i++) {
        ctx.fillStyle = (i + 0.5) / segs <= frac ? color : 'rgba(255,255,255,0.1)';
        roundRect(ctx, x + i * (sw + gap), y - 5, sw, 10, 3);
        ctx.fill();
      }
      ctx.fillStyle = 'rgba(201,211,234,0.5)';
      ctx.font = '600 16px system-ui, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(l, x, y + 24);
      ctx.fillText(r, x + w, y + 24);
    }

    // ---------- Orta panel ----------
    center(accent) {
      const ctx = this.ctx, v = this.v;
      const x = 760, y = 130, w = 400, h = 470;
      ctx.fillStyle = 'rgba(255,255,255,0.03)';
      ctx.strokeStyle = 'rgba(255,255,255,0.08)';
      ctx.lineWidth = 2;
      roundRect(ctx, x, y, w, h, 28); ctx.fill(); ctx.stroke();

      // PRND
      const gears = ['P', 'R', 'N', 'D'];
      ctx.font = '700 34px system-ui, sans-serif';
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      gears.forEach((g, i) => {
        const gx = x + 95 + i * 70, gy = y + 50;
        const on = v.gear === g;
        if (on) {
          ctx.fillStyle = accent + '33';
          roundRect(ctx, gx - 26, gy - 26, 52, 52, 12); ctx.fill();
        }
        ctx.fillStyle = on ? '#fff' : 'rgba(201,211,234,0.35)';
        ctx.fillText(g, gx, gy + 1);
      });

      // Medya kartı
      const np = this.media ? this.media.nowPlaying() : null;
      const my = y + 110;
      ctx.fillStyle = 'rgba(0,0,0,0.35)';
      roundRect(ctx, x + 24, my, w - 48, 170, 18); ctx.fill();
      ctx.textAlign = 'left';
      if (np && np.title) {
        // Kapak
        const cg = ctx.createLinearGradient(x + 44, my + 20, x + 134, my + 110);
        cg.addColorStop(0, np.colors[0]); cg.addColorStop(1, np.colors[1]);
        ctx.fillStyle = cg;
        roundRect(ctx, x + 44, my + 20, 90, 90, 12); ctx.fill();
        ctx.fillStyle = 'rgba(255,255,255,0.9)';
        ctx.font = '700 40px system-ui, sans-serif';
        ctx.textAlign = 'center';
        ctx.fillText(np.title.charAt(0).toUpperCase(), x + 89, my + 66);
        ctx.textAlign = 'left';
        ctx.fillStyle = '#fff';
        ctx.font = '600 24px system-ui, sans-serif';
        ctx.fillText(this.clip(np.title, 200), x + 152, my + 48);
        ctx.fillStyle = 'rgba(201,211,234,0.7)';
        ctx.font = '500 20px system-ui, sans-serif';
        ctx.fillText(this.clip(np.artist || 'Bilinmeyen sanatçı', 200), x + 152, my + 82);
        if (np.live) {
          ctx.fillStyle = np.playing ? '#ff4d5e' : 'rgba(201,211,234,0.6)';
          ctx.font = '700 18px system-ui, sans-serif';
          ctx.fillText(np.playing ? '● CANLI RADYO' : 'RADYO', x + 44, my + 145);
          ctx.textAlign = 'left';
        } else {
        // İlerleme
        const pf = np.duration ? np.current / np.duration : 0;
        ctx.fillStyle = 'rgba(255,255,255,0.12)';
        roundRect(ctx, x + 44, my + 132, w - 88, 6, 3); ctx.fill();
        ctx.fillStyle = accent;
        roundRect(ctx, x + 44, my + 132, Math.max(6, (w - 88) * pf), 6, 3); ctx.fill();
        ctx.fillStyle = 'rgba(201,211,234,0.6)';
        ctx.font = '500 16px system-ui, sans-serif';
        ctx.fillText(fmtTime(np.current), x + 44, my + 156);
        ctx.textAlign = 'right';
        ctx.fillText((np.playing ? '▶ ' : '❚❚ ') + fmtTime(np.duration), x + w - 44, my + 156);
        }
      } else {
        ctx.fillStyle = 'rgba(201,211,234,0.55)';
        ctx.font = '500 22px system-ui, sans-serif';
        ctx.textAlign = 'center';
        ctx.fillText('♪  Medya yok', x + w / 2, my + 85);
      }

      // Bilgi satırları
      const rows = [
        ['ODO', Math.floor(v.odo).toLocaleString('tr-TR') + ' km'],
        ['TRIP', v.trip.toFixed(1) + ' km'],
        ['Menzil', v.rangeKm + ' km'],
        ['Ort. Tük.', v.avgConsumption ? v.avgConsumption.toFixed(1) + ' L/100' : '--'],
      ];
      rows.forEach((r, i) => {
        const col = i % 2, row = Math.floor(i / 2);
        const rx = x + 40 + col * 180, ry = y + 330 + row * 70;
        ctx.textAlign = 'left';
        ctx.fillStyle = 'rgba(201,211,234,0.5)';
        ctx.font = '600 16px system-ui, sans-serif';
        ctx.fillText(r[0], rx, ry);
        ctx.fillStyle = '#e8eefc';
        ctx.font = '600 26px system-ui, sans-serif';
        ctx.fillText(r[1], rx, ry + 30);
      });
    }

    clip(text, maxW) {
      const ctx = this.ctx;
      if (ctx.measureText(text).width <= maxW) return text;
      while (text.length > 1 && ctx.measureText(text + '…').width > maxW) text = text.slice(0, -1);
      return text + '…';
    }

    // ---------- Üst bar: saat, sıcaklık, ikaz lambaları ----------
    topBar(accent) {
      const ctx = this.ctx, v = this.v;
      const now = new Date();
      ctx.textBaseline = 'middle';
      ctx.textAlign = 'center';
      ctx.fillStyle = '#e8eefc';
      ctx.font = '600 30px system-ui, sans-serif';
      ctx.fillText(now.toLocaleTimeString('tr-TR', { hour: '2-digit', minute: '2-digit' }), W / 2, 50);
      ctx.fillStyle = 'rgba(201,211,234,0.6)';
      ctx.font = '500 20px system-ui, sans-serif';
      ctx.fillText(v.outsideTemp + ' °C', W / 2, 88);

      const blink = v.blinkOn;
      const green = '#3ddc97';
      // Sinyaller
      this.arrow(W / 2 - 180, 50, -1, (v.leftSignal || v.hazard) && blink ? green : 'rgba(255,255,255,0.08)');
      this.arrow(W / 2 + 180, 50, 1, (v.rightSignal || v.hazard) && blink ? green : 'rgba(255,255,255,0.08)');

      // Sol ikaz grubu
      let ix = 140;
      if (v.highBeam) { this.highBeamIcon(ix, 50, '#3a8bff'); ix += 70; }
      else if (v.lowBeam) { this.lowBeamIcon(ix, 50, green); ix += 70; }
      if (!v.seatbelt) { this.seatbeltIcon(ix, 50, (v.speed > 10 && !blink) ? 'rgba(255,77,94,0.3)' : '#ff4d5e'); ix += 70; }
      if (v.fuel < 0.12) { this.fuelIcon(ix, 50, '#ffb020'); ix += 70; }
      if (v.gear === 'P') { this.parkIcon(ix, 50); ix += 70; }

      // Sağ: READY / mod
      ctx.textAlign = 'right';
      ctx.font = '700 22px system-ui, sans-serif';
      ctx.fillStyle = v.engineOn ? green : 'rgba(255,255,255,0.2)';
      ctx.fillText('READY', W - 140, 50);
      ctx.fillStyle = accent;
      ctx.fillText(v.mode + ' MODE', W - 250, 50);
      if (v.external) {
        ctx.fillStyle = green;
        ctx.fillText('OBD', W - 440, 50);
      } else if (v.demo) {
        ctx.fillStyle = '#ffb020';
        ctx.fillText('DEMO', W - 440, 50);
      }

      // Alt orta uyarı
      if (!v.seatbelt && v.speed > 10) {
        ctx.textAlign = 'center';
        ctx.fillStyle = '#ff4d5e';
        ctx.font = '600 22px system-ui, sans-serif';
        ctx.fillText('Emniyet kemerinizi takınız', W / 2, 660);
      } else if (v.fuel < 0.12) {
        ctx.textAlign = 'center';
        ctx.fillStyle = '#ffb020';
        ctx.font = '600 22px system-ui, sans-serif';
        ctx.fillText('Yakıt seviyesi düşük', W / 2, 660);
      }
    }

    // ---------- İkonlar ----------
    arrow(x, y, dir, color) {
      const ctx = this.ctx;
      ctx.save(); ctx.translate(x, y); ctx.scale(dir, 1);
      ctx.fillStyle = color;
      if (color !== 'rgba(255,255,255,0.08)') { ctx.shadowColor = color; ctx.shadowBlur = 20; }
      ctx.beginPath();
      ctx.moveTo(26, 0); ctx.lineTo(2, -24); ctx.lineTo(2, -11); ctx.lineTo(-24, -11);
      ctx.lineTo(-24, 11); ctx.lineTo(2, 11); ctx.lineTo(2, 24); ctx.closePath();
      ctx.fill();
      ctx.restore();
    }

    highBeamIcon(x, y, c) {
      const ctx = this.ctx;
      ctx.strokeStyle = c; ctx.fillStyle = c; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.ellipse(x + 6, y, 12, 16, 0, -Math.PI / 2, Math.PI / 2, true); ctx.closePath(); ctx.stroke();
      for (let i = -2; i <= 2; i++) {
        ctx.beginPath(); ctx.moveTo(x - 10, y + i * 7); ctx.lineTo(x - 26, y + i * 7); ctx.stroke();
      }
    }

    lowBeamIcon(x, y, c) {
      const ctx = this.ctx;
      ctx.strokeStyle = c; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.ellipse(x + 6, y, 12, 16, 0, -Math.PI / 2, Math.PI / 2, true); ctx.closePath(); ctx.stroke();
      for (let i = -2; i <= 2; i++) {
        ctx.beginPath(); ctx.moveTo(x - 10, y + i * 7 - 2); ctx.lineTo(x - 26, y + i * 7 + 5); ctx.stroke();
      }
    }

    seatbeltIcon(x, y, c) {
      const ctx = this.ctx;
      ctx.fillStyle = c; ctx.strokeStyle = c; ctx.lineWidth = 4;
      ctx.beginPath(); ctx.arc(x, y - 16, 7, 0, Math.PI * 2); ctx.fill();
      roundRect(ctx, x - 12, y - 6, 24, 28, 8); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(x - 12, y - 6); ctx.lineTo(x + 12, y + 18); ctx.stroke();
    }

    fuelIcon(x, y, c) {
      const ctx = this.ctx;
      ctx.strokeStyle = c; ctx.fillStyle = c; ctx.lineWidth = 3;
      roundRect(ctx, x - 10, y - 13, 16, 26, 3); ctx.stroke();
      ctx.fillRect(x - 7, y - 10, 10, 7);
      ctx.beginPath(); ctx.moveTo(x + 6, y - 4); ctx.lineTo(x + 12, y - 4); ctx.lineTo(x + 12, y + 8); ctx.stroke();
    }

    tempIcon(x, y, c) {
      const ctx = this.ctx;
      ctx.strokeStyle = c; ctx.fillStyle = c; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(x, y - 15); ctx.lineTo(x, y + 4); ctx.stroke();
      ctx.beginPath(); ctx.arc(x, y + 8, 6, 0, Math.PI * 2); ctx.fill();
      for (let i = 0; i < 3; i++) { ctx.beginPath(); ctx.moveTo(x + 3, y - 12 + i * 6); ctx.lineTo(x + 9, y - 12 + i * 6); ctx.stroke(); }
    }

    parkIcon(x, y) {
      const ctx = this.ctx;
      ctx.strokeStyle = '#ff4d5e'; ctx.fillStyle = '#ff4d5e'; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.arc(x, y, 18, 0, Math.PI * 2); ctx.stroke();
      ctx.font = '800 20px system-ui, sans-serif';
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText('P', x, y + 1);
    }
  }

  window.Cluster = Cluster;
})();
