/* Seslendir – arayüz ve oynatma mantığı */
(function () {
  'use strict';

  const { engine, splitSentences, isAndroid, on, callJson } = window.TTS;
  const $ = id => document.getElementById(id);

  const el = {
    text: $('text'), reader: $('reader'), counter: $('counter'), status: $('status'),
    bar: $('progress-bar'), play: $('btn-play'), prev: $('btn-prev'), next: $('btn-next'), stop: $('btn-stop'),
    voice: $('voice'), onlyTr: $('only-tr'), voiceWarn: $('voice-warn'),
    rate: $('rate'), rateOut: $('rate-out'), pitch: $('pitch'), pitchOut: $('pitch-out'),
    file: $('file-input'), exportBtn: $('btn-export'), exportStatus: $('export-status'),
    savedPanel: $('saved-panel'), savedList: $('saved-list'), savedEmpty: $('saved-empty'),
    savedCount: $('saved-count'), savedBtn: $('btn-saved'),
  };

  // ---------- Kalıcı ayarlar (her erişim try/catch: gizli pencere vb.) ----------
  const store = {
    get(k, def) { try { const v = localStorage.getItem('sl.' + k); return v == null ? def : JSON.parse(v); } catch (e) { return def; } },
    set(k, v) { try { localStorage.setItem('sl.' + k, JSON.stringify(v)); } catch (e) { /* yok say */ } },
  };
  const settings = Object.assign({ voice: '', rate: 1, pitch: 1, onlyTr: true }, store.get('settings', {}));
  const saveSettings = () => store.set('settings', settings);

  // ---------- Metin alanı ----------
  el.text.value = store.get('draft', '');
  let draftTimer;
  el.text.addEventListener('input', () => {
    updateCounter();
    clearTimeout(draftTimer);
    draftTimer = setTimeout(() => store.set('draft', el.text.value), 400);
  });
  function updateCounter() {
    const t = el.text.value;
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

  el.file.addEventListener('change', async () => {
    const f = el.file.files[0];
    el.file.value = '';
    if (!f) return;
    const buf = await f.arrayBuffer();
    let t = new TextDecoder('utf-8').decode(buf);
    // UTF-8 değilse eski Türkçe Windows kodlamasını dene
    if (t.includes('�')) {
      try { t = new TextDecoder('windows-1254').decode(buf); } catch (e) { /* utf-8 kalsın */ }
    }
    setText(t.replace(/^﻿/, ''));
    status(`"${f.name}" açıldı.`);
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

  // ---------- Sesler ----------
  let voices = [];
  const isTr = v => /^tr([-_]|$)/i.test(v.lang || '') || /^tur/i.test(v.lang || '');

  function renderVoices() {
    const tr = voices.filter(isTr);
    let list = settings.onlyTr && tr.length ? tr : voices.slice();
    list.sort((a, b) => (isTr(b) - isTr(a)) || (b.local - a.local) || a.name.localeCompare(b.name, 'tr'));

    el.voice.textContent = '';
    if (!list.length) {
      const o = document.createElement('option');
      o.textContent = engine.available ? 'Varsayılan ses' : 'Seslendirme desteklenmiyor';
      o.value = '';
      el.voice.append(o);
    }
    list.forEach(v => {
      const o = document.createElement('option');
      o.value = v.id;
      o.textContent = `${v.name}${isAndroid ? "" : ` (${v.lang})`}${v.local ? "" : " · internet gerekir"}`;
      el.voice.append(o);
    });

    if (!list.some(v => v.id === settings.voice)) {
      const pick = list.find(v => isTr(v) && v.local) || list.find(isTr) || list[0];
      settings.voice = pick ? pick.id : '';
    }
    el.voice.value = settings.voice;

    let warn = '';
    if (!engine.available) {
      warn = 'Bu tarayıcı seslendirmeyi desteklemiyor. Chrome, Edge veya Safari deneyin.';
    } else if (voices.length && !tr.length) {
      warn = isAndroid
        ? 'Cihazda Türkçe ses yok. "Türkçe ses paketi indir" ile yükleyin.'
        : 'Bu tarayıcıda Türkçe ses bulunamadı; tüm sesler listelendi. Başka bir tarayıcıyı (ör. Microsoft Edge) deneyebilirsiniz.';
    }
    el.voiceWarn.textContent = warn;
    el.voiceWarn.hidden = !warn;
  }

  engine.init((list, info) => {
    voices = list;
    renderVoices();
    if (info && info.error === 'init') status('Cihazın ses motoru başlatılamadı. "Ses motoru ayarları"ndan bir motor seçin.');
  });

  el.voice.addEventListener('change', () => {
    settings.voice = el.voice.value;
    saveSettings();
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

  // ---------- Okuma ----------
  let text = '';       // okunan metnin anlık görüntüsü
  let segs = [];       // [{start, end}]
  let idx = 0;         // okunan cümle
  let playing = false;
  let reading = false; // okuma görünümü açık mı
  let spans = [];

  function status(msg) { el.status.textContent = msg || ''; }

  function esc(s) {
    return s.replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  }

  function openReader() {
    text = el.text.value;
    segs = splitSentences(text);
    if (!segs.length) return false;
    let html = '';
    let pos = 0;
    segs.forEach((s, i) => {
      html += esc(text.slice(pos, s.start)) + `<span class="s" data-i="${i}">${esc(text.slice(s.start, s.end))}</span>`;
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
    if (!cur || !s) return;
    const t = text.slice(s.start, s.end);
    if (start < 0 || start >= t.length) return;
    if (!len) { const m = /^[\p{L}\p{N}'’-]+/u.exec(t.slice(start)); len = m ? m[0].length : 1; }
    cur.innerHTML = esc(t.slice(0, start)) + '<mark>' + esc(t.slice(start, start + len)) + '</mark>' + esc(t.slice(start + len));
    setProgress((idx + start / t.length) / segs.length);
  }

  function speakCurrent() {
    if (idx >= segs.length) { finish(); return; }
    markSentence();
    const s = segs[idx];
    const myIdx = idx;
    status(`Cümle ${idx + 1} / ${segs.length}`);
    engine.speak(text.slice(s.start, s.end), { voice: settings.voice, rate: settings.rate, pitch: settings.pitch }, {
      onStart() {},
      onBoundary(start, len) { if (idx === myIdx) markWord(start, len); },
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
  }

  function play() {
    if (!engine.available) { status('Bu tarayıcı seslendirmeyi desteklemiyor.'); return; }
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
    document.body.classList.remove('playing');
    engine.stop();
    if (reading) status(`Duraklatıldı · cümle ${idx + 1} / ${segs.length}`);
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
    if (playing) engine.stop();
    playing = false;
    document.body.classList.remove('playing');
    if (reading) closeReader();
    status('');
  }

  function step(dir) {
    if (!reading) return;
    idx = Math.max(0, Math.min(segs.length - 1, idx + dir));
    if (playing) speakCurrent();
    else { markSentence(); status(`Cümle ${idx + 1} / ${segs.length}`); }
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

  // ---------- Ses dosyası olarak kaydet (Android) ----------
  function exportChunks(t) {
    // Android ses motoru tek seferde ~4000 karakter alır; cümle sınırlarında parçala
    const out = [];
    let cur = '';
    splitSentences(t).forEach(s => {
      const piece = t.slice(s.start, s.end);
      if (cur && cur.length + piece.length + 1 > 3000) { out.push(cur); cur = ''; }
      cur += (cur ? ' ' : '') + piece;
    });
    if (cur) out.push(cur);
    return out;
  }
  let exporting = false;
  el.exportBtn.addEventListener('click', () => {
    if (exporting) return;
    const chunks = exportChunks(el.text.value);
    if (!chunks.length) { el.exportStatus.textContent = 'Önce bir metin yazın.'; return; }
    if (playing) pause();
    exporting = true;
    el.exportBtn.disabled = true;
    el.exportStatus.textContent = 'Ses dosyası hazırlanıyor…';
    window.Android.ttsExport(JSON.stringify(chunks), settings.rate, settings.pitch, settings.voice || '');
  });
  on('ttsExport', d => {
    if (!d) return;
    const end = () => { exporting = false; el.exportBtn.disabled = false; };
    if (d.state === 'progress') el.exportStatus.textContent = `Ses dosyası hazırlanıyor… %${Math.round(100 * d.done / d.total)}`;
    else if (d.state === 'choose') el.exportStatus.textContent = 'Kaydedilecek yeri seçin.';
    else if (d.state === 'saved') { el.exportStatus.textContent = 'Kaydedildi: ' + (d.name || 'ses dosyası'); end(); }
    else if (d.state === 'cancelled') { el.exportStatus.textContent = 'Kaydetme iptal edildi.'; end(); }
    else if (d.state === 'error') { el.exportStatus.textContent = d.msg || 'Ses dosyası oluşturulamadı.'; end(); }
  });

  updateCounter();
  renderSaved();
  window.seslendir = { play, pause, stop: stopReading, setText, get state() { return { playing, reading, idx, segs: segs.length }; } };
})();
