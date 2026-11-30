/* Uygulama: araç simülasyonu + kadran + medya oynatıcıyı birbirine bağlar. */
(function () {
  'use strict';

  const vehicle = new Vehicle();
  const media = new MediaPlayer(document.getElementById('media-view'));
  const cluster = new Cluster(document.getElementById('cluster'), vehicle, media);
  const visualizer = document.getElementById('visualizer');

  // ---------- Ana döngü ----------
  let last = performance.now();
  let clockT = 0;
  function frame(now) {
    const dt = (now - last) / 1000;
    last = now;
    vehicle.update(dt);
    cluster.draw(dt);
    media.drawVisualizer(visualizer);
    clockT += dt;
    if (clockT > 0.5) { clockT = 0; updateHeadUnit(); syncButtons(); }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  function updateHeadUnit() {
    document.getElementById('hu-clock').textContent =
      new Date().toLocaleTimeString('tr-TR', { hour: '2-digit', minute: '2-digit' });
    document.getElementById('hu-temp').textContent = vehicle.outsideTemp + ' °C';
  }

  // ---------- Kontrol butonları ----------
  const $ = (id) => document.getElementById(id);

  function syncButtons() {
    document.querySelectorAll('#gear-seg button').forEach(b => b.classList.toggle('on', b.dataset.gear === vehicle.gear));
    $('sig-left').classList.toggle('on', vehicle.leftSignal);
    $('sig-right').classList.toggle('on', vehicle.rightSignal);
    $('sig-hazard').classList.toggle('on', vehicle.hazard);
    $('high-beam').classList.toggle('on', vehicle.highBeam);
    $('seatbelt').classList.toggle('on', vehicle.seatbelt);
    $('demo').classList.toggle('on', vehicle.demo);
    $('drive-mode').textContent = 'Mod: ' + vehicle.mode;
  }

  document.querySelectorAll('#gear-seg button').forEach(b =>
    b.addEventListener('click', () => { vehicle.demo = false; vehicle.setGear(b.dataset.gear); syncButtons(); }));

  function holdButton(el, onDown, onUp) {
    const down = (e) => { e.preventDefault(); vehicle.demo = false; onDown(); el.classList.add('on'); };
    const up = () => { onUp(); el.classList.remove('on'); };
    el.addEventListener('pointerdown', down);
    ['pointerup', 'pointerleave', 'pointercancel'].forEach(ev => el.addEventListener(ev, up));
  }
  holdButton($('pedal-gas'), () => { vehicle.throttle = 1; }, () => { vehicle.throttle = 0; });
  holdButton($('pedal-brake'), () => { vehicle.brake = 1; }, () => { vehicle.brake = 0; });

  $('sig-left').addEventListener('click', () => { vehicle.toggleLeft(); syncButtons(); });
  $('sig-right').addEventListener('click', () => { vehicle.toggleRight(); syncButtons(); });
  $('sig-hazard').addEventListener('click', () => { vehicle.hazard = !vehicle.hazard; syncButtons(); });
  $('high-beam').addEventListener('click', () => { vehicle.highBeam = !vehicle.highBeam; syncButtons(); });
  $('seatbelt').addEventListener('click', () => { vehicle.seatbelt = !vehicle.seatbelt; syncButtons(); });
  $('drive-mode').addEventListener('click', () => { vehicle.cycleMode(); syncButtons(); });
  $('demo').addEventListener('click', () => {
    vehicle.demo = !vehicle.demo;
    if (!vehicle.demo) { vehicle.throttle = 0; vehicle.brake = 0; vehicle.leftSignal = false; }
    syncButtons();
  });

  // ---------- Klavye ----------
  const isTyping = (e) => /INPUT|TEXTAREA|SELECT/.test(e.target.tagName) && e.target.type !== 'range';
  document.addEventListener('keydown', (e) => {
    if (isTyping(e)) return;
    const k = e.key;
    switch (k) {
      case 'ArrowUp': vehicle.demo = false; vehicle.throttle = 1; break;
      case 'ArrowDown': vehicle.demo = false; vehicle.brake = 1; break;
      case 'ArrowLeft': if (!e.repeat) vehicle.toggleLeft(); break;
      case 'ArrowRight': if (!e.repeat) vehicle.toggleRight(); break;
      case ' ': if (!e.repeat) media.toggle(); break;
      case ',': media.prev(); break;
      case '.': media.next(); break;
      default: {
        const u = k.toUpperCase();
        if ('PRND'.includes(u) && u.length === 1) { vehicle.demo = false; vehicle.setGear(u); }
        else if (u === 'H') vehicle.hazard = !vehicle.hazard;
        else if (u === 'B') vehicle.highBeam = !vehicle.highBeam;
        else if (u === 'M') vehicle.cycleMode();
        else if (u === 'S') vehicle.seatbelt = !vehicle.seatbelt;
        else return;
      }
    }
    e.preventDefault();
    syncButtons();
  });
  document.addEventListener('keyup', (e) => {
    if (e.key === 'ArrowUp') vehicle.throttle = 0;
    if (e.key === 'ArrowDown') vehicle.brake = 0;
  });

  // ---------- Görünüm seçici ----------
  document.querySelectorAll('.view-switch button').forEach(btn => btn.addEventListener('click', () => {
    document.querySelectorAll('.view-switch button').forEach(b => b.classList.toggle('active', b === btn));
    document.body.dataset.view = btn.dataset.view;
    cluster.resize();
  }));

  updateHeadUnit();
  syncButtons();
})();
