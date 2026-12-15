/* Koçak Drive — ana ekran (launcher) mantığı */
(() => {
  'use strict';
  const A = window.Android || null;
  const $ = s => document.querySelector(s);
  const $$ = s => Array.from(document.querySelectorAll(s));
  const esc = s => String(s == null ? '' : s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  const call = (fn, ...a) => { try { return A && A[fn] ? A[fn](...a) : null; } catch (e) { console.warn(fn, e); return null; } };
  const json = (s, d) => { try { return s ? JSON.parse(s) : d; } catch (e) { return d; } };
  const store = {
    get(k, d) { try { const v = localStorage.getItem('kd.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
    set(k, v) { try { localStorage.setItem('kd.' + k, JSON.stringify(v)); } catch (e) { } }
  };

  // ---- yerel olaylar (Java -> JS)
  const handlers = {};
  const on = (ev, fn) => (handlers[ev] = handlers[ev] || []).push(fn);
  window.__native = { emit(ev, data) { (handlers[ev] || []).forEach(f => { try { f(data); } catch (e) { console.error(ev, e); } }); } };

  // ---- toast
  let tt;
  function toast(msg, ms = 2600) { const t = $('#toast'); t.textContent = msg; t.classList.add('on'); clearTimeout(tt); tt = setTimeout(() => t.classList.remove('on'), ms); }
  on('toast', m => toast(m));

  // ---- sayfa geçişi
  let page = 'home';
  function go(p) {
    page = p;
    $$('#rail button').forEach(b => b.classList.toggle('on', b.dataset.p === p));
    $$('.page').forEach(s => s.classList.toggle('on', s.id === 'p-' + p));
    if (p === 'apps') loadApps();
    if (p === 'cluster') loadDisplays();
    if (p === 'install') refreshInstall();
    if (p === 'system') { loadSystem(); loadVehicle(); }
    if (p === 'map') { ensureNav(); setTimeout(() => nmap && nmap.invalidateSize(), 50); navUi(); }
    if (p === 'cluster') renderObd();
  }
  $$('#rail button').forEach(b => b.onclick = () => go(b.dataset.p));
  $$('[data-go]').forEach(b => b.onclick = () => go(b.dataset.go));
  window.__back = () => {
    if (!$('#menu').classList.contains('hide')) { closeMenu(); return true; }
    if (page !== 'home') { go('home'); return true; }
    return true; // launcher olduğumuz için geri tuşu uygulamayı kapatmaz
  };

  // ---- saat
  const days = ['Pazar', 'Pazartesi', 'Salı', 'Çarşamba', 'Perşembe', 'Cuma', 'Cumartesi'];
  const months = ['Ocak', 'Şubat', 'Mart', 'Nisan', 'Mayıs', 'Haziran', 'Temmuz', 'Ağustos', 'Eylül', 'Ekim', 'Kasım', 'Aralık'];
  function tick() {
    const d = new Date();
    $('#h-time').textContent = String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
    $('#h-date').textContent = d.getDate() + ' ' + months[d.getMonth()] + ' ' + days[d.getDay()];
  }
  tick(); setInterval(tick, 5000);

  // ---- sürüş verisi (GPS)
  const LOCK_KMH = 8;
  let speed = -1, moving = false, slowSince = 0;
  on('drive', d => {
    speed = d.speed;
    const sp = $('#h-speed'), g = $('#h-gps');
    if (speed < 0) { sp.textContent = '--'; g.textContent = 'GPS bekleniyor'; g.className = 'pill warn'; }
    else { sp.textContent = Math.round(speed); g.textContent = 'GPS ✓'; g.className = 'pill ok'; }
    // hareket kilidi: 8 km/s üstü hareket; durunca 3 sn bekleyip açar (titreşimi önler)
    const now = Date.now();
    if (speed >= LOCK_KMH) { moving = true; slowSince = 0; }
    else if (moving) { if (!slowSince) slowSince = now; if (now - slowSince > 3000) moving = false; }
    applyLock();
  });

  // ---- medya
  let playing = false;
  on('media', m => {
    if (!m) return;
    playing = !!m.playing;
    $('#np-title').textContent = m.title || 'Çalan bir şey yok';
    $('#np-artist').textContent = m.artist || '';
    $('#np-app').textContent = m.app || 'Medya';
    $('#np-play').textContent = playing ? '⏸' : '▶';
    const art = $('#np-art');
    if (m.art) { art.style.backgroundImage = 'url(' + m.art + ')'; art.textContent = ''; }
    else { art.style.backgroundImage = ''; art.textContent = '♪'; }
  });
  $$('[data-m]').forEach(b => b.onclick = () => call('media', b.dataset.m));
  $('#np-perm').onclick = () => call('mediaPermission');
  function refreshMediaPerm() { $('#np-perm').classList.toggle('hide', !A || !!call('mediaAccess')); }

  // ---- uygulamalar
  let apps = [];
  const icon = p => 'https://app.local/icon/' + encodeURIComponent(p) + '.png';
  function loadApps() {
    apps = json(call('apps'), apps) || [];
    apps.sort((a, b) => a.label.localeCompare(b.label, 'tr'));
    $('#q-apps-s').textContent = apps.length + ' uygulama';
    renderApps(); renderDock(); renderNav();
  }
  function appEl(a) {
    const b = document.createElement('button');
    b.className = 'app';
    b.innerHTML = '<img loading="lazy" src="' + icon(a.pkg) + '" alt=""><span>' + esc(a.label) + '</span>';
    let lp = 0, timer;
    const start = () => { lp = 0; timer = setTimeout(() => { lp = 1; appMenu(a); }, 550); };
    const end = () => clearTimeout(timer);
    b.addEventListener('pointerdown', start);
    b.addEventListener('pointerup', end); b.addEventListener('pointerleave', end); b.addEventListener('pointercancel', end);
    b.addEventListener('contextmenu', e => e.preventDefault());
    b.onclick = () => { if (lp) return; openApp(a.pkg); };
    return b;
  }
  function openApp(pkg) { if (!call('launch', pkg)) toast('Uygulama açılamadı'); }
  function renderApps() {
    const q = $('#a-q').value.trim().toLocaleLowerCase('tr'), sys = $('#a-sys').checked;
    const g = $('#a-grid'); g.innerHTML = '';
    // yerleşik uygulamalar: araçta karşılığı yoksa bunlar kullanılır
    const built = [{ l: 'Harita', i: '🧭', f: () => go('map') }];
    if (!apps.some(a => a.pkg === 'com.google.android.youtube')) built.push({ l: 'YouTube', i: '▶️', f: () => call('openWeb', 'https://m.youtube.com/') });
    built.forEach(x => {
      if (q && !x.l.toLocaleLowerCase('tr').includes(q)) return;
      const b = document.createElement('button'); b.className = 'app';
      b.innerHTML = '<div class="bi">' + x.i + '</div><span>' + x.l + '</span>'; b.onclick = x.f; g.appendChild(b);
    });
    apps.filter(a => (sys || !a.sys) && (!q || a.label.toLocaleLowerCase('tr').includes(q) || a.pkg.includes(q))).forEach(a => g.appendChild(appEl(a)));
    if (!g.children.length) g.innerHTML = '<p class="mut">Uygulama bulunamadı.</p>';
  }
  $('#a-q').oninput = renderApps; $('#a-sys').onchange = renderApps;
  on('apps', () => loadApps());

  // ---- dock (sabitlenenler)
  let dock = store.get('dock', null);
  function renderDock() {
    if (dock == null) { // ilk açılış: bilinen uygulamaları öner
      const pref = ['youtube', 'spotify', 'yandex', 'maps', 'navi', 'netflix', 'chrome', 'music', 'radio'];
      dock = apps.filter(a => pref.some(p => a.pkg.toLowerCase().includes(p))).slice(0, 8).map(a => a.pkg);
      store.set('dock', dock);
    }
    const d = $('#dock'); d.innerHTML = '';
    dock.map(p => apps.find(a => a.pkg === p)).filter(Boolean).forEach(a => d.appendChild(appEl(a)));
    if (!d.children.length) d.innerHTML = '<span class="hint">Uygulamalar sayfasında bir uygulamaya uzun basıp “Ana ekrana sabitle” deyin.</span>';
  }

  // ---- menü
  function closeMenu() { $('#menu').classList.add('hide'); $('#menu').innerHTML = ''; }
  function menu(title, img, items) {
    const m = $('#menu');
    m.innerHTML = '<div class="box"><h2>' + (img ? '<img src="' + img + '">' : '') + esc(title) + '</h2></div>';
    const box = m.firstChild;
    items.forEach(it => { const b = document.createElement('button'); b.className = 'it'; b.innerHTML = '<i>' + it[0] + '</i>' + esc(it[1]); b.onclick = () => { closeMenu(); it[2](); }; box.appendChild(b); });
    const c = document.createElement('button'); c.className = 'it'; c.innerHTML = '<i>✕</i>Kapat'; c.onclick = closeMenu; box.appendChild(c);
    m.onclick = e => { if (e.target === m) closeMenu(); };
    m.classList.remove('hide');
  }
  function appMenu(a) {
    const pinned = dock.includes(a.pkg);
    const items = [
      ['▶', 'Aç', () => openApp(a.pkg)],
      pinned ? ['☆', 'Ana ekrandan kaldır', () => { dock = dock.filter(p => p !== a.pkg); store.set('dock', dock); renderDock(); }]
             : ['★', 'Ana ekrana sabitle', () => { dock.push(a.pkg); store.set('dock', dock); renderDock(); toast('Sabitlendi'); }],
      ['🧭', 'Navigasyon uygulamam yap', () => { store.set('nav', a.pkg); renderNav(); toast(a.label + ' navigasyon olarak seçildi'); }]
    ];
    const others = displays.filter(d => !d.main);
    others.forEach(d => items.push(['◐', 'Göstergede / ' + d.name + ' ekranında aç', () => call('launchOn', a.pkg, d.id)]));
    items.push(['ℹ', 'Uygulama bilgisi', () => call('appInfo', a.pkg)]);
    if (!a.sys) items.push(['🗑', 'Kaldır', () => call('uninstall', a.pkg)]);
    menu(a.label, icon(a.pkg), items);
  }

  // ---- navigasyon kısayolu
  function renderNav() {
    const p = store.get('nav', null), a = p && apps.find(x => x.pkg === p);
    $('#q-nav-s').textContent = a ? a.label : 'Uygulama seçin';
  }
  $('#q-nav').onclick = () => {
    const p = store.get('nav', null), a = p && apps.find(x => x.pkg === p);
    if (!a) { pickNav(); return; }
    const items = [['▶', 'Ekranda aç', () => openApp(a.pkg)]];
    displays.filter(d => !d.main).forEach(d => items.push(['◐', d.name + ' ekranında (gösterge) aç', () => call('launchOn', a.pkg, d.id)]));
    items.push(['⇄', 'Başka uygulama seç', pickNav]);
    menu(a.label, icon(a.pkg), items);
  };
  function pickNav() {
    const navs = apps.filter(a => /nav|map|yandex|waze|harita|sygic|here|osmand|igo/i.test(a.pkg + ' ' + a.label));
    const list = (navs.length ? navs : apps).slice(0, 12);
    menu('Navigasyon uygulaması seçin', null, list.map(a => ['🧭', a.label, () => { store.set('nav', a.pkg); renderNav(); }]));
  }

  // ---- video
  let videos = store.get('videos', []), cur = -1;
  const vel = $('#v-el');
  function saveVideos() { store.set('videos', videos.map(v => ({ uri: v.uri, name: v.name, net: v.net }))); }
  function renderVideos() {
    const l = $('#v-list'); l.innerHTML = '';
    videos.forEach((v, i) => {
      const b = document.createElement('div'); b.className = 'it' + (i === cur ? ' on' : '');
      b.innerHTML = '<span>' + (v.net ? '🌐' : '🎞') + '</span><div class="t"><b>' + esc(v.name) + '</b><span class="mut small">' + (v.net ? 'İnternet' : 'Dosya') + '</span></div><button class="x">✕</button>';
      b.onclick = () => playVideo(i);
      b.querySelector('.x').onclick = e => { e.stopPropagation(); videos.splice(i, 1); if (cur === i) { vel.pause(); vel.removeAttribute('src'); cur = -1; } else if (cur > i) cur--; saveVideos(); renderVideos(); showEmpty(); };
      l.appendChild(b);
    });
    if (!videos.length) l.innerHTML = '<p class="mut small">Liste boş.</p>';
  }
  function showEmpty() { $('#v-empty').classList.toggle('hide', cur >= 0); }
  let hls = null;
  function playVideo(i) {
    const v = videos[i]; if (!v) return;
    cur = i;
    let url = v.net ? v.uri : call('mediaUrl', v.uri);
    if (!url) { toast('Dosyaya erişilemedi (USB çıkarılmış olabilir)'); return; }
    vel.src = url;
    vel.play().catch(() => { });
    renderVideos(); showEmpty(); applyLock();
  }
  vel.onerror = () => { if (cur >= 0) toast('Video oynatılamadı: biçim desteklenmiyor olabilir'); };
  vel.onended = () => { if (cur + 1 < videos.length) playVideo(cur + 1); };
  $('#v-pick').onclick = () => { if (!call('pickVideo')) { /* Java tarafı asenkron */ } };
  on('videos', list => {
    (list || []).forEach(v => { if (!videos.some(x => x.uri === v.uri)) videos.push({ uri: v.uri, name: v.name }); });
    saveVideos(); renderVideos();
    if (list && list.length) playVideo(videos.findIndex(x => x.uri === list[0].uri));
  });
  $('#v-url-go').onclick = () => {
    const u = $('#v-url').value.trim();
    if (!/^https?:\/\//i.test(u)) { toast('Adres https:// ile başlamalı'); return; }
    let name = u.split('?')[0].split('/').pop() || u;
    videos.push({ uri: u, name: decodeURIComponent(name), net: true });
    $('#v-url').value = ''; saveVideos(); playVideo(videos.length - 1);
  };
  // güvenlik kilidi: araç hareket halindeyken görüntü gizlenir, ses devam eder
  function applyLock() {
    const lock = moving && cur >= 0;
    $('#v-lock').classList.toggle('hide', !lock);
    vel.style.visibility = lock ? 'hidden' : 'visible';
  }

  // ---- gösterge
  const THEMES = [
    { id: 'neon', n: 'Neon', d: 'Parlayan cam kadranlar' },
    { id: 'spor', n: 'Karbon Spor', d: 'Karbon fiber, kırmızı ibre' },
    { id: 'klasik', n: 'Krom Klasik', d: 'Krom çerçeve, turuncu ibre' },
    { id: 'luks', n: 'Lüks', d: 'Altın detaylar, ince çizgi' },
    { id: 'retro', n: 'Retro', d: '80\u2019ler kehribar ekran' },
    { id: 'hud', n: 'HUD', d: 'Altıgen fütüristik' },
    { id: 'gece', n: 'Gece Mavisi', d: 'Derin mavi, yumuşak ışık' },
    { id: 'pist', n: 'Pist', d: 'Yarış vites ışıkları' },
    { id: 'minimal', n: 'Minimal', d: 'Büyük dijital paneller' },
    { id: 'harita', n: 'Harita', d: 'Tam ekran navigasyon' }
  ];
  // sürüş modu ve tema ana ekrana da uygulanır
  const MODES = { eco: { n: 'ECO', col: '#2fd189', say: 'Eko mod' }, normal: { n: 'NORMAL', col: null, say: 'Normal mod' }, sport: { n: 'SPORT', col: '#ff2d4a', say: 'Spor mod' } };
  const TCOL = { spor: '#ff2d4a', luks: '#d9b46a', retro: '#ffb020', hud: '#3cf2ff', gece: '#6aa8ff', pist: '#ff7a1a' };
  function applyLook() {
    const m = MODES[theme.mode] || MODES.normal;
    const ac = m.col || TCOL[theme.theme] || theme.color;
    const r = document.documentElement;
    r.dataset.t = theme.theme; r.dataset.m = theme.mode || 'normal';
    r.style.setProperty('--ac', ac);
    $$('[data-mode]').forEach(b => b.classList.toggle('on', b.dataset.mode === (theme.mode || 'normal')));
  }
  function setMode(md) {
    if (theme.mode === md) return;
    theme.mode = md; sendTheme();
    call('speak', MODES[md].say);
    document.body.classList.remove('flash'); void document.body.offsetWidth; document.body.classList.add('flash');
    toast(MODES[md].n + ' mod');
  }
  $$('[data-mode]').forEach(b => b.onclick = () => setMode(b.dataset.mode));
  const COLORS = ['#00e0ff', '#2fd189', '#ff3d7f', '#ffb020', '#a970ff', '#ff5a36', '#ffffff'];
  let theme = Object.assign({ theme: 'neon', color: '#00e0ff', map: true, media: true, limitOn: true, limit: 120, up: true, mode: 'normal' }, store.get('theme', {}));
  function sendTheme() {
    store.set('theme', theme);
    call('theme', JSON.stringify(theme));
    try { $('#c-prev').contentWindow.__native.emit('theme', theme); } catch (e) { }
    renderTheme();
  }
  function renderTheme() {
    const t = $('#c-themes'); t.innerHTML = '';
    THEMES.forEach(x => { const b = document.createElement('button'); b.className = x.id === theme.theme ? 'on' : ''; b.innerHTML = '<b>' + x.n + '</b><span>' + x.d + '</span>'; b.onclick = () => { theme.theme = x.id; sendTheme(); }; t.appendChild(b); });
    const c = $('#c-colors'); c.innerHTML = '';
    COLORS.forEach(x => { const b = document.createElement('button'); b.style.background = x; b.className = x === theme.color ? 'on' : ''; b.onclick = () => { theme.color = x; sendTheme(); }; c.appendChild(b); });
    $('#c-map').checked = theme.map; $('#c-media').checked = theme.media; $('#c-limit').checked = theme.limitOn;
    $('#c-lim').value = theme.limit; $('#c-up').checked = theme.up !== false; $('#c-lim-v').textContent = theme.limit;
    $('#q-cl-s').textContent = (THEMES.find(x => x.id === theme.theme) || THEMES[0]).n + ' · ' + (MODES[theme.mode] || MODES.normal).n;
    applyLook();
  }
  $('#c-map').onchange = e => { theme.map = e.target.checked; sendTheme(); };
  $('#c-media').onchange = e => { theme.media = e.target.checked; sendTheme(); };
  $('#c-limit').onchange = e => { theme.limitOn = e.target.checked; sendTheme(); };
  $('#c-lim').oninput = e => { theme.limit = +e.target.value; $('#c-lim-v').textContent = theme.limit; };
  $('#c-lim').onchange = () => sendTheme();
  $('#c-prev').onload = () => { try { $('#c-prev').contentWindow.__native.emit('theme', theme); } catch (e) { } };

  let displays = [];
  const fl = d => Array.isArray(d.flags) ? d.flags.join(', ') : (d.flags || '');
  function loadDisplays() { displays = json(call('displays'), []) || []; renderDisplays(); }
  on('displays', d => { displays = d || []; renderDisplays(); });
  on('clusterResult', r => toast(r, 4000));
  function renderDisplays() {
    const l = $('#c-displays'); l.innerHTML = '';
    const others = displays.filter(d => !d.main);
    $('#c-hint').innerHTML = others.length
      ? 'Araçta <b>' + others.length + '</b> ek ekran bulundu. Göstergeyi bulmak için “Test” ile sırayla deneyin.'
      : 'Android’e açık ikinci ekran (gösterge) <b>bulunamadı</b>. Bu durumda tema yalnızca ana ekranda önizlenir. Sistem sayfasının ekran görüntüsünü gönderirseniz birlikte bakarız.';
    displays.forEach(d => {
      const el = document.createElement('div'); el.className = 'it disp';
      el.innerHTML = '<div class="t"><b>' + esc(d.name) + (d.main ? ' (ana ekran)' : '') + '</b><span class="mut small">#' + d.id + ' · ' + (d.w || '?') + '×' + (d.h || '?') + ' · ' + Math.round(d.hz || 0) + ' Hz' + (fl(d) ? ' · ' + esc(fl(d)) : '') + '</span></div>';
      if (!d.main) {
        const r = document.createElement('div'); r.className = 'row';
        const mk = (t, cls, fn) => { const b = document.createElement('button'); b.className = 'btn sm ' + cls; b.textContent = t; b.onclick = fn; r.appendChild(b); };
        if (d.shown) mk('Kapat', '', () => call('clusterHide'));
        else mk('Temayı burada aç', 'pri', () => { call('clusterShow', d.id, 'cluster.html'); sendTheme(); });
        mk('Test', '', () => call('clusterShow', d.id, 'cluster.html?test=1'));
        const nav = store.get('nav', null);
        if (nav) mk('Navigasyonu burada aç', '', () => call('launchOn', nav, d.id));
        el.appendChild(r);
      }
      l.appendChild(el);
    });
  }

  // ---- APK
  const logs = [];
  function refreshInstall() {
    const ok = !!call('canInstall');
    $('#i-perm-s').textContent = ok ? 'İzin verildi ✓' : 'İzin gerekli — “İzin ver”e basıp Koçak Drive’ı açın';
    $('#i-perm').classList.toggle('hide', ok);
    const dev = json(call('device'), {}); if (dev.abi) $('#i-abi').textContent = dev.abi;
  }
  $('#i-perm').onclick = () => call('installPermission');
  $('#i-pick').onclick = () => { if (A && !call('canInstall')) { toast('Önce yükleme izni verin'); call('installPermission'); return; } call('pickApk'); };
  const ST = { copy: 'Kopyalanıyor', wait: 'Hazırlanıyor', confirm: 'Onay bekleniyor', done: 'Kuruldu ✓', error: 'Hata' };
  on('install', e => {
    let it = logs.find(x => x.name === e.name);
    if (!it) { it = { name: e.name }; logs.unshift(it); }
    Object.assign(it, e);
    const l = $('#i-log'); l.innerHTML = '';
    logs.forEach(x => {
      const d = document.createElement('div'); d.className = 'it';
      const st = (ST[x.state] || x.state) + (x.state === 'copy' && x.p != null ? ' %' + Math.round(x.p * 100) : '') + (x.msg ? ' — ' + x.msg : '');
      d.innerHTML = '<span>📦</span><div class="t"><b>' + esc(x.name) + '</b><span class="small ' + (x.state === 'error' ? '' : 'mut') + '" style="' + (x.state === 'error' ? 'color:#ff6b6b' : x.state === 'done' ? 'color:#2fd189' : '') + '">' + esc(st) + '</span></div>';
      l.appendChild(d);
    });
    if (e.state === 'done') toast(e.name + ' kuruldu');
  });

  // ---- sistem
  const gb = b => (b / 1073741824).toFixed(1) + ' GB';
  function kv(el, rows) { el.innerHTML = rows.map(r => '<div><span>' + esc(r[0]) + '</span><span>' + r[1] + '</span></div>').join(''); }
  function loadSystem() {
    const d = json(call('device'), {});
    kv($('#s-dev'), [['Marka / model', esc((d.brand || '?') + ' ' + (d.model || ''))], ['Üretici', esc(d.maker || '?')], ['Donanım', esc((d.board || '') + ' / ' + (d.hw || ''))],
      ['Android', esc((d.android || '?') + ' (API ' + (d.sdk || '?') + ')')], ['Yazılım', esc(d.build || '?')], ['İşlemci', esc((d.abi || '?') + ' · ' + (d.cores || '?') + ' çekirdek')],
      ['Depolama', d.total ? gb(d.free) + ' boş / ' + gb(d.total) : '?']]);
    loadDisplays();
    kv($('#s-disp'), displays.map(x => [(x.main ? '★ ' : '') + '#' + x.id + ' ' + x.name, (x.w || '?') + '×' + (x.h || '?') + (fl(x) ? ' · ' + esc(fl(x)) : '')]));
    const others = displays.filter(x => !x.main).length;
    $('#s-disp-note').textContent = others ? others + ' ek ekran Android’e açık: göstergeye çizim denenebilir.' : 'Yalnızca ana ekran görünüyor: gösterge Android’e kapalı (araç kendi sistemiyle çiziyor).';
    const yes = '<b style="color:#2fd189">Evet</b>', no = '<b style="color:#ffb020">Hayır</b>';
    kv($('#s-perm'), [['Varsayılan ana ekran', d.launcherDefault ? yes : no], ['APK yükleme izni', d.canInstall ? yes : no], ['Medya bildirimi izni', d.media ? yes : no], ['GPS', speed >= 0 ? yes : no]]);
  }
  $$('[data-set]').forEach(b => b.onclick = () => call('openSettings', b.dataset.set === 'all' ? 'other' : b.dataset.set));

  // ---- yerleşik harita ve navigasyon
  let nmap = null, me = null, line = null, destMk = null, follow = true, pos = null, rt = store.get('route', null), prog = null, offCount = 0, said = {}, rerouting = false;
  let voice = store.get('voice', true);
  function ensureNav() {
    if (nmap || !window.L) return;
    nmap = L.map('nm', { zoomControl: false, attributionControl: true }).setView(pos ? [pos.lat, pos.lon] : [41.0082, 28.9784], pos ? 16 : 11);
    L.tileLayer(NAV_TILES.url, NAV_TILES.opt).addTo(nmap);
    me = L.marker([0, 0], { interactive: false, icon: L.divIcon({ className: 'me-dot', html: '<div id="me-ico"><svg viewBox="0 0 44 44"><circle cx="22" cy="22" r="20" fill="rgba(0,224,255,.18)"/><path d="M22 6 L33 36 L22 29 L11 36 Z" fill="#00e0ff" stroke="#fff" stroke-width="2.5" stroke-linejoin="round"/></svg></div>' }) });
    if (pos) me.addTo(nmap).setLatLng([pos.lat, pos.lon]);
    nmap.on('dragstart', () => { follow = false; });
    nmap.on('click', e => { if (!rt) destMenu({ name: 'Haritada seçilen nokta', lat: e.latlng.lat, lon: e.latlng.lng }); });
    if (rt) drawRoute();
  }
  function drawRoute() {
    if (!nmap) return;
    if (line) { line.remove(); line = null; } if (destMk) { destMk.remove(); destMk = null; }
    if (!rt) return;
    line = L.polyline(rt.coords, { color: '#00b7ff', weight: 9, opacity: .9 }).addTo(nmap);
    destMk = L.circleMarker([rt.to.lat, rt.to.lon], { radius: 11, color: '#fff', weight: 3, fillColor: '#ff3d7f', fillOpacity: 1 }).addTo(nmap);
  }
  function navUi() {
    const on = !!rt;
    $('#p-map').classList.toggle('routing', on);
    $('#n-turn').classList.toggle('hide', !on);
    $('#n-bar').classList.toggle('hide', !on);
    $('#n-voice').classList.toggle('off', !voice);
    $('#q-map-s').textContent = on ? '→ ' + rt.to.name : 'Yerleşik navigasyon';
    if (!on) return;
    $('#n-dest').textContent = '🏁 ' + rt.to.name;
    if (!prog) { $('#n-dist').textContent = Nav.fmtDist(rt.dist); $('#n-text').textContent = rt.steps[1] ? rt.steps[1].text : ''; $('#n-arrow').textContent = rt.steps[1] ? rt.steps[1].arrow : '↑'; $('#n-remain').textContent = Nav.fmtDist(rt.dist); $('#n-time').textContent = Nav.fmtTime(rt.dur); $('#n-eta').textContent = Nav.fmtEta(rt.dur); return; }
    $('#n-arrow').textContent = prog.next.arrow;
    $('#n-dist').textContent = Nav.fmtDist(prog.toNext);
    $('#n-text').textContent = prog.next.text;
    $('#n-then').textContent = prog.after && prog.toNext < 1500 ? 'Sonra: ' + prog.after.text : '';
    $('#n-remain').textContent = Nav.fmtDist(prog.remain);
    $('#n-time').textContent = Nav.fmtTime(prog.eta);
    $('#n-eta').textContent = Nav.fmtEta(prog.eta);
  }
  function say(t) { if (voice) call('speak', t); }
  function navTick() {
    if (!rt || !pos) return;
    prog = Nav.progress(rt, pos.lat, pos.lon, prog ? prog.idx : null);
    // sesli uyarılar: 600 m, 150 m ve manevra anında (adım başına bir kez)
    const k = prog.step, d = prog.toNext;
    if (d < 650 && d > 450 && !said[k + 'a']) { said[k + 'a'] = 1; say(Nav.fmtDist(d).replace(',', ' virgül ') + ' sonra ' + prog.next.text); }
    if (d < 160 && d > 40 && !said[k + 'b']) { said[k + 'b'] = 1; say(prog.next.text); }
    if (prog.arrived) { say('Varış noktasına ulaştınız'); toast('🏁 Hedefe ulaştınız'); stopRoute(); return; }
    // rotadan çıkıldıysa yeniden hesapla
    if (prog.off > 70 && speed > 5) offCount++; else offCount = 0;
    if (offCount >= 4 && !rerouting) { offCount = 0; reroute(); }
    navUi();
  }
  async function startRoute(dest) {
    if (!pos) { toast('Önce GPS konumu gerekli'); return; }
    toast('Rota hesaplanıyor…');
    try {
      rt = await Nav.route(pos, dest);
      prog = null; said = {}; store.set('route', rt);
      addRecent(dest);
      call('route', JSON.stringify(rt));
      drawRoute(); follow = true;
      if (nmap) nmap.fitBounds(line.getBounds(), { padding: [80, 80] });
      setTimeout(() => { follow = true; }, 3500);
      navUi(); navTick();
      say('Rota hazır. ' + Nav.fmtDist(rt.dist).replace(',', ' virgül ') + ', yaklaşık ' + Nav.fmtTime(rt.dur).replace('sa', 'saat').replace('dk', 'dakika'));
    } catch (e) { toast('Rota alınamadı: ' + e.message, 4000); }
  }
  async function reroute() {
    rerouting = true;
    try { const to = rt.to; rt = await Nav.route(pos, to); prog = null; said = {}; store.set('route', rt); call('route', JSON.stringify(rt)); drawRoute(); say('Rota yeniden hesaplandı'); }
    catch (e) { }
    rerouting = false;
  }
  function stopRoute() { rt = null; prog = null; store.set('route', null); call('route', ''); drawRoute(); navUi(); }
  function addRecent(d) {
    const r = store.get('recent', []).filter(x => Math.abs(x.lat - d.lat) > 1e-4 || Math.abs(x.lon - d.lon) > 1e-4);
    r.unshift({ name: d.name, addr: d.addr || '', lat: d.lat, lon: d.lon }); store.set('recent', r.slice(0, 12));
  }
  function destMenu(d) {
    const favs = store.get('favs', {});
    menu(d.name, null, [
      ['🧭', 'Rotayı başlat', () => startRoute(d)],
      ['🏠', 'Ev olarak kaydet', () => { favs.ev = d; store.set('favs', favs); toast('Ev kaydedildi'); }],
      ['💼', 'İş olarak kaydet', () => { favs.is = d; store.set('favs', favs); toast('İş kaydedildi'); }]
    ]);
  }
  function resItem(box, d, ico) {
    const b = document.createElement('button'); b.className = 'it';
    b.innerHTML = '<span>' + ico + '</span><div class="t"><b>' + esc(d.name) + '</b><span class="mut small">' + esc(d.addr || '') + (d.km != null ? ' · ' + d.km.toFixed(d.km < 10 ? 1 : 0) + ' km' : '') + '</span></div>';
    b.onclick = () => { $('#n-res').classList.add('hide'); $('#n-q').blur(); startRoute(d); };
    let t; b.addEventListener('pointerdown', () => { t = setTimeout(() => { t = 0; destMenu(d); }, 600); });
    b.addEventListener('pointerup', () => clearTimeout(t));
    box.appendChild(b);
  }
  function showSaved() {
    const box = $('#n-res'); box.innerHTML = '';
    const favs = store.get('favs', {}), rec = store.get('recent', []);
    if (favs.ev || favs.is) { box.insertAdjacentHTML('beforeend', '<div class="sec">Kayıtlı</div>'); if (favs.ev) resItem(box, Object.assign({}, favs.ev, { name: 'Ev — ' + favs.ev.name }), '🏠'); if (favs.is) resItem(box, Object.assign({}, favs.is, { name: 'İş — ' + favs.is.name }), '💼'); }
    if (rec.length) { box.insertAdjacentHTML('beforeend', '<div class="sec">Son gidilenler</div>'); rec.forEach(d => resItem(box, d, '🕘')); }
    if (!box.children.length) box.innerHTML = '<p class="mut small" style="padding:8px">Adres yazıp “Ara”ya basın. Haritaya dokunarak da hedef seçebilirsiniz. Sonuca uzun basınca Ev/İş olarak kaydedilir.</p>';
    box.classList.remove('hide');
  }
  async function doSearch() {
    const q = $('#n-q').value.trim(); if (!q) { showSaved(); return; }
    const box = $('#n-res'); box.innerHTML = '<p class="mut small" style="padding:8px">Aranıyor…</p>'; box.classList.remove('hide');
    try {
      const r = await Nav.search(q, pos);
      box.innerHTML = '';
      if (!r.length) box.innerHTML = '<p class="mut small" style="padding:8px">Sonuç bulunamadı.</p>';
      r.forEach(d => resItem(box, d, '📍'));
    } catch (e) { box.innerHTML = '<p class="small" style="padding:8px;color:#ff6b6b">Arama yapılamadı — internet bağlantısını kontrol edin.</p>'; }
  }
  $('#n-go').onclick = doSearch;
  $('#n-q').onkeydown = e => { if (e.key === 'Enter') doSearch(); };
  $('#n-q').onfocus = () => { if (!$('#n-q').value) showSaved(); };
  $('#n-center').onclick = () => { follow = true; if (nmap && pos) nmap.setView([pos.lat, pos.lon], 17); $('#n-res').classList.add('hide'); };
  $('#n-voice').onclick = () => { voice = !voice; store.set('voice', voice); navUi(); toast(voice ? 'Sesli yönlendirme açık' : 'Sesli yönlendirme kapalı'); };
  $('#n-stop').onclick = () => { stopRoute(); toast('Rota bitirildi'); };
  on('drive', d => {
    if (!d || !(d.lat || d.lon)) return;
    pos = { lat: d.lat, lon: d.lon };
    const sp = $('#n-speed');
    sp.firstChild.textContent = d.speed < 0 ? '--' : Math.round(d.speed);
    sp.classList.toggle('over', theme.limitOn && d.speed > theme.limit);
    if (nmap) {
      if (!nmap.hasLayer(me)) me.addTo(nmap);
      me.setLatLng([pos.lat, pos.lon]);
      const ic = document.getElementById('me-ico'); if (ic) ic.style.transform = 'rotate(' + (d.heading || 0) + 'deg)';
      if (follow && page === 'map') nmap.setView([pos.lat, pos.lon], Math.max(nmap.getZoom(), rt ? 16 : 15), { animate: true });
    }
    navTick();
  });
  // rota başka bir ekrandan değiştiyse
  on('route', r => { if (!r && rt) { rt = null; prog = null; drawRoute(); navUi(); } });

  // ---- YouTube: araçta uygulama varsa onu, yoksa uygulama içi YouTube
  const YT = 'com.google.android.youtube';
  $('#q-yt').onclick = () => {
    if (call('hasApp', YT)) { openApp(YT); return; }
    call('openWeb', 'https://m.youtube.com/');
  };
  function ytLabel() { $('#q-yt-s').textContent = call('hasApp', YT) ? 'YouTube uygulaması' : 'Uygulama içi YouTube'; }

  // ---- OBD (gerçek devir)
  let obd = { state: 'off' };
  on('obd', o => { if (!o) return; if (o.state !== 'data' || obd.state !== 'data') { obd = Object.assign(obd, o); renderObd(); } else Object.assign(obd, o); });
  function renderObd() {
    const saved = call('obdSaved');
    const M = { connecting: 'Bağlanıyor…', connected: 'Bağlandı — araç verisi okunuyor', data: 'Gerçek devir okunuyor ✓', error: 'Bağlanamadı', off: '' };
    $('#o-st').textContent = saved ? (obd.name || 'OBD adaptörü') + ': ' + (M[obd.state] || '') : 'Tahmini devir (GPS hızından)';
    $('#o-sub').textContent = obd.state === 'error' ? (obd.msg || '') + ' — kontak açıkken kendiliğinden yeniden denenir.' : saved ? 'Adaptör kayıtlı; uygulama açılınca otomatik bağlanır.' : 'Gerçek devir için ELM327 Bluetooth OBD adaptörü takıp araç Bluetooth ayarından eşleştirin.';
    $('#o-forget').classList.toggle('hide', !saved);
  }
  $('#o-pick').onclick = () => {
    if (A && !call('btPermission')) { toast('Bluetooth izni verin, sonra tekrar deneyin'); return; }
    const list = json(call('obdDevices'), []) || [];
    if (!list.length) { toast('Eşleşmiş Bluetooth cihazı yok. Önce adaptörü ayarlardan eşleştirin (PIN genelde 1234).', 4500); call('openSettings', 'bt'); return; }
    menu('OBD adaptörünü seçin', null, list.map(d => [/obd|elm|vlink|vgate|icar|v-link|konnwei/i.test(d.name) ? '🔌' : '📶', d.name + '  ' + d.address, () => { call('obdConnect', d.address); obd = { state: 'connecting', name: d.name }; renderObd(); }]));
  };
  $('#o-forget').onclick = () => { call('obdForget'); obd = { state: 'off' }; renderObd(); };
  $('#c-up').onchange = e => { theme.up = e.target.checked; sendTheme(); };

  // ---- araç sistemi taraması (ambiyans aydınlatma)
  function loadVehicle() {
    const v = json(call('vehicle'), {}) || {};
    const yes = '<b style="color:#2fd189">Var</b>', no = '<b style="color:#ffb020">Yok</b>';
    kv($('#s-veh'), [['Android Automotive', v.automotive ? yes : no], ['Araç API (Car)', v.carApi ? yes : no], ['Araç servis paketleri', String((v.pkgs || []).length)]].concat((v.pkgs || []).slice(0, 14).map(p => ['•', esc(p)])));
    $('#s-veh-note').textContent = v.carApi || v.automotive
      ? 'Araç API’si mevcut: ambiyans/sürüş modu erişimi izinlere bağlı. Bu kartın fotoğrafını gönderin, inceleyelim.'
      : 'Ambiyans aydınlatma ve sürüş modu aracın kendi sisteminde; Android uygulamalarına açık bir arayüz görünmüyor. Listedeki paketlerin fotoğrafını gönderirseniz bir yol olup olmadığına bakarız.';
  }

  on('resume', () => { refreshMediaPerm(); ytLabel(); loadApps(); if (page === 'install') refreshInstall(); if (page === 'system') loadSystem(); });

  // ---- başlangıç
  renderTheme(); renderVideos(); showEmpty(); refreshMediaPerm(); ytLabel(); navUi();
  if (rt) setTimeout(() => call('route', JSON.stringify(rt)), 800);
  loadApps(); loadDisplays();
  if (!A) toast('Tarayıcı önizlemesi (Android köprüsü yok)');
})();
