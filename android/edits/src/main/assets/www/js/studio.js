/* Ses Stüdyosu: dalga formu, seçim, efektler, geri al, analiz, dışa aktarma */
'use strict';

/* Araç tanımları: form (HTML) + işlem nesnesi üreten fonksiyon */
const TOOLS = [
  { cat: 'Düzenle', items: [
    { id: 'trim', ic: '✂️', tr: 'Kırp', sel: true, info: 'Sadece seçili bölüm kalır.', op: () => ({ op: 'trim' }) },
    { id: 'cut', ic: '🗑️', tr: 'Sil', sel: true, info: 'Seçili bölüm silinir, birleşim yeri yumuşatılır.', op: () => ({ op: 'cut' }) },
    { id: 'silence', ic: '🔇', tr: 'Sustur', sel: true, info: 'Seçili bölüm sessizleşir.', op: () => ({ op: 'silence' }) },
    { id: 'insertSilence', ic: '⏸️', tr: 'Boşluk ekle', form: () => slider('t-sec', 'Süre', 0.1, 10, 0.1, 1, 'sec'), info: 'Oynatma imlecinin olduğu yere sessizlik eklenir.', op: f => ({ op: 'insertSilence', sec: val(f, 't-sec') }), at: true },
    { id: 'fadeIn', ic: '📈', tr: 'Fade in', form: () => slider('t-sec', 'Süre (seçim yoksa)', 0.2, 15, 0.1, 3, 'sec') + curveField(), op: f => ({ op: 'fadeIn', sec: val(f, 't-sec'), curve: curveVal(f) }) },
    { id: 'fadeOut', ic: '📉', tr: 'Fade out', form: () => slider('t-sec', 'Süre (seçim yoksa)', 0.2, 15, 0.1, 3, 'sec') + curveField(), op: f => ({ op: 'fadeOut', sec: val(f, 't-sec'), curve: curveVal(f) }) },
    { id: 'reverse', ic: '🔁', tr: 'Ters çevir', op: () => ({ op: 'reverse' }) },
    { id: 'append', ic: '➕', tr: 'Sona ekle', file: true, info: 'Başka bir ses dosyası sona eklenir.', op: () => ({ op: 'append' }) },
    { id: 'insert', ic: '📥', tr: 'Araya ekle', file: true, at: true, info: 'Seçilen dosya oynatma imlecine yerleştirilir.', op: () => ({ op: 'insert' }) },
    { id: 'mix', ic: '🎚️', tr: 'Üstüne ekle', file: true, at: true, form: () => slider('t-g', 'Eklenen ses seviyesi', -24, 6, 0.5, 0, 'db') + slider('t-b', 'Mevcut ses seviyesi', -24, 6, 0.5, 0, 'db'),
      info: 'Seçilen dosya, oynatma imlecinden itibaren mevcut sesin üstüne karışır.', op: f => ({ op: 'mix', gainDb: val(f, 't-g'), baseDb: val(f, 't-b') }) },
  ] },
  { cat: 'Temizle', items: [
    { id: 'clean', ic: '✨', tr: 'Temiz Ses', hl: true, form: () => slider('t-s', 'Temizlik gücü', 0, 1, 0.05, 0.55, 'pct'),
      info: 'Tek dokunuşla: gürültü azaltma, uğultu kesme, ses berraklığı, sıkıştırma ve yayın seviyesi (−16 LUFS).', op: f => ({ op: 'clean', strength: val(f, 't-s') }) },
    { id: 'denoise', ic: '🌫️', tr: 'Gürültü azalt', form: () => slider('t-s', 'Güç', 0, 1, 0.05, 0.6, 'pct') + toggleRow('t-p', 'Gürültü örneği seçimden', 'Seçili bölümü sadece gürültü olarak işaretleyin, tüm ses buna göre temizlensin', false),
      info: 'Fan, klima, cızırtı ve uğultu gibi sabit gürültüleri azaltır.', op: f => ({ op: 'denoise', strength: val(f, 't-s'), profileSel: val(f, 't-p') }), selAll: f => val(f, 't-p') },
    { id: 'removeSilence', ic: '🤐', tr: 'Sessizlik sil', form: () => slider('t-thr', 'Hassasiyet (dB)', 6, 30, 1, 12, 'int') + slider('t-gap', 'En kısa boşluk', 0.15, 2, 0.05, 0.35, 'sec') + slider('t-pad', 'Kenar payı', 0, 0.4, 0.01, 0.08, 'sec'),
      info: 'Konuşmadaki duraklamaları otomatik keser (podcast / vlog için).', op: f => ({ op: 'removeSilence', thr: val(f, 't-thr'), gap: val(f, 't-gap'), pad: val(f, 't-pad') }) },
    { id: 'hpf', ic: '〰️', tr: 'Uğultu kes', form: () => slider('t-hz', 'Kesim frekansı', 30, 400, 5, 85, 'hz'), info: 'Alçak frekanslı uğultu, rüzgâr ve masa titreşimini temizler.', op: f => ({ op: 'hpf', hz: val(f, 't-hz') }) },
  ] },
  { cat: 'Seviye', items: [
    { id: 'gain', ic: '🔊', tr: 'Ses seviyesi', form: () => slider('t-db', 'Kazanç', -24, 24, 0.5, 3, 'db'), op: f => ({ op: 'gain', db: val(f, 't-db') }) },
    { id: 'normalize', ic: '📏', tr: 'Normalize', form: () => `<div class="choices" id="t-m"><button class="choice on" data-v="lufs"><b>Algılanan ses</b><span>LUFS (Spotify/YouTube)</span></button><button class="choice" data-v="peak"><b>Tepe</b><span>En yüksek nokta</span></button></div>` + slider('t-t', 'Hedef', -24, -0.1, 0.1, -14, 'f2'),
      init: f => { choiceGroup(f, '#t-m .choice', v => { const r = $('#t-t', f); r.value = v === 'lufs' ? -14 : -1; paintRange(r); }); }, op: f => ({ op: 'normalize', mode: $('#t-m .on', f).dataset.v, target: val(f, 't-t') }) },
    { id: 'comp', ic: '🗜️', tr: 'Kompresör', form: () => slider('t-thr', 'Eşik', -50, 0, 1, -20, 'db') + slider('t-r', 'Oran', 1, 20, 0.5, 4, 'f2') + slider('t-a', 'Atak', 0.5, 100, 0.5, 8, 'ms') + slider('t-rl', 'Bırakma', 20, 1000, 10, 150, 'ms') + slider('t-mk', 'Telafi kazancı', 0, 24, 0.5, 4, 'db'),
      op: f => ({ op: 'comp', thr: val(f, 't-thr'), ratio: val(f, 't-r'), atk: val(f, 't-a'), rel: val(f, 't-rl'), makeup: val(f, 't-mk') }) },
    { id: 'limit', ic: '🧱', tr: 'Limitör', form: () => slider('t-c', 'Tavan', -12, 0, 0.1, -1, 'db'), info: 'Ses hiçbir zaman tavanı geçmez; daha yüksek ve dolgun duyulur.', op: f => ({ op: 'limit', ceil: val(f, 't-c') }) },
    { id: 'master', ic: '🏆', tr: 'Mastering', hl: true, form: () => slider('t-a', 'Yoğunluk', 0.1, 1, 0.05, 0.6, 'pct') + slider('t-l', 'Hedef ses yüksekliği', -20, -7, 0.5, -14, 'lufs'),
      info: 'Profesyonel son dokunuş: EQ eğrisi, yapıştırıcı kompresör, stereo genişlik ve yayın seviyesi. Spotify/YouTube −14, TikTok/Reels −10 LUFS.', op: f => ({ op: 'master', amt: val(f, 't-a'), lufs: val(f, 't-l') }) },
  ] },
  { cat: 'EQ', items: [
    { id: 'eq', ic: '🎛️', tr: '5 bant EQ', form: () => eqForm(), init: f => eqInit(f), op: f => ({ op: 'eq', g: [0, 1, 2, 3, 4].map(i => val(f, 'e' + i)) }) },
    { id: 'bass', ic: '🔈', tr: 'Bas güçlendir', form: () => slider('t-db', 'Bas', 1, 15, 0.5, 6, 'db'), op: f => ({ op: 'bass', db: val(f, 't-db') }) },
    { id: 'lpf', ic: '🌙', tr: 'Boğuk (LPF)', form: () => slider('t-hz', 'Kesim frekansı', 300, 16000, 50, 2500, 'hz'), info: 'Yan odadan / su altından geliyormuş gibi.', op: f => ({ op: 'lpf', hz: val(f, 't-hz') }) },
  ] },
  { cat: 'Efekt', items: [
    { id: 'reverb', ic: '⛪', tr: 'Yankı (reverb)', form: () => `<div class="choices c4" id="t-p">${[['room', 'Oda'], ['hall', 'Salon'], ['plate', 'Plaka'], ['church', 'Kilise']].map((p, i) => `<button class="choice ${i === 1 ? 'on' : ''}" data-v="${p[0]}"><b>${p[1]}</b></button>`).join('')}</div>` + slider('t-w', 'Miktar', 0.05, 0.8, 0.01, 0.3, 'pct'),
      init: f => choiceGroup(f, '#t-p .choice'), op: f => ({ op: 'reverb', preset: $('#t-p .on', f).dataset.v, wet: val(f, 't-w') }) },
    { id: 'echo', ic: '🏔️', tr: 'Eko (delay)', form: () => slider('t-ms', 'Gecikme', 40, 1200, 10, 350, 'ms') + slider('t-fb', 'Tekrar', 0, 0.85, 0.01, 0.4, 'pct') + slider('t-mx', 'Miktar', 0.05, 0.8, 0.01, 0.35, 'pct') + toggleRow('t-pp', 'Ping-pong', 'Eko sağ-sol gider gelir', false),
      op: f => ({ op: 'echo', ms: val(f, 't-ms'), fb: val(f, 't-fb'), mix: val(f, 't-mx'), ping: val(f, 't-pp') }) },
    { id: '8d', ic: '🎧', tr: '8D ses', form: () => slider('t-hz', 'Dönüş hızı', 0.03, 0.5, 0.01, 0.12, 'f2'), info: 'Kulaklıkla dinleyin: ses başınızın etrafında döner.', op: f => ({ op: '8d', hz: val(f, 't-hz') }) },
    { id: 'width', ic: '↔️', tr: 'Stereo genişlik', form: () => slider('t-a', 'Genişlik', 0, 2.5, 0.05, 1.5, 'pct'), op: f => ({ op: 'width', amt: val(f, 't-a') }) },
    { id: 'mono', ic: '⏺️', tr: 'Mono', op: () => ({ op: 'mono' }) },
    { id: 'karaoke', ic: '🎤', tr: 'Hızlı karaoke', info: 'Ortadaki vokali klasik yöntemle siler (anında). En iyi sonuç için “Ses Ayır” sekmesindeki yapay zekâyı kullanın.', op: () => ({ op: 'karaoke' }) },
  ] },
  { cat: 'Hız & Ton', items: [
    { id: 'tempo', ic: '⏩', tr: 'Tempo', form: () => slider('t-x', 'Tempo (ton değişmez)', 0.5, 2, 0.01, 1.1, 'x'), op: f => ({ op: 'tempo', x: val(f, 't-x') }) },
    { id: 'pitch', ic: '🎼', tr: 'Ton (pitch)', form: () => slider('t-st', 'Yarım ton (hız değişmez)', -12, 12, 1, 2, 'st') + slider('t-c', 'İnce ayar (cent)', -50, 50, 1, 0, 'int'), op: f => ({ op: 'pitch', st: val(f, 't-st'), cents: val(f, 't-c') }) },
    { id: 'speed', ic: '💿', tr: 'Hız (plak)', form: () => slider('t-x', 'Hız (ton da değişir)', 0.5, 2, 0.01, 1.25, 'x'), info: 'Nightcore (hızlı) veya slowed (yavaş) efekti için.', op: f => ({ op: 'speed', x: val(f, 't-x') }) },
    { id: 'slowed', ic: '🌊', tr: 'Slowed + Reverb', op: () => [{ op: 'speed', x: 0.85 }, { op: 'reverb', preset: 'hall', wet: 0.35 }] },
    { id: 'nightcore', ic: '⚡', tr: 'Nightcore', op: () => [{ op: 'speed', x: 1.25 }, { op: 'bass', db: 3 }] },
  ] },
  { cat: 'Ses değiştir', items: [
    ['studyo', '🎙️', 'Stüdyo vokal'], ['robot', '🤖', 'Robot'], ['sincap', '🐿️', 'Sincap'], ['canavar', '👹', 'Canavar'], ['kadin', '👩', 'Kadın sesi'], ['erkek', '👨', 'Erkek sesi'],
    ['telefon', '📞', 'Telefon'], ['radyo', '📻', 'Eski radyo'], ['megafon', '📢', 'Megafon'], ['uzayli', '👽', 'Uzaylı'], ['magara', '🕳️', 'Mağara'], ['stadyum', '🏟️', 'Stadyum'], ['lofi', '📼', 'Lo-fi'], ['koro', '👥', 'Koro'],
  ].map(v => ({ id: 'v_' + v[0], ic: v[1], tr: v[2], op: () => ({ op: 'voice', preset: v[0] }) })) },
];
function curveField() { return `<div class="lbl">Eğri</div><div class="choices c3" id="t-cv"><button class="choice on" data-v="s"><b>Yumuşak</b></button><button class="choice" data-v="lin"><b>Doğrusal</b></button><button class="choice" data-v="exp"><b>Üstel</b></button></div>`; }
function curveVal(f) { const o = $('#t-cv .on', f); return o ? o.dataset.v : 's'; }
function eqForm() {
  const b = ['80', '250', '1k', '4k', '10k'];
  return `<div class="chips" id="eq-p">${[['flat', 'Düz'], ['voice', 'Konuşma'], ['bass', 'Bas'], ['bright', 'Parlak'], ['warm', 'Sıcak'], ['phone', 'Telefon'], ['smile', 'V şekli']].map(p => `<button class="chip" data-v="${p[0]}">${p[1]}</button>`).join('')}</div>
    <div class="eq5" style="margin-top:12px">${b.map((x, i) => `<div><output>0</output><input type="range" class="v" id="e${i}" min="-12" max="12" step="0.5" value="0" data-out="1" data-fmt="f2"><span>${x}</span></div>`).join('')}</div>`;
}
function eqInit(f) {
  const P = { flat: [0, 0, 0, 0, 0], voice: [-4, -1, 1.5, 3, 1], bass: [7, 3, 0, 0, 0], bright: [0, -1, 0, 3, 5], warm: [3, 2, 0, -1.5, -3], phone: [-12, -3, 4, 2, -12], smile: [5, 1, -2.5, 2, 5] };
  $$('#eq-p .chip', f).forEach(c => c.onclick = () => {
    $$('#eq-p .chip', f).forEach(x => x.classList.toggle('on', x === c));
    P[c.dataset.v].forEach((v, i) => { const r = $('#e' + i, f); r.value = v; paintRange(r); });
  });
}

const Studio = {
  root: null, info: {}, wave: null, audio: null, sel: null, playing: false, loopSel: false, raf: 0, analysis: null,

  init() {
    this.root = $('#v-studio');
    this.audio = new Audio();
    this.audio.preload = 'auto';
    this.audio.onended = () => this.stop(false);
    this.refresh();
  },
  show() { if (this.wave) this.wave.draw(); },
  hide() { this.stop(true); },
  back() { return false; },

  refresh() {
    this.info = json(A.studio(), {});
    this.render();
  },
  render() {
    const r = this.root, I = this.info;
    this.stop(true);
    if (!I.loaded) {
      r.innerHTML = `<div class="drop" style="margin-top:6px"><div class="ico">${ICON.file}</div><h2>Ses Stüdyosu</h2>
        <p>Bir ses ya da video dosyası açın: kesin, temizleyin, efekt ekleyin, mastering yapın.</p>
        <div class="btns"><button class="btn pri" id="st-open">Dosya aç</button><button class="btn" id="st-rec">Kayıt yap</button></div></div>
        <h3>Neler yapabilirsiniz?</h3>
        <div class="card">${[['✨', 'Tek dokunuşla temiz ses: gürültü, uğultu ve yankı azaltma'], ['✂️', 'Kesme, kırpma, birleştirme, fade, sessizlik silme'], ['🎛️', 'EQ, kompresör, limitör, mastering, normalize (LUFS)'], ['🎼', 'Ton ve tempo değiştirme, slowed + reverb, nightcore, 8D'], ['🤖', '14 ses değiştirici: robot, canavar, telefon, radyo…'], ['📊', 'BPM, müzik tonu (key) ve ses yüksekliği analizi']].map(x => `<div class="feat"><i>${x[0]}</i><div>${x[1]}</div></div>`).join('')}</div>`;
      $('#st-open', r).onclick = () => this.open();
      $('#st-rec', r).onclick = () => Tabs.go('record');
      this.wave = null;
      return;
    }
    r.innerHTML = `
      <div class="row between" style="margin-bottom:10px">
        <div class="grow"><b class="ell" style="display:block;font-size:17px">${esc(I.name || 'Ses')}</b><span class="mut small">${fmt(I.dur, true)}${I.last ? ' · son işlem: ' + esc(I.last) : ''}</span></div>
        <button class="ibtn" id="st-undo" ${I.canUndo ? '' : 'disabled'}>${ICON.undo}</button>
        <button class="ibtn" id="st-redo" ${I.canRedo ? '' : 'disabled'}>${ICON.redo}</button>
      </div>
      <div id="st-wave"></div>
      <div class="timebar"><span id="st-tc">0:00.00</span><span>${fmt(I.dur, true)}</span></div>
      <div class="transport">
        <button class="ibtn" id="st-zo" title="Uzaklaş">－</button>
        <button class="ibtn" id="st-home">${ICON.start}</button>
        <button class="play" id="st-play">${ICON.play}</button>
        <button class="ibtn ${this.loopSel ? 'on' : ''}" id="st-loop">${ICON.loop}</button>
        <button class="ibtn" id="st-zi" title="Yakınlaş">＋</button>
      </div>
      <div class="selinfo" id="st-sel"></div>
      <div id="st-an"></div>
      <div class="chips" id="st-cats" style="margin-top:10px">${TOOLS.map((c, i) => `<button class="chip ${i === (this.cat || 0) ? 'on' : ''}" data-i="${i}">${c.cat}</button>`).join('')}</div>
      <div class="tools" id="st-tools" style="margin-top:8px"></div>
      <h3>Dosya</h3>
      <div class="btns"><button class="btn" id="st-an-b">📊 Analiz</button><button class="btn pri" id="st-exp">${ICON.save} Dışa aktar</button></div>
      <div class="btns mt"><button class="btn" id="st-new">Yeni dosya aç</button><button class="btn" id="st-sep">🎤 Kanallara ayır</button></div>
      <div class="btns mt"><button class="btn" id="st-tovid">🎬 Videoya müzik yap</button><button class="btn danger" id="st-clr">Kapat</button></div>`;
    this.wave = new Wave($('#st-wave', r), { select: true, onSeek: t => this.seek(t), onSel: s => this.onSel(s) });
    this.wave.follow = true;
    loadPeaks('studio', 6000).then(p => { this.wave.set(p.peaks, p.dur); if (this.sel) this.wave.setSel(this.sel); });
    this.audio.src = '/ws/cur.wav?v=' + I.ver;
    this.onSel(this.sel && this.sel[1] <= I.dur ? this.sel : null);
    this.renderTools();
    this.renderAnalysis();
    $('#st-undo', r).onclick = () => { if (A.undo()) { haptic(); this.refresh(); toast('Geri alındı'); } };
    $('#st-redo', r).onclick = () => { if (A.redo()) { haptic(); this.refresh(); toast('Yinelendi'); } };
    $('#st-play', r).onclick = () => this.playing ? this.stop(false) : this.play();
    $('#st-home', r).onclick = () => this.seek(this.sel ? this.sel[0] : 0);
    $('#st-loop', r).onclick = e => { this.loopSel = !this.loopSel; e.currentTarget.classList.toggle('on', this.loopSel); };
    $('#st-zi', r).onclick = () => this.wave.zoom(2);
    $('#st-zo', r).onclick = () => this.wave.zoom(0.5);
    $$('#st-cats .chip', r).forEach(c => c.onclick = () => { this.cat = +c.dataset.i; $$('#st-cats .chip', r).forEach(x => x.classList.toggle('on', x === c)); this.renderTools(); });
    $('#st-an-b', r).onclick = () => this.analyze();
    $('#st-exp', r).onclick = () => { this.stop(true); exportAudioSheet('studio', I.name); };
    $('#st-new', r).onclick = () => this.open();
    $('#st-sep', r).onclick = () => { Tabs.go('separate'); };
    $('#st-tovid', r).onclick = () => Video.useStudioAsMusic();
    $('#st-clr', r).onclick = async () => { if (await confirmSheet('Kapat', 'Stüdyodaki ses ve geri alma geçmişi silinsin mi? (Kaydettiğiniz dosyalar silinmez)', 'Kapat', true)) { A.clearStudio(); this.sel = null; this.analysis = null; this.refresh(); } };
  },
  renderTools() {
    const h = $('#st-tools', this.root), c = TOOLS[this.cat || 0];
    h.innerHTML = c.items.map((t, i) => `<button class="tool" data-i="${i}" ${t.hl ? 'style="border-color:rgba(255,61,127,.45)"' : ''}><i>${t.ic}</i>${t.tr}</button>`).join('');
    $$('.tool', h).forEach(b => b.onclick = () => this.tool(c.items[+b.dataset.i]));
  },
  onSel(s) {
    this.sel = s;
    const h = $('#st-sel', this.root);
    if (!h) return;
    h.innerHTML = s
      ? `<span class="tag">${fmt(s[0], true)} → ${fmt(s[1], true)}</span><span>${(s[1] - s[0]).toFixed(2)} sn seçili · efektler sadece seçime uygulanır</span><button class="btn sm ghost" id="st-unsel" style="margin-left:auto">Kaldır</button>`
      : `<span>Seçmek için dalga formunda parmağınızı kaydırın · iki parmakla yakınlaşın</span>`;
    const u = $('#st-unsel', h); if (u) u.onclick = () => this.wave.setSel(null);
  },
  async open() {
    const it = await pick('audio', false);
    if (!it.length) return;
    Media.add(it[0]);
    this.stop(true);
    try {
      await Jobs.run('load', { uri: it[0].uri, name: it[0].name.replace(/\.[^.]+$/, '') }, { title: 'Açılıyor', stage: 'Ses çözülüyor…' });
      this.sel = null; this.analysis = null;
      this.refresh();
    } catch (e) { fail(e); }
  },

  /* ------------------------------------------------ oynatma */
  play() {
    if (this.sel && (this.audio.currentTime < this.sel[0] || this.audio.currentTime >= this.sel[1] - 0.01)) this.audio.currentTime = this.sel[0];
    this.audio.play().catch(() => { });
    this.playing = true;
    $('#st-play', this.root).innerHTML = ICON.pause;
    const tick = () => {
      if (!this.playing) return;
      let t = this.audio.currentTime;
      if (this.sel && this.loopSel && t >= this.sel[1]) { this.audio.currentTime = this.sel[0]; t = this.sel[0]; }
      this.wave.setTime(t);
      $('#st-tc', this.root).textContent = fmt(t, true);
      this.raf = requestAnimationFrame(tick);
    };
    tick();
  },
  stop(pauseOnly) {
    this.playing = false;
    cancelAnimationFrame(this.raf);
    this.audio.pause();
    const b = $('#st-play', this.root); if (b) b.innerHTML = ICON.play;
  },
  seek(t) {
    this.audio.currentTime = t;
    if (this.wave) this.wave.setTime(t);
    const tc = $('#st-tc', this.root); if (tc) tc.textContent = fmt(t, true);
  },

  /* ------------------------------------------------ araçlar */
  tool(t) {
    this.stop(true);
    if (t.sel && !this.sel) { toast('Önce dalga formunda bir bölüm seçin'); return; }
    const where = t.at ? '<span class="pill">İmleç: ' + fmt(this.audio.currentTime, true) + '</span>' : this.sel ? '<span class="pill">Seçim: ' + (this.sel[1] - this.sel[0]).toFixed(2) + ' sn</span>' : '<span class="pill">Tüm ses</span>';
    const body = `<div style="margin-bottom:6px">${where}</div>${t.info ? '<p class="mut small" style="margin:6px 0 4px">' + t.info + '</p>' : ''}${t.form ? t.form() : ''}`;
    const s = Sheets.open({ title: t.ic + ' ' + t.tr, body, foot: `<button class="btn pri" data-ok>${t.file ? 'Dosya seç ve uygula' : 'Uygula'}</button>` });
    if (t.init) t.init(s.body);
    bindRanges(s.body);
    $('[data-ok]', s.foot).onclick = async () => {
      let ops = t.op(s.body);
      ops = Array.isArray(ops) ? ops : [ops];
      if (t.file) {
        const it = await pick('audio', false);
        if (!it.length) return;
        ops[0].uri = it[0].uri;
      }
      if (t.at) ops[0].at = this.audio.currentTime;
      s.close();
      this.apply(ops, t.tr, t.at);
    };
  },
  async apply(ops, label, atCursor) {
    const fr = x => Math.round(x * 44100);
    const cur = this.audio.currentTime;
    // "insert" ve "insertSilence" imleç konumunu seçim başlangıcı olarak alır
    const selA = atCursor ? fr(cur) : this.sel ? fr(this.sel[0]) : -1;
    const selB = atCursor ? fr(cur) : this.sel ? fr(this.sel[1]) : -1;
    try {
      for (let i = 0; i < ops.length; i++) {
        await Jobs.run('op', { op: ops[i], label: label + (ops.length > 1 ? ' (' + (i + 1) + '/' + ops.length + ')' : ''), selA, selB: ops[i].op === 'insertSilence' || ops[i].op === 'insert' ? -1 : selB },
          { title: label, stage: 'İşleniyor…' });
      }
      haptic(25);
      const keepSel = this.sel && ['gain', 'eq', 'comp', 'limit', 'hpf', 'lpf', 'bass', 'width', 'mono', 'voice', 'reverb', 'echo', '8d', 'karaoke', 'silence', 'reverse', 'denoise', 'normalize', 'clean', 'master'].includes(ops[0].op) && !ops[0].profileSel;
      if (!keepSel) this.sel = null;
      this.analysis = null;
      this.refresh();
      this.seek(Math.min(cur, this.info.dur || 0));
      toast(label + ' uygulandı · geri almak için ↶');
    } catch (e) { fail(e); this.refresh(); }
  },

  /* ------------------------------------------------ analiz */
  async analyze() {
    this.stop(true);
    try {
      this.analysis = await Jobs.run('analyze', {}, { title: 'Analiz', stage: 'Tempo, ton ve ses yüksekliği ölçülüyor…' });
      this.renderAnalysis();
    } catch (e) { fail(e); }
  },
  renderAnalysis() {
    const h = $('#st-an', this.root), a = this.analysis;
    if (!h) return;
    if (!a) { h.innerHTML = ''; return; }
    h.innerHTML = `<div class="stats" style="margin-top:8px">
      <div class="stat"><b>${Math.round(a.bpm * 10) / 10}</b><span>BPM</span></div>
      <div class="stat"><b style="font-size:14px;line-height:21px">${esc(a.key)}</b><span>Ton · ${esc(a.camelot)}</span></div>
      <div class="stat"><b>${a.lufs}</b><span>LUFS</span></div>
      <div class="stat"><b>${a.peak}</b><span>Tepe dB</span></div></div>
      <p class="mut small" style="margin:6px 2px 0">Spotify/YouTube için ideal: −14 LUFS · TikTok/Reels: −11…−9 LUFS · Tepe en fazla −1 dB.</p>`;
  }
};
