/* Liman Şehri – şehir: yollar, kaldırımlar, binalar (gece yanan pencereler), parklar, lambalar, önemli yerler */
(function () {
  'use strict';
  const G = window.G;
  const T = THREE;

  G.nightU = { value: 0 };     // 0 gündüz … 1 gece (pencereler, lambalar)
  G.places = {};

  const PALETTE = [0xd8cfc4, 0xc9b8a6, 0xa9b4c2, 0x8fa3b3, 0xe3d9c6, 0xb7a58f, 0x9aa79a, 0xcfc6d8, 0xd6b9a3, 0x7f8c99, 0xbfc9cf, 0xe0cdb5];

  function blockBounds(i, j) {
    const x0 = G.axis(i) + G.ROAD / 2, z0 = G.axis(j) + G.ROAD / 2;
    const x1 = G.axis(i + 1) - G.ROAD / 2, z1 = G.axis(j + 1) - G.ROAD / 2;
    return { x0, z0, x1, z1, cx: (x0 + x1) / 2, cz: (z0 + z1) / 2, w: x1 - x0, d: z1 - z0 };
  }
  G.blockBounds = blockBounds;

  /** Pencereli bina malzemesi: pencere deseni dünya koordinatından üretilir (doku gerekmez) */
  function buildingMaterial() {
    const m = new T.MeshLambertMaterial({ color: 0xffffff });
    m.onBeforeCompile = sh => {
      sh.uniforms.uNight = G.nightU;
      sh.vertexShader = sh.vertexShader
        .replace('#include <common>', '#include <common>\nvarying vec3 vWPos;\nvarying vec3 vWNor;')
        .replace('#include <project_vertex>', `#include <project_vertex>
          mat4 im = modelMatrix;
          #ifdef USE_INSTANCING
            im = modelMatrix * instanceMatrix;
          #endif
          vWPos = (im * vec4(transformed, 1.0)).xyz;
          vWNor = normalize(mat3(im) * objectNormal);`);
      sh.fragmentShader = sh.fragmentShader
        .replace('#include <common>', `#include <common>
          varying vec3 vWPos;
          varying vec3 vWNor;
          uniform float uNight;
          float h21(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }`)
        .replace('#include <emissivemap_fragment>', `#include <emissivemap_fragment>
          {
            float side = 1.0 - step(0.5, abs(vWNor.y));
            vec2 g = vec2(abs(vWNor.x) > 0.5 ? vWPos.z : vWPos.x, vWPos.y);
            vec2 cell = floor(g / vec2(3.0, 3.4));
            vec2 f = fract(g / vec2(3.0, 3.4));
            float win = side * step(0.22, f.x) * step(f.x, 0.78) * step(0.28, f.y) * step(f.y, 0.82) * step(2.6, vWPos.y);
            float lit = step(0.52, h21(cell + floor(vWPos.xz * 0.02) * 7.0));
            diffuseColor.rgb = mix(diffuseColor.rgb, vec3(0.20, 0.27, 0.36), win * 0.8);
            totalEmissiveRadiance += win * lit * uNight * vec3(1.0, 0.82, 0.5) * 0.9;
          }`);
    };
    return m;
  }

  function signTexture(text, bg, fg) {
    const c = document.createElement('canvas');
    c.width = 512; c.height = 128;
    const x = c.getContext('2d');
    x.fillStyle = bg; x.fillRect(0, 0, 512, 128);
    x.fillStyle = fg; x.font = 'bold 76px system-ui, sans-serif';
    x.textAlign = 'center'; x.textBaseline = 'middle';
    x.fillText(text, 256, 68);
    const t = new T.CanvasTexture(c);
    t.colorSpace = T.SRGBColorSpace;
    return t;
  }

  G.buildWorld = function (scene) {
    const r = G.rng(20261201);
    const S = G.SIZE;
    const dummy = new T.Object3D();
    const col = new T.Color();

    // ---------- Zemin ----------
    const water = new T.Mesh(new T.PlaneGeometry(4000, 4000), new T.MeshLambertMaterial({ color: 0x2f6f8f }));
    water.rotation.x = -Math.PI / 2; water.position.y = -0.6;
    scene.add(water);
    G.waterMat = water.material;
    const grass = new T.Mesh(new T.BoxGeometry(S + 160, 1, S + 160), new T.MeshLambertMaterial({ color: 0x6f9a52 }));
    grass.position.y = -0.52;
    scene.add(grass);
    const asphalt = new T.Mesh(new T.PlaneGeometry(S + G.ROAD, S + G.ROAD), new T.MeshLambertMaterial({ color: 0x3a3d42 }));
    asphalt.rotation.x = -Math.PI / 2; asphalt.position.y = 0.0;
    asphalt.receiveShadow = true;
    scene.add(asphalt);

    // Şehir sınırı (görünmez duvarlar)
    const E = S / 2 + 40;
    G.addCollider(-E - 10, -E - 10, E + 10, -E, 50, 'edge');
    G.addCollider(-E - 10, E, E + 10, E + 10, 50, 'edge');
    G.addCollider(-E - 10, -E, -E, E, 50, 'edge');
    G.addCollider(E, -E, E + 10, E, 50, 'edge');

    // ---------- Şerit çizgileri ve yaya geçitleri ----------
    const dashes = [];
    const zebras = [];
    for (let k = 0; k <= G.N; k++) {
      for (let s = 0; s < G.N; s++) {
        const a = G.axis(s) + G.ROAD / 2 + 2, b = G.axis(s + 1) - G.ROAD / 2 - 2;
        for (let p = a + 1.5; p < b; p += 6) {
          dashes.push([G.axis(k), p, 0]);    // z boyunca
          dashes.push([p, G.axis(k), 1]);    // x boyunca
        }
      }
    }
    for (let i = 0; i <= G.N; i++) {
      for (let j = 0; j <= G.N; j++) {
        const x = G.axis(i), z = G.axis(j);
        for (let q = -3; q <= 3; q++) {
          const o = q * 2;
          zebras.push([x + o, z - G.ROAD / 2 - 1.6, 0], [x + o, z + G.ROAD / 2 + 1.6, 0]);
          zebras.push([x - G.ROAD / 2 - 1.6, z + o, 1], [x + G.ROAD / 2 + 1.6, z + o, 1]);
        }
      }
    }
    const lineMat = new T.MeshBasicMaterial({ color: 0xe8e2c8 });
    const dashMesh = new T.InstancedMesh(new T.PlaneGeometry(0.3, 3), lineMat, dashes.length);
    dashes.forEach(([x, z, rot], n) => {
      dummy.position.set(x, 0.02, z); dummy.rotation.set(-Math.PI / 2, 0, rot ? Math.PI / 2 : 0); dummy.scale.set(1, 1, 1);
      dummy.updateMatrix(); dashMesh.setMatrixAt(n, dummy.matrix);
    });
    scene.add(dashMesh);
    const zebraMesh = new T.InstancedMesh(new T.PlaneGeometry(1, 3.2), lineMat, zebras.length);
    zebras.forEach(([x, z, rot], n) => {
      // geçit çizgileri yola dik
      dummy.position.set(x, 0.02, z); dummy.rotation.set(-Math.PI / 2, 0, rot ? Math.PI / 2 : 0);
      dummy.updateMatrix(); zebraMesh.setMatrixAt(n, dummy.matrix);
    });
    scene.add(zebraMesh);

    // ---------- Bloklar ----------
    const walkMat = new T.MeshLambertMaterial({ color: 0xb9b4aa });
    const blocks = [];
    const buildings = [];
    const trees = [];
    const parks = [];
    const mid = (G.N - 1) / 2;

    // Özel bloklar
    const SPECIAL = {
      '4,4': 'park', '2,6': 'police', '6,2': 'hospital', '1,3': 'garage', '7,6': 'garage2',
      '0,8': 'park', '8,0': 'park', '6,7': 'park',
    };
    for (let i = 0; i < G.N; i++) {
      for (let j = 0; j < G.N; j++) {
        const b = blockBounds(i, j);
        blocks.push(b);
        const type = SPECIAL[i + ',' + j] || (r() < 0.08 ? 'park' : 'city');
        b.type = type;
        if (type === 'park') { parks.push(b); continue; }
        const dc = Math.hypot(i - mid, j - mid) / (mid * 1.41);
        const inner = { x0: b.x0 + G.WALK, z0: b.z0 + G.WALK, x1: b.x1 - G.WALK, z1: b.z1 - G.WALK };
        if (type !== 'city') continue;
        // Parsellere böl
        const nx = 1 + Math.floor(r() * 3), nz = 1 + Math.floor(r() * 3);
        const gw = (inner.x1 - inner.x0) / nx, gd = (inner.z1 - inner.z0) / nz;
        for (let a = 0; a < nx; a++) {
          for (let c = 0; c < nz; c++) {
            if (nx * nz > 2 && r() < 0.08) { trees.push([inner.x0 + gw * (a + 0.5), inner.z0 + gd * (c + 0.5), 1.2]); continue; }
            const pad = 1 + r() * 1.5;
            const x0 = inner.x0 + gw * a + pad, x1 = inner.x0 + gw * (a + 1) - pad;
            const z0 = inner.z0 + gd * c + pad, z1 = inner.z0 + gd * (c + 1) - pad;
            const tall = (1 - dc) * (1 - dc);
            let h = 7 + r() * 10 + tall * (25 + r() * 70);
            if (r() < 0.12) h *= 0.5;
            h = Math.max(5, Math.round(h / 3.4) * 3.4 + 0.6);
            buildings.push({ x0, z0, x1, z1, h, color: G.pick(PALETTE, r) });
          }
        }
      }
    }

    // Kaldırımlar
    const walkMesh = new T.InstancedMesh(new T.BoxGeometry(1, 0.25, 1), walkMat, blocks.length);
    blocks.forEach((b, n) => {
      dummy.position.set(b.cx, 0.125, b.cz); dummy.rotation.set(0, 0, 0); dummy.scale.set(b.w, 1, b.d);
      dummy.updateMatrix(); walkMesh.setMatrixAt(n, dummy.matrix);
    });
    walkMesh.receiveShadow = true;
    scene.add(walkMesh);

    // Parklar: çim + ağaçlar + yürüme yolu
    const parkMat = new T.MeshLambertMaterial({ color: 0x78a85a });
    const pathMat = new T.MeshLambertMaterial({ color: 0xcdbf9e });
    const fountainMat = new T.MeshLambertMaterial({ color: 0x9fc6d8 });
    parks.forEach(b => {
      const g = new T.Mesh(new T.BoxGeometry(b.w - G.WALK * 2, 0.3, b.d - G.WALK * 2), parkMat);
      g.position.set(b.cx, 0.16, b.cz); g.receiveShadow = true; scene.add(g);
      const p1 = new T.Mesh(new T.BoxGeometry(b.w - G.WALK * 2, 0.32, 3), pathMat);
      p1.position.set(b.cx, 0.17, b.cz); scene.add(p1);
      const p2 = p1.clone(); p2.rotation.y = Math.PI / 2; scene.add(p2);
      const f = new T.Mesh(new T.CylinderGeometry(4, 4.4, 0.8, 20), fountainMat);
      f.position.set(b.cx, 0.4, b.cz); scene.add(f);
      G.addCollider(b.cx - 3.6, b.cz - 3.6, b.cx + 3.6, b.cz + 3.6, 0.8, 'fountain');
      for (let n = 0; n < 26; n++) {
        const x = b.x0 + G.WALK + 3 + r() * (b.w - G.WALK * 2 - 6);
        const z = b.z0 + G.WALK + 3 + r() * (b.d - G.WALK * 2 - 6);
        if (Math.abs(x - b.cx) < 4 || Math.abs(z - b.cz) < 4) continue;
        trees.push([x, z, 0.9 + r() * 0.8]);
      }
    });
    // Kaldırım ağaçları
    blocks.forEach(b => {
      if (b.type === 'park') return;
      for (let n = 0; n < 4; n++) {
        if (r() < 0.5) continue;
        const side = n;
        const t = 0.2 + r() * 0.6;
        const x = side < 2 ? G.lerp(b.x0 + 6, b.x1 - 6, t) : (side === 2 ? b.x0 + 1.8 : b.x1 - 1.8);
        const z = side < 2 ? (side === 0 ? b.z0 + 1.8 : b.z1 - 1.8) : G.lerp(b.z0 + 6, b.z1 - 6, t);
        trees.push([x, z, 0.8 + r() * 0.3]);
      }
    });

    // Binalar
    const bMat = buildingMaterial();
    const boxGeo = new T.BoxGeometry(1, 1, 1);
    boxGeo.translate(0, 0.5, 0);
    const bMesh = new T.InstancedMesh(boxGeo, bMat, buildings.length);
    const roofs = [];
    buildings.forEach((bd, n) => {
      dummy.position.set((bd.x0 + bd.x1) / 2, 0.25, (bd.z0 + bd.z1) / 2);
      dummy.rotation.set(0, 0, 0);
      dummy.scale.set(bd.x1 - bd.x0, bd.h, bd.z1 - bd.z0);
      dummy.updateMatrix(); bMesh.setMatrixAt(n, dummy.matrix);
      bMesh.setColorAt(n, col.setHex(bd.color));
      G.addCollider(bd.x0, bd.z0, bd.x1, bd.z1, bd.h, 'building');
      if (bd.h > 14 && r() < 0.7) roofs.push([(bd.x0 + bd.x1) / 2 + (r() - 0.5) * 4, bd.h + 0.25, (bd.z0 + bd.z1) / 2 + (r() - 0.5) * 4]);
    });
    bMesh.castShadow = true; bMesh.receiveShadow = true;
    scene.add(bMesh);
    const roofMesh = new T.InstancedMesh(new T.BoxGeometry(3, 1.6, 3), new T.MeshLambertMaterial({ color: 0x8b8f94 }), roofs.length);
    roofs.forEach(([x, y, z], n) => { dummy.position.set(x, y + 0.8, z); dummy.scale.set(1, 1, 1); dummy.updateMatrix(); roofMesh.setMatrixAt(n, dummy.matrix); });
    scene.add(roofMesh);

    // Ağaçlar
    const trunk = new T.InstancedMesh(new T.CylinderGeometry(0.22, 0.3, 2.4, 6).translate(0, 1.2, 0), new T.MeshLambertMaterial({ color: 0x6b4f35 }), trees.length);
    const crown = new T.InstancedMesh(new T.IcosahedronGeometry(1.9, 0), new T.MeshLambertMaterial({ color: 0x4f8a3e, flatShading: true }), trees.length);
    trees.forEach(([x, z, s], n) => {
      dummy.position.set(x, 0.25, z); dummy.rotation.set(0, r() * 6, 0); dummy.scale.set(s, s, s);
      dummy.updateMatrix(); trunk.setMatrixAt(n, dummy.matrix);
      dummy.position.set(x, 0.25 + 3.2 * s, z); dummy.updateMatrix(); crown.setMatrixAt(n, dummy.matrix);
      crown.setColorAt(n, col.setHSL(0.27 + r() * 0.06, 0.45, 0.32 + r() * 0.1));
      const tc = G.addCollider(x - 0.35 * s, z - 0.35 * s, x + 0.35 * s, z + 0.35 * s, 3, 'tree');
      tc.tree = n;
    });
    G.treeMeshes = [trunk, crown];
    trunk.castShadow = crown.castShadow = true;
    scene.add(trunk, crown);

    // Sokak lambaları (her bloğun köşelerinde)
    const lamps = [];
    blocks.forEach(b => {
      lamps.push([b.x0 + 1, b.z0 + 1], [b.x1 - 1, b.z0 + 1], [b.x0 + 1, b.z1 - 1], [b.x1 - 1, b.z1 - 1]);
    });
    const pole = new T.InstancedMesh(new T.CylinderGeometry(0.1, 0.14, 6, 5).translate(0, 3, 0), new T.MeshLambertMaterial({ color: 0x3b3f45 }), lamps.length);
    G.lampMat = new T.MeshLambertMaterial({ color: 0x555555, emissive: 0xffd38a, emissiveIntensity: 0 });
    const head = new T.InstancedMesh(new T.BoxGeometry(0.7, 0.25, 0.7), G.lampMat, lamps.length);
    const glowMat = new T.MeshBasicMaterial({ color: 0xffc66b, transparent: true, opacity: 0, depthWrite: false });
    G.lampGlowMat = glowMat;
    const glow = new T.InstancedMesh(new T.CircleGeometry(3.2, 16), glowMat, lamps.length);
    lamps.forEach(([x, z], n) => {
      dummy.rotation.set(0, 0, 0); dummy.scale.set(1, 1, 1);
      dummy.position.set(x, 0.25, z); dummy.updateMatrix(); pole.setMatrixAt(n, dummy.matrix);
      dummy.position.set(x, 6.3, z); dummy.updateMatrix(); head.setMatrixAt(n, dummy.matrix);
      dummy.position.set(x, 0.29, z); dummy.rotation.set(-Math.PI / 2, 0, 0); dummy.updateMatrix(); glow.setMatrixAt(n, dummy.matrix);
      G.addCollider(x - 0.15, z - 0.15, x + 0.15, z + 0.15, 6, 'lamp');
    });
    scene.add(pole, head, glow);

    // ---------- Önemli yerler ----------
    function special(i, j, color, h, text, bg, fg) {
      const b = blockBounds(i, j);
      const x0 = b.x0 + G.WALK + 6, x1 = b.x1 - G.WALK - 6, z0 = b.z0 + G.WALK + 10, z1 = b.z1 - G.WALK - 4;
      const m = new T.Mesh(boxGeo, bMat);
      m.scale.set(x1 - x0, h, z1 - z0);
      m.position.set((x0 + x1) / 2, 0.25, (z0 + z1) / 2);
      m.castShadow = m.receiveShadow = true;
      // tek örnekli malzeme renk için klon
      m.material = bMat.clone(); m.material.onBeforeCompile = bMat.onBeforeCompile; m.material.color.setHex(color);
      scene.add(m);
      G.addCollider(x0, z0, x1, z1, h, 'building');
      if (text) {
        const s = new T.Mesh(new T.PlaneGeometry(16, 4), new T.MeshBasicMaterial({ map: signTexture(text, bg, fg) }));
        s.position.set((x0 + x1) / 2, Math.min(h - 2.5, 9), z0 - 0.06);
        s.rotation.y = Math.PI;
        scene.add(s);
      }
      // Girişin önü: güney kaldırımı (yola bakan)
      return { x: (x0 + x1) / 2, z: b.z0 + 2, block: b, building: { x0, z0, x1, z1 } };
    }
    G.places.police = special(2, 6, 0x4b6a9b, 14, 'POLİS', '#1e3a8a', '#ffffff');
    G.places.hospital = special(6, 2, 0xe9edf2, 24, 'HASTANE', '#ffffff', '#d11a2a');
    G.places.garage = special(1, 3, 0x9b8c6b, 9, 'BOYAHANE', '#f59e0b', '#1f2937');
    G.places.garage2 = special(7, 6, 0x8c6b9b, 9, 'BOYAHANE', '#f59e0b', '#1f2937');
    // Boyahane giriş alanı (araçla girilir)
    ['garage', 'garage2'].forEach(k => {
      const p = G.places[k];
      const pad = new T.Mesh(new T.PlaneGeometry(12, 8), new T.MeshBasicMaterial({ color: 0xf59e0b, transparent: true, opacity: 0.45 }));
      pad.rotation.x = -Math.PI / 2;
      p.zone = { x: p.x, z: p.building.z0 - 5 };
      pad.position.set(p.zone.x, 0.3, p.zone.z);
      scene.add(pad);
    });
    G.parks = parks;
    G.blocks = blocks;
    G.buildingCount = buildings.length;
  };

  // ---------- Kameraya çok yakın ağaçları gizle (görüşü kapatmasın) ----------
  const hidden = new Map();
  const near = [];
  const m4 = new T.Matrix4(), zero = new T.Matrix4().makeScale(0, 0, 0);
  G.fadeTrees = function (cx, cz, tx, tz) {
    if (!G.treeMeshes) return;
    const want = new Set();
    // kamera ile oyuncu arasındaki ağaçlar
    const steps = 4;
    for (let k = 0; k <= steps; k++) {
      const x = G.lerp(cx, tx, k / steps * 0.8), z = G.lerp(cz, tz, k / steps * 0.8);
      G.nearColliders(x, z, 3.2, near);
      for (const c of near) {
        if (c.tree == null) continue;
        const mx = (c.minX + c.maxX) / 2, mz = (c.minZ + c.maxZ) / 2;
        if (G.dist2(mx, mz, x, z) < 3.2 * 3.2) want.add(c.tree);
      }
    }
    let dirty = false;
    for (const [n, mats] of hidden) {
      if (want.has(n)) continue;
      G.treeMeshes.forEach((m, i) => m.setMatrixAt(n, mats[i]));
      hidden.delete(n); dirty = true;
    }
    for (const n of want) {
      if (hidden.has(n)) continue;
      hidden.set(n, G.treeMeshes.map(m => { m.getMatrixAt(n, m4); return m4.clone(); }));
      G.treeMeshes.forEach(m => m.setMatrixAt(n, zero));
      dirty = true;
    }
    if (dirty) G.treeMeshes.forEach(m => { m.instanceMatrix.needsUpdate = true; });
  };

  // ---------- Gündüz / gece ----------
  const SKY_DAY = new T.Color(0x9fd0f0), SKY_SET = new T.Color(0xf2a36b), SKY_NIGHT = new T.Color(0x0b1424);
  const tmpC = new T.Color();
  G.updateSky = function (hour, scene, sun, hemi) {
    // hour 0..24; güneş 6'da doğar, 18'de batar
    const a = ((hour - 6) / 12) * Math.PI;
    const elev = Math.sin(a);
    const day = G.clamp(elev * 3 + 0.25, 0, 1);
    G.nightU.value = 1 - G.clamp(elev * 4 + 0.6, 0, 1);
    const set = G.clamp(1 - Math.abs(elev) * 4, 0, 1) * (elev > -0.3 ? 1 : 0);
    tmpC.copy(SKY_NIGHT).lerp(SKY_DAY, day).lerp(SKY_SET, set * 0.55);
    scene.background.copy(tmpC);
    scene.fog.color.copy(tmpC);
    sun.intensity = 0.15 + day * 1.25;
    sun.color.setHSL(0.1, 0.5 + set * 0.4, 0.55 + day * 0.3);
    hemi.intensity = 0.35 + day * 0.65;
    G.sunDir = { x: Math.cos(a) * 0.6, y: Math.max(0.25, elev), z: 0.45 };
    G.lampMat.emissiveIntensity = G.nightU.value * 1.4;
    G.lampGlowMat.opacity = G.nightU.value * 0.35;
    G.waterMat.color.setHex(0x2f6f8f).lerp(tmpC.setHex(0x0b2030), G.nightU.value * 0.8);
  };
})();
