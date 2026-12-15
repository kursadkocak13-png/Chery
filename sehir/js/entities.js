/* Liman Şehri – araç ve insan modelleri, araç fiziği */
(function () {
  'use strict';
  const G = window.G;
  const T = THREE;

  const matCache = new Map();
  const lam = (c, extra) => {
    const k = c + (extra ? JSON.stringify(extra) : '');
    if (!matCache.has(k)) matCache.set(k, new T.MeshLambertMaterial(Object.assign({ color: c }, extra || {})));
    return matCache.get(k);
  };
  G.lam = lam;

  // ---------- Araç türleri ----------
  // maxSpeed m/s, acc m/s², grip (yanal kayma sönümü), mass (çarpışma)
  G.CAR_TYPES = {
    sedan: { name: 'Sedan', maxSpeed: 34, acc: 11, brake: 26, steer: 0.62, grip: 7, len: 4.4, wid: 2.0, mass: 1, hp: 100 },
    sport: { name: 'Spor', maxSpeed: 48, acc: 17, brake: 32, steer: 0.58, grip: 8, len: 4.4, wid: 2.0, mass: 0.9, hp: 80 },
    van: { name: 'Minibüs', maxSpeed: 27, acc: 8, brake: 20, steer: 0.55, grip: 6, len: 5.2, wid: 2.2, mass: 1.6, hp: 140 },
    taxi: { name: 'Taksi', maxSpeed: 33, acc: 11, brake: 26, steer: 0.62, grip: 7, len: 4.4, wid: 2.0, mass: 1, hp: 100 },
    police: { name: 'Polis', maxSpeed: 42, acc: 15, brake: 30, steer: 0.62, grip: 8, len: 4.6, wid: 2.0, mass: 1.2, hp: 150 },
  };
  const CAR_COLORS = [0xc0392b, 0x2e86c1, 0xf1c40f, 0x27ae60, 0xecf0f1, 0x2c3e50, 0x8e44ad, 0xd35400, 0x7f8c8d, 0x16a085, 0x1b1b1b, 0xa93226];

  // ---------- Parçaları tek geometride birleştir (çizim çağrısını azaltır) ----------
  const tmpM = new T.Matrix4();
  const tmpC = new T.Color();
  /** parts: [[geometry, renk, x, y, z, (rotX), (rotZ)]] → köşe renkli tek BufferGeometry */
  G.merge = function (parts) {
    const pos = [], nor = [], colr = [];
    for (const [geo0, color, x, y, z, rx, rz] of parts) {
      const geo = geo0.index ? geo0.toNonIndexed() : geo0.clone();
      tmpM.makeRotationFromEuler(new T.Euler(rx || 0, 0, rz || 0));
      tmpM.setPosition(x, y, z);
      geo.applyMatrix4(tmpM);
      const P = geo.attributes.position.array, N = geo.attributes.normal.array;
      tmpC.setHex(color).convertSRGBToLinear();
      for (let i = 0; i < P.length; i += 3) {
        pos.push(P[i], P[i + 1], P[i + 2]);
        nor.push(N[i], N[i + 1], N[i + 2]);
        colr.push(tmpC.r, tmpC.g, tmpC.b);
      }
    }
    const g = new T.BufferGeometry();
    g.setAttribute('position', new T.Float32BufferAttribute(pos, 3));
    g.setAttribute('normal', new T.Float32BufferAttribute(nor, 3));
    g.setAttribute('color', new T.Float32BufferAttribute(colr, 3));
    g.computeBoundingSphere();
    return g;
  };
  G.vcMat = new T.MeshLambertMaterial({ vertexColors: true });

  const wheelGeo = new T.CylinderGeometry(0.42, 0.42, 0.34, 10);
  const box = (w, h, d) => new T.BoxGeometry(w, h, d);
  const GLASS = 0x1d2733, BLACK = 0x151515;
  const head = lam(0xfff6d8, { emissive: 0xfff1c2, emissiveIntensity: 0.2 });
  G.headlightMat = head;
  const sirenRed = new T.MeshLambertMaterial({ color: 0x550000, emissive: 0xff0000, emissiveIntensity: 0 });
  const sirenBlue = new T.MeshLambertMaterial({ color: 0x000055, emissive: 0x1a5bff, emissiveIntensity: 0 });

  G.makeCar = function (type, color) {
    const s = G.CAR_TYPES[type];
    if (color == null) color = type === 'taxi' ? 0xf4c20d : type === 'police' ? 0xf2f2f2 : G.pick(CAR_COLORS);
    const g = new T.Group();
    const L = s.len, W = s.wid;
    const parts = [];
    const add = (geo, c, x, y, z, rx, rz) => parts.push([geo, c, x, y, z, rx, rz]);
    const van = type === 'van';
    if (van) {
      add(box(W, 1.9, L), color, 0, 1.4, 0);
      add(box(W * 0.98, 0.7, 0.1), GLASS, 0, 1.9, L / 2 + 0.01);
      add(box(W + 0.02, 0.55, L * 0.55), GLASS, 0, 1.95, 0.4);
    } else {
      const low = type === 'sport';
      add(box(W, low ? 0.6 : 0.75, L), color, 0, low ? 0.68 : 0.78, 0);
      const cy = low ? 1.2 : 1.45, cz = low ? -0.35 : -0.25;
      add(box(W * 0.86, low ? 0.5 : 0.66, L * (low ? 0.42 : 0.5)), color, 0, cy, cz);
      add(box(W * 0.88, low ? 0.4 : 0.52, 0.06), GLASS, 0, cy, cz + L * (low ? 0.21 : 0.25) + 0.02);
      add(box(W * 0.88, low ? 0.4 : 0.5, 0.06), GLASS, 0, cy, cz - L * (low ? 0.21 : 0.25) - 0.02);
      add(box(W * 0.875, low ? 0.36 : 0.46, L * (low ? 0.36 : 0.44)), GLASS, 0, cy, cz);
      if (type === 'police') add(box(W + 0.02, 0.4, L * 0.5), BLACK, 0, 0.82, 0);
      if (type === 'taxi') add(box(0.8, 0.28, 0.4), 0xffd400, 0, 1.92, -0.2);
    }
    // Tekerlekler (gövdeyle birleşik)
    const wy = 0.42, wx = W / 2 - 0.12, wz = L / 2 - 0.85;
    [[-wx, wz], [wx, wz], [-wx, -wz], [wx, -wz]].forEach(([x, z]) => add(wheelGeo, BLACK, x, wy, z, 0, Math.PI / 2));
    const body = new T.Mesh(G.merge(parts), G.vcMat);
    body.castShadow = true;
    g.add(body);

    const ly = van ? 0.95 : 0.85;
    const heads = new T.Mesh(G.merge([[box(0.45, 0.22, 0.06), 0xffffff, -W / 2 + 0.35, ly, L / 2 + 0.01], [box(0.45, 0.22, 0.06), 0xffffff, W / 2 - 0.35, ly, L / 2 + 0.01]]), head);
    g.add(heads);
    const brakeMat = new T.MeshLambertMaterial({ color: 0x7a0b0b, emissive: 0xff1a1a, emissiveIntensity: 0.15 });
    const by = van ? 0.95 : 0.88;
    g.add(new T.Mesh(G.merge([[box(0.45, 0.2, 0.06), 0xffffff, -W / 2 + 0.35, by, -L / 2 - 0.01], [box(0.45, 0.2, 0.06), 0xffffff, W / 2 - 0.35, by, -L / 2 - 0.01]]), brakeMat));

    // Tepe lambası (polis): yanıp sönmesi için araç başına ayrı malzeme
    let siren = null;
    if (type === 'police') {
      const red = sirenRed.clone(), blue = sirenBlue.clone();
      const r = new T.Mesh(box(0.6, 0.22, 0.36), red); r.position.set(-0.36, 1.9, -0.2);
      const b = new T.Mesh(box(0.6, 0.22, 0.36), blue); b.position.set(0.36, 1.9, -0.2);
      g.add(r, b);
      siren = { red, blue };
    }

    // Gölge lekesi (gölgeler kapalıyken de yere oturmuş görünsün)
    const blob = new T.Mesh(new T.PlaneGeometry(W + 0.6, L + 0.6), G.blobMat);
    blob.rotation.x = -Math.PI / 2; blob.position.y = 0.03;
    g.add(blob);

    return { mesh: g, body, brakeMat, siren, color };
  };

  G.blobMat = new T.MeshBasicMaterial({ color: 0x000000, transparent: true, opacity: 0.28, depthWrite: false });
  G.burntMat = new T.MeshLambertMaterial({ color: 0x1c1c1c });

  // ---------- Araç ----------
  let carId = 0;
  class Car {
    constructor(type, x, z, heading, color) {
      this.id = ++carId;
      this.type = type;
      this.spec = G.CAR_TYPES[type];
      const m = G.makeCar(type, color);
      Object.assign(this, m);
      this.x = x; this.z = z; this.y = 0;
      this.heading = heading;
      this.speed = 0;
      this.lat = 0;          // yanal hız (kayma)
      this.steer = 0;
      this.health = this.spec.hp;
      this.driver = null;    // 'player' | 'ai' | 'police' | null
      this.dead = false;
      this.braking = false;
      this.ai = null;
      this.lastHitBy = null;
      this.hitCooldown = 0;
      this.smokeT = 0;
      this.mesh.position.set(x, 0, z);
      this.mesh.rotation.y = heading;
    }

    get fx() { return Math.sin(this.heading); }
    get fz() { return Math.cos(this.heading); }

    /** ctrl: {throttle -1..1, steer -1..1, handbrake} */
    drive(dt, ctrl) {
      const s = this.spec;
      const dead = this.dead || this.health <= 0;
      let th = dead ? 0 : ctrl.throttle;
      this.braking = false;
      // Gaz / fren / geri
      if (th > 0) {
        if (this.speed < -0.5) { this.speed += s.brake * dt; this.braking = true; }
        else this.speed += th * s.acc * (1 - Math.max(0, this.speed) / s.maxSpeed * 0.85) * dt;
      } else if (th < 0) {
        if (this.speed > 0.5) { this.speed -= s.brake * -th * dt; this.braking = true; }
        else this.speed += th * s.acc * 0.6 * dt;
      }
      if (ctrl.handbrake) { this.speed -= Math.sign(this.speed) * Math.min(Math.abs(this.speed), 12 * dt); this.braking = true; }
      // Sürtünme
      const drag = 0.12 * this.speed * Math.abs(this.speed) / s.maxSpeed + (th === 0 ? 2.2 : 0.3) * Math.sign(this.speed);
      if (Math.abs(this.speed) < Math.abs(drag * dt)) this.speed = 0; else this.speed -= drag * dt;
      this.speed = G.clamp(this.speed, -s.maxSpeed * 0.35, s.maxSpeed);

      // Direksiyon: hızlandıkça daha az döner
      const target = (dead ? 0 : ctrl.steer) * s.steer * (1 - 0.55 * G.clamp(Math.abs(this.speed) / s.maxSpeed, 0, 1));
      this.steer = G.damp(this.steer, target, 10, dt);
      const wb = s.len * 0.62;
      const yaw = (this.speed / wb) * Math.tan(this.steer);
      this.heading = G.wrap(this.heading + yaw * dt);
      // El freniyle drift: yanal kayma oluşur
      const grip = ctrl.handbrake ? 1.4 : s.grip;
      this.lat += -yaw * this.speed * (ctrl.handbrake ? 0.35 : 0.08) * dt;
      this.lat *= Math.exp(-grip * dt);
      this.lat = G.clamp(this.lat, -14, 14);

      const fx = Math.sin(this.heading), fz = Math.cos(this.heading);
      this.x += (fx * this.speed - fz * this.lat) * dt;
      this.z += (fz * this.speed + fx * this.lat) * dt;
      this.hitCooldown = Math.max(0, this.hitCooldown - dt);
      return this.collideWorld();
    }

    /** Binalarla çarpışma: ön ve arka daire. Dönüş: çarpma şiddeti (m/s) */
    collideWorld() {
      const s = this.spec;
      const fx = Math.sin(this.heading), fz = Math.cos(this.heading);
      const off = s.len / 2 - s.wid / 2;
      const r = s.wid / 2 + 0.05;
      let impact = 0;
      for (const sgn of [1, -1]) {
        const p = { x: this.x + fx * off * sgn, z: this.z + fz * off * sgn };
        const h = G.pushOut(p, r);
        if (!h) continue;
        this.x += p.x - (this.x + fx * off * sgn);
        this.z += p.z - (this.z + fz * off * sgn);
        // hızın duvara dik bileşeni
        const vx = fx * this.speed - fz * this.lat, vz = fz * this.speed + fx * this.lat;
        const vn = -(vx * h.nx + vz * h.nz);
        if (vn > 0) {
          impact = Math.max(impact, vn);
          const along = fx * h.nx + fz * h.nz; // ileri yön duvara ne kadar dik
          this.speed *= Math.abs(along) > 0.7 ? -0.25 : 0.6;
          this.lat *= 0.3;
        }
      }
      if (impact > 6) this.damage(impact * 1.6);
      return impact;
    }

    /** Rengi değiştir (boyahane) veya yanmış görünüm (color = null) */
    repaint(color) {
      const parent = this.mesh.parent;
      if (color == null) {
        this.body.material = G.burntMat;
        return;
      }
      const m = G.makeCar(this.type, color);
      if (parent) { parent.remove(this.mesh); parent.add(m.mesh); }
      this.mesh = m.mesh; this.body = m.body; this.brakeMat = m.brakeMat; this.siren = m.siren; this.color = m.color;
      this.mesh.position.set(this.x, this.y, this.z);
      this.mesh.rotation.y = this.heading;
    }

    damage(n) {
      if (this.dead) return;
      this.health -= n;
      if (this.health <= 0) { this.health = 0; G.explodeCar && G.explodeCar(this); }
    }

    sync(dt, night) {
      const y = G.onRoad(this.x, this.z) ? 0 : 0.25;
      this.y = G.damp(this.y, y, 12, dt);
      this.mesh.position.set(this.x, this.y, this.z);
      this.mesh.rotation.y = this.heading + (this.lat * 0.004);
      this.brakeMat.emissiveIntensity = this.braking ? 1.6 : (night > 0.3 && this.driver ? 0.55 : 0.12);
      if (this.siren) {
        const on = this.sirenOn;
        const t = performance.now() / 1000;
        const ph = Math.floor(t * 6) % 2;
        this.siren.red.emissiveIntensity = on ? (ph ? 3 : 0.2) : 0;
        this.siren.blue.emissiveIntensity = on ? (ph ? 0.2 : 3) : 0;
      }
    }
  }
  G.Car = Car;

  // ---------- İnsanlar ----------
  const SKINS = [0xf1c27d, 0xe0ac69, 0xc68642, 0x8d5524, 0xffdbac];
  const SHIRTS = [0xe74c3c, 0x3498db, 0x2ecc71, 0xf39c12, 0x9b59b6, 0x1abc9c, 0xecf0f1, 0x34495e, 0xd35400, 0xc0392b, 0x7f8c8d];
  const PANTS = [0x2c3e50, 0x34495e, 0x1f2a36, 0x5d4037, 0x3e4a59, 0x22313f, 0x6d6d6d];
  const HAIR = [0x1b1b1b, 0x3b2a1a, 0x6b4a2b, 0xb08d57, 0x8a8a8a];
  const limbG = box(0.24, 0.8, 0.24);
  const handG = box(0.2, 0.2, 0.2);
  const torso = box(0.62, 0.78, 0.34);
  const headG = box(0.4, 0.42, 0.4);
  const hairG = box(0.42, 0.14, 0.42);
  const capG = box(0.46, 0.12, 0.6);

  G.makePerson = function (opt = {}) {
    const g = new T.Group();
    const skin = opt.skin != null ? opt.skin : G.pick(SKINS);
    const shirt = opt.shirt != null ? opt.shirt : G.pick(SHIRTS);
    const pants = opt.pants != null ? opt.pants : G.pick(PANTS);
    const hair = opt.hair != null ? opt.hair : G.pick(HAIR);
    const parts = [[torso, shirt, 0, 1.22, 0], [headG, skin, 0, 1.84, 0], [hairG, hair, 0, 2.08, -0.01]];
    if (opt.cap) parts.push([capG, opt.cap, 0, 2.12, 0.06]);
    const body = new T.Mesh(G.merge(parts), G.vcMat);
    body.castShadow = true;
    g.add(body);
    // uzuvlar: omuz/kalça ekseninde döner
    const legGeo = G.merge([[limbG, pants, 0, -0.4, 0]]);
    const armGeo = G.merge([[limbG, shirt, 0, -0.4, 0], [handG, skin, 0, -0.86, 0]]);
    const mk = (geo, x, y) => { const m = new T.Mesh(geo, G.vcMat); m.position.set(x, y, 0); m.castShadow = true; g.add(m); return m; };
    const legL = mk(legGeo, -0.15, 0.82), legR = mk(legGeo, 0.15, 0.82);
    const armL = mk(armGeo, -0.43, 1.58), armR = mk(armGeo, 0.43, 1.58);
    const blob = new T.Mesh(blobGeo, G.blobMat);
    blob.rotation.x = -Math.PI / 2; blob.position.y = 0.04;
    g.add(blob);
    return { mesh: g, body, legL, legR, armL, armR, phase: Math.random() * 6, shirt };
  };
  const blobGeo = new T.CircleGeometry(0.45, 10);

  /** Yürüme animasyonu: hız (m/s) */
  G.animPerson = function (p, speed, dt) {
    const sw = G.clamp(speed / 7, 0, 1);
    p.phase += dt * (3 + speed * 1.6);
    const a = Math.sin(p.phase) * (0.25 + 0.6 * sw) * (speed > 0.2 ? 1 : 0);
    p.legL.rotation.x = a; p.legR.rotation.x = -a;
    p.armL.rotation.x = -a * 0.9; p.armR.rotation.x = a * 0.9;
  };
  G.punchPose = function (p, t) {
    // t 0..1 sağ kol öne
    p.armR.rotation.x = -Math.sin(t * Math.PI) * 1.7;
  };
})();
