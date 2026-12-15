/* Liman Şehri – yapay zekâ: trafik, yayalar, polis, helikopter */
(function () {
  'use strict';
  const G = window.G;
  const T = THREE;

  G.cars = [];     // tüm araçlar (trafik, park, polis, oyuncunun)
  G.peds = [];

  // ---------- Trafik ----------
  const lp = {};
  G.setLaneAI = function (car, a, b, mode = 'traffic') {
    car.ai = { mode, a, b, wait: 0, stuck: 0, rev: 0, cruise: 10 + Math.random() * 4, honk: 0 };
  };

  function segT(car, a, b) {
    const A = G.node(a[0], a[1]), B = G.node(b[0], b[1]);
    const dx = Math.sign(B.x - A.x), dz = Math.sign(B.z - A.z);
    return ((car.x - A.x) * dx + (car.z - A.z) * dz) / G.CELL;
  }

  function nextNode(a, b) {
    const opts = G.neighbors(b[0], b[1]).filter(n => !(n[0] === a[0] && n[1] === a[1]));
    // düz gitmeyi biraz daha sık seç
    const dx = b[0] - a[0], dz = b[1] - a[1];
    const straight = opts.find(n => n[0] - b[0] === dx && n[1] - b[1] === dz);
    if (straight && Math.random() < 0.5) return straight;
    return opts.length ? G.pick(opts) : a;
  }

  /** Önünde engel var mı (araç, oyuncu, yaya). Dönüş: engele mesafe veya Infinity */
  function obstacleAhead(car, range) {
    const fx = car.fx, fz = car.fz;
    let best = Infinity;
    const test = (ox, oz, w) => {
      const rx = ox - car.x, rz = oz - car.z;
      const f = rx * fx + rz * fz;
      if (f <= 0 || f > range) return;
      const side = Math.abs(rx * fz - rz * fx);
      if (side < w) best = Math.min(best, f);
    };
    for (const o of G.cars) if (o !== car && !o.hidden) test(o.x, o.z, 2.3);
    const p = G.player;
    if (p && !p.car) test(p.x, p.z, 1.6);
    for (const pd of G.peds) if (pd.active && pd.state !== 'walk') test(pd.x, pd.z, 1.5);
    return best;
  }

  function steerTo(car, tx, tz) {
    const want = Math.atan2(tx - car.x, tz - car.z);
    return G.wrap(want - car.heading);
  }

  G.trafficDrive = function (car, dt) {
    const ai = car.ai;
    let t = segT(car, ai.a, ai.b);
    if (t > 1 - 10 / G.CELL) {
      const c = nextNode(ai.a, ai.b);
      ai.a = ai.b; ai.b = c;
      t = segT(car, ai.a, ai.b);
    }
    G.lanePos(ai.a, ai.b, Math.min(t + 9 / G.CELL, 1.1), lp);
    const diff = steerTo(car, lp.x, lp.z);
    let target = ai.cruise;
    if (t > 0.8 || t < 0.12) target = Math.min(target, 8);
    if (Math.abs(diff) > 0.35) target = Math.min(target, 6);
    const obs = obstacleAhead(car, 5 + Math.max(0, car.speed) * 0.9);
    if (obs < Infinity && ai.wait < 6) {
      target = obs < 5 ? 0 : Math.min(target, (obs - 4) * 0.8);
      ai.wait += dt;
      if (ai.wait > 2 && ai.honk <= 0) { ai.honk = 4; G.sfx && G.sfx.honk(car); }
    } else {
      ai.wait = obs < Infinity ? ai.wait + dt : 0;
      if (ai.wait > 8) ai.wait = 0;
    }
    ai.honk -= dt;
    let throttle = car.speed < target - 0.5 ? 1 : car.speed > target + 1 ? -0.8 : 0;
    if (target === 0) throttle = car.speed > 0.3 ? -1 : 0;
    car.drive(dt, { throttle, steer: G.clamp(diff * 2.2, -1, 1), handbrake: false });
  };

  // ---------- Polis ----------
  G.policeDrive = function (car, dt) {
    const ai = car.ai;
    const p = G.player;
    const target = p.car || p;
    const vx = p.car ? p.car.fx * p.car.speed : 0, vz = p.car ? p.car.fz * p.car.speed : 0;
    const tx = target.x + vx * 0.6, tz = target.z + vz * 0.6;
    const d = Math.hypot(tx - car.x, tz - car.z);
    ai.losT = (ai.losT || 0) - dt;
    if (ai.losT <= 0) { ai.los = G.rayFrac(car.x, car.z, target.x, target.z, 2) >= 1; ai.losT = 0.3; }
    let gx = tx, gz = tz;
    ai.slow = false;
    if (!(d < 60 && ai.los)) {
      ai.routeT = (ai.routeT || 0) - dt;
      if (ai.routeT <= 0 || !ai.path) {
        ai.path = G.route(car.x, car.z, target.x, target.z); ai.pi = 0; ai.routeT = 1;
        // ilk kavşağı zaten geçtiysek (sonrakine doğru gidiyorsak) atla
        if (ai.path.length > 1) {
          const n0 = G.node(ai.path[0][0], ai.path[0][1]), n1 = G.node(ai.path[1][0], ai.path[1][1]);
          if ((car.x - n0.x) * (n1.x - n0.x) + (car.z - n0.z) * (n1.z - n0.z) > 0) ai.pi = 1;
        }
      }
      while (ai.pi < ai.path.length - 1) {
        const n = G.node(ai.path[ai.pi][0], ai.path[ai.pi][1]);
        if (Math.hypot(n.x - car.x, n.z - car.z) < 16) ai.pi++; else break;
      }
      const n = G.node(ai.path[ai.pi][0], ai.path[ai.pi][1]);
      gx = n.x; gz = n.z;
      // virajdan önce yavaşla
      const dn = Math.hypot(n.x - car.x, n.z - car.z);
      if (ai.pi < ai.path.length - 1 && dn < 34) {
        const m = G.node(ai.path[ai.pi + 1][0], ai.path[ai.pi + 1][1]);
        const turn = Math.abs(G.wrap(Math.atan2(m.x - n.x, m.z - n.z) - Math.atan2(n.x - car.x, n.z - car.z)));
        if (turn > 0.8) ai.slow = car.speed > 15;
      }
    }
    const diff = steerTo(car, gx, gz);
    let throttle = 1;
    if ((Math.abs(diff) > 1.0 && car.speed > 12) || ai.slow) throttle = -0.7;
    // oyuncu yavaşsa yanına yanaş
    const pSpeed = p.car ? Math.abs(p.car.speed) : 0;
    if (d < 9 && pSpeed < 4) throttle = car.speed > 1 ? -1 : 0;
    let steer = G.clamp(diff * 2.4, -1, 1);
    // takılma: geri manevra
    if (ai.rev > 0) { ai.rev -= dt; throttle = -1; steer = -ai.revSteer; }
    else if (throttle > 0 && Math.abs(car.speed) < 1.2) {
      ai.stuck += dt;
      if (ai.stuck > 1.2) { ai.rev = 1.1; ai.revSteer = steer || 1; ai.stuck = 0; }
    } else ai.stuck = 0;
    car.sirenOn = true;
    car.drive(dt, { throttle, steer, handbrake: false });
  };

  // ---------- Yayalar ----------
  function rectPoint(b, s, out) {
    const x0 = b.x0 + 2, z0 = b.z0 + 2, x1 = b.x1 - 2, z1 = b.z1 - 2;
    const w = x1 - x0, d = z1 - z0, P = 2 * (w + d);
    s = ((s % P) + P) % P;
    if (s < w) { out.x = x0 + s; out.z = z0; out.h = Math.PI / 2; }
    else if (s < w + d) { out.x = x1; out.z = z0 + (s - w); out.h = 0; }
    else if (s < 2 * w + d) { out.x = x1 - (s - w - d); out.z = z1; out.h = -Math.PI / 2; }
    else { out.x = x0; out.z = z1 - (s - 2 * w - d); out.h = Math.PI; }
    out.P = P;
    return out;
  }
  function nearestPerimeter(b, x, z) {
    const x0 = b.x0 + 2, z0 = b.z0 + 2, x1 = b.x1 - 2, z1 = b.z1 - 2;
    const w = x1 - x0, d = z1 - z0;
    const cx = G.clamp(x, x0, x1), cz = G.clamp(z, z0, z1);
    const dl = cx - x0, dr = x1 - cx, dt = cz - z0, db = z1 - cz;
    const m = Math.min(dl, dr, dt, db);
    if (m === dt) return cx - x0;
    if (m === dr) return w + (cz - z0);
    if (m === db) return w + d + (x1 - cx);
    return 2 * w + d + (z1 - cz);
  }
  G.blockAt = (x, z) => {
    const i = G.clamp(Math.floor((x - G.OFF) / G.CELL), 0, G.N - 1);
    const j = G.clamp(Math.floor((z - G.OFF) / G.CELL), 0, G.N - 1);
    return G.blocks[i * G.N + j];
  };

  const rp = {};
  G.spawnPed = function (ped, b) {
    ped.block = b;
    ped.s = Math.random() * 400;
    ped.dir = Math.random() < 0.5 ? 1 : -1;
    rectPoint(b, ped.s, rp);
    ped.x = rp.x; ped.z = rp.z; ped.y = 0.25;
    ped.state = 'walk';
    ped.speed = 1.1 + Math.random() * 0.5;
    ped.vx = ped.vz = ped.vy = 0;
    ped.mesh.rotation.set(0, 0, 0);
    ped.mesh.visible = true;
    ped.active = true;
    ped.knock = 0;
  };

  G.pedUpdate = function (ped, dt) {
    const pl = G.player;
    let moveSpeed = 0;
    if (ped.state === 'walk') {
      ped.s += ped.dir * ped.speed * dt;
      rectPoint(ped.block, ped.s, rp);
      ped.x = rp.x; ped.z = rp.z;
      ped.heading = rp.h + (ped.dir < 0 ? Math.PI : 0);
      moveSpeed = ped.speed;
      // tehlike: yakında hızlı araç ya da kovalamaca
      const danger = (G.wanted >= 2 && G.dist2(ped.x, ped.z, pl.x, pl.z) < 900) || ped.scare > 0;
      if (danger) { ped.state = 'flee'; ped.fleeT = 5 + Math.random() * 3; }
    } else if (ped.state === 'flee' || ped.state === 'return') {
      if (ped.state === 'flee') {
        const ax = ped.x - pl.x, az = ped.z - pl.z;
        const want = Math.atan2(ax, az) + Math.sin(ped.phase * 0.3) * 0.4;
        ped.heading = G.damp(ped.heading, ped.heading + G.wrap(want - ped.heading), 6, dt);
        moveSpeed = 5;
        ped.fleeT -= dt;
        if (ped.fleeT <= 0) { ped.state = 'return'; ped.block = G.blockAt(ped.x, ped.z); ped.s = nearestPerimeter(ped.block, ped.x, ped.z); }
      } else {
        rectPoint(ped.block, ped.s, rp);
        const dx = rp.x - ped.x, dz = rp.z - ped.z;
        const d = Math.hypot(dx, dz);
        if (d < 0.6) ped.state = 'walk';
        ped.heading = Math.atan2(dx, dz);
        moveSpeed = 1.6;
      }
      ped.x += Math.sin(ped.heading) * moveSpeed * dt;
      ped.z += Math.cos(ped.heading) * moveSpeed * dt;
      G.pushOut(ped, 0.35);
    } else if (ped.state === 'down' || ped.state === 'out') {
      ped.x += ped.vx * dt; ped.z += ped.vz * dt;
      ped.vy -= 22 * dt; ped.y += ped.vy * dt;
      const floor = G.onRoad(ped.x, ped.z) ? 0.05 : 0.3;
      if (ped.y <= floor) { ped.y = floor; ped.vy = 0; ped.vx *= Math.exp(-6 * dt); ped.vz *= Math.exp(-6 * dt); }
      G.pushOut(ped, 0.35);
      ped.mesh.rotation.x = G.damp(ped.mesh.rotation.x, -Math.PI / 2, 10, dt);
      ped.knock -= dt;
      if (ped.knock <= 0) {
        if (ped.state === 'out') { ped.active = false; ped.mesh.visible = false; }
        else { ped.state = 'flee'; ped.fleeT = 4; ped.mesh.rotation.x = 0; ped.y = 0.25; }
      }
    }
    if (ped.scare > 0) ped.scare -= dt;
    if (ped.state !== 'down' && ped.state !== 'out') {
      ped.y = G.damp(ped.y, G.onRoad(ped.x, ped.z) ? 0 : 0.25, 12, dt);
      G.animPerson(ped, moveSpeed, dt);
    } else G.animPerson(ped, 0, dt);
    ped.mesh.position.set(ped.x, ped.y, ped.z);
    ped.mesh.rotation.y = ped.heading;
  };

  /** Yayayı yere düşür. hard: araçla hızlı çarpma (bir süre sonra kaybolur) */
  G.knockPed = function (ped, vx, vz, up, hard) {
    if (ped.state === 'down' || ped.state === 'out') return false;
    ped.state = hard ? 'out' : 'down';
    ped.vx = vx; ped.vz = vz; ped.vy = up;
    ped.knock = hard ? 12 : 5;
    G.sfx && G.sfx.thud();
    // yakındakiler kaçar
    for (const o of G.peds) if (o.active && o !== ped && G.dist2(o.x, o.z, ped.x, ped.z) < 400) o.scare = 6;
    return true;
  };

  // ---------- Helikopter ----------
  G.makeHeli = function (scene) {
    const g = new T.Group();
    const body = G.lam(0x1e3a8a);
    const m = (geo, mat, x, y, z) => { const o = new T.Mesh(geo, mat); o.position.set(x, y, z); g.add(o); return o; };
    m(new T.BoxGeometry(2.4, 2.2, 5), body, 0, 0, 0);
    m(new T.BoxGeometry(2.2, 1.4, 1.6), G.lam(0x1d2733), 0, 0.2, 2.2);
    m(new T.BoxGeometry(0.5, 0.6, 6), body, 0, 0.4, -5);
    m(new T.BoxGeometry(0.2, 1.8, 1), body, 0, 1.2, -7.6);
    m(new T.BoxGeometry(0.2, 0.2, 4), G.lam(0x333333), -1, -1.4, 0);
    m(new T.BoxGeometry(0.2, 0.2, 4), G.lam(0x333333), 1, -1.4, 0);
    const rotor = new T.Mesh(new T.BoxGeometry(13, 0.1, 0.5), G.lam(0x222222));
    rotor.position.y = 1.4; g.add(rotor);
    const rotor2 = rotor.clone(); rotor2.rotation.y = Math.PI / 2; rotor.add(rotor2); rotor2.position.set(0, 0, 0);
    const lightMat = new T.MeshBasicMaterial({ color: 0xfff6c8, transparent: true, opacity: 0.12, depthWrite: false, side: T.DoubleSide });
    // Projektör: tepesi helikopterde, tabanı yerde; pivot oyuncuya döndürülür
    const pivot = new T.Group();
    g.add(pivot);
    const cone = new T.Mesh(new T.ConeGeometry(7, 46, 20, 1, true), lightMat);
    cone.rotation.x = -Math.PI / 2;
    cone.position.z = 23;
    pivot.add(cone);
    g.visible = false;
    scene.add(g);
    return { mesh: g, rotor, cone, pivot, lightMat, x: 0, z: 0, y: 60, active: false, angle: 0 };
  };

  G.heliUpdate = function (h, dt, want) {
    const p = G.player;
    const t = p.car || p;
    if (want && !h.active) {
      h.active = true; h.mesh.visible = true;
      h.x = t.x + 150; h.z = t.z + 150; h.y = 60;
    }
    if (!h.active) return;
    h.rotor.rotation.y += dt * 30;
    let gx, gz;
    if (want) {
      h.angle += dt * 0.35;
      gx = t.x + Math.cos(h.angle) * 18; gz = t.z + Math.sin(h.angle) * 18;
    } else { gx = h.x + 200; gz = h.z + 200; }
    const dx = gx - h.x, dz = gz - h.z, d = Math.hypot(dx, dz);
    const sp = Math.min(d, 24 * dt);
    if (d > 0.01) { h.x += dx / d * sp; h.z += dz / d * sp; }
    h.y = G.damp(h.y, 48, 1, dt);
    h.mesh.position.set(h.x, h.y, h.z);
    h.mesh.rotation.y = Math.atan2(dx, dz);
    h.mesh.rotation.x = G.clamp(sp / dt / 24, 0, 1) * 0.18;
    // projektör oyuncuya doğru
    const lx = t.x - h.x, lz = t.z - h.z;
    h.cone.visible = G.nightU.value > 0.3 && want;
    h.mesh.updateMatrixWorld();
    h.pivot.lookAt(t.x, 0.5, t.z);
    h.pivot.scale.set(1, 1, Math.hypot(lx, h.y, lz) / 46);
    h.lightMat.opacity = 0.14 * G.nightU.value;
    h.sees = want && Math.hypot(lx, lz) < 70;
    if (!want && Math.hypot(t.x - h.x, t.z - h.z) > 400) { h.active = false; h.mesh.visible = false; }
  };
})();
