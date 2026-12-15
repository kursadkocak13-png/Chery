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
    if (p === 'system') loadSystem();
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
    { id: 'neon', n: 'Neon', d: 'Parlak tek kadran' },
    { id: 'spor', n: 'Spor', d: 'Kırmızı yarış teması' },
    { id: 'klasik', n: 'Klasik', d: 'İkiz kadran' },
    { id: 'minimal', n: 'Minimal', d: 'Büyük dijital hız' },
    { id: 'harita', n: 'Harita', d: 'Tam ekran navigasyon' }
  ];
  const COLORS = ['#00e0ff', '#2fd189', '#ff3d7f', '#ffb020', '#a970ff', '#ff5a36', '#ffffff'];
  let theme = Object.assign({ theme: 'neon', color: '#00e0ff', map: true, media: true, limitOn: true, limit: 120 }, store.get('theme', {}));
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
    $('#c-lim').value = theme.limit; $('#c-lim-v').textContent = theme.limit;
    $('#q-cl-s').textContent = (THEMES.find(x => x.id === theme.theme) || THEMES[0]).n + ' teması';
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

  on('resume', () => { refreshMediaPerm(); loadApps(); if (page === 'install') refreshInstall(); if (page === 'system') loadSystem(); });

  // ---- başlangıç
  renderTheme(); renderVideos(); showEmpty(); refreshMediaPerm();
  loadApps(); loadDisplays();
  if (!A) toast('Tarayıcı önizlemesi (Android köprüsü yok)');
})();
