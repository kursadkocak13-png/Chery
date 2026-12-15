/* Liman Şehri – oyun: oyuncu, kamera, aranma seviyesi, görevler, efektler, döngü */
(function () {
  'use strict';
  const G = window.G;
  const T = THREE;
  const $ = id => document.getElementById(id);

  // ---------- Kalıcı durum ----------
  G.money = G.save.get('money', 250);
  const levels = G.save.get('levels', { kemal: 0, selin: 0, dayi: 0, taksi: 0 });
  const stats = G.save.get('stats', { missions: 0, busted: 0, wasted: 0, stolen: 0 });
  G.quality = G.save.get('quality', G.isTouch ? 'low' : 'high');
  function persist() { G.save.set('money', Math.round(G.money)); G.save.set('levels', levels); G.save.set('stats', stats); }
  G.addMoney = n => { G.money = Math.max(0, G.money + n); persist(); };

  G.wanted = 0;
  G.evading = false;
  let evadeT = 0, chaseT = 0, bustT = 0, crimeCool = {};

  // ---------- Sahne ----------
  let renderer, scene, camera, sun, hemi, headSpot;
  G.hour = 17.2;

  function initRenderer() {
    const canvas = $('game');
    renderer = new T.WebGLRenderer({ canvas, antialias: G.quality === 'high', powerPreference: 'high-performance' });
    applyQuality();
    scene = new T.Scene();
    scene.background = new T.Color(0x9fd0f0);
    scene.fog = new T.Fog(0x9fd0f0, 80, 250);
    camera = new T.PerspectiveCamera(62, innerWidth / innerHeight, 0.3, 330);
    hemi = new T.HemisphereLight(0xdfefff, 0x5a6b4a, 0.9);
    scene.add(hemi);
    sun = new T.DirectionalLight(0xffffff, 1.2);
    sun.shadow.mapSize.set(1024, 1024);
    const sc = sun.shadow.camera;
    sc.left = sc.bottom = -45; sc.right = sc.top = 45; sc.near = 1; sc.far = 200;
    sun.shadow.bias = -0.0015;
    scene.add(sun, sun.target);
    headSpot = new T.SpotLight(0xfff1c8, 0, 60, 0.55, 0.5, 1.2);
    scene.add(headSpot, headSpot.target);
    addEventListener('resize', resize);
    resize();
  }
  function applyQuality() {
    const hi = G.quality === 'high';
    renderer.setPixelRatio(Math.min(devicePixelRatio || 1, hi ? 2 : 1.25));
    renderer.shadowMap.enabled = hi;
    renderer.shadowMap.type = T.PCFShadowMap;
    if (sun) { sun.castShadow = hi; scene.fog.far = hi ? 260 : 200; }
    G.trafficTarget = hi ? 28 : 18;
    G.pedTarget = hi ? 36 : 22;
  }
  function resize() {
    renderer.setSize(innerWidth, innerHeight);
    camera.aspect = innerWidth / innerHeight;
    camera.updateProjectionMatrix();
  }

  // ---------- Oyuncu ----------
  function makePlayer() {
    const m = G.makePerson({ shirt: 0x1f2937, pants: 0x1e3a8a, skin: 0xe0ac69, hair: 0x1b1b1b, cap: 0xb91c1c });
    scene.add(m.mesh);
    return Object.assign(m, { x: 0, z: 0, y: 0.25, heading: 0, health: 100, car: null, punchT: 0, stun: 0, regen: 0 });
  }

  // ---------- Efektler ----------
  const FX_N = 160;
  let fxMesh, fx = [];
  function initFx() {
    fxMesh = new T.InstancedMesh(new T.BoxGeometry(1, 1, 1), new T.MeshBasicMaterial({ color: 0xffffff }), FX_N);
    fxMesh.instanceMatrix.setUsage(T.DynamicDrawUsage);
    fxMesh.frustumCulled = false;
    for (let i = 0; i < FX_N; i++) fx.push({ life: 0 });
    scene.add(fxMesh);
  }
  let fxI = 0;
  const fxCol = new T.Color();
  function puff(x, y, z, color, size, life, vx = 0, vy = 1.5, vz = 0) {
    const f = fx[fxI = (fxI + 1) % FX_N];
    Object.assign(f, { x, y, z, vx, vy, vz, size, life, max: life, color });
    fxMesh.setColorAt(fxI, fxCol.setHex(color));
    if (fxMesh.instanceColor) fxMesh.instanceColor.needsUpdate = true;
  }
  const dmy = new T.Object3D();
  function updateFx(dt) {
    for (let i = 0; i < FX_N; i++) {
      const f = fx[i];
      if (f.life > 0) {
        f.life -= dt;
        f.x += f.vx * dt; f.y += f.vy * dt; f.z += f.vz * dt;
        const k = f.life / f.max;
        const s = Math.max(0.001, f.size * (k > 0.7 ? (1 - k) / 0.3 : 1) * (0.6 + (1 - k) * 0.8) * (k < 0.25 ? k / 0.25 : 1));
        dmy.position.set(f.x, f.y, f.z); dmy.scale.setScalar(s); dmy.rotation.set(f.x, f.y, 0);
      } else { dmy.scale.setScalar(0.0001); dmy.position.set(0, -50, 0); }
      dmy.updateMatrix();
      fxMesh.setMatrixAt(i, dmy.matrix);
    }
    fxMesh.instanceMatrix.needsUpdate = true;
  }
  let flash;
  function initFlash() {
    flash = new T.Mesh(new T.SphereGeometry(1, 16, 12), new T.MeshBasicMaterial({ color: 0xffa23a, transparent: true, opacity: 0, depthWrite: false }));
    flash.visible = false;
    scene.add(flash);
    flash.t = 0;
  }
  let shake = 0;

  G.explodeCar = function (car) {
    if (car.dead) return;
    car.dead = true; car.health = 0; car.burn = 25;
    car.repaint(null);
    flash.visible = true; flash.t = 0.6; flash.position.set(car.x, 1.5, car.z);
    for (let i = 0; i < 18; i++) puff(car.x, 1, car.z, i % 2 ? 0xff7a1a : 0xffc23a, 1.6, 0.8, (Math.random() - 0.5) * 12, 4 + Math.random() * 6, (Math.random() - 0.5) * 12);
    G.sfx.boom();
    const p = G.player;
    if (G.dist2(p.x, p.z, car.x, car.z) < 1600) G.vibrate(300);
    const d = Math.hypot(p.x - car.x, p.z - car.z);
    if (d < 40) shake = Math.max(shake, 1 - d / 40);
    if (p.car === car) { exitCar(true); hurtPlayer(55); }
    else if (!p.car && d < 7) hurtPlayer(70 * (1 - d / 7));
    for (const o of G.cars) if (o !== car && !o.dead && G.dist2(o.x, o.z, car.x, car.z) < 64) { o.damage(35); o.speed *= 0.5; }
    for (const pd of G.peds) if (pd.active && G.dist2(pd.x, pd.z, car.x, car.z) < 64) G.knockPed(pd, (pd.x - car.x) * 2, (pd.z - car.z) * 2, 6, true);
    if (car.driver === 'ai' || car.driver === 'police') car.driver = null;
    if (car.lastHitBy === 'player' || p.car === car) crime('explode');
  };

  // ---------- Suç ve aranma seviyesi ----------
  function policeNear(r) {
    const t = G.player.car || G.player;
    for (const c of G.cars) if (c.type === 'police' && c.driver === 'police' && G.dist2(c.x, c.z, t.x, t.z) < r * r) return true;
    return false;
  }
  function crime(kind) {
    const now = performance.now() / 1000;
    if (crimeCool[kind] && now - crimeCool[kind] < 2.5) return;
    crimeCool[kind] = now;
    const chance = { carjack: 0.35, hitPed: 0.6, punch: 0.25, explode: 1, hitCop: 1, copCar: 1 }[kind] || 0.5;
    const seen = G.wanted > 0 || policeNear(90) || Math.random() < chance;
    if (!seen) return;
    let add = kind === 'copCar' ? 2 : 1;
    if (kind === 'punch' && G.wanted >= 1) add = 0;
    setWanted(Math.min(5, Math.max(G.wanted + add, 1)));
  }
  G.crime = crime;
  function setWanted(n) {
    n = G.clamp(Math.round(n), 0, 5);
    if (n > G.wanted) { G.sfx.star(); evadeT = 0; chaseT = 0; }
    G.wanted = n;
    if (n === 0) { G.evading = false; evadeT = 0; }
  }
  G.setWanted = setWanted;

  // ---------- Araçlar: oluşturma, geri dönüşüm ----------
  function randomType() {
    const r = Math.random();
    return r < 0.48 ? 'sedan' : r < 0.63 ? 'taxi' : r < 0.77 ? 'van' : r < 0.91 ? 'sport' : 'police';
  }
  function addCar(type, x, z, h, color) {
    const c = new G.Car(type, x, z, h, color);
    scene.add(c.mesh);
    G.cars.push(c);
    return c;
  }
  function removeCar(c) {
    scene.remove(c.mesh);
    G.cars.splice(G.cars.indexOf(c), 1);
  }
  const lp = {};
  function spawnTrafficCar(minD, maxD, type, anyDir) {
    const t = G.player.car || G.player;
    for (let tries = 0; tries < 40; tries++) {
      const l = G.randomLanePoint();
      G.lanePos(l.from, l.to, l.t, lp);
      const d = Math.hypot(lp.x - t.x, lp.z - t.z);
      if (d < minD || d > maxD) continue;
      if (G.cars.some(o => G.dist2(o.x, o.z, lp.x, lp.z) < 100)) continue;
      // kameranın tam önünde belirmesin
      const fx = Math.sin(G.camYaw), fz = Math.cos(G.camYaw);
      if (!anyDir && d < 150 && ((lp.x - t.x) * fx + (lp.z - t.z) * fz) / d > 0.5) continue;
      const c = addCar(type || randomType(), lp.x, lp.z, lp.heading);
      c.driver = c.type === 'police' ? 'police' : 'ai';
      G.setLaneAI(c, l.from, l.to);
      c.speed = c.ai.cruise * 0.8;
      return c;
    }
    return null;
  }
  function spawnParked(x, z, h, type, color) {
    const c = addCar(type || randomType(), x, z, h, color);
    if (c.type === 'police') { removeCar(c); return spawnParked(x, z, h, 'sedan'); }
    c.driver = null;
    return c;
  }
  /** Kaldırım kenarında park yeri (yolun sağ kenarı) */
  function curbSpot(r = Math.random) {
    const l = G.randomLanePoint(r);
    G.lanePos(l.from, l.to, l.t, lp);
    const rx = -Math.cos(lp.heading), rz = Math.sin(lp.heading); // sağ yön
    return { x: lp.x + rx * 2.6, z: lp.z + rz * 2.6, h: lp.heading };
  }

  function manageTraffic() {
    const t = G.player.car || G.player;
    let traffic = 0;
    for (let i = G.cars.length - 1; i >= 0; i--) {
      const c = G.cars[i];
      if (c === G.player.car || c.mission) continue;
      const d2 = G.dist2(c.x, c.z, t.x, t.z);
      const chasing = c.ai && c.ai.mode === 'chase';
      if (c.driver === 'ai' || (c.driver === 'police' && !chasing)) traffic++;
      const far = chasing ? 380 : (c.driver ? 270 : 320);
      if (d2 > far * far || (c.dead && c.burn <= 0 && d2 > 80 * 80)) removeCar(c);
    }
    if (traffic < G.trafficTarget) spawnTrafficCar(110, 230);
  }

  function managePolice(dt) {
    const want = [0, 1, 2, 3, 4, 5][G.wanted];
    const chasers = G.cars.filter(c => c.type === 'police' && c.driver === 'police' && c.ai && c.ai.mode === 'chase' && !c.dead);
    if (chasers.length < want) {
      // önce yakındaki devriye arabaları
      const t = G.player.car || G.player;
      const patrol = G.cars.find(c => c.type === 'police' && c.driver === 'police' && c.ai && c.ai.mode === 'traffic' && G.dist2(c.x, c.z, t.x, t.z) < 150 * 150);
      if (patrol) patrol.ai.mode = 'chase';
      else {
        G.policeSpawnT = (G.policeSpawnT || 0) - dt;
        if (G.policeSpawnT <= 0) {
          const c = spawnTrafficCar(70, 160, 'police', true);
          if (c) { c.ai.mode = 'chase'; c.driver = 'police'; }
          G.policeSpawnT = c ? 0.7 : 0.2;
        }
      }
    } else if (chasers.length > want) {
      for (let i = want; i < chasers.length; i++) { const c = chasers[i]; c.ai.mode = 'traffic'; c.sirenOn = false; const [a0, a1] = G.nearestNode(c.x, c.z); c.ai.a = [a0, a1]; c.ai.b = G.neighbors(a0, a1)[0]; }
    }
  }

  // ---------- Yayalar ----------
  function manageP(dt) {
    const t = G.player.car || G.player;
    const active = G.peds.filter(p => p.active).length;
    for (const p of G.peds) {
      if (!p.active) continue;
      if (G.dist2(p.x, p.z, t.x, t.z) > 150 * 150) { p.active = false; p.mesh.visible = false; }
    }
    if (active < G.pedTarget) {
      const p = G.peds.find(q => !q.active);
      if (p) {
        // yakın bir blok (görüş alanında değilse daha iyi)
        for (let k = 0; k < 10; k++) {
          const b = G.blocks[Math.floor(Math.random() * G.blocks.length)];
          const d = Math.hypot(b.cx - t.x, b.cz - t.z);
          if (d < 40 || d > 140) continue;
          G.spawnPed(p, b);
          break;
        }
      }
    }
    void dt;
  }

  // ---------- Toplanabilirler ----------
  G.pickups = [];
  function initPickups() {
    const r = G.rng(77);
    const cashGeo = new T.BoxGeometry(0.8, 0.35, 0.5);
    const cashMat = new T.MeshLambertMaterial({ color: 0x22c55e, emissive: 0x0f5a2b, emissiveIntensity: 0.6 });
    const hpGeo = new T.BoxGeometry(0.7, 0.7, 0.25);
    const hpMat = new T.MeshLambertMaterial({ color: 0xffffff, emissive: 0xff2d2d, emissiveIntensity: 0.5 });
    const spots = [];
    G.parks.forEach(b => { spots.push([b.cx + 8, b.cz + 8], [b.cx - 10, b.cz - 7]); });
    for (let i = 0; i < 26; i++) {
      const b = G.blocks[Math.floor(r() * G.blocks.length)];
      spots.push([G.lerp(b.x0 + 2, b.x1 - 2, r()), b.z0 + 2]);
    }
    spots.forEach(([x, z], n) => {
      const type = n % 7 === 3 ? 'health' : 'cash';
      const m = new T.Mesh(type === 'cash' ? cashGeo : hpGeo, type === 'cash' ? cashMat : hpMat);
      m.position.set(x, 1, z);
      scene.add(m);
      G.pickups.push({ x, z, type, mesh: m, active: true, t: 0, amount: type === 'cash' ? 50 + Math.floor(r() * 9) * 25 : 40 });
    });
  }
  function updatePickups(dt) {
    const p = G.player;
    const t = p.car || p;
    const time = performance.now() / 1000;
    for (const pu of G.pickups) {
      if (!pu.active) { pu.t -= dt; if (pu.t <= 0) { pu.active = true; pu.mesh.visible = true; } continue; }
      pu.mesh.rotation.y = time * 2;
      pu.mesh.position.y = 1 + Math.sin(time * 3 + pu.x) * 0.15;
      if (G.dist2(t.x, t.z, pu.x, pu.z) < (p.car ? 6 : 2.2)) {
        pu.active = false; pu.mesh.visible = false; pu.t = 90;
        if (pu.type === 'cash') { G.addMoney(pu.amount); G.sfx.cash(); G.notify('+' + G.fmtMoney(pu.amount), 1.5); }
        else { p.health = Math.min(100, p.health + pu.amount); if (p.car) p.car.health = Math.min(p.car.spec.hp, p.car.health + 30); G.sfx.blip(); G.notify('Sağlık +' + pu.amount, 1.5); }
      }
    }
  }

  // ---------- Oyuncu: araca binme / inme ----------
  function enterCar() {
    const p = G.player;
    let best = null, bd = 4.2 * 4.2;
    for (const c of G.cars) {
      if (c.dead) continue;
      const d = G.dist2(c.x, c.z, p.x, p.z);
      if (d < bd) { bd = d; best = c; }
    }
    if (!best) return false;
    if (Math.abs(best.speed) > 6) { G.notify('Araç çok hızlı!', 1.2); return true; }
    if (best.driver === 'ai' || best.driver === 'police') {
      // sürücüyü indir
      const side = { x: best.x - Math.cos(best.heading) * 2, z: best.z + Math.sin(best.heading) * 2 };
      const ped = G.peds.find(q => !q.active) || null;
      if (ped) {
        G.spawnPed(ped, G.blockAt(side.x, side.z));
        ped.x = side.x; ped.z = side.z; ped.state = 'flee'; ped.fleeT = 6; ped.heading = best.heading + Math.PI / 2;
        void 0;
      }
      const wasCop = best.driver === 'police';
      crime(wasCop ? 'copCar' : 'carjack');
      stats.stolen++;
      G.notify(wasCop ? 'Polis arabası çaldın!' : 'Araç çalındı', 1.5);
    }
    best.driver = 'player';
    best.ai = null;
    best.sirenOn = false;
    best.speed = Math.min(best.speed, 2);
    p.car = best;
    p.mesh.visible = false;
    G.sfx.door();
    return true;
  }
  function exitCar(force) {
    const p = G.player, c = p.car;
    if (!c) return;
    if (!force && Math.abs(c.speed) > 9) { G.notify('İnmek için yavaşla', 1.2); return; }
    const rx = -Math.cos(c.heading), rz = Math.sin(c.heading);
    const side = sgn => ({ x: c.x - rx * sgn * (c.spec.wid / 2 + 0.9), z: c.z - rz * sgn * (c.spec.wid / 2 + 0.9) });
    let pos = side(1);
    const test = Object.assign({}, pos);
    const hit = G.pushOut(test, 0.45);
    if (hit && hit.depth > 0.3) { pos = side(-1); }
    p.x = pos.x; p.z = pos.z; p.heading = c.heading;
    p.mesh.visible = true;
    c.driver = null;
    c.braking = false;
    p.car = null;
    G.sfx.door();
    G.sfx.engine(false, 0);
  }

  function hurtPlayer(n) {
    const p = G.player;
    p.health -= n;
    p.regen = 4;
    shake = Math.max(shake, Math.min(1, n / 40));
    $('hurt').classList.remove('on'); void $('hurt').offsetWidth; $('hurt').classList.add('on');
    if (p.health <= 0) wasted();
  }

  // ---------- Oyuncu güncelleme ----------
  function updatePlayer(dt) {
    const p = G.player;
    const I = G.input;
    if (p.car) {
      const c = p.car;
      let th = I.my;
      if (I.gas) th = 1;
      if (I.brake) th = -1;
      const impact = c.drive(dt, { throttle: th, steer: -I.mx, handbrake: I.handbrake || I.kHand });
      if (impact > 4) { G.sfx.crash(impact); shake = Math.max(shake, Math.min(0.8, impact / 30)); if (impact > 8) G.vibrate(Math.min(250, impact * 8)); }
      p.x = c.x; p.z = c.z; p.heading = c.heading;
      G.sfx.engine(!c.dead, G.clamp(Math.abs(c.speed) / c.spec.maxSpeed, 0, 1) * 0.8 + Math.abs(th) * 0.2);
      if (c.health < c.spec.hp * 0.3 && !c.dead && Math.random() < dt * 8) puff(c.x + c.fx * 1.8, 1.2, c.z + c.fz * 1.8, 0x555555, 0.8, 1.4, 0, 2, 0);
      return;
    }
    // Yürüme / koşma
    const fx = Math.sin(G.camYaw), fz = Math.cos(G.camYaw);
    const rx = -fz, rz = fx;
    let mx = fx * I.my + rx * I.mx, mz = fz * I.my + rz * I.mx;
    const ml = Math.hypot(mx, mz);
    if (p.stun > 0) { p.stun -= dt; mx = mz = 0; }
    const run = I.sprint || I.kSprint;
    const sp = ml > 0.05 && p.stun <= 0 ? (run ? 8.5 : 4.8) * Math.min(1, ml) : 0;
    if (sp > 0) {
      p.heading = p.heading + G.wrap(Math.atan2(mx, mz) - p.heading) * Math.min(1, dt * 12);
      p.x += (mx / ml) * sp * dt; p.z += (mz / ml) * sp * dt;
    }
    G.pushOut(p, 0.4);
    // araçlarla çarpışma
    for (const c of G.cars) {
      const dx = p.x - c.x, dz = p.z - c.z;
      if (dx * dx + dz * dz > 16) continue;
      // aracın yerel koordinatları
      const lx = dx * Math.cos(c.heading) - dz * Math.sin(c.heading);
      const lz = dx * Math.sin(c.heading) + dz * Math.cos(c.heading);
      const hw = c.spec.wid / 2 + 0.4, hl = c.spec.len / 2 + 0.4;
      if (Math.abs(lx) < hw && Math.abs(lz) < hl) {
        if (Math.abs(c.speed) > 5 && p.stun <= 0) {
          hurtPlayer(Math.abs(c.speed) * 2.2);
          p.stun = 1.2;
          if (c.driver === 'ai') c.speed *= 0.5;
        }
        // en yakın kenardan dışarı it
        const ox = hw - Math.abs(lx), oz = hl - Math.abs(lz);
        let nlx = lx, nlz = lz;
        if (ox < oz) nlx = Math.sign(lx || 1) * hw; else nlz = Math.sign(lz || 1) * hl;
        p.x = c.x + nlx * Math.cos(c.heading) + nlz * Math.sin(c.heading);
        p.z = c.z - nlx * Math.sin(c.heading) + nlz * Math.cos(c.heading);
      }
    }
    p.y = G.damp(p.y, G.onRoad(p.x, p.z) ? 0 : 0.25, 12, dt);
    p.mesh.position.set(p.x, p.y, p.z);
    p.mesh.rotation.y = p.heading;
    p.mesh.rotation.z = p.stun > 0 ? Math.sin(p.stun * 10) * 0.2 : 0;
    G.animPerson(p, sp, dt);
    if (p.punchT > 0) { p.punchT -= dt; G.punchPose(p, 1 - p.punchT / 0.35); }
    if (p.regen > 0) p.regen -= dt;
    else if (p.health < 60) p.health = Math.min(60, p.health + dt * 2);
  }

  function punch() {
    const p = G.player;
    if (p.car || p.punchT > 0) return;
    p.punchT = 0.35;
    const fx = Math.sin(p.heading), fz = Math.cos(p.heading);
    let best = null, bd = 2.2;
    for (const pd of G.peds) {
      if (!pd.active || pd.state === 'down' || pd.state === 'out') continue;
      const dx = pd.x - p.x, dz = pd.z - p.z, d = Math.hypot(dx, dz);
      if (d < bd && (dx * fx + dz * fz) / (d || 1) > 0.3) { bd = d; best = pd; }
    }
    if (best) {
      G.sfx.punch();
      G.knockPed(best, fx * 4, fz * 4, 3, false);
      crime('punch');
    }
  }

  // ---------- Çarpışmalar: araç-araç, araç-yaya ----------
  function collideCars(dt) {
    const cs = G.cars;
    for (let i = 0; i < cs.length; i++) {
      const a = cs[i];
      for (let j = i + 1; j < cs.length; j++) {
        const b = cs[j];
        const dx = b.x - a.x, dz = b.z - a.z;
        if (dx * dx + dz * dz > 49) continue;
        // her araç iki daire
        for (const sa of [1, -1]) {
          for (const sb of [1, -1]) {
            const oa = (a.spec.len / 2 - a.spec.wid / 2) * sa, ob = (b.spec.len / 2 - b.spec.wid / 2) * sb;
            const ax = a.x + a.fx * oa, az = a.z + a.fz * oa, bx = b.x + b.fx * ob, bz = b.z + b.fz * ob;
            const r = a.spec.wid / 2 + b.spec.wid / 2;
            let nx = bx - ax, nz = bz - az;
            const d = Math.hypot(nx, nz);
            if (d >= r || d < 1e-4) continue;
            nx /= d; nz /= d;
            const pen = r - d;
            const ma = a.spec.mass * (a.driver === 'player' ? 1.2 : 1), mb = b.spec.mass * (b.driver === 'player' ? 1.2 : 1);
            const wa = mb / (ma + mb), wb = ma / (ma + mb);
            a.x -= nx * pen * wa; a.z -= nz * pen * wa;
            b.x += nx * pen * wb; b.z += nz * pen * wb;
            // hız: dünya koordinatına çevir, normal yönde darbe uygula
            const avx = a.fx * a.speed - a.fz * a.lat, avz = a.fz * a.speed + a.fx * a.lat;
            const bvx = b.fx * b.speed - b.fz * b.lat, bvz = b.fz * b.speed + b.fx * b.lat;
            const vn = (bvx - avx) * nx + (bvz - avz) * nz;
            if (vn >= 0) continue;
            const imp = -1.3 * vn;
            const navx = avx - nx * imp * wa, navz = avz - nz * imp * wa;
            const nbvx = bvx + nx * imp * wb, nbvz = bvz + nz * imp * wb;
            a.speed = navx * a.fx + navz * a.fz; a.lat = -navx * a.fz + navz * a.fx;
            b.speed = nbvx * b.fx + nbvz * b.fz; b.lat = -nbvx * b.fz + nbvz * b.fx;
            const hit = -vn;
            if (hit > 4) {
              a.damage(hit * 1.2); b.damage(hit * 1.2);
              const pl = G.player.car;
              if (pl === a || pl === b) {
                const other = pl === a ? b : a;
                other.lastHitBy = 'player';
                G.sfx.crash(hit);
                shake = Math.max(shake, Math.min(0.7, hit / 25));
                if (other.type === 'police' && other.driver === 'police') crime('hitCop');
              }
            }
          }
        }
      }
    }
    void dt;
  }
  function carsHitPeds() {
    for (const c of G.cars) {
      if (Math.abs(c.speed) < 2.5) continue;
      for (const pd of G.peds) {
        if (!pd.active || pd.state === 'down' || pd.state === 'out') continue;
        const dx = pd.x - c.x, dz = pd.z - c.z;
        if (dx * dx + dz * dz > 12) continue;
        const lx = dx * Math.cos(c.heading) - dz * Math.sin(c.heading);
        const lz = dx * Math.sin(c.heading) + dz * Math.cos(c.heading);
        if (Math.abs(lx) < c.spec.wid / 2 + 0.35 && Math.abs(lz) < c.spec.len / 2 + 0.35) {
          const sp = Math.abs(c.speed);
          if (sp < 5) { pd.scare = 4; pd.x += Math.sign(lx || 1) * 0.6 * Math.cos(c.heading); pd.z -= Math.sign(lx || 1) * 0.6 * Math.sin(c.heading); continue; }
          G.knockPed(pd, c.fx * c.speed * 0.7, c.fz * c.speed * 0.7, 3 + sp * 0.25, sp > 13);
          c.speed *= 0.85;
          if (c.driver === 'player') crime('hitPed');
        }
      }
    }
  }

  // ---------- Aranma: kaçış ve yakalanma ----------
  function updateWanted(dt) {
    const p = G.player;
    const t = p.car || p;
    if (G.wanted === 0) { G.evading = false; bustT = 0; return; }
    let seen = G.heli && G.heli.sees;
    let close = null, cd = Infinity;
    for (const c of G.cars) {
      if (c.type !== 'police' || c.driver !== 'police' || c.dead) continue;
      const d = Math.hypot(c.x - t.x, c.z - t.z);
      if (d < cd) { cd = d; close = c; }
      if (d < 25 || (d < 75 && c.ai && c.ai.los)) seen = true;
    }
    if (seen) {
      evadeT = 0; G.evading = false;
      chaseT += dt;
      if (chaseT > 50 && G.wanted < 3) { setWanted(G.wanted + 1); chaseT = 0; }
    } else {
      evadeT += dt; G.evading = true;
      if (evadeT > 7 + G.wanted * 3) {
        setWanted(0);
        G.notify('Polisi atlattın!', 2.5);
        G.sfx.success();
        G.onEvaded && G.onEvaded();
      }
    }
    // Yakalanma: polis dibindeyken yavaşsan
    // (diğer polislerin çarpması aracı biraz itebilir; bu yüzden eşik 3 m/s ve sayaç yavaş azalır)
    const slow = p.car ? Math.abs(p.car.speed) < 3 : true;
    if (close && cd < (p.car ? 7.5 : 5) && slow && Math.abs(close.speed) < 7) bustT += dt;
    else bustT = Math.max(0, bustT - dt);
    G.bustProgress = bustT / 2.2;
    if (bustT > 2.2) busted();
    // Siren sesi
    G.sfx.siren(close ? G.clamp(1 - cd / 140, 0, 1) : 0);
  }

  function respawnAt(x, z) {
    const p = G.player;
    if (p.car) exitCar(true);
    p.x = x; p.z = z; p.health = 100; p.stun = 0;
    p.mesh.visible = true;
    setWanted(0);
    // kovalayan polisleri dağıt
    for (let i = G.cars.length - 1; i >= 0; i--) { const c = G.cars[i]; if (c.type === 'police' && c.ai && c.ai.mode === 'chase') removeCar(c); }
    bustT = 0;
    G.sfx.siren(0);
  }
  function busted() {
    const fine = Math.min(G.money, 200 + Math.round(G.money * 0.1));
    G.addMoney(-fine);
    stats.busted++; persist();
    G.failMission && G.failMission('Yakalandın');
    G.bigText('YAKALANDIN', 'Ceza: ' + G.fmtMoney(fine), 'bad', 3.5);
    G.sfx.fail();
    respawnAt(G.places.police.x, G.places.police.z);
  }
  function wasted() {
    const fee = Math.min(G.money, 150 + Math.round(G.money * 0.05));
    G.addMoney(-fee);
    stats.wasted++; persist();
    G.failMission && G.failMission('Bayıldın');
    G.bigText('BAYILDIN', 'Hastane masrafı: ' + G.fmtMoney(fee), 'bad', 3.5);
    G.sfx.fail();
    respawnAt(G.places.hospital.x, G.places.hospital.z);
  }

  // ---------- Boyahane: tamir + boya + aranma sıfırlama ----------
  let garageCool = 0;
  function updateGarage(dt) {
    garageCool -= dt;
    const c = G.player.car;
    if (!c || garageCool > 0) return;
    for (const k of ['garage', 'garage2']) {
      const z = G.places[k].zone;
      if (Math.abs(c.x - z.x) < 6 && Math.abs(c.z - z.z) < 4.5) {
        const cost = 150;
        if (G.money < cost) { G.notify('Boyahane: ' + G.fmtMoney(cost) + ' gerekiyor', 2); garageCool = 3; return; }
        G.addMoney(-cost);
        c.health = c.spec.hp;
        if (c.type !== 'police' && c.type !== 'taxi') {
          const col = [0xc0392b, 0x2e86c1, 0x27ae60, 0x8e44ad, 0xf39c12, 0xecf0f1, 0x1b1b1b][Math.floor(Math.random() * 7)];
          c.repaint(col);
        }
        const hadWanted = G.wanted > 0;
        setWanted(0);
        G.sfx.cash();
        G.bigText('BOYAHANE', hadWanted ? 'Araç boyandı – polis izini kaybetti (-' + G.fmtMoney(cost) + ')' : 'Araç tamir edildi (-' + G.fmtMoney(cost) + ')', 'good', 2.5);
        if (hadWanted) G.onEvaded && G.onEvaded();
        garageCool = 8;
        return;
      }
    }
  }

  // ---------- Kamera ----------
  G.camYaw = 0;
  let camPitch = 0.32, camDist = 7, camUser = 0;
  const camPos = new T.Vector3(), camLook = new T.Vector3();
  function updateCamera(dt) {
    const p = G.player;
    const I = G.input;
    camPitch = G.clamp(camPitch + I.camDY, 0.05, 1.1);
    if (p.car) {
      const c = p.car;
      camUser += -I.camDX;
      if (Math.abs(I.camDX) < 1e-4) camUser = G.damp(camUser, 0, 1.5, dt);
      const back = c.speed < -1 ? Math.PI : 0;
      const want = c.heading + back + camUser;
      G.camYaw = G.camYaw + G.wrap(want - G.camYaw) * (1 - Math.exp(-4 * dt));
      camDist = G.damp(camDist, 9.5 + Math.abs(c.speed) * 0.08 + (c.type === 'van' ? 1.5 : 0), 3, dt);
      camLook.set(c.x, 1.6, c.z);
      camera.fov = G.damp(camera.fov, 62 + G.clamp(Math.abs(c.speed) - 15, 0, 30) * 0.4, 3, dt);
    } else {
      G.camYaw = G.wrap(G.camYaw - I.camDX);
      camDist = G.damp(camDist, 6.2, 4, dt);
      camLook.set(p.x, p.y + 1.7, p.z);
      camera.fov = G.damp(camera.fov, 62, 3, dt);
    }
    I.camDX = 0; I.camDY = 0;
    camera.updateProjectionMatrix();
    const fx = Math.sin(G.camYaw), fz = Math.cos(G.camYaw);
    const h = Math.sin(camPitch) * camDist, hd = Math.cos(camPitch) * camDist;
    let wx = camLook.x - fx * hd, wz = camLook.z - fz * hd, wy = camLook.y + h;
    // binaların içine girmesin
    const fr = G.rayFrac(camLook.x, camLook.z, wx, wz, wy - 0.5);
    if (fr < 1) {
      const k = Math.max(0.15, fr - 0.6 / camDist);
      wx = camLook.x + (wx - camLook.x) * k; wz = camLook.z + (wz - camLook.z) * k;
      wy = camLook.y + (wy - camLook.y) * Math.max(k, 0.5);
    }
    camPos.set(wx, wy, wz);
    camera.position.copy(camPos);
    if (shake > 0) {
      camera.position.x += (Math.random() - 0.5) * shake * 0.6;
      camera.position.y += (Math.random() - 0.5) * shake * 0.6;
      shake = Math.max(0, shake - dt * 1.8);
    }
    camera.lookAt(camLook.x + fx * 2, camLook.y + 0.4, camLook.z + fz * 2);
    G.fadeTrees(camPos.x, camPos.z, camLook.x, camLook.z);
  }

  // ---------- Görevler ----------
  const markerGeo = new T.CylinderGeometry(2.2, 2.2, 0.15, 28, 1, true);
  const beamGeo = new T.CylinderGeometry(0.6, 0.6, 40, 10, 1, true);
  function makeMarker(color, r = 2.2) {
    const g = new T.Group();
    const ring = new T.Mesh(markerGeo, new T.MeshBasicMaterial({ color, transparent: true, opacity: 0.85, side: T.DoubleSide }));
    ring.scale.set(r / 2.2, 1, r / 2.2);
    ring.position.y = 0.3;
    const disc = new T.Mesh(new T.CircleGeometry(r, 28), new T.MeshBasicMaterial({ color, transparent: true, opacity: 0.25, depthWrite: false }));
    disc.rotation.x = -Math.PI / 2; disc.position.y = 0.3;
    const beam = new T.Mesh(beamGeo, new T.MeshBasicMaterial({ color, transparent: true, opacity: 0.22, depthWrite: false }));
    beam.position.y = 20;
    g.add(ring, disc, beam);
    scene.add(g);
    return g;
  }

  const CONTACTS = [
    { id: 'kemal', name: 'Kemal', letter: 'K', color: '#fb923c', hex: 0xfb923c, block: [3, 4] },
    { id: 'selin', name: 'Selin', letter: 'S', color: '#f472b6', hex: 0xf472b6, block: [5, 3] },
    { id: 'dayi', name: 'Dayı', letter: 'D', color: '#ef4444', hex: 0xef4444, block: [4, 6] },
  ];
  function initContacts() {
    G.contacts = CONTACTS.map(c => {
      const b = G.blockBounds(c.block[0], c.block[1]);
      const ct = Object.assign({}, c, { x: b.cx, z: b.z0 + 2, available: true });
      ct.marker = makeMarker(c.hex, 1.6);
      ct.marker.position.set(ct.x, 0, ct.z);
      const person = G.makePerson({ shirt: c.hex, pants: 0x111827 });
      person.mesh.position.set(ct.x, 0.25, ct.z - 1.2);
      scene.add(person.mesh);
      ct.person = person;
      return ct;
    });
  }

  let M = null; // etkin görev
  let targetMarker = null;
  G.target = null;
  function setTarget(x, z, color = 0xfacc15, r = 3) {
    if (targetMarker) scene.remove(targetMarker);
    targetMarker = makeMarker(color, r);
    targetMarker.position.set(x, 0, z);
    G.target = { x, z, r };
    G.gps = G.route((G.player.car || G.player).x, (G.player.car || G.player).z, x, z);
    G.gpsEnd = { x, z };
    G.gpsT = 0;
  }
  function clearTarget() {
    if (targetMarker) scene.remove(targetMarker);
    targetMarker = null; G.target = null; G.gps = null; G.gpsEnd = null;
  }
  function farSidewalkPoint(minD, maxD) {
    const t = G.player.car || G.player;
    for (let k = 0; k < 60; k++) {
      const b = G.blocks[Math.floor(Math.random() * G.blocks.length)];
      const sides = [[b.cx, b.z0 + 1.5], [b.cx, b.z1 - 1.5], [b.x0 + 1.5, b.cz], [b.x1 - 1.5, b.cz]];
      const [x, z] = sides[Math.floor(Math.random() * 4)];
      const d = Math.hypot(x - t.x, z - t.z);
      if (d >= minD && d <= maxD) return { x, z };
    }
    return { x: G.OFF + 20, z: G.OFF + 20 };
  }
  function atTarget(maxSpeed = 9) {
    if (!G.target) return false;
    const p = G.player, t = p.car || p;
    const sp = p.car ? Math.abs(p.car.speed) : 0;
    return G.dist2(t.x, t.z, G.target.x, G.target.z) < (G.target.r + 1.5) ** 2 && sp < maxSpeed;
  }
  function success(reward, text) {
    const lvlKey = M && M.contact;
    G.addMoney(reward);
    if (lvlKey) levels[lvlKey]++;
    stats.missions++;
    persist();
    G.bigText('GÖREV TAMAMLANDI', '+' + G.fmtMoney(reward) + (text ? ' · ' + text : ''), 'good', 3.5);
    G.sfx.success();
    endMission();
  }
  G.failMission = function (why) {
    if (!M) return;
    G.bigText('GÖREV BAŞARISIZ', why, 'bad', 3);
    G.sfx.fail();
    endMission();
  };
  function endMission() {
    if (M && M.cleanup) M.cleanup();
    M = null;
    clearTarget();
    G.setObjective('');
    G.onEvaded = null;
    G.contacts.forEach(c => { c.available = true; c.marker.visible = true; });
  }

  const MISSIONS = {
    kemal(lvl) {
      const dest = farSidewalkPoint(220, 420);
      const d = Math.hypot(dest.x - G.player.x, dest.z - G.player.z);
      return {
        contact: 'kemal',
        intro: [
          ['Kemal', lvl === 0 ? 'Sen yenisin değil mi? Bana hızlı bir şoför lazım.' : 'Yine iş var, hazır mısın?'],
          ['Kemal', 'Bu paketi zamanında götür. Sorma, açma, sadece götür.'],
          ['Kemal', 'Bir araç bul — kimin olduğu önemli değil.'],
        ],
        time: Math.round(d / 13 + 30 - Math.min(lvl, 5) * 2),
        start() { setTarget(dest.x, dest.z); },
        objective() { return G.player.car ? 'Paketi işaretli yere götür' : 'Bir araç bul (yaklaş ve Bin)'; },
        update() { if (atTarget()) success(350 + lvl * 150, 'Paket teslim edildi'); },
      };
    },
    selin(lvl) {
      // kavşaklardan geçen yarış rotası
      let [i, j] = G.nearestNode(G.player.x, G.player.z);
      let prev = null;
      const cps = [];
      const n = 6 + Math.min(lvl, 4);
      for (let k = 0; k < n * 2; k++) {
        const opts = G.neighbors(i, j).filter(q => !prev || q[0] !== prev[0] || q[1] !== prev[1]);
        const nx = G.pick(opts);
        prev = [i, j]; [i, j] = nx;
        if (k % 2 === 1) cps.push(G.node(i, j));
      }
      let len = Math.hypot(cps[0].x - G.player.x, cps[0].z - G.player.z);
      for (let k = 1; k < cps.length; k++) len += Math.hypot(cps[k].x - cps[k - 1].x, cps[k].z - cps[k - 1].z);
      let ci = 0;
      return {
        contact: 'selin',
        intro: [
          ['Selin', lvl === 0 ? 'Sokak yarışlarını duymuşsundur. Bakalım ne kadar hızlısın.' : 'Rövanş zamanı!'],
          ['Selin', 'Tüm kontrol noktalarından süre bitmeden geç. Hızlı bir araç seç.'],
        ],
        needCar: true,
        time: Math.round(len / (17 + Math.min(lvl, 5) * 1.2) + 12),
        start() { setTarget(cps[0].x, cps[0].z, 0x38bdf8, 5); },
        objective() { return G.player.car ? `Kontrol noktası ${ci + 1} / ${cps.length}` : 'Bir araca bin'; },
        update() {
          if (!G.player.car) return;
          if (atTarget(99)) {
            ci++;
            G.sfx.blip();
            if (ci >= cps.length) { success(500 + lvl * 200, 'Yarışı kazandın'); return; }
            setTarget(cps[ci].x, cps[ci].z, ci === cps.length - 1 ? 0xfacc15 : 0x38bdf8, 5);
          }
        },
      };
    },
    dayi(lvl) {
      if (lvl % 2 === 1) {
        // Araç çalıp boyahaneye getir
        let car = null;
        let stage = 0;
        return {
          contact: 'dayi',
          intro: [
            ['Dayı', 'Şehirde kırmızı bir spor araba park edilmiş. Sahibi bana borçlu.'],
            ['Dayı', 'Arabayı al, boyahaneye götür. Dikkat et, alarmı var — polis peşine düşer.'],
          ],
          time: 240,
          start() {
            const t = G.player.car || G.player;
            let s = curbSpot();
            for (let k = 0; k < 80; k++) {
              const d = Math.hypot(s.x - t.x, s.z - t.z);
              if (d > 180 && d < 380) break;
              s = curbSpot();
            }
            car = spawnParked(s.x, s.z, s.h, 'sport', 0xd61f2c);
            car.mission = true;
            setTarget(car.x, car.z, 0xef4444, 3);
          },
          objective() { return stage === 0 ? 'Kırmızı spor arabayı bul ve al' : 'Arabayı boyahaneye (B) götür'; },
          update() {
            if (!car || car.dead) { G.failMission('Araba hurdaya döndü'); return; }
            if (stage === 0) {
              if (G.target) { G.target.x = car.x; G.target.z = car.z; targetMarker.position.set(car.x, 0, car.z); }
              if (G.player.car === car) {
                stage = 1;
                setWanted(Math.max(G.wanted, 2));
                G.notify('Alarm çaldı! Polis geliyor.', 2.5);
                const g1 = G.places.garage.zone, g2 = G.places.garage2.zone;
                const d1 = G.dist2(car.x, car.z, g1.x, g1.z), d2 = G.dist2(car.x, car.z, g2.x, g2.z);
                const g = d1 < d2 ? g1 : g2;
                setTarget(g.x, g.z, 0xf59e0b, 4);
                G.onEvaded = null;
              }
            } else if (G.player.car === car && atTarget(10)) {
              success(1000 + lvl * 250, 'Araç teslim edildi');
            }
          },
          cleanup() { if (car) car.mission = false; },
        };
      }
      // Polisi atlat
      const stars = Math.min(2 + Math.floor(lvl / 2), 4);
      return {
        contact: 'dayi',
        intro: [
          ['Dayı', 'Adamlarım limanda iş çeviriyor. Polisi oyalaman lazım.'],
          ['Dayı', `Onları peşine tak, sonra izini kaybettir. ${stars} yıldız — sen bilirsin.`],
        ],
        time: 150 + stars * 20,
        start() {
          setWanted(stars);
          G.onEvaded = () => { if (M && M.contact === 'dayi') success(900 + lvl * 250, 'Polis oyalandı'); };
        },
        objective() { return 'Polisi atlat (izini kaybettir veya boyahaneye gir)'; },
        update() { },
      };
    },
    taksi(lvl) {
      let stage = 0;
      let passenger = null;
      let fare = 0;
      const pick = farSidewalkPoint(60, 160);
      return {
        contact: null,
        silent: true,
        needCar: true,
        time: 70,
        start() {
          setTarget(pick.x, pick.z, 0xfacc15, 3);
          passenger = G.makePerson({});
          passenger.mesh.position.set(pick.x, 0.25, pick.z);
          scene.add(passenger.mesh);
          G.notify('Taksi: yolcuyu al', 2);
        },
        objective() { return stage === 0 ? 'Taksi: yolcuyu al (yanında dur)' : 'Taksi: yolcuyu hedefe bırak'; },
        update(dt) {
          const c = G.player.car;
          if (!c || c.type !== 'taxi') { G.failMission('Taksiden indin'); return; }
          if (passenger) G.animPerson(passenger, 0, dt);
          if (stage === 0 && atTarget(3)) {
            stage = 1;
            scene.remove(passenger.mesh); passenger = null;
            const d = farSidewalkPoint(160, 380);
            fare = Math.round(60 + Math.hypot(d.x - c.x, d.z - c.z) * 0.6 + lvl * 10);
            M.timeLeft = Math.round(Math.hypot(d.x - c.x, d.z - c.z) / 11 + 20);
            setTarget(d.x, d.z, 0xfacc15, 3);
            G.notify('Yolcu bindi · Ücret ' + G.fmtMoney(fare), 2);
            G.sfx.blip();
          } else if (stage === 1 && atTarget(3)) {
            const tip = Math.round(M.timeLeft * 2);
            G.addMoney(fare + tip);
            levels.taksi++; persist();
            G.sfx.cash();
            G.bigText('YOLCU BIRAKILDI', '+' + G.fmtMoney(fare) + (tip ? ' (bahşiş ' + G.fmtMoney(tip) + ')' : ''), 'good', 2.5);
            const next = MISSIONS.taksi(levels.taksi);
            endMission();
            startMission(next);
          }
        },
        cleanup() { if (passenger) scene.remove(passenger.mesh); },
      };
    },
  };

  function startMission(def) {
    M = def;
    M.timeLeft = def.time;
    G.contacts.forEach(c => { c.available = false; c.marker.visible = false; });
    def.start();
  }
  function offerMission(ct) {
    const lvl = levels[ct.id] || 0;
    const def = MISSIONS[ct.id](lvl);
    G.paused = true;
    G.dialog(def.intro, () => {
      G.paused = false;
      startMission(def);
      G.bigText(ct.name.toLocaleUpperCase('tr'), 'Görev ' + (lvl + 1), '', 2);
    });
  }
  G.startTaxi = () => { if (!M) startMission(MISSIONS.taksi(levels.taksi)); };

  let contactCool = 0;
  function updateMissions(dt) {
    const p = G.player;
    const t = p.car || p;
    const time = performance.now() / 1000;
    G.contacts.forEach(c => {
      c.marker.children[0].rotation.y = time;
      c.person.mesh.rotation.y = Math.atan2(t.x - c.person.mesh.position.x, t.z - c.person.mesh.position.z);
    });
    if (targetMarker) targetMarker.children[0].rotation.y = time * 1.5;
    contactCool -= dt;
    if (!M) {
      if (contactCool <= 0) {
        for (const c of G.contacts) {
          if (G.dist2(t.x, t.z, c.x, c.z) < (p.car ? 16 : 6.25) && (!p.car || Math.abs(p.car.speed) < 4)) { contactCool = 4; offerMission(c); return; }
        }
      }
      if (p.car && p.car.type === 'taxi') G.setHint(G.isTouch ? 'Taksicilik: Korna düğmesine bas' : 'Taksicilik için H tuşuna bas');
      else G.setHint('');
      return;
    }
    G.setHint('');
    M.timeLeft -= dt;
    // GPS rotasını ara sıra güncelle
    G.gpsT = (G.gpsT || 0) - dt;
    if (G.target && G.gpsT <= 0) { G.gps = G.route(t.x, t.z, G.target.x, G.target.z); G.gpsT = 1; }
    G.setObjective(M.objective(), M.timeLeft);
    if (M.timeLeft <= 0) { G.failMission('Süre doldu'); return; }
    M.update(dt);
  }

  // ---------- Başlangıç ----------
  function spawnInitial() {
    const p = G.player;
    const k = G.contacts[0];
    p.x = k.x + 6; p.z = k.z - 1; p.heading = Math.PI;
    G.camYaw = Math.PI;
    // başlangıçta etrafa park etmiş araçlar
    const r = G.rng(5);
    for (let n = 0; n < 40; n++) {
      const s = curbSpot(r);
      if (Math.hypot(s.x - p.x, s.z - p.z) > 150) continue;
      if (G.cars.some(o => G.dist2(o.x, o.z, s.x, s.z) < 64)) continue;
      spawnParked(s.x, s.z, s.h);
    }
    // oyuncunun hemen yanında bir araç
    const b = G.blockBounds(3, 4);
    spawnParked(b.cx + 12, G.axis(4) + G.ROAD / 2 - 2.6, -Math.PI / 2, 'sport', 0x2563eb);
    for (let n = 0; n < G.trafficTarget; n++) spawnTrafficCar(30, 220);
    for (let n = 0; n < G.pedTarget + 12; n++) {
      const ped = G.makePerson({});
      scene.add(ped.mesh);
      ped.active = false; ped.mesh.visible = false;
      G.peds.push(ped);
    }
    for (let n = 0; n < G.pedTarget; n++) manageP(0);
  }

  // ---------- Döngü ----------
  let last = 0, acc = 0, frames = 0, fpsT = 0;
  G.fps = 0;
  function frame(now) {
    requestAnimationFrame(frame);
    const dt = Math.min(0.05, (now - last) / 1000 || 0.016);
    last = now;
    frames++; fpsT += dt;
    if (fpsT >= 1) { G.fps = frames; frames = 0; fpsT = 0; }
    if (!G.playing) { renderer.render(scene, camera); return; }
    G.readInput();
    handleActions();
    if (!G.paused) for (let k = 0; k < (G.timeScale || 1); k++) step(dt);
    renderer.render(scene, camera);
  }

  function step(dt) {
    G.hour = (G.hour + dt * 24 / 720) % 24;
    G.updateSky(G.hour, scene, sun, hemi);
    const t = G.player.car || G.player;
    sun.position.set(t.x + G.sunDir.x * 80, G.sunDir.y * 100, t.z + G.sunDir.z * 80);
    sun.target.position.set(t.x, 0, t.z);
    G.headlightMat.emissiveIntensity = 0.2 + G.nightU.value * 2.2;

    updatePlayer(dt);
    for (const c of G.cars) {
      if (c.driver === 'ai') G.trafficDrive(c, dt);
      else if (c.driver === 'police') {
        if (c.ai && c.ai.mode === 'chase' && G.wanted > 0) G.policeDrive(c, dt);
        else { if (!c.ai || c.ai.mode === 'chase') { const [a0, a1] = G.nearestNode(c.x, c.z); G.setLaneAI(c, [a0, a1], G.neighbors(a0, a1)[0]); } c.sirenOn = false; G.trafficDrive(c, dt); }
      } else if (c !== G.player.car) {
        c.drive(dt, { throttle: 0, steer: 0, handbrake: !c.dead && Math.abs(c.speed) < 3 });
      }
      if (c.burn > 0) { c.burn -= dt; if (Math.random() < dt * 14) puff(c.x + (Math.random() - 0.5) * 2, 1.4, c.z + (Math.random() - 0.5) * 2, Math.random() < 0.4 ? 0xff7a1a : 0x333333, 1.1, 1.6, 0, 2.5, 0); }
      c.sync(dt, G.nightU.value);
    }
    collideCars(dt);
    carsHitPeds();
    for (const pd of G.peds) if (pd.active) G.pedUpdate(pd, dt);
    managePolice(dt);
    G.heliUpdate(G.heli, dt, G.wanted >= 3);
    updateWanted(dt);
    updateGarage(dt);
    updatePickups(dt);
    updateMissions(dt);
    G.trafficTick = (G.trafficTick || 0) + 1;
    if (G.trafficTick % 10 === 0) { manageTraffic(); manageP(dt); }
    updateFx(dt);
    if (flash.t > 0) {
      flash.t -= dt;
      const k = 1 - flash.t / 0.6;
      flash.scale.setScalar(2 + k * 9);
      flash.material.opacity = Math.max(0, 0.9 * (1 - k));
      if (flash.t <= 0) flash.visible = false;
    }
    // oyuncu aracının farı (gece)
    const pc = G.player.car;
    headSpot.intensity = pc && G.nightU.value > 0.3 ? 40 * G.nightU.value : 0;
    if (pc) {
      headSpot.position.set(pc.x + pc.fx * 2.4, 1.2, pc.z + pc.fz * 2.4);
      headSpot.target.position.set(pc.x + pc.fx * 20, 0, pc.z + pc.fz * 20);
    }
    updateCamera(dt);
    G.updateHud(dt);
    $('bust').style.opacity = G.clamp(G.bustProgress || 0, 0, 1);
    saveT += dt;
    if (saveT > 10) { saveT = 0; persist(); }
  }
  let saveT = 0;

  function handleActions() {
    const I = G.input;
    while (I.actions.length) {
      const a = I.actions.shift();
      if (a === 'pause') { togglePause(); continue; }
      if (G.dialogOpen()) { if (a === 'enter' || a === 'punch' || a === 'skip') G.dialogNext(); continue; }
      if (G.paused) continue;
      if (a === 'enter') { if (G.player.car) exitCar(false); else if (!enterCar()) G.notify('Yakında araç yok', 1); }
      else if (a === 'punch') punch();
      else if (a === 'horn') {
        if (G.player.car) {
          G.sfx.honk(G.player.car);
          if (G.player.car.type === 'taxi' && !M) G.startTaxi();
          for (const pd of G.peds) if (pd.active && G.dist2(pd.x, pd.z, G.player.x, G.player.z) < 150) pd.scare = 3;
        }
      } else if (a === 'camreset') { G.camYaw = G.player.car ? G.player.car.heading : G.player.heading; }
    }
    // dokunmatik: koşma/el freni düğmesi aynı yerde
    I.handbrake = I.handbrake && !!G.player.car;
  }

  // ---------- Duraklat menüsü ----------
  function togglePause(force) {
    if (G.dialogOpen()) return;
    const on = force != null ? force : !G.menuOpen;
    G.menuOpen = on;
    G.paused = on;
    $('menu').hidden = !on;
    if (on) {
      $('m-quality').textContent = 'Grafik: ' + (G.quality === 'high' ? 'Yüksek' : 'Düşük');
      $('m-sound').textContent = 'Ses: ' + (G.muted ? 'Kapalı' : 'Açık');
      $('m-stats').textContent = `Görev: ${stats.missions} · Çalınan araç: ${stats.stolen} · Yakalanma: ${stats.busted} · ${G.fps} FPS`;
      G.sfx.engine(false, 0); G.sfx.siren(0);
      G.sfx.suspend();
      if (document.pointerLockElement) document.exitPointerLock();
    } else G.sfx.init();
  }
  G.onBack = () => { if (!G.playing) return false; if (G.dialogOpen()) G.dialogNext(); else togglePause(); return true; };
  G.vibrate = ms => {
    try {
      if (window.AndroidGame && window.AndroidGame.vibrate) window.AndroidGame.vibrate(ms);
      else if (navigator.vibrate) navigator.vibrate(ms);
    } catch (e) { /* yok say */ }
  };

  // ---------- Başlat ----------
  function boot() {
    initRenderer();
    G.buildWorld(scene);
    initFx();
    initFlash();
    G.player = makePlayer();
    G.heli = G.makeHeli(scene);
    initContacts();
    initPickups();
    G.initHud();
    spawnInitial();
    G.updateSky(G.hour, scene, sun, hemi);
    updateCamera(0.016);
    G.updateHud(0);
    requestAnimationFrame(frame);

    $('btn-play').addEventListener('click', () => {
      G.sfx.init();
      $('title').hidden = true;
      G.playing = true;
      if (!G.save.get('intro', false)) {
        G.save.set('intro', true);
        G.paused = true;
        G.dialog([
          ['Liman Şehri', 'Hoş geldin! Şehirde iş arayan herkes önce Kemal\'e uğrar.'],
          ['İpucu', G.isTouch
            ? 'Sol taraf: yürü / sür. Sağ tarafı kaydır: kamerayı çevir. Bin düğmesiyle araca bin.'
            : 'WASD: yürü / sür · Fare: kamera · E: araca bin/in · Boşluk: el freni · Sol tık: yumruk · H: korna'],
          ['İpucu', 'Haritadaki harfler görev verenleri gösterir: K, S ve D. Turuncu daireye gir.'],
        ], () => { G.paused = false; });
      }
      if (G.isAndroidApp && window.AndroidGame.fullscreen) window.AndroidGame.fullscreen();
    });
    $('m-resume').addEventListener('click', () => togglePause(false));
    $('b-pause').addEventListener('click', () => togglePause(true));
    $('m-quality').addEventListener('click', () => {
      G.quality = G.quality === 'high' ? 'low' : 'high';
      G.save.set('quality', G.quality);
      applyQuality();
      // gölge açma/kapama malzemelerin yeniden derlenmesini gerektirir
      scene.traverse(o => { if (o.material) o.material.needsUpdate = true; });
      $('m-quality').textContent = 'Grafik: ' + (G.quality === 'high' ? 'Yüksek' : 'Düşük');
    });
    $('m-sound').addEventListener('click', () => {
      G.sfx.setMuted(!G.muted);
      $('m-sound').textContent = 'Ses: ' + (G.muted ? 'Kapalı' : 'Açık');
    });
    $('m-reset').addEventListener('click', () => {
      if (!confirm('Para ve görev ilerlemesi sıfırlansın mı?')) return;
      ['money', 'levels', 'stats', 'intro'].forEach(k => G.save.set(k, null));
      try { localStorage.removeItem('ls.money'); localStorage.removeItem('ls.levels'); localStorage.removeItem('ls.stats'); localStorage.removeItem('ls.intro'); } catch (e) { /* yok say */ }
      location.reload();
    });
    $('loading').hidden = true;
  }

  // Test ve hata ayıklama
  window.__game = {
    G,
    tp(x, z) { const p = G.player; if (p.car) { p.car.x = x; p.car.z = z; } p.x = x; p.z = z; },
    enter: enterCar, exit: () => exitCar(true),
    spawn(type) { const p = G.player; const c = addCar(type, p.x + 4, p.z, 0); c.driver = null; return c.id; },
    wanted: setWanted,
    mission(id) { const ct = G.contacts.find(c => c.id === id); offerMission(ct); },
    get m() { return M; },
    state() {
      const p = G.player;
      return {
        x: p.x, z: p.z, inCar: !!p.car, carType: p.car && p.car.type, speed: p.car ? p.car.speed : 0, health: p.health,
        wanted: G.wanted, money: G.money, cars: G.cars.length, police: G.cars.filter(c => c.type === 'police' && c.ai && c.ai.mode === 'chase').length,
        peds: G.peds.filter(q => q.active).length, mission: M ? (M.contact || 'taksi') : null, hour: G.hour, fps: G.fps,
        calls: renderer.info.render.calls, tris: renderer.info.render.triangles,
      };
    },
  };

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot); else boot();
})();
