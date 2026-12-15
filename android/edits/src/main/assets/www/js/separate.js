/* Ses Ayır (yapay zekâ): vokal / müzik / davul / bas / diğer kanalları */
'use strict';

const STEMS = {
  vocals: { tr: 'Vokal', ic: '🎤', c: '#ff3d7f' },
  instrumental: { tr: 'Müzik (altyapı)', ic: '🎹', c: '#8b5cf6' },
  drums: { tr: 'Davul', ic: '🥁', c: '#ff7a1a' },
  bass: { tr: 'Bas', ic: '🎸', c: '#2fd189' },
  other: { tr: 'Melodi / diğer', ic: '🎻', c: '#4cc3ff' },
};

const Separate = {
  root: null, info: null, song: null, mode: 2, quality: 'hq',
  els: {}, playing: false, raf: 0,

  init() {
    this.root = $('#v-separate');
    this.info = json(A.stems(), {});
    if (!this.info || !this.info.name) this.info = null;
    this.render();
  },
  names() { return this.info && this.info.mode === 4 ? ['vocals', 'drums', 'bass', 'other'] : ['vocals', 'instrumental']; },
  show() { },
  hide() { this.pause(); },
  back() { return false; },

  render() {
    this.pause();
    const r = this.root;
    r.innerHTML = `
      <h2>Yapay Zekâ Ses Ayırıcı</h2>
      <p class="sub">Şarkıyı vokal ve enstrümanlara ayırın. Her şey telefonunuzda işlenir, internet kullanılmaz.</p>
      <div class="card">
        <div id="sp-song"></div>
        <h3 style="margin-top:14px">Ayırma türü</h3>
        <div class="choices" id="sp-mode">
          <button class="choice ${this.mode === 2 ? 'on' : ''}" data-v="2"><span class="em">🎤🎹</span><b>2 kanal</b><span>Vokal + müzik (karaoke)</span></button>
          <button class="choice ${this.mode === 4 ? 'on' : ''}" data-v="4"><span class="em">🎤🥁🎸🎻</span><b>4 kanal</b><span>Vokal, davul, bas, melodi</span></button>
        </div>
        <h3>Kalite</h3>
        <div class="choices" id="sp-q">
          <button class="choice ${this.quality === 'fast' ? 'on' : ''}" data-v="fast"><b>Hızlı</b><span>Daha kısa sürer</span></button>
          <button class="choice ${this.quality === 'hq' ? 'on' : ''}" data-v="hq"><b>En iyi kalite</b><span>Geçişler daha temiz</span></button>
        </div>
        <button class="btn pri block mt" id="sp-go" style="height:52px">${ICON.wand} Ayır</button>
        <button class="btn ghost block small" id="sp-studio" style="margin-top:6px">Stüdyodaki sesi ayır</button>
      </div>
      <div id="sp-res"></div>`;
    this.renderSong();
    choiceGroup(r, '#sp-mode .choice', v => { this.mode = +v; });
    choiceGroup(r, '#sp-q .choice', v => { this.quality = v; });
    $('#sp-go', r).onclick = () => this.song ? this.run({ uri: this.song.uri, name: this.song.name.replace(/\.[^.]+$/, '') }) : this.choose(true);
    $('#sp-studio', r).onclick = () => {
      const s = json(A.studio(), {});
      if (!s.loaded) { toast('Stüdyoda açık ses yok'); return; }
      this.run({});
    };
    if (this.info) this.renderResult();
  },
  renderSong() {
    const s = this.song, h = $('#sp-song', this.root);
    h.innerHTML = s
      ? `<div class="row"><div class="ic" style="width:46px;height:46px;border-radius:13px;background:var(--grad);display:grid;place-items:center;font-size:20px">🎵</div>
         <div class="grow"><b class="ell" style="display:block">${esc(s.name)}</b><span class="mut small">${s.dur ? fmt(s.dur) : ''} ${s.type === 'video' ? '· videodan ses' : ''}</span></div>
         <button class="btn sm" id="sp-pick">Değiştir</button></div>`
      : `<button class="drop" id="sp-pick" style="width:100%;padding:22px 14px"><div class="ico">${ICON.file}</div><b>Şarkı veya video seçin</b><p class="small" style="margin:4px 0 0">MP3, WAV, M4A, FLAC, OGG, MP4…</p></button>`;
    $('#sp-pick', h).onclick = () => this.choose(false);
  },
  async choose(thenRun) {
    const it = await pick('audio', false);
    if (!it.length) return;
    this.song = Media.add(it[0]);
    this.renderSong();
    if (thenRun) $('#sp-go', this.root).click();
  },
  async run(args) {
    args.mode = this.mode;
    args.overlap = this.quality === 'hq' ? 0.25 : 0.1;
    const first = !store('modelReady');
    try {
      this.info = await Jobs.run('separate', args, {
        title: 'Yapay zekâ ayırıyor',
        stage: first ? 'İlk kullanım: yapay zekâ modeli hazırlanıyor…' : 'Başlıyor…',
        note: 'Ekranı kapatabilir veya başka uygulamaya geçebilirsiniz; işlem bildirimde devam eder. 3–4 dakikalık bir şarkı telefona göre birkaç dakika sürebilir.'
      });
      store('modelReady', 1);
      haptic(40);
      toast('Ayırma tamamlandı (' + fmtDur(this.info.secs) + ')');
      this.render();
      setTimeout(() => $('#sp-res', this.root).scrollIntoView({ behavior: 'smooth' }), 60);
    } catch (e) { fail(e); }
  },

  /* ------------------------------------------------ kanal karıştırıcı */
  renderResult() {
    const h = $('#sp-res', this.root), I = this.info, v = Math.round(I.secs || 0);
    const names = this.names();
    const gains = store('stemGains') || {};
    h.innerHTML = `
      <h3>Kanallar · ${esc(I.name)}</h3>
      <div class="card">
        <div class="transport" style="margin-top:2px">
          <button class="ibtn" id="sx-rw">${ICON.start}</button>
          <button class="play" id="sx-play">${ICON.play}</button>
          <span class="mut small" id="sx-tc" style="min-width:86px;font-variant-numeric:tabular-nums">0:00 / ${fmt(I.dur)}</span>
        </div>
        <input type="range" class="seek" id="sx-seek" min="0" max="${I.dur}" step="0.01" value="0">
        <div id="sx-list" style="margin-top:6px"></div>
      </div>
      <div class="btns mt">
        <button class="btn pri" id="sx-mix">Karışımı stüdyoya al</button>
        <button class="btn" id="sx-exp">${ICON.save} Kaydet</button>
      </div>
      <p class="note">İpucu: <b>M</b> kanalı susturur, <b>S</b> sadece o kanalı çalar. Vokali kapatıp “Karışımı stüdyoya al” derseniz karaoke altyapısı elde edersiniz.</p>`;
    const list = $('#sx-list', h);
    this.els = {};
    names.forEach(n => {
      const m = STEMS[n], g = gains[n] != null ? gains[n] : 1;
      const row = el(`<div class="stem"><div class="sic" style="background:${m.c}22">${m.ic}</div>
        <div><div class="nm">${m.tr}<output></output></div><div class="sw-wave"></div>
        <input type="range" min="0" max="1.5" step="0.01" value="${g}" data-out="1" data-fmt="pct"></div>
        <div class="acts" style="flex-direction:column"><div class="acts"><button class="ms m">M</button><button class="ms s">S</button></div>
        <button class="ms" data-more style="width:100%">⋯</button></div></div>`);
      list.appendChild(row);
      const au = new Audio('/ws/stem/' + n + '.wav?v=' + v);
      au.preload = 'auto';
      const w = new Wave($('.sw-wave', row), { mini: true, color: m.c, color2: m.c, onSeek: t => this.seek(t) });
      loadPeaks(n, 600).then(p => w.set(p.peaks, p.dur));
      this.els[n] = { au, row, w, gain: g, mute: false, solo: false };
      const rg = $('input', row);
      rg.oninput = () => { this.els[n].gain = +rg.value; this.applyGains(); this.saveGains(); };
      $('.m', row).onclick = e => { this.els[n].mute = !this.els[n].mute; e.target.classList.toggle('on'); this.applyGains(); };
      $('.s', row).onclick = e => { this.els[n].solo = !this.els[n].solo; e.target.classList.toggle('on'); this.applyGains(); };
      $('[data-more]', row).onclick = () => this.stemMenu(n);
    });
    bindRanges(h);
    this.applyGains();
    const master = this.els[names[0]].au;
    master.onended = () => this.pause();
    $('#sx-play', h).onclick = () => this.playing ? this.pause() : this.play();
    $('#sx-rw', h).onclick = () => this.seek(0);
    $('#sx-seek', h).oninput = e => this.seek(+e.target.value);
    $('#sx-mix', h).onclick = () => this.mixToStudio();
    $('#sx-exp', h).onclick = () => this.exportMenu();
  },
  saveGains() { const g = {}; for (const n in this.els) g[n] = this.els[n].gain; store('stemGains', g); },
  effGain(n) {
    const anySolo = Object.values(this.els).some(e => e.solo), e = this.els[n];
    return (e.mute || (anySolo && !e.solo)) ? 0 : e.gain;
  },
  applyGains() { for (const n in this.els) this.els[n].au.volume = clamp(this.effGain(n), 0, 1); },
  play() {
    const list = Object.values(this.els);
    if (!list.length) return;
    const t = list[0].au.currentTime;
    list.forEach(e => { e.au.currentTime = t; e.au.play().catch(() => { }); });
    this.playing = true;
    $('#sx-play', this.root).innerHTML = ICON.pause;
    const tick = () => {
      if (!this.playing) return;
      const m = list[0].au, t0 = m.currentTime;
      list.forEach((e, i) => { if (i && Math.abs(e.au.currentTime - t0) > 0.06) e.au.currentTime = t0; e.w.setTime(t0); });
      $('#sx-seek', this.root).value = t0; paintRange($('#sx-seek', this.root));
      $('#sx-tc', this.root).textContent = fmt(t0) + ' / ' + fmt(this.info.dur);
      this.raf = requestAnimationFrame(tick);
    };
    tick();
  },
  pause() {
    this.playing = false;
    cancelAnimationFrame(this.raf);
    Object.values(this.els).forEach(e => e.au.pause());
    const b = $('#sx-play', this.root); if (b) b.innerHTML = ICON.play;
  },
  seek(t) {
    Object.values(this.els).forEach(e => { e.au.currentTime = t; e.w.setTime(t); });
    const s = $('#sx-seek', this.root); if (s) { s.value = t; paintRange(s); }
    const tc = $('#sx-tc', this.root); if (tc) tc.textContent = fmt(t) + ' / ' + fmt(this.info.dur);
  },
  async mixToStudio() {
    this.pause();
    const names = Object.keys(this.els), gains = names.map(n => this.effGain(n));
    if (gains.every(g => g === 0)) { toast('Tüm kanallar kapalı'); return; }
    try {
      await Jobs.run('stemsMix', { names, gains }, { title: 'Karışım hazırlanıyor' });
      toast('Stüdyoya alındı');
      Tabs.go('studio');
      Studio.refresh();
    } catch (e) { fail(e); }
  },
  stemMenu(n) {
    this.pause();
    const m = STEMS[n];
    const s = Sheets.open({
      title: m.ic + ' ' + m.tr,
      body: `<div class="list">
        <button class="it" data-a="open" style="width:100%;text-align:left"><span class="ic">🎛️</span><div class="grow"><b>Stüdyoda düzenle</b><div class="mut small">Efekt, kesme, temizleme…</div></div></button>
        <button class="it" data-a="exp" style="width:100%;text-align:left"><span class="ic">💾</span><div class="grow"><b>Telefona kaydet</b><div class="mut small">MP3 / WAV</div></div></button></div>`
    });
    $('[data-a=open]', s.body).onclick = async () => {
      s.close();
      try { await Jobs.run('stemOpen', { name: n, label: m.tr }, { title: 'Açılıyor' }); Tabs.go('studio'); Studio.refresh(); } catch (e) { fail(e); }
    };
    $('[data-a=exp]', s.body).onclick = () => { s.close(); exportAudioSheet('stem:' + n, this.info.name + ' - ' + m.tr); };
  },
  exportMenu() {
    this.pause();
    const names = Object.keys(this.els);
    const s = Sheets.open({
      title: 'Kanalları kaydet',
      body: `<div class="list">${names.map(n => `<button class="it" data-n="${n}" style="width:100%;text-align:left"><span class="ic">${STEMS[n].ic}</span><div class="grow"><b>${STEMS[n].tr}</b></div><span class="pill">Kaydet</span></button>`).join('')}</div>`
    });
    $$('[data-n]', s.body).forEach(b => b.onclick = () => { s.close(); exportAudioSheet('stem:' + b.dataset.n, this.info.name + ' - ' + STEMS[b.dataset.n].tr); });
  }
};

/* ortak ses dışa aktarma penceresi (stüdyo ve kanallar) */
function exportAudioSheet(src, name) {
  const last = store('fmt') || 'mp3_320';
  const F = [['mp3_320', 'MP3 320', 'Her yerde çalar'], ['mp3_192', 'MP3 192', 'Daha küçük dosya'], ['m4a_256', 'AAC 256', 'Apple / video uyumlu'],
    ['wav16', 'WAV 16-bit', 'CD kalitesi'], ['wav24', 'WAV 24-bit', 'Stüdyo kalitesi'], ['wav32', 'WAV 32-bit float', 'Kayıpsız işleme']];
  const s = Sheets.open({
    title: 'Dışa aktar',
    body: `<div class="field"><label>Dosya adı</label><input type="text" id="ex-name" value="${esc(name || 'Koçak Edits')}"></div>
      <div class="lbl">Biçim</div><div class="choices c3" id="ex-f">${F.map(f => `<button class="choice ${f[0] === last ? 'on' : ''}" data-v="${f[0]}"><b>${f[1]}</b><span>${f[2]}</span></button>`).join('')}</div>
      ${toggleRow('ex-lim', 'Tepe sınırlayıcı', 'Patlamayı (clipping) önler', true)}`,
    foot: `<button class="btn pri" data-go>${ICON.save} Kaydet</button>`
  });
  let fmtv = last;
  choiceGroup(s.body, '#ex-f .choice', v => { fmtv = v; store('fmt', v); });
  $('[data-go]', s.foot).onclick = async () => {
    const nm = val(s.body, 'ex-name').trim() || 'Koçak Edits', lim = val(s.body, 'ex-lim');
    s.close();
    try {
      const r = await Jobs.run('exportAudio', { src, format: fmtv, name: nm, limiter: lim }, { title: 'Kaydediliyor' });
      resultSheet('Kaydedildi', r, fmtv.startsWith('mp3') ? 'audio/mpeg' : fmtv.startsWith('m4a') ? 'audio/mp4' : 'audio/wav');
    } catch (e) { fail(e); }
  };
}
