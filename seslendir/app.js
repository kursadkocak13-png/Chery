/* Seslendir – arayüz ve oynatma mantığı */
(function () {
  'use strict';

  const { buildSegments, makeDictionary, isAndroid, on, callJson } = window.TTS;
  const Cloud = window.Cloud;
  const deviceEngine = window.TTS.engine;
  const $ = id => document.getElementById(id);

  const el = {
    text: $('text'), reader: $('reader'), counter: $('counter'), status: $('status'),
    bar: $('progress-bar'), play: $('btn-play'), prev: $('btn-prev'), next: $('btn-next'), stop: $('btn-stop'),
    voice: $('voice'), onlyTr: $('only-tr'), voiceWarn: $('voice-warn'),
    rate: $('rate'), rateOut: $('rate-out'), pitch: $('pitch'), pitchOut: $('pitch-out'),
    pitchField: $('pitch-field'), pitchNote: $('pitch-note'),
    file: $('file-input'), exportBtn: $('btn-export'), exportStatus: $('export-status'), exportHint: $('export-hint'),
    savedPanel: $('saved-panel'), savedList: $('saved-list'), savedEmpty: $('saved-empty'),
    savedCount: $('saved-count'), savedBtn: $('btn-saved'),
    cloudBox: $('cloud-box'), provider: $('provider'), providerInfo: $('provider-info'),
    key: $('api-key'), keyShow: $('btn-key-show'), region: $('api-region'), regionRow: $('region-row'),
    connect: $('btn-connect'), usage: $('usage'),
    styleRow: $('style-row'), style: $('style'), instrRow: $('instr-row'), instr: $('instr'),
    urlForm: $('url-form'), urlInput: $('url-input'),
    dictForm: $('dict-form'), dictFrom: $('dict-from'), dictTo: $('dict-to'), dictList: $('dict-list'),
  };

  // ---------- Kalıcı ayarlar (her erişim try/catch: gizli pencere vb.) ----------
  const store = {
    get(k, def) { try { const v = localStorage.getItem('sl.' + k); return v == null ? def : JSON.parse(v); } catch (e) { return def; } },
    set(k, v) { try { localStorage.setItem('sl.' + k, JSON.stringify(v)); } catch (e) { /* yok say */ } },
  };
  const settings = Object.assign({
    mode: 'cloud', provider: 'azure', voices: {}, rate: 1, pitch: 1, onlyTr: true, style: '', instr: '',
  }, store.get('settings', {}));
  if (typeof settings.voice === 'string') { settings.voices = { device: settings.voice }; delete settings.voice; }
  if (!settings.voices || typeof settings.voices !== 'object') settings.voices = {};
  if (!Cloud.PROVIDERS[settings.provider]) settings.provider = 'azure';
  if (settings.mode !== 'device') settings.mode = 'cloud';
  const saveSettings = () => store.set('settings', settings);

  const keys = store.get('keys', {});            // {sağlayıcı: {key, region}}
  const voiceCache = store.get('voiceCache', {}); // {sağlayıcı: [ses]}
  const usage = store.get('usage', {});           // {sağlayıcı: {m: 'YYYY-MM', n}}
  let dictEntries = store.get('dict', []);
  let dict = makeDictionary(dictEntries);

  const isCloud = () => settings.mode === 'cloud';
  const engine = () => (isCloud() ? Cloud.engine : deviceEngine);
  const vkey = () => (isCloud() ? settings.provider : 'device');
  const provider = () => Cloud.PROVIDERS[settings.provider];
  const keyOf = () => keys[settings.provider] || {};

  // ---------- Metin alanı ----------
  el.text.value = store.get('draft', '');
  let draftTimer;
  el.text.addEventListener('input', () => {
    updateCounter();
    clearTimeout(draftTimer);
    draftTimer = setTimeout(() => store.set('draft', el.text.value), 400);
  });
  function updateCounter() {
    const t = el.text.value.replace(window.TTS.PAUSE_RE, ' ');
    const words = (t.match(/[\p{L}\p{N}]+/gu) || []).length;
    // Ortalama Türkçe konuşma hızı ~ dakikada 150 kelime
    const min = words / (150 * settings.rate);
    const dur = min < 1 ? Math.max(0, Math.round(min * 60)) + ' sn' : Math.round(min) + ' dk';
    el.counter.textContent = `${t.length.toLocaleString('tr-TR')} karakter · ${words.toLocaleString('tr-TR')} kelime · ~${dur}`;
  }
  function setText(t) {
    stopReading();
    el.text.value = t;
    store.set('draft', t);
    updateCounter();
  }
  /** İçe aktarılan metin: mevcut metin varsa sorar */
  function importText(t, msg) {
    const cur = el.text.value.trim();
    if (cur && cur !== t.trim() && !confirm('Mevcut metnin yerine yeni metin konsun mu?')) { status(''); return; }
    setText(t);
    el.text.scrollTop = 0;
    status(msg);
  }

  $('btn-clear').addEventListener('click', () => {
    if (el.text.value && !confirm('Metin silinsin mi?')) return;
    setText('');
    el.text.focus();
  });

  $('btn-paste').addEventListener('click', async () => {
    let t = null;
    if (isAndroid) t = callJson('clipboardText');
    else {
      try { t = await navigator.clipboard.readText(); } catch (e) { t = null; }
    }
    if (t == null) { status('Panoya erişilemedi. Metni alana uzun basıp yapıştırın.'); return; }
    if (!t.trim()) { status('Pano boş.'); return; }
    setText(el.text.value ? el.text.value.replace(/\s*$/, '\n\n') + t : t);
  });

  // ---------- Belge ve web sayfası ----------
  el.file.addEventListener('change', async () => {
    const f = el.file.files[0];
    el.file.value = '';
    if (!f) return;
    status(`"${f.name}" okunuyor…`, true);
    try {
      const r = await window.Importers.readFile(f);
      importText(r.text, `"${f.name}" açıldı${r.info ? ' · ' + r.info : ''}.`);
    } catch (e) {
      status(e.message || 'Dosya okunamadı.');
    }
  });

  $('btn-url').addEventListener('click', () => {
    el.urlForm.hidden = !el.urlForm.hidden;
    if (!el.urlForm.hidden) el.urlInput.focus();
  });
  $('url-cancel').addEventListener('click', () => { el.urlForm.hidden = true; });
  el.urlForm.addEventListener('submit', async e => {
    e.preventDefault();
    status('Sayfa getiriliyor…', true);
    try {
      const r = await window.Importers.readUrl(el.urlInput.value);
      el.urlForm.hidden = true;
      el.urlInput.value = '';
      importText(r.text, `Sayfanın metni alındı${r.info ? ' · ' + r.info : ''}. Gereksiz kısımları silip ▶ ile dinleyin.`);
    } catch (err) {
      status(err.message);
    }
  });

  $('btn-pause').addEventListener('click', () => {
    stopReading();
    const t = el.text;
    const s = t.selectionStart == null ? t.value.length : t.selectionStart;
    const e = t.selectionEnd == null ? s : t.selectionEnd;
    const before = t.value.slice(0, s);
    const ins = (before && !/\s$/.test(before) ? ' ' : '') + '[ara 1 sn] ';
    t.focus();
    t.setRangeText(ins, s, e, 'end');
    t.dispatchEvent(new Event('input'));
    status('Duraklama eklendi. Süreyi değiştirmek için sayıyı düzenleyin (ör. [ara 2,5 sn]).');
  });

  // ---------- Kayıtlı metinler ----------
  let saved = store.get('saved', []);
  function renderSaved() {
    el.savedCount.textContent = saved.length;
    el.savedEmpty.hidden = saved.length > 0;
    el.savedList.textContent = '';
    saved.forEach(item => {
      const li = document.createElement('li');
      const open = document.createElement('button');
      open.className = 'open';
      open.type = 'button';
      const b = document.createElement('b');
      b.textContent = item.text.trim().split('\n')[0].slice(0, 80) || '(boş)';
      const small = document.createElement('small');
      small.textContent = new Date(item.at).toLocaleString('tr-TR', { dateStyle: 'medium', timeStyle: 'short' })
        + ' · ' + item.text.length.toLocaleString('tr-TR') + ' karakter';
      open.append(b, small);
      open.addEventListener('click', () => { setText(item.text); closeSaved(); });
      const del = document.createElement('button');
      del.className = 'ghost small';
      del.type = 'button';
      del.textContent = 'Sil';
      del.addEventListener('click', () => {
        saved = saved.filter(x => x.id !== item.id);
        store.set('saved', saved);
        renderSaved();
      });
      li.append(open, del);
      el.savedList.append(li);
    });
  }
  $('btn-save').addEventListener('click', () => {
    const t = el.text.value;
    if (!t.trim()) { status('Kaydedilecek metin yok.'); return; }
    saved = saved.filter(x => x.text !== t);
    saved.unshift({ id: Date.now().toString(36), text: t, at: Date.now() });
    saved = saved.slice(0, 50);
    store.set('saved', saved);
    renderSaved();
    status('Metin kaydedildi.');
  });
  function openSaved() { el.savedPanel.hidden = false; el.savedBtn.setAttribute('aria-expanded', 'true'); }
  function closeSaved() { el.savedPanel.hidden = true; el.savedBtn.setAttribute('aria-expanded', 'false'); }
  el.savedBtn.addEventListener('click', openSaved);
  $('btn-saved-close').addEventListener('click', closeSaved);
  el.savedPanel.addEventListener('click', e => { if (e.target === el.savedPanel) closeSaved(); });

  // ---------- Telaffuz sözlüğü ----------
  function renderDict() {
    el.dictList.textContent = '';
    dictEntries.forEach((d, i) => {
      const li = document.createElement('li');
      const span = document.createElement('span');
      const b = document.createElement('b');
      b.textContent = d.from;
      span.append(b, ' → ' + d.to);
      const del = document.createElement('button');
      del.type = 'button';
      del.className = 'link';
      del.textContent = 'Sil';
      del.setAttribute('aria-label', `"${d.from}" kaydını sil`);
      del.addEventListener('click', () => { dictEntries.splice(i, 1); saveDict(); });
      li.append(span, del);
      el.dictList.append(li);
    });
  }
  function saveDict() {
    store.set('dict', dictEntries);
    dict = makeDictionary(dictEntries);
    renderDict();
  }
  el.dictForm.addEventListener('submit', e => {
    e.preventDefault();
    const from = el.dictFrom.value.trim();
    const to = el.dictTo.value.trim();
    if (!from || !to) return;
    dictEntries = dictEntries.filter(d => d.from.toLocaleLowerCase('tr') !== from.toLocaleLowerCase('tr'));
    dictEntries.unshift({ from, to });
    saveDict();
    el.dictFrom.value = '';
    el.dictTo.value = '';
    el.dictFrom.focus();
  });

  // ---------- Ses motoru: cihaz / yapay zekâ ----------
  const segBtns = Array.from(document.querySelectorAll('.seg [data-mode]'));
  segBtns.forEach(b => b.addEventListener('click', () => {
    if (settings.mode === b.dataset.mode) return;
    stopReading();
    settings.mode = b.dataset.mode;
    saveSettings();
    applyMode();
    autoLoadVoices();
  }));

  function applyMode() {
    segBtns.forEach(b => b.setAttribute('aria-checked', String(b.dataset.mode === settings.mode)));
    document.body.classList.toggle('mode-cloud', isCloud());
    el.cloudBox.hidden = !isCloud();
    const p = provider();
    el.provider.value = settings.provider;
    el.providerInfo.textContent = p.info;
    el.regionRow.hidden = !p.region;
    const k = keyOf();
    el.key.value = k.key || '';
    el.region.value = k.region || '';
    Cloud.engine.configure(settings.provider, k);
    const pitchOk = !isCloud() || p.pitch;
    el.pitch.disabled = !pitchOk;
    el.pitchField.classList.toggle('off', !pitchOk);
    el.pitchNote.hidden = pitchOk;
    el.instrRow.hidden = !(isCloud() && p.instructions);
    renderUsage();
    renderVoices();
    renderExportHint();
  }

  el.provider.addEventListener('change', () => {
    stopReading();
    settings.provider = el.provider.value;
    saveSettings();
    applyMode();
    autoLoadVoices();
  });

  function saveKey() {
    keys[settings.provider] = { key: el.key.value.trim(), region: el.region.value.trim().toLowerCase().replace(/\s+/g, '') };
    if (!provider().region) delete keys[settings.provider].region;
    store.set('keys', keys);
    Cloud.engine.configure(settings.provider, keys[settings.provider]);
  }
  el.key.addEventListener('change', () => { saveKey(); autoLoadVoices(true); });
  el.region.addEventListener('change', () => { saveKey(); autoLoadVoices(true); });
  el.keyShow.addEventListener('click', () => {
    const show = el.key.type === 'password';
    el.key.type = show ? 'text' : 'password';
    el.keyShow.textContent = show ? 'Gizle' : 'Göster';
  });

  async function loadVoices() {
    saveKey();
    const p = provider();
    const k = keyOf();
    if (!k.key) { status(`${p.name} API anahtarını girin.`); el.key.focus(); return; }
    if (p.region && !k.region) { status('Azure bölgesini girin (ör. westeurope).'); el.region.focus(); return; }
    const forProvider = settings.provider;
    el.connect.disabled = true;
    status(`${p.name} sesleri yükleniyor…`, true);
    try {
      const list = await p.voices(k);
      voiceCache[forProvider] = list;
      store.set('voiceCache', voiceCache);
      if (settings.provider === forProvider) renderVoices();
      const tr = list.filter(isTr).length;
      status(`${p.name} bağlandı · Türkçe konuşabilen ${tr} ses. ▶ ile dinleyin.`);
    } catch (e) {
      status(Cloud.explain(e, p.name));
    } finally {
      el.connect.disabled = false;
    }
  }
  function autoLoadVoices(force) {
    if (!isCloud() || !keyOf().key) return;
    if (force || !(voiceCache[settings.provider] || []).length) loadVoices();
  }
  el.connect.addEventListener('click', loadVoices);

  // Kullanım sayacı (bu cihazda, bu ay)
  const month = () => new Date().toISOString().slice(0, 7);
  Cloud.engine.onUsage = (prov, n) => {
    const u = usage[prov] && usage[prov].m === month() ? usage[prov] : { m: month(), n: 0 };
    u.n += n;
    usage[prov] = u;
    store.set('usage', usage);
    if (prov === settings.provider) renderUsage();
  };
  function renderUsage() {
    const u = usage[settings.provider];
    const n = u && u.m === month() ? u.n : 0;
    el.usage.textContent = n ? `Bu ay bu cihazdan: ${n.toLocaleString('tr-TR')} karakter` : '';
  }

  // ---------- Sesler ----------
  let deviceVoices = [];
  const nativeTr = v => /^tr([-_]|$)/i.test(v.lang || '') || /^tur/i.test(v.lang || '');
  const isTr = v => nativeTr(v) || v.lang === 'mul' || /multilingual/i.test(v.id || '');

  /** Doğallık puanı: yüksek = daha doğal. Robotik sesler listenin sonuna iner. */
  function quality(v) {
    if (!isCloud()) return v.local ? 0 : 1;
    const id = v.id || '';
    switch (settings.provider) {
      case 'google':
        if (/chirp3-hd/i.test(id)) return 5;
        if (/chirp/i.test(id)) return 4;
        if (/studio|neural2/i.test(id)) return 3;
        if (/wavenet/i.test(id)) return 2;
        return 0; // Standard: belirgin biçimde robotik
      case 'azure':
        if (/dragonhd/i.test(id)) return 4;
        if (nativeTr(v)) return 3;
        if (/multilingual/i.test(id)) return 2;
        return 1;
      default: return 2;
    }
  }

  function renderVoices() {
    const all = isCloud() ? (voiceCache[settings.provider] || []) : deviceVoices;
    const tr = all.filter(isTr);
    const list = settings.onlyTr && tr.length ? tr.slice() : all.slice();
    // Önce asıl Türkçe sesler, sonra doğallık, sonra ad
    list.sort((a, b) => (nativeTr(b) - nativeTr(a)) || (quality(b) - quality(a))
      || (isTr(b) - isTr(a)) || ((b.local ? 1 : 0) - (a.local ? 1 : 0)) || a.name.localeCompare(b.name, 'tr'));

    el.voice.textContent = '';
    if (!list.length) {
      const o = document.createElement('option');
      o.value = '';
      if (isCloud()) o.textContent = 'Önce sesleri yükleyin';
      else o.textContent = deviceEngine.available ? 'Varsayılan ses' : 'Seslendirme desteklenmiyor';
      el.voice.append(o);
    }
    list.forEach(v => {
      const o = document.createElement('option');
      o.value = v.id;
      const q = quality(v);
      let label = v.name;
      if (isCloud()) {
        if (!nativeTr(v) && v.lang !== 'mul') label += ` (${v.lang}${/multilingual/i.test(v.id) ? ', çok dilli' : ''})`;
        if (settings.provider === 'google' && q === 0) label += ' · standart (daha robotik)';
        else if (q >= 4) label = '★ ' + label;
      } else {
        if (!isAndroid) label += ` (${v.lang})`;
        if (!v.local) label += ' · internet gerekir';
      }
      o.textContent = label;
      el.voice.append(o);
    });

    let cur = settings.voices[vkey()];
    if (!list.some(v => v.id === cur)) {
      cur = list.length ? list[0].id : '';
      settings.voices[vkey()] = cur;
      saveSettings();
    }
    el.voice.value = cur;

    let warn = '';
    if (isCloud()) {
      if (all.length && !tr.length) warn = 'Bu hesapta Türkçe konuşabilen ses bulunamadı; tüm sesler listelendi.';
    } else if (!deviceEngine.available) {
      warn = 'Bu tarayıcı cihaz sesini desteklemiyor. "Yapay zekâ sesi"ni kullanın.';
    } else if (deviceVoices.length && !tr.length) {
      warn = isAndroid
        ? 'Cihazda Türkçe ses yok. "Türkçe ses paketi indir" ile yükleyin.'
        : 'Bu tarayıcıda Türkçe ses bulunamadı; tüm sesler listelendi.';
    } else {
      warn = 'Cihaz sesi ücretsizdir ama robotik duyulabilir. Doğal ses için "Yapay zekâ sesi"ni seçin.';
    }
    el.voiceWarn.textContent = warn;
    el.voiceWarn.hidden = !warn;
    renderStyles();
  }

  const STYLE_TR = {
    cheerful: 'Neşeli', sad: 'Üzgün', angry: 'Kızgın', excited: 'Heyecanlı', friendly: 'Samimi', hopeful: 'Umutlu',
    shouting: 'Bağırarak', whispering: 'Fısıldayarak', terrified: 'Dehşete düşmüş', unfriendly: 'Soğuk', calm: 'Sakin',
    serious: 'Ciddi', gentle: 'Nazik', empathetic: 'Empatik', chat: 'Sohbet', assistant: 'Asistan', newscast: 'Haber spikeri',
    'newscast-casual': 'Haber (rahat)', 'newscast-formal': 'Haber (resmî)', customerservice: 'Müşteri hizmetleri',
    'narration-professional': 'Profesyonel anlatıcı', 'narration-relaxed': 'Rahat anlatıcı', 'documentary-narration': 'Belgesel anlatımı',
    'sports-commentary': 'Spor yorumcusu', 'sports-commentary-excited': 'Spor yorumcusu (heyecanlı)',
    'advertisement-upbeat': 'Reklam (enerjik)', affectionate: 'Sevecen', lyrical: 'Lirik', 'poetry-reading': 'Şiir okuma',
    embarrassed: 'Mahcup', fearful: 'Korkmuş', disgruntled: 'Hoşnutsuz', depressed: 'Bunalımlı', envious: 'Kıskanç',
    story: 'Hikâye anlatımı', storytelling: 'Hikâye anlatımı',
  };
  function renderStyles() {
    const v = currentVoice();
    const styles = isCloud() && provider().styles && v && v.styles ? v.styles : [];
    el.styleRow.hidden = !styles.length;
    el.style.textContent = '';
    if (!styles.length) return;
    [''].concat(styles).forEach(s => {
      const o = document.createElement('option');
      o.value = s;
      o.textContent = s ? (STYLE_TR[s] || s) : 'Doğal (varsayılan)';
      el.style.append(o);
    });
    if (!styles.includes(settings.style)) settings.style = '';
    el.style.value = settings.style;
  }
  el.style.addEventListener('change', () => { settings.style = el.style.value; saveSettings(); if (playing) speakCurrent(); });
  el.instr.value = settings.instr;
  el.instr.addEventListener('change', () => { settings.instr = el.instr.value.trim(); saveSettings(); if (playing) speakCurrent(); });

  function currentVoice() {
    const list = isCloud() ? (voiceCache[settings.provider] || []) : deviceVoices;
    return list.find(v => v.id === settings.voices[vkey()]) || null;
  }

  deviceEngine.init((list, info) => {
    deviceVoices = list;
    if (!isCloud()) renderVoices();
    if (info && info.error === 'init' && !isCloud()) status('Cihazın ses motoru başlatılamadı. "Ses motoru ayarları"ndan bir motor seçin.');
  });

  el.voice.addEventListener('change', () => {
    settings.voices[vkey()] = el.voice.value;
    saveSettings();
    renderStyles();
    if (playing) speakCurrent(); // yeni sesle cümleyi baştan oku
  });
  el.onlyTr.checked = settings.onlyTr;
  el.onlyTr.addEventListener('change', () => { settings.onlyTr = el.onlyTr.checked; saveSettings(); renderVoices(); });

  function bindRange(input, out, key, fmt) {
    input.value = settings[key];
    out.textContent = fmt(settings[key]);
    input.addEventListener('input', () => {
      settings[key] = parseFloat(input.value);
      out.textContent = fmt(settings[key]);
      saveSettings();
      updateCounter();
    });
    // Değişiklik çalan cümleye hemen uygulansın
    input.addEventListener('change', () => { if (playing) speakCurrent(); });
  }
  bindRange(el.rate, el.rateOut, 'rate', v => v.toFixed(2).replace(/0$/, '') + '×');
  bindRange(el.pitch, el.pitchOut, 'pitch', v => v.toFixed(2).replace(/0$/, ''));
  $('btn-reset').addEventListener('click', () => {
    [[el.rate, 'rate'], [el.pitch, 'pitch']].forEach(([input, key]) => {
      settings[key] = 1;
      input.value = 1;
      input.dispatchEvent(new Event('input'));
    });
    if (playing) speakCurrent();
  });

  $('btn-tts-settings').addEventListener('click', () => window.Android && window.Android.ttsOpenSettings());
  $('btn-tts-install').addEventListener('click', () => window.Android && window.Android.ttsInstallData());

  function opts() {
    const p = provider();
    return {
      voice: settings.voices[vkey()] || '',
      voiceObj: currentVoice(),
      rate: settings.rate,
      pitch: isCloud() && !p.pitch ? 1 : settings.pitch,
      style: isCloud() && p.styles ? settings.style : '',
      instructions: isCloud() && p.instructions ? settings.instr : '',
    };
  }

  // ---------- Okuma ----------
  let text = '';       // okunan metnin anlık görüntüsü
  let segs = [];       // [{start, end, pause?}]
  let idx = 0;         // okunan bölüm
  let playing = false;
  let reading = false; // okuma görünümü açık mı
  let spans = [];
  let pauseTimer = 0;
  let lastWord = -1;

  function status(msg, loading) {
    el.status.textContent = msg || '';
    el.status.classList.toggle('loading', !!loading);
  }

  function esc(s) {
    return s.replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  }
  const fmtSec = ms => (ms / 1000).toLocaleString('tr-TR', { maximumFractionDigits: 1 }) + ' sn';

  function openReader() {
    text = el.text.value;
    segs = buildSegments(text);
    if (!segs.some(s => !s.pause)) return false;
    let html = '';
    let pos = 0;
    segs.forEach((s, i) => {
      html += esc(text.slice(pos, s.start));
      html += s.pause
        ? `<span class="s pz" data-i="${i}" title="Duraklama">⏸ ${fmtSec(s.pause)}</span>`
        : `<span class="s" data-i="${i}">${esc(text.slice(s.start, s.end))}</span>`;
      pos = s.end;
    });
    html += esc(text.slice(pos));
    el.reader.innerHTML = html;
    spans = Array.from(el.reader.querySelectorAll('.s'));
    el.reader.style.height = el.text.offsetHeight + 'px';
    el.reader.scrollTop = el.text.scrollTop;
    el.text.hidden = true;
    el.reader.hidden = false;
    reading = true;
    idx = 0;
    return true;
  }

  function closeReader() {
    reading = false;
    el.reader.hidden = true;
    el.text.hidden = false;
    el.reader.textContent = '';
    spans = [];
    setProgress(0);
  }

  el.reader.addEventListener('click', e => {
    const s = e.target.closest('.s');
    if (!s) return;
    idx = Number(s.dataset.i);
    playing = true;
    document.body.classList.add('playing');
    speakCurrent();
  });

  function setProgress(f) { el.bar.style.width = (Math.max(0, Math.min(1, f)) * 100).toFixed(1) + '%'; }

  function markSentence() {
    spans.forEach((s, i) => {
      s.classList.toggle('now', i === idx);
      s.classList.toggle('done', i < idx);
      if (s.firstElementChild) s.textContent = s.textContent; // kelime vurgusunu temizle
    });
    lastWord = -1;
    const cur = spans[idx];
    if (cur) {
      const top = cur.offsetTop;
      if (top < el.reader.scrollTop || top + cur.offsetHeight > el.reader.scrollTop + el.reader.clientHeight) {
        el.reader.scrollTop = top - el.reader.clientHeight / 3;
      }
    }
    setProgress(segs.length ? idx / segs.length : 0);
  }

  function markWord(start, len) {
    const cur = spans[idx];
    const s = segs[idx];
    if (!cur || !s || s.pause) return;
    const t = text.slice(s.start, s.end);
    if (start < 0 || start >= t.length) return;
    if (!len) { const m = /^[\p{L}\p{N}'’-]+/u.exec(t.slice(start)); len = m ? m[0].length : 1; }
    cur.innerHTML = esc(t.slice(0, start)) + '<mark>' + esc(t.slice(start, start + len)) + '</mark>' + esc(t.slice(start + len));
    setProgress((idx + start / t.length) / segs.length);
  }

  // Yapay zekâ seslerinde kelime konumu, çalınan sürenin oranından tahmin edilir
  function markFraction(f) {
    const s = segs[idx];
    if (!s || s.pause) return;
    if (!s.words) {
      const t = text.slice(s.start, s.end);
      s.words = [];
      let total = 0;
      for (const m of t.matchAll(/[\p{L}\p{N}'’-]+/gu)) {
        s.words.push({ start: m.index, len: m[0].length, at: total });
        total += m[0].length + 2; // kelime arası boşluk da zaman alır
      }
      s.wordTotal = total || 1;
    }
    const target = Math.max(0, Math.min(1, f)) * s.wordTotal;
    let w = 0;
    while (w + 1 < s.words.length && s.words[w + 1].at <= target) w++;
    if (w === lastWord || !s.words[w]) return;
    lastWord = w;
    markWord(s.words[w].start, s.words[w].len);
  }

  function prefetchAhead() {
    if (!isCloud()) return;
    const o = opts();
    let n = 0;
    for (let i = idx + 1; i < segs.length && n < 2; i++) {
      if (segs[i].pause) continue;
      Cloud.engine.prefetch(dict(text.slice(segs[i].start, segs[i].end)).out, o);
      n++;
    }
  }

  function speakCurrent() {
    clearTimeout(pauseTimer);
    if (idx >= segs.length) { finish(); return; }
    markSentence();
    const s = segs[idx];
    const myIdx = idx;
    const where = `${idx + 1} / ${segs.length}`;
    if (s.pause) {
      engine().stop();
      status(`Duraklama ${fmtSec(s.pause)} · ${where}`);
      pauseTimer = setTimeout(() => {
        if (!playing || idx !== myIdx) return;
        idx++;
        speakCurrent();
      }, s.pause);
      return;
    }
    const d = dict(text.slice(s.start, s.end));
    status(`Cümle ${where}`);
    engine().speak(d.out, opts(), {
      onLoading() { if (idx === myIdx) status(`Ses hazırlanıyor… · ${where}`, true); },
      onStart() { if (idx === myIdx) status(`Cümle ${where}`); },
      onBoundary(start, len) {
        if (idx !== myIdx) return;
        const m = d.map(start, len);
        markWord(m.start, m.len);
      },
      onFraction(f) { if (idx === myIdx) markFraction(f); },
      onEnd() {
        if (!playing || idx !== myIdx) return;
        idx++;
        speakCurrent();
      },
      onError(msg) {
        if (idx !== myIdx) return;
        pause();
        status(msg);
      },
    });
    prefetchAhead();
  }

  function play() {
    if (!isCloud() && !deviceEngine.available) { status('Bu tarayıcı cihaz sesini desteklemiyor. "Yapay zekâ sesi"ni seçin.'); return; }
    if (isCloud() && !keyOf().key) {
      status(`Yapay zekâ sesi için ${provider().name} API anahtarı girin ya da "Cihaz sesi"ni seçin.`);
      el.key.focus();
      return;
    }
    if (!reading) {
      if (!openReader()) { status('Önce seslendirilecek bir metin yazın.'); el.text.focus(); return; }
    }
    if (idx >= segs.length) idx = 0;
    playing = true;
    document.body.classList.add('playing');
    speakCurrent();
  }

  function pause() {
    playing = false;
    clearTimeout(pauseTimer);
    document.body.classList.remove('playing');
    engine().stop();
    if (reading) status(`Duraklatıldı · ${idx + 1} / ${segs.length}`);
  }

  function finish() {
    playing = false;
    document.body.classList.remove('playing');
    idx = segs.length;
    markSentence();
    setProgress(1);
    status('Bitti. Tekrar dinlemek için ▶, düzenlemek için ■');
    idx = 0;
  }

  function stopReading() {
    clearTimeout(pauseTimer);
    if (playing) engine().stop();
    playing = false;
    document.body.classList.remove('playing');
    if (reading) closeReader();
    status('');
  }

  function step(dir) {
    if (!reading) return;
    idx = Math.max(0, Math.min(segs.length - 1, idx + dir));
    if (playing) speakCurrent();
    else { markSentence(); status(`${idx + 1} / ${segs.length}`); }
  }

  el.play.addEventListener('click', () => (playing ? pause() : play()));
  el.stop.addEventListener('click', () => { stopReading(); el.text.focus(); });
  el.prev.addEventListener('click', () => step(-1));
  el.next.addEventListener('click', () => step(1));

  document.addEventListener('keydown', e => {
    if (e.target === el.text || e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT') {
      if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); play(); }
      return;
    }
    if (e.key === ' ') { e.preventDefault(); playing ? pause() : play(); }
    else if (e.key === 'ArrowLeft') step(-1);
    else if (e.key === 'ArrowRight') step(1);
    else if (e.key === 'Escape') { if (!el.savedPanel.hidden) closeSaved(); else stopReading(); }
  });

  // ---------- Başka uygulamadan paylaşılan metin (Android "Paylaş → Seslendir") ----------
  function takeShared(t) {
    if (typeof t !== 'string' || !t.trim()) return;
    setText(t);
    status('Paylaşılan metin alındı. ▶ ile dinleyin.');
  }
  on('sharedText', takeShared);
  if (isAndroid) takeShared(callJson('takeSharedText'));

  // ---------- Ses dosyası olarak kaydet ----------
  let exporting = false;

  function renderExportHint() {
    let hint;
    if (isCloud()) hint = `Metnin tamamını seçili yapay zekâ sesiyle MP3 olarak kaydeder (${provider().name}).`;
    else if (isAndroid) hint = 'Metnin tamamını cihaz sesiyle WAV dosyası olarak kaydeder.';
    else hint = 'Tarayıcıda cihaz sesi kaydedilemez. MP3 için "Yapay zekâ sesi"ni seçin.';
    el.exportHint.textContent = hint;
    el.exportBtn.disabled = exporting || (!isCloud() && !isAndroid);
  }

  /** Bölümleri dosya parçalarına gruplar. Cihaz: [{t, gap}] · Bulut: ["metin (duraklama işaretli)"] */
  function exportParts(t, cloud, maxChars) {
    const out = [];
    let cur = '';
    let gap = null; // cihaz: sonraki parçadan önceki sessizlik (ms)
    const flush = () => {
      if (!cur) return;
      out.push(cloud ? cur : { t: cur, gap: out.length ? (gap == null ? 300 : gap) : 0 });
      cur = '';
      gap = null;
    };
    buildSegments(t).forEach(s => {
      if (s.pause) {
        if (cloud) { if (cur) cur += Cloud.MARK_PAUSE(s.pause); }
        else { flush(); gap = (gap || 0) + s.pause; }
        return;
      }
      const piece = dict(t.slice(s.start, s.end)).out;
      if (cur && cur.length + piece.length + 1 > maxChars) flush();
      cur += (cur ? ' ' : '') + piece;
    });
    flush();
    return out;
  }

  function fileName(ext) {
    const d = new Date();
    const p = n => String(n).padStart(2, '0');
    return `seslendirme-${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}.${ext}`;
  }

  function endExport(msg) {
    exporting = false;
    if (msg != null) el.exportStatus.textContent = msg;
    renderExportHint();
  }

  async function exportAudio() {
    if (exporting) return;
    const t = el.text.value;
    const cloud = isCloud();
    const parts = exportParts(t, cloud, cloud ? provider().maxChars : 3000);
    if (!parts.length) { el.exportStatus.textContent = 'Önce bir metin yazın.'; return; }
    if (playing) pause();

    if (!cloud) {
      if (!isAndroid) return;
      exporting = true;
      renderExportHint();
      el.exportStatus.textContent = 'Ses dosyası hazırlanıyor…';
      window.Android.ttsExport(JSON.stringify(parts), settings.rate, settings.pitch, settings.voices.device || '');
      return;
    }

    const p = provider();
    if (!keyOf().key) { el.exportStatus.textContent = `${p.name} API anahtarı girin.`; return; }
    const chars = parts.reduce((n, x) => n + x.length, 0);
    if (chars > 3000 && !confirm(`Yaklaşık ${chars.toLocaleString('tr-TR')} karakter ${p.name} hesabınızın kotasından düşülecek. Devam edilsin mi?`)) return;

    exporting = true;
    renderExportHint();
    const o = opts();
    const chunks = [];
    try {
      for (let i = 0; i < parts.length; i++) {
        el.exportStatus.textContent = `Ses dosyası hazırlanıyor… %${Math.round((100 * i) / parts.length)}`;
        chunks.push(await Cloud.engine.synth(parts[i], o));
      }
    } catch (e) {
      endExport(e.message);
      return;
    }
    const all = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0));
    let off = 0;
    chunks.forEach(c => { all.set(c, off); off += c.length; });
    saveBytes(all, 'mp3', 'audio/mpeg');
  }

  function saveBytes(bytes, ext, mime) {
    if (isAndroid && typeof window.Android.saveBegin === 'function') {
      el.exportStatus.textContent = 'Kaydedilecek yeri seçin.';
      window.Android.saveBegin(ext, mime);
      const STEP = 3 * 256 * 1024;
      for (let i = 0; i < bytes.length; i += STEP) window.Android.saveChunk(Cloud.bytesToB64(bytes.subarray(i, i + STEP)));
      window.Android.saveEnd();
      return; // sonuç "ttsExport" olayıyla gelir
    }
    const url = URL.createObjectURL(new Blob([bytes], { type: mime }));
    const a = document.createElement('a');
    a.href = url;
    a.download = fileName(ext);
    document.body.append(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 60000);
    endExport(`İndirildi: ${a.download} (${(bytes.length / 1048576).toLocaleString('tr-TR', { maximumFractionDigits: 1 })} MB)`);
  }

  el.exportBtn.addEventListener('click', exportAudio);
  on('ttsExport', d => {
    if (!d) return;
    if (d.state === 'progress') el.exportStatus.textContent = `Ses dosyası hazırlanıyor… %${Math.round(100 * d.done / d.total)}`;
    else if (d.state === 'choose') el.exportStatus.textContent = 'Kaydedilecek yeri seçin.';
    else if (d.state === 'saved') endExport('Kaydedildi: ' + (d.name || 'ses dosyası'));
    else if (d.state === 'cancelled') endExport('Kaydetme iptal edildi.');
    else if (d.state === 'error') endExport(d.msg || 'Ses dosyası oluşturulamadı.');
  });

  applyMode();
  updateCounter();
  renderSaved();
  renderDict();
  if (isCloud() && !keyOf().key) {
    status('Doğal ses için "Yapay zekâ sesi" bölümüne API anahtarınızı girin. Anahtar olmadan "Cihaz sesi" ile hemen dinleyebilirsiniz.');
  }
  autoLoadVoices();

  window.seslendir = {
    play, pause, stop: stopReading, setText, exportParts,
    get state() { return { playing, reading, idx, segs: segs.length, mode: settings.mode, provider: settings.provider }; },
  };
})();
