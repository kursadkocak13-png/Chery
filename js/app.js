/* Uygulama: araç + kadran + ses kaynakları (USB, Radyo, Bluetooth) + tema + OBD-II. */
(function () {
  'use strict';

  const $ = (id) => document.getElementById(id);

  const vehicle = new Vehicle();
  Themes.render($('theme-swatches'));

  // ---------- Ses kaynakları ----------
  const sources = {
    usb: new MediaPlayer($('src-usb')),
    radio: new Radio($('src-radio')),
    bt: new BtMedia($('src-bt')),
  };
  let active = 'usb';

  function showSource(id) {
    document.querySelectorAll('.sources button').forEach(b => b.classList.toggle('active', b.dataset.source === id));
    document.querySelectorAll('.source-pane').forEach(p => { p.hidden = p.id !== 'src-' + id; });
  }
  // Bir kaynak çalmaya başlayınca diğerleri durur ve o kaynak etkin olur
  function activate(id) {
    Object.keys(sources).forEach(k => { if (k !== id) sources[k].pause(); });
    active = id;
    showSource(id);
  }
  sources.usb.audio.addEventListener('play', () => activate('usb'));
  sources.radio.onActivate = () => activate('radio');
  sources.bt.onActivate = () => activate('bt');

  document.querySelectorAll('.sources button').forEach(b => b.addEventListener('click', () => {
    showSource(b.dataset.source);
    if (b.dataset.source === 'radio' && !sources.radio.results.length) sources.radio.search('');
  }));

  // Kadran, etkin kaynağın çalan bilgisini gösterir
  const nowPlaying = {
    nowPlaying: () => sources[active].nowPlaying() ||
      Object.values(sources).map(s => s.nowPlaying()).find(n => n && n.playing) || null,
  };

  const cluster = new Cluster($('cluster'), vehicle, nowPlaying);
  const visualizer = $('visualizer');

  // ---------- Ana döngü ----------
  let last = performance.now();
  let slowT = 0;
  function frame(now) {
    const dt = (now - last) / 1000;
    last = now;
    vehicle.update(dt);
    cluster.draw(dt);
    if (!$('src-usb').hidden) sources.usb.drawVisualizer(visualizer);
    slowT += dt;
    if (slowT > 0.5) { slowT = 0; updateHeadUnit(); syncButtons(); }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  function updateHeadUnit() {
    $('hu-clock').textContent = new Date().toLocaleTimeString('tr-TR', { hour: '2-digit', minute: '2-digit' });
    $('hu-temp').textContent = vehicle.outsideTemp + ' °C';
  }

  // ---------- OBD-II ----------
  const obd = new ObdManager(vehicle);
  const obdSelect = $('obd-device');

  function refreshDevices() {
    if (!Native.isAndroid) return;
    const list = obd.pairedDevices();
    obdSelect.hidden = false;
    obdSelect.innerHTML = '';
    if (!list.length) {
      obdSelect.append(new Option('Eşleşmiş cihaz yok', ''));
    }
    list.forEach(d => obdSelect.append(new Option(d.name + ' (' + d.address + ')', d.address)));
    const saved = (() => { try { return localStorage.getItem('t7.obd'); } catch (e) { return null; } })();
    const guess = list.find(d => d.address === saved) || list.find(d => /obd|elm|vlink|vgate|icar/i.test(d.name));
    if (guess) obdSelect.value = guess.address;
  }
  Native.on('permissions', refreshDevices);
  refreshDevices();

  function renderObd() {
    const s = obd.status;
    const label = { disconnected: 'Bağlı değil', connecting: 'Bağlanıyor…', connected: 'Bağlı', error: 'Hata' }[s];
    $('obd-status').textContent = label + (obd.message && s !== 'connected' ? ' – ' + obd.message : (s === 'connected' ? ' – ' + obd.message : ''));
    $('obd-status').className = 'obd-status ' + s;
    $('obd-connect').textContent = s === 'connected' || s === 'connecting' ? 'Bağlantıyı kes' : 'Bağlan';
    document.body.classList.toggle('obd-on', s === 'connected');
    const d = obd.data;
    $('obd-live').textContent = s === 'connected'
      ? [d.speed != null && `Hız ${Math.round(d.speed)} km/h`, d.rpm != null && `Devir ${Math.round(d.rpm)}`,
         d.coolant != null && `Motor ${Math.round(d.coolant)} °C`, d.fuel != null && `Yakıt %${Math.round(d.fuel * 100)}`,
         d.maf != null && `MAF ${d.maf.toFixed(1)} g/s`].filter(Boolean).join(' · ')
      : (obd.canConnect ? '' : 'Bu tarayıcı Bluetooth desteklemiyor. Chrome/Edge veya Android uygulamasını kullanın.');
  }
  obd.onChange = renderObd;
  renderObd();

  $('obd-connect').addEventListener('click', () => {
    if (obd.status === 'connected' || obd.status === 'connecting') { obd.disconnect(); return; }
    if (!obd.canConnect) { renderObd(); return; }
    vehicle.demo = false;
    if (Native.isAndroid) {
      if (!obdSelect.value) { Native.call('requestBluetooth'); refreshDevices(); return; }
      try { localStorage.setItem('t7.obd', obdSelect.value); } catch (e) { /* yok say */ }
    }
    obd.connect(obdSelect.value);
  });

  // ---------- Kontrol butonları ----------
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
    const src = sources[active];
    switch (k) {
      case 'ArrowUp': vehicle.demo = false; vehicle.throttle = 1; break;
      case 'ArrowDown': vehicle.demo = false; vehicle.brake = 1; break;
      case 'ArrowLeft': if (!e.repeat) vehicle.toggleLeft(); break;
      case 'ArrowRight': if (!e.repeat) vehicle.toggleRight(); break;
      case ' ': if (!e.repeat) src.toggle(); break;
      case ',': active === 'radio' ? src.step(-1) : src.prev(); break;
      case '.': active === 'radio' ? src.step(1) : src.next(); break;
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
  function setView(view) {
    document.querySelectorAll('.view-switch button').forEach(b => b.classList.toggle('active', b.dataset.view === view));
    document.body.dataset.view = view;
    cluster.resize();
  }
  document.querySelectorAll('.view-switch button').forEach(btn => btn.addEventListener('click', () => setView(btn.dataset.view)));
  // Android uygulaması ?view=cluster gibi parametre ile tek ekran açabilir
  const qv = new URLSearchParams(location.search).get('view');
  if (qv) setView(qv);

  updateHeadUnit();
  syncButtons();

  window.app = { vehicle, sources, obd, cluster };
})();
