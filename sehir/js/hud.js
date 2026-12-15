/* Liman Şehri – kontroller (dokunmatik + klavye/fare), ses efektleri, gösterge paneli, mini harita */
(function () {
  'use strict';
  const G = window.G;
  const $ = id => document.getElementById(id);

  // =====================================================================
  // Kontroller
  // =====================================================================
  const I = (G.input = { mx: 0, my: 0, camDX: 0, camDY: 0, sprint: false, handbrake: false, gas: false, brake: false, actions: [] });
  const keys = new Set();
  const act = a => I.actions.push(a);

  function keyAxes() {
    const k = c => keys.has(c);
    const x = (k('KeyD') || k('ArrowRight') ? 1 : 0) - (k('KeyA') || k('ArrowLeft') ? 1 : 0);
    const y = (k('KeyW') || k('ArrowUp') ? 1 : 0) - (k('KeyS') || k('ArrowDown') ? 1 : 0);
    return { x, y };
  }
  addEventListener('keydown', e => {
    if (e.repeat) return;
    keys.add(e.code);
    if (e.code === 'KeyE' || e.code === 'KeyF' || e.code === 'Enter') act('enter');
    else if (e.code === 'KeyH') act('horn');
    else if (e.code === 'KeyJ' || e.code === 'KeyK') act('punch');
    else if (e.code === 'KeyP' || e.code === 'Escape') act('pause');
    else if (e.code === 'KeyC') act('camreset');
    else if (e.code === 'KeyT') act('skip');
    if (['Space', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.code)) e.preventDefault();
  });
  addEventListener('keyup', e => keys.delete(e.code));
  addEventListener('blur', () => keys.clear());

  // Fare: oyun alanına tıklayınca imleç kilitlenir; hareket kamerayı döndürür, sol tık yumruk
  const canvasHost = () => $('game');
  let dragMouse = false;
  addEventListener('mousedown', e => {
    if (G.isTouch || !G.playing || e.target.closest('.ui')) return;
    const c = canvasHost();
    if (document.pointerLockElement !== c && c.requestPointerLock) {
      try { const r = c.requestPointerLock(); if (r && r.catch) r.catch(() => { dragMouse = true; }); } catch (err) { dragMouse = true; }
      if (e.button === 2) dragMouse = true;
      return;
    }
    if (e.button === 0) act('punch');
  });
  addEventListener('mouseup', () => { dragMouse = false; });
  addEventListener('mousemove', e => {
    if (document.pointerLockElement === canvasHost() || dragMouse) {
      I.camDX += e.movementX * 0.0032;
      I.camDY += e.movementY * 0.0024;
    }
  });
  addEventListener('contextmenu', e => { if (G.playing) e.preventDefault(); });
  document.addEventListener('pointerlockchange', () => {
    if (!document.pointerLockElement && G.playing && !G.paused && !G.isTouch) act('pause');
  });

  // Dokunmatik: sol yarı joystick, sağ yarı kamera; düğmeler ayrı
  const joy = { id: null, ox: 0, oy: 0, x: 0, y: 0 };
  const look = { id: null, x: 0, y: 0 };
  const R = 56;
  function setupTouch() {
    const zone = $('touch-zone');
    const base = $('joy-base'), knob = $('joy-knob');
    zone.addEventListener('touchstart', e => {
      for (const t of e.changedTouches) {
        if (t.clientX < innerWidth * 0.45 && joy.id === null) {
          joy.id = t.identifier; joy.ox = t.clientX; joy.oy = t.clientY; joy.x = joy.y = 0;
          base.style.transform = `translate(${t.clientX - 70}px, ${t.clientY - 70}px)`;
          base.classList.add('on');
          knob.style.transform = 'translate(0px, 0px)';
        } else if (look.id === null) {
          look.id = t.identifier; look.x = t.clientX; look.y = t.clientY;
        }
      }
      e.preventDefault();
    }, { passive: false });
    zone.addEventListener('touchmove', e => {
      for (const t of e.changedTouches) {
        if (t.identifier === joy.id) {
          let dx = t.clientX - joy.ox, dy = t.clientY - joy.oy;
          const d = Math.hypot(dx, dy);
          if (d > R) { dx *= R / d; dy *= R / d; }
          joy.x = dx / R; joy.y = -dy / R;
          knob.style.transform = `translate(${dx}px, ${dy}px)`;
        } else if (t.identifier === look.id) {
          I.camDX += (t.clientX - look.x) * 0.006;
          I.camDY += (t.clientY - look.y) * 0.004;
          look.x = t.clientX; look.y = t.clientY;
        }
      }
      e.preventDefault();
    }, { passive: false });
    const end = e => {
      for (const t of e.changedTouches) {
        if (t.identifier === joy.id) { joy.id = null; joy.x = joy.y = 0; base.classList.remove('on'); }
        if (t.identifier === look.id) look.id = null;
      }
    };
    zone.addEventListener('touchend', end);
    zone.addEventListener('touchcancel', end);

    // Düğmeler: basılı tutma ve tek dokunuş
    const hold = (id, key) => {
      const b = $(id);
      const on = e => { I[key] = true; b.classList.add('down'); e.preventDefault(); };
      const off = e => { I[key] = false; b.classList.remove('down'); e.preventDefault(); };
      b.addEventListener('touchstart', on, { passive: false });
      b.addEventListener('touchend', off, { passive: false });
      b.addEventListener('touchcancel', off, { passive: false });
      b.addEventListener('mousedown', on); b.addEventListener('mouseup', off); b.addEventListener('mouseleave', off);
    };
    const tap = (id, a) => {
      const b = $(id);
      const f = e => { act(a); b.classList.add('down'); setTimeout(() => b.classList.remove('down'), 120); e.preventDefault(); };
      b.addEventListener('touchstart', f, { passive: false });
      b.addEventListener('click', e => { if (!e.sourceCapabilities || !e.sourceCapabilities.firesTouchEvents) f(e); });
    };
    hold('b-gas', 'gas'); hold('b-brake', 'brake'); hold('b-hand', 'handbrake'); hold('b-sprint', 'sprint');
    tap('b-enter', 'enter'); tap('b-punch', 'punch'); tap('b-horn', 'horn'); tap('b-pause', 'pause');
  }

  G.readInput = function () {
    const k = keyAxes();
    I.mx = G.clamp(k.x + joy.x, -1, 1);
    I.my = G.clamp(k.y + joy.y, -1, 1);
    I.kSprint = keys.has('ShiftLeft') || keys.has('ShiftRight');
    I.kHand = keys.has('Space');
  };

  // =====================================================================
  // Ses (Web Audio ile üretilir; dosya gerekmez)
  // =====================================================================
  let ac = null, master, engO1, engO2, engG, engF, sirO, sirG, noiseBuf;
  G.muted = G.save.get('muted', false);
  function initAudio() {
    if (ac) { if (ac.state === 'suspended') ac.resume(); return; }
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return;
    ac = new AC();
    master = ac.createGain(); master.gain.value = G.muted ? 0 : 0.7; master.connect(ac.destination);
    engF = ac.createBiquadFilter(); engF.type = 'lowpass'; engF.frequency.value = 500;
    engG = ac.createGain(); engG.gain.value = 0;
    engO1 = ac.createOscillator(); engO1.type = 'sawtooth'; engO1.frequency.value = 40;
    engO2 = ac.createOscillator(); engO2.type = 'square'; engO2.frequency.value = 20;
    const g2 = ac.createGain(); g2.gain.value = 0.4;
    engO1.connect(engF); engO2.connect(g2); g2.connect(engF); engF.connect(engG); engG.connect(master);
    engO1.start(); engO2.start();
    sirO = ac.createOscillator(); sirO.type = 'triangle'; sirO.frequency.value = 800;
    sirG = ac.createGain(); sirG.gain.value = 0;
    sirO.connect(sirG); sirG.connect(master); sirO.start();
    noiseBuf = ac.createBuffer(1, ac.sampleRate, ac.sampleRate);
    const d = noiseBuf.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  }
  function noise(dur, vol, freq) {
    if (!ac) return;
    const s = ac.createBufferSource(); s.buffer = noiseBuf;
    const f = ac.createBiquadFilter(); f.type = 'lowpass'; f.frequency.value = freq;
    const g = ac.createGain();
    g.gain.setValueAtTime(vol, ac.currentTime);
    g.gain.exponentialRampToValueAtTime(0.001, ac.currentTime + dur);
    s.connect(f); f.connect(g); g.connect(master);
    s.start(); s.stop(ac.currentTime + dur);
  }
  function tone(freq, dur, type = 'square', vol = 0.15, when = 0) {
    if (!ac) return;
    const o = ac.createOscillator(); o.type = type; o.frequency.value = freq;
    const g = ac.createGain();
    const t0 = ac.currentTime + when;
    g.gain.setValueAtTime(0.0001, t0);
    g.gain.exponentialRampToValueAtTime(vol, t0 + 0.01);
    g.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);
    o.connect(g); g.connect(master);
    o.start(t0); o.stop(t0 + dur + 0.02);
  }
  const near = car => !car || !G.player ? 1 : G.clamp(1 - Math.hypot(car.x - G.player.x, car.z - G.player.z) / 60, 0, 1);
  G.sfx = {
    init: initAudio,
    suspend() { if (ac && ac.state === 'running') ac.suspend(); },
    setMuted(m) { G.muted = m; G.save.set('muted', m); if (master) master.gain.value = m ? 0 : 0.7; },
    engine(on, rpm) {
      if (!ac) return;
      const t = ac.currentTime;
      engG.gain.setTargetAtTime(on ? 0.09 + rpm * 0.05 : 0, t, 0.08);
      engO1.frequency.setTargetAtTime(38 + rpm * 110, t, 0.05);
      engO2.frequency.setTargetAtTime(19 + rpm * 55, t, 0.05);
      engF.frequency.setTargetAtTime(350 + rpm * 900, t, 0.05);
    },
    siren(level) {
      if (!ac) return;
      const t = ac.currentTime;
      sirG.gain.setTargetAtTime(level * 0.07, t, 0.1);
      sirO.frequency.setTargetAtTime(760 + Math.sin(t * Math.PI * 1.4) * 330, t, 0.03);
    },
    honk(car) { const v = near(car); if (v > 0.05) { tone(392, 0.35, 'square', 0.08 * v); tone(494, 0.35, 'square', 0.06 * v); } },
    crash(i) { noise(0.35 + i * 0.02, G.clamp(i / 20, 0.15, 0.9), 900); },
    thud() { noise(0.2, 0.4, 400); },
    punch() { noise(0.08, 0.5, 1800); },
    boom() { noise(1.4, 1, 300); tone(55, 0.8, 'sine', 0.4); },
    cash() { tone(988, 0.08, 'square', 0.1); tone(1319, 0.18, 'square', 0.1, 0.08); },
    door() { noise(0.12, 0.3, 700); },
    star() { tone(660, 0.12, 'triangle', 0.15); tone(880, 0.2, 'triangle', 0.15, 0.1); },
    success() { [523, 659, 784, 1047].forEach((f, i) => tone(f, 0.25, 'triangle', 0.16, i * 0.11)); },
    fail() { [392, 330, 262].forEach((f, i) => tone(f, 0.3, 'sawtooth', 0.1, i * 0.16)); },
    blip() { tone(1200, 0.06, 'sine', 0.12); },
  };

  // =====================================================================
  // Gösterge paneli
  // =====================================================================
  let el;
  G.initHud = function () {
    el = {
      money: $('money'), stars: Array.from(document.querySelectorAll('#stars i')), hp: $('hp-bar'),
      speed: $('speed'), notify: $('notify'), big: $('big'), obj: $('objective'), timer: $('timer'),
      dialog: $('dialog'), dName: $('dialog-name'), dText: $('dialog-text'), hint: $('hint'),
      map: $('map'), carName: $('car-name'),
    };
    document.body.classList.toggle('touch', !!G.isTouch);
    setupTouch();
    initMap();
  };

  let lastMoney = -1;
  G.updateHud = function (dt) {
    const p = G.player;
    if (G.money !== lastMoney) { el.money.textContent = G.fmtMoney(G.money); lastMoney = G.money; }
    const blink = G.evading && Math.floor(performance.now() / 300) % 2;
    el.stars.forEach((s, i) => { s.className = i < G.wanted ? (blink ? 'dim' : 'on') : ''; });
    const hp = p.car ? p.car.health / p.car.spec.hp : p.health / 100;
    el.hp.style.width = (G.clamp(hp, 0, 1) * 100).toFixed(0) + '%';
    el.hp.className = hp < 0.3 ? 'low' : '';
    if (p.car) {
      el.speed.hidden = false;
      el.speed.firstChild.nodeValue = Math.round(Math.abs(p.car.speed) * 3.6) + ' ';
      el.carName.textContent = p.car.spec.name;
    } else el.speed.hidden = true;
    document.body.classList.toggle('in-car', !!p.car);
    drawMap();
  };

  let notifyT = 0;
  G.notify = function (text, sec = 3) {
    el.notify.textContent = text;
    el.notify.classList.add('on');
    clearTimeout(notifyT);
    notifyT = setTimeout(() => el.notify.classList.remove('on'), sec * 1000);
  };
  let bigT = 0;
  G.bigText = function (title, sub, cls = '', sec = 3) {
    el.big.innerHTML = '';
    const h = document.createElement('b'); h.textContent = title;
    el.big.append(h);
    if (sub) { const s = document.createElement('span'); s.textContent = sub; el.big.append(s); }
    el.big.className = 'on ' + cls;
    clearTimeout(bigT);
    bigT = setTimeout(() => { el.big.className = ''; }, sec * 1000);
  };
  G.setObjective = function (text, timer) {
    el.obj.textContent = text || '';
    el.obj.hidden = !text;
    if (timer == null) el.timer.hidden = true;
    else {
      el.timer.hidden = false;
      const s = Math.max(0, Math.ceil(timer));
      el.timer.textContent = Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
      el.timer.classList.toggle('low', s <= 10);
    }
  };
  G.setHint = function (text) {
    if (el.hint.textContent !== (text || '')) el.hint.textContent = text || '';
    el.hint.hidden = !text;
  };

  // Diyalog: satırlar sırayla; dokununca ilerler
  let dlg = null;
  G.dialog = function (lines, done) {
    dlg = { lines, i: 0, done };
    showLine();
  };
  function showLine() {
    const [name, text] = dlg.lines[dlg.i];
    el.dName.textContent = name;
    el.dText.textContent = text;
    el.dialog.hidden = false;
  }
  G.dialogOpen = () => !!dlg;
  G.dialogNext = function () {
    if (!dlg) return;
    dlg.i++;
    if (dlg.i >= dlg.lines.length) {
      const d = dlg.done; dlg = null; el.dialog.hidden = true;
      if (d) d();
    } else showLine();
  };
  document.addEventListener('DOMContentLoaded', () => {
    $('dialog').addEventListener('click', () => G.dialogNext());
  });

  // =====================================================================
  // Mini harita
  // =====================================================================
  let mapCtx, mapImg, mapScale = 0.6;
  function initMap() {
    const S = G.SIZE + 120;
    const k = 1.4; // statik harita: metre başına piksel
    mapImg = document.createElement('canvas');
    mapImg.width = mapImg.height = Math.round(S * k);
    const c = mapImg.getContext('2d');
    const w2p = v => (v + S / 2) * k;
    c.fillStyle = '#3f6b3a'; c.fillRect(0, 0, mapImg.width, mapImg.height);
    c.fillStyle = '#56575c';
    c.fillRect(w2p(G.OFF - G.ROAD / 2), w2p(G.OFF - G.ROAD / 2), (G.SIZE + G.ROAD) * k, (G.SIZE + G.ROAD) * k);
    G.blocks.forEach(b => {
      c.fillStyle = b.type === 'park' ? '#5f9b4c' : b.type === 'city' ? '#2b2f36' : '#334155';
      c.fillRect(w2p(b.x0), w2p(b.z0), b.w * k, b.d * k);
    });
    mapCtx = el.map.getContext('2d');
    G.mapW2P = w2p; G.mapK = k; G.mapS = S;
  }

  function drawMap() {
    const cv = el.map;
    const dpr = Math.min(2, devicePixelRatio || 1);
    const W = cv.clientWidth * dpr, H = cv.clientHeight * dpr;
    if (cv.width !== W || cv.height !== H) { cv.width = W; cv.height = H; }
    const c = mapCtx;
    const p = G.player;
    const px = p.car ? p.car.x : p.x, pz = p.car ? p.car.z : p.z;
    const yaw = G.camYaw || 0;
    const sc = (W / 220) * mapScale * (p.car ? 1 : 1.5); // piksel/metre
    c.setTransform(1, 0, 0, 1, 0, 0);
    c.fillStyle = '#1d3b4a'; c.fillRect(0, 0, W, H);
    c.save();
    c.translate(W / 2, H / 2);
    // Kamera ileri yönü yukarı: dünya (x,z) → ekran; z ekranda aşağı
    c.rotate(yaw - Math.PI);
    c.scale(sc, sc);
    c.translate(-px, -pz);
    const k = G.mapK;
    c.drawImage(mapImg, -G.mapS / 2, -G.mapS / 2, G.mapS, G.mapS);
    // GPS rotası
    if (G.gps && G.gps.length > 1) {
      c.strokeStyle = '#c084fc'; c.lineWidth = 4 / sc * dpr; c.lineJoin = 'round';
      c.beginPath();
      c.moveTo(px, pz);
      G.gps.forEach(([i, j], n) => { if (n > 0 || G.gps.length === 1) { const q = G.node(i, j); c.lineTo(q.x, q.z); } });
      if (G.gpsEnd) c.lineTo(G.gpsEnd.x, G.gpsEnd.z);
      c.stroke();
    }
    c.restore();
    void k;

    // Simgeler (ekranda sabit boy)
    const toScreen = (x, z) => {
      const dx = (x - px) * sc, dz = (z - pz) * sc;
      const a = yaw - Math.PI;
      const sx = dx * Math.cos(a) - dz * Math.sin(a), sy = dx * Math.sin(a) + dz * Math.cos(a);
      return [W / 2 + sx, H / 2 + sy];
    };
    const blip = (x, z, color, label, clampEdge) => {
      let [sx, sy] = toScreen(x, z);
      const m = 9 * dpr;
      const out = sx < m || sy < m || sx > W - m || sy > H - m;
      if (out && !clampEdge) return;
      sx = G.clamp(sx, m, W - m); sy = G.clamp(sy, m, H - m);
      c.fillStyle = color; c.strokeStyle = '#000'; c.lineWidth = 1.5 * dpr;
      c.beginPath(); c.arc(sx, sy, 6.5 * dpr, 0, Math.PI * 2); c.fill(); c.stroke();
      if (label) { c.fillStyle = '#111'; c.font = `bold ${9 * dpr}px system-ui,sans-serif`; c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillText(label, sx, sy + 0.5 * dpr); }
    };
    const pl = G.places;
    blip(pl.hospital.x, pl.hospital.z, '#fff', 'H');
    blip(pl.police.x, pl.police.z, '#60a5fa', 'P');
    blip(pl.garage.zone.x, pl.garage.zone.z, '#f59e0b', 'B');
    blip(pl.garage2.zone.x, pl.garage2.zone.z, '#f59e0b', 'B');
    (G.contacts || []).forEach(ct => { if (ct.available) blip(ct.x, ct.z, ct.color, ct.letter, true); });
    (G.pickups || []).forEach(pu => { if (pu.active && pu.type === 'cash') blip(pu.x, pu.z, '#22c55e', '$'); });
    if (G.target) blip(G.target.x, G.target.z, '#facc15', '', true);
    const flash = Math.floor(performance.now() / 250) % 2;
    G.cars.forEach(cr => { if (cr.type === 'police' && cr.driver === 'police') blip(cr.x, cr.z, flash ? '#ef4444' : '#3b82f6', '', false); });
    if (G.heli && G.heli.active) blip(G.heli.x, G.heli.z, flash ? '#ef4444' : '#3b82f6', 'h');
    // Oyuncu oku
    const h = (p.car ? p.car.heading : p.heading);
    c.save();
    c.translate(W / 2, H / 2);
    c.rotate(-(h - yaw) + Math.PI * 0);
    c.rotate(Math.PI);
    c.fillStyle = '#fff'; c.strokeStyle = '#000'; c.lineWidth = 1.5 * dpr;
    c.beginPath(); c.moveTo(0, 9 * dpr); c.lineTo(6 * dpr, -6 * dpr); c.lineTo(0, -3 * dpr); c.lineTo(-6 * dpr, -6 * dpr); c.closePath();
    c.fill(); c.stroke();
    c.restore();
    // Aranma halkası
    if (G.wanted > 0) {
      c.strokeStyle = flash ? 'rgba(239,68,68,.9)' : 'rgba(59,130,246,.9)';
      c.lineWidth = 3 * dpr; c.strokeRect(1.5 * dpr, 1.5 * dpr, W - 3 * dpr, H - 3 * dpr);
    }
  };
  G.mapZoom = z => { mapScale = z; };
})();
