/* Video Editörü: zaman çizelgesi, klip araçları, filtreler, yazılar, müzik, format, dışa aktarma */
'use strict';

const LOOKS = [['yok', 'Orijinal'], ['sinematik', 'Sinematik'], ['altin', 'Altın Saat'], ['kodak', 'Film 400'], ['vintage', 'Vintage'], ['soluk', 'Soluk Film'], ['canli', 'Canlı'], ['soguk', 'Soğuk'],
  ['gece', 'Gece Mavisi'], ['drama', 'Drama'], ['retro', 'Retro'], ['pastel', 'Pastel'], ['pembe', 'Rüya'], ['matrix', 'Matrix'], ['siyahbeyaz', 'Siyah-Beyaz'], ['noir', 'Noir'], ['sepya', 'Sepya'], ['tropik', 'Tropik']];
const TRANS = [['none', 'Yok', '▫️'], ['fade', 'Kararma', '🌑'], ['flash', 'Flaş', '⚡'], ['zoom', 'Yakınlaş', '🔍'], ['spin', 'Dönerek', '🌀']];
const KB = [['none', 'Yok'], ['in', 'Yakınlaş'], ['out', 'Uzaklaş'], ['left', 'Sola kay'], ['right', 'Sağa kay']];
const TXT_COLORS = ['#FFFFFF', '#000000', '#FFD54A', '#FF3D7F', '#8B5CF6', '#2FD189', '#4CC3FF', '#FF7A1A'];

function newProject() {
  return { name: 'Yeni video', aspect: '9:16', res: 1080, fps: 30, fit: 'fill', letterbox: false, hevc: false, quality: 1, fadeIn: 0, fadeOut: 0, clips: [], texts: [], fx: [], music: null, voice: null };
}
function clipFrom(it) {
  if (it.type === 'image') return { uri: it.uri, type: 'image', name: it.name, dur: 3, in: 0, kb: 'in', tr: 'none', speed: 1, vol: 1 };
  return { uri: it.uri, type: 'video', name: it.name, in: 0, out: it.dur || 5, srcDur: it.dur || 5, srcW: it.w || 0, srcH: it.h || 0, speed: 1, vol: 1, tr: 'none', kb: 'none' };
}

const Video = {
  root: null, P: null, T: null, sel: -1, t: 0, playing: false, pps: 46, hist: [], fut: [],
  pool: {}, prev: null, music: null, voice: null, raf: 0, lastTs: 0, report: null,

  init() {
    this.root = $('#v-video');
    this.hidden = el('<div style="position:fixed;left:-10px;top:0;width:2px;height:2px;overflow:hidden;opacity:0;pointer-events:none"></div>');
    document.body.appendChild(this.hidden);
    this.music = new Audio(); this.voice = new Audio();
    const saved = json(A.loadProject(), null);
    this.P = saved && saved.clips && saved.clips.length ? saved : null;
    this.render();
  },
  show() { if (this.P) this.layout(); },
  hide() { this.pause(); },
  back() {
    if (this.P && this.sel >= 0) { this.select(-1); return true; }
    if (this.P && this.root.classList.contains('editor')) { this.pause(); this.home(); return true; }
    return false;
  },

  /* ------------------------------------------------ giriş ekranı */
  home() {
    this.pause();
    const r = this.root;
    r.className = 'view on';
    const has = !!this.P && this.P.clips.length;
    r.innerHTML = `
      <div class="ac-hero">
        <div class="badge">${ICON.wand.replace('<svg', '<svg width="14" height="14"')} Yapay zekâ</div>
        <h2>Auto Cut</h2>
        <p>Videolarınızı ve fotoğraflarınızı seçin, müziği ekleyin. Yapay zekâ en iyi anları bulur, ritme göre keser, renklendirir, geçişleri ve efektleri ekler.</p>
        <button class="btn pri block" id="vh-ac">${ICON.wand} Auto Cut ile oluştur</button>
      </div>
      <h3>Elle düzenle</h3>
      <div class="btns"><button class="btn" id="vh-new">${ICON.plus} Yeni proje</button>${has ? '<button class="btn pri" id="vh-cont">Devam et</button>' : ''}</div>
      ${has ? `<p class="mut small" style="margin:8px 4px">Son proje: <b>${esc(this.P.name)}</b> · ${this.P.clips.length} klip · ${fmt(computeTimeline(this.P).total)}</p>` : ''}
      <h3>Premium özellikler</h3>
      <div class="card">${[['🎨', '18 sinematik filtre + pozlama, kontrast, sıcaklık, gölge/ışık ayarları'], ['✂️', 'Kesme, bölme, hız (0.1×–8×), ağır çekim, ters sıralama'], ['🔤', 'Animasyonlu yazılar: pop, kayma, daktilo, degrade, kontur'], ['🎞️', 'Geçişler, Ken Burns, vinyet, film greni, sinema bantları'], ['🎵', 'Müzik, seslendirme, otomatik ses kısma (ducking)'], ['📐', '9:16 · 16:9 · 1:1 · 4:5 · 21:9 — 4K/60fps, HEVC']].map(x => `<div class="feat"><i>${x[0]}</i><div>${x[1]}</div></div>`).join('')}</div>`;
    $('#vh-ac', r).onclick = () => AutoCutUI.open();
    $('#vh-new', r).onclick = async () => {
      if (has && !await confirmSheet('Yeni proje', 'Mevcut proje kapanacak. Devam edilsin mi?', 'Yeni proje', true)) return;
      const it = await pick('visual', true);
      if (!it.length) return;
      this.P = newProject();
      this.P.name = (it[0].name || 'Video').replace(/\.[^.]+$/, '');
      it.forEach(x => this.P.clips.push(clipFrom(Media.add(x))));
      this.hist = []; this.fut = []; this.t = 0; this.sel = -1; this.report = null;
      this.save(); this.editor();
    };
    const c = $('#vh-cont', r); if (c) c.onclick = () => this.editor();
  },
  render() { if (this.P && store('inEditor')) this.editor(); else this.home(); },

  /* ------------------------------------------------ editör */
  editor() {
    store('inEditor', 1);
    const r = this.root;
    r.className = 'view on editor';
    r.innerHTML = `
      <div class="vtop">
        <button class="ibtn" id="ve-back">${ICON.back}</button>
        <div class="grow"><div class="name ell" id="ve-name">${esc(this.P.name)}</div><div class="mut small" id="ve-meta"></div></div>
        <button class="ibtn" id="ve-undo">${ICON.undo}</button><button class="ibtn" id="ve-redo">${ICON.redo}</button>
        <button class="btn pri sm" id="ve-exp">Dışa aktar</button>
      </div>
      <div class="stage" id="ve-stage"><div class="frame" id="ve-frame"></div></div>
      <div class="vctl"><button class="play" id="ve-play">${ICON.play}</button><span class="tc" id="ve-tc"></span><span class="grow"></span>
        <button class="ibtn" id="ve-zo">－</button><button class="ibtn" id="ve-zi">＋</button></div>
      <div class="tl" id="ve-tl"><div class="track" id="ve-track"></div><div class="ph"></div></div>
      <div class="vtools" id="ve-tools"></div>`;
    this.prev = new Preview($('#ve-frame', r));
    this.prev.onLut = () => this.drawNow();
    $('#ve-back', r).onclick = () => { this.pause(); store('inEditor', 0); this.home(); };
    $('#ve-undo', r).onclick = () => this.undo();
    $('#ve-redo', r).onclick = () => this.redo();
    $('#ve-exp', r).onclick = () => this.exportSheet();
    $('#ve-play', r).onclick = () => this.playing ? this.pause() : this.play();
    $('#ve-zi', r).onclick = () => { this.pps = Math.min(400, this.pps * 1.6); this.renderTL(); };
    $('#ve-zo', r).onclick = () => { this.pps = Math.max(8, this.pps / 1.6); this.renderTL(); };
    $('#ve-name', r).onclick = () => this.rename();
    const tl = $('#ve-tl', r);
    tl.addEventListener('scroll', () => {
      if (this._prog) { this._prog = false; return; }
      if (this.playing) this.pause();
      this.seek(tl.scrollLeft / this.pps, true);
    }, { passive: true });
    new ResizeObserver(() => this.layout()).observe($('#ve-stage', r));
    this.changed(true);
    if (this.report) this.showReport();
  },
  layout() {
    const st = $('#ve-stage', this.root);
    if (!st || !this.prev) return;
    const W = st.clientWidth - 16, H = st.clientHeight - 16, ar = outAspect(this.P);
    let w = W, h = W / ar;
    if (h > H) { h = H; w = H * ar; }
    this.prev.size(Math.max(10, Math.floor(w)), Math.max(10, Math.floor(h)));
    this.renderTL();
    this.drawNow();
  },
  /* proje değişti: zaman çizelgesi ve araçlar yenilenir */
  changed(noHist) {
    this.T = computeTimeline(this.P);
    if (this.sel >= this.P.clips.length) this.sel = -1;
    this.t = clamp(this.t, 0, Math.max(0, this.T.total - 0.01));
    const m = $('#ve-meta', this.root);
    if (m) m.textContent = fmt(this.T.total) + ' · ' + this.P.clips.length + ' klip · ' + this.P.aspect + ' · ' + resLabel(this.P);
    const u = $('#ve-undo', this.root); if (u) u.disabled = !this.hist.length;
    const rd = $('#ve-redo', this.root); if (rd) rd.disabled = !this.fut.length;
    this.layout();
    this.renderTools();
    this.save();
  },
  /* değişiklikten önce çağrılır: geri alma geçmişi */
  snap() { this.hist.push(JSON.stringify(this.P)); if (this.hist.length > 50) this.hist.shift(); this.fut = []; },
  undo() { if (!this.hist.length) return; this.fut.push(JSON.stringify(this.P)); this.P = JSON.parse(this.hist.pop()); haptic(); this.changed(); },
  redo() { if (!this.fut.length) return; this.hist.push(JSON.stringify(this.P)); this.P = JSON.parse(this.fut.pop()); haptic(); this.changed(); },
  save() { clearTimeout(this._sv); this._sv = setTimeout(() => A.saveProject(JSON.stringify(this.P)), 400); },
  rename() {
    const s = Sheets.open({ title: 'Proje adı', body: `<input type="text" id="rn" value="${esc(this.P.name)}">`, foot: '<button class="btn pri" data-ok>Kaydet</button>' });
    $('[data-ok]', s.foot).onclick = () => { this.P.name = val(s.body, 'rn').trim() || 'Video'; $('#ve-name', this.root).textContent = this.P.name; this.save(); s.close(); };
  },

  /* ------------------------------------------------ zaman çizelgesi */
  renderTL() {
    const tl = $('#ve-tl', this.root), tr = $('#ve-track', this.root);
    if (!tl || !this.T) return;
    const pad = tl.clientWidth / 2, pps = this.pps, T = this.T;
    tr.style.width = (T.total * pps + pad * 2) + 'px';
    let h = `<div class="clips" style="left:${pad}px">`;
    T.clips.forEach((c, i) => {
      const it = Media.get(c.uri), w = Math.max(6, c.length * pps - 2);
      const bg = c.type === 'image' ? (it ? it.url : '') : Media.thumb(it, (c.in + c.out) / 2, 112);
      h += `<div class="clip ${i === this.sel ? 'sel' : ''}" data-i="${i}" style="width:${w}px;background-image:url('${bg}')">
        ${i > 0 && c.tr && c.tr !== 'none' ? '<span class="trd">' + (TRANS.find(x => x[0] === c.tr) || ['', '', '•'])[2] + '</span>' : ''}
        ${w > 46 ? '<span class="lbl2">' + (c.type === 'image' ? '🖼 ' : '') + fmt(c.length) + (c.speed !== 1 ? ' · ' + c.speed + '×' : '') + '</span>' : ''}</div>`;
    });
    h += '</div>';
    (this.P.texts || []).forEach((x, i) => { h += `<div class="lane txt" data-t="${i}" style="left:${pad + x.start * pps}px;width:${Math.max(10, (x.end - x.start) * pps)}px">T ${esc(x.t.split('\n')[0])}</div>`; });
    if (this.P.music) h += `<div class="lane mus" data-m style="left:${pad}px;width:${T.total * pps}px">♪ ${esc(this.P.music.name || 'Müzik')}</div>`;
    if (this.P.voice) h += `<div class="lane voi" data-v style="left:${pad + (this.P.voice.at || 0) * pps}px;width:${Math.max(20, Math.min(T.total - (this.P.voice.at || 0), this.P.voice.dur || 5) * pps)}px">🎙 ${esc(this.P.voice.name || 'Seslendirme')}</div>`;
    (this.P.fx || []).forEach(f => { h += `<div class="beat" style="left:${pad + f.t * pps}px"></div>`; });
    tr.innerHTML = h;
    $$('.clip', tr).forEach(c => c.onclick = () => { haptic(8); this.select(+c.dataset.i === this.sel ? -1 : +c.dataset.i); });
    $$('[data-t]', tr).forEach(c => c.onclick = () => this.textSheet(+c.dataset.t));
    const m = $('[data-m]', tr); if (m) m.onclick = () => this.musicSheet();
    const v = $('[data-v]', tr); if (v) v.onclick = () => this.voiceSheet();
    this.scrollTo(this.t);
  },
  scrollTo(t) { const tl = $('#ve-tl', this.root); if (!tl) return; this._prog = true; tl.scrollLeft = t * this.pps; },
  select(i) {
    this.sel = i;
    $$('#ve-track .clip', this.root).forEach(c => c.classList.toggle('sel', +c.dataset.i === i));
    if (i >= 0) { const c = this.T.clips[i]; if (this.t < c.start || this.t >= c.start + c.length) this.seek(c.start + 0.01); }
    this.renderTools();
  },
  clip() { return this.P.clips[this.sel]; },

  /* ------------------------------------------------ araç çubuğu */
  renderTools() {
    const h = $('#ve-tools', this.root);
    if (!h) return;
    const T = (ic, tr, a, hl) => `<button class="vt ${hl ? 'hl' : ''}" data-a="${a}"><i>${ic}</i>${tr}</button>`;
    if (this.sel >= 0) {
      const c = this.clip();
      h.innerHTML = T('✕', 'Bitti', 'done') + '<span class="sep"></span>' + T('✂️', 'Böl', 'split') + T('↔️', c.type === 'image' ? 'Süre' : 'Kırp', 'trim') + (c.type === 'image' ? '' : T('⏩', 'Hız', 'speed') + T('🔊', 'Ses', 'vol')) +
        T('🎨', 'Filtre', 'filter') + T('🎚️', 'Ayarla', 'adjust') + T('✨', 'Efekt', 'effect') + T('🎞️', 'Geçiş', 'trans') + T('🎥', 'Hareket', 'kb') + T('🔲', 'Kadraj', 'frame') +
        T('↻', 'Döndür', 'rot') + T('⇋', 'Aynala', 'flip') + T('⧉', 'Çoğalt', 'dup') + T('◀', 'Sola', 'left') + T('▶', 'Sağa', 'right') + T('📋', 'Tümüne', 'all') + T('🗑️', 'Sil', 'del');
    } else {
      h.innerHTML = T('✦', 'Auto Cut', 'ac', true) + '<span class="sep"></span>' + T('➕', 'Medya', 'add') + T('🔤', 'Yazı', 'text') + T('🎵', 'Müzik', 'music') + T('🎙️', 'Ses kaydı', 'voice') +
        T('📐', 'Format', 'format') + T('🎨', 'Tüm filtre', 'allfilter') + T('🥁', 'Ritim', 'beats') + T('🌗', 'Giriş/çıkış', 'fades');
    }
    $$('.vt', h).forEach(b => b.onclick = () => { haptic(8); this.action(b.dataset.a); });
  },
  action(a) {
    this.pause();
    const c = this.clip();
    const mod = fn => { this.snap(); fn(); this.changed(); };
    switch (a) {
      case 'done': return this.select(-1);
      case 'split': return this.split();
      case 'trim': return this.trimSheet();
      case 'speed': return this.speedSheet();
      case 'vol': return this.volSheet();
      case 'filter': return this.filterSheet(false);
      case 'allfilter': return this.filterSheet(true);
      case 'adjust': return this.adjustSheet();
      case 'effect': return this.effectSheet();
      case 'trans': return this.transSheet();
      case 'kb': return this.kbSheet();
      case 'frame': return this.frameSheet();
      case 'rot': return mod(() => { c.rot = ((c.rot || 0) + 90) % 360; });
      case 'flip': return mod(() => { c.flip = !c.flip; });
      case 'dup': return mod(() => { this.P.clips.splice(this.sel + 1, 0, JSON.parse(JSON.stringify(c))); this.sel++; });
      case 'left': if (this.sel > 0) mod(() => { const x = this.P.clips.splice(this.sel, 1)[0]; this.sel--; this.P.clips.splice(this.sel, 0, x); }); return;
      case 'right': if (this.sel < this.P.clips.length - 1) mod(() => { const x = this.P.clips.splice(this.sel, 1)[0]; this.sel++; this.P.clips.splice(this.sel, 0, x); }); return;
      case 'all': return mod(() => { this.P.clips.forEach(x => { x.look = JSON.parse(JSON.stringify(c.look || {})); x.tr = c.tr; x.trDur = c.trDur; }); toast('Filtre, ayar ve geçiş tüm kliplere uygulandı'); });
      case 'del':
        if (this.P.clips.length < 2) { toast('Son klip silinemez'); return; }
        return mod(() => { this.P.clips.splice(this.sel, 1); this.sel = -1; });
      case 'ac': return AutoCutUI.open();
      case 'add': return this.addMedia();
      case 'text': return this.textSheet(-1);
      case 'music': return this.musicSheet();
      case 'voice': return this.voiceSheet();
      case 'format': return this.formatSheet();
      case 'beats': return this.beatSheet();
      case 'fades': return this.fadeSheet();
    }
  },
  /* değer düzenleyen pencere: önizleme canlı güncellenir, “Tamam” geçmişe yazar */
  live(title, body, apply, init) {
    const before = JSON.stringify(this.P);
    let committed = false;
    const s = Sheets.open({
      title, body, foot: '<button class="btn" data-r>Sıfırla</button><button class="btn pri" data-ok>Tamam</button>',
      onClose: () => { if (!committed) { const now = JSON.stringify(this.P); if (now !== before) { this.hist.push(before); this.fut = []; } this.changed(); } }
    });
    s.w.style.background = 'rgba(0,0,0,.15)';
    const run = () => { apply(s.body); this.T = computeTimeline(this.P); this.drawNow(); };
    s.body.addEventListener('input', run);
    s.body.addEventListener('change', run);
    s.body.addEventListener('click', e => { if (e.target.closest('.choice,.chip,.flt,.swatch')) setTimeout(run, 0); });
    $('[data-ok]', s.foot).onclick = () => s.close();
    $('[data-r]', s.foot).onclick = () => { this.P = JSON.parse(before); s.close(); committed = true; this.changed(); };
    if (init) init(s.body, s);
    return s;
  },

  split() {
    const c = this.T.clips[this.sel], local = this.t - c.start;
    if (local < 0.1 || c.length - local < 0.1) { toast('Oynatma çizgisini klibin ortasına getirin'); return; }
    this.snap();
    const a = this.P.clips[this.sel], b = JSON.parse(JSON.stringify(a));
    if (a.type === 'image') { a.dur = local; b.dur = c.length - local; }
    else { const cut = c.in + local * c.speed; a.out = cut; b.in = cut; }
    b.tr = 'none';
    this.P.clips.splice(this.sel + 1, 0, b);
    this.changed();
    toast('Klip bölündü');
  },
  trimSheet() {
    const c = this.clip();
    if (c.type === 'image') {
      this.live('Süre', slider('d', 'Görüntülenme süresi', 0.3, 20, 0.1, c.dur || 3, 'sec'), f => { c.dur = val(f, 'd'); });
      return;
    }
    const D = c.srcDur || c.out;
    this.live('Kırp', slider('a', 'Başlangıç', 0, D, 0.01, c.in, 'sec') + slider('b', 'Bitiş', 0, D, 0.01, c.out, 'sec') + '<p class="mut small">Klip içinde ince kesim için zaman çizelgesini yakınlaştırıp “Böl” de kullanabilirsiniz.</p>',
      f => { let a = val(f, 'a'), b = val(f, 'b'); if (b - a < 0.1) { if (document.activeElement && document.activeElement.id === 'a') a = b - 0.1; else b = a + 0.1; } c.in = Math.max(0, a); c.out = Math.min(D, b); this.t = computeTimeline(this.P).clips[this.sel].start + (document.activeElement && document.activeElement.id === 'b' ? (c.out - c.in) / c.speed - 0.05 : 0.01); });
  },
  speedSheet() {
    const c = this.clip();
    const P = [[0.25, 'Ağır çekim'], [0.5, '0.5×'], [1, 'Normal'], [1.5, '1.5×'], [2, '2×'], [4, 'Hızlı 4×']];
    this.live('Hız', `<div class="chips">${P.map(p => `<button class="chip ${c.speed === p[0] ? 'on' : ''}" data-v="${p[0]}">${p[1]}</button>`).join('')}</div>` + slider('s', 'Hız', 0.1, 8, 0.05, c.speed || 1, 'x') +
      '<p class="mut small">60 fps (veya daha yüksek) çekilmiş videolarda ağır çekim çok daha akıcı olur. Ses de hızla birlikte değişir.</p>',
      f => { c.speed = val(f, 's'); },
      f => $$('.chip', f).forEach(b => b.onclick = () => { $$('.chip', f).forEach(x => x.classList.toggle('on', x === b)); const r = $('#s', f); r.value = b.dataset.v; paintRange(r); r.dispatchEvent(new Event('input', { bubbles: true })); }));
  },
  volSheet() {
    const c = this.clip();
    this.live('Klip sesi', slider('v', 'Ses seviyesi', 0, 2, 0.05, c.vol != null ? c.vol : 1, 'pct') + toggleRow('m', 'Sessize al', '', !!c.mute), f => { c.vol = val(f, 'v'); c.mute = val(f, 'm'); });
  },
  filterSheet(all) {
    const c = this.clip() || this.P.clips[0];
    const cur = (c.look && c.look.f) || 'yok';
    const body = `<div class="filters" id="fl">${LOOKS.map(l => `<button class="flt ${l[0] === cur ? 'on' : ''}" data-v="${l[0]}"><div class="sw2"></div>${l[1]}</button>`).join('')}</div>` +
      slider('i', 'Yoğunluk', 0, 1, 0.05, c.look && c.look.i != null ? c.look.i : 1, 'pct') + (all ? '<p class="mut small">Seçilen filtre tüm kliplere uygulanır.</p>' : '');
    this.live(all ? 'Tüm kliplere filtre' : 'Filtre', body, f => {
      const v = ($('.flt.on', f) || {}).dataset ? $('.flt.on', f).dataset.v : 'yok';
      (all ? this.P.clips : [c]).forEach(x => { x.look = Object.assign({}, x.look || {}, { f: v, i: val(f, 'i') }); });
    }, f => {
      choiceGroup(f, '.flt');
      this.swatches(f, c);
    });
  },
  /* filtre küçük resimleri: geçerli kare her filtreyle ayrı çizilir */
  swatches(f, c) {
    const it = Media.get(c.uri);
    const img = new Image();
    img.src = c.type === 'image' ? it.url : Media.thumb(it, (c.in + c.out) / 2, 144);
    img.onload = () => {
      const box = el('<div style="position:fixed;left:-500px;top:0;width:72px;height:72px"></div>');
      document.body.appendChild(box);
      const pv = new Preview(box, { keep: true });
      pv.size(72, 72);
      const P = { fit: 'fill', aspect: '1:1', clips: [] };
      const sw = $$('.flt', f);
      let i = 0;
      const next = () => {
        if (i >= sw.length || !f.isConnected) { box.remove(); return; }
        const b = sw[i], k = { look: { f: b.dataset.v, i: 1 }, in: 0, length: 1, start: 0, trDur: 0.5, idx: 0 };
        const go = () => {
          pv.draw(P, { clips: [k], total: 1 }, k, img, 0, 0);
          $('.sw2', b).style.backgroundImage = 'url(' + pv.cv.toDataURL('image/jpeg', 0.8) + ')';
          i++; setTimeout(next, 0);
        };
        if (b.dataset.v === 'yok' || pv.lutFor(k.look)) go();
        else { pv.onLut = () => { pv.onLut = null; go(); }; }
      };
      next();
    };
  },
  adjustSheet() {
    const c = this.clip(), l = c.look || {};
    const S = [['exp', 'Pozlama'], ['con', 'Kontrast'], ['sat', 'Doygunluk'], ['vib', 'Canlılık'], ['warm', 'Sıcaklık'], ['tint', 'Renk tonu'], ['hl', 'Parlak alanlar'], ['sh', 'Gölgeler'], ['fade', 'Soluklaştır']];
    this.live('Ayarla', S.map(s => slider(s[0], s[1], s[0] === 'fade' ? 0 : -1, 1, 0.02, l[s[0]] || 0, 'f2')).join(''), f => {
      c.look = Object.assign({}, c.look || {}); S.forEach(s => { c.look[s[0]] = val(f, s[0]); });
    });
  },
  effectSheet() {
    const c = this.clip(), l = c.look || {};
    this.live('Efekt', slider('vig', 'Vinyet', 0, 1, 0.02, l.vig || 0, 'pct') + slider('grain', 'Film greni', 0, 1, 0.02, l.grain || 0, 'pct') + slider('blur', 'Bulanıklık', 0, 1, 0.02, l.blur || 0, 'pct'),
      f => { c.look = Object.assign({}, c.look || {}, { vig: val(f, 'vig'), grain: val(f, 'grain'), blur: val(f, 'blur') }); });
  },
  transSheet() {
    const c = this.clip();
    if (this.sel === 0) toast('İlk klibin geçişi videonun başında görünmez; “Giriş/çıkış” ile kararma ekleyin');
    this.live('Geçiş (bu klibe giriş)', `<div class="choices c3" id="tr">${TRANS.map(t => `<button class="choice ${t[0] === (c.tr || 'none') ? 'on' : ''}" data-v="${t[0]}"><span class="em">${t[2]}</span><b>${t[1]}</b></button>`).join('')}</div>` + slider('d', 'Süre', 0.2, 1.5, 0.05, c.trDur || 0.5, 'sec'),
      f => { c.tr = $('#tr .on', f).dataset.v; c.trDur = val(f, 'd'); this.t = Math.max(0, this.T.clips[this.sel].start - 0.6); },
      f => choiceGroup(f, '#tr .choice'));
  },
  kbSheet() {
    const c = this.clip();
    this.live('Hareket (Ken Burns)', `<div class="choices c3" id="kb">${KB.map(k => `<button class="choice ${k[0] === (c.kb || 'none') ? 'on' : ''}" data-v="${k[0]}"><b>${k[1]}</b></button>`).join('')}</div><p class="mut small">Durağan çekimlere ve fotoğraflara yavaş kamera hareketi ekler.</p>`,
      f => { c.kb = $('#kb .on', f).dataset.v; }, f => choiceGroup(f, '#kb .choice'));
  },
  frameSheet() {
    const c = this.clip();
    this.live('Kadraj', slider('z', 'Yakınlaştır', 1, 3, 0.02, c.zoom || 1, 'x') + slider('fx', 'Yatay odak', -1, 1, 0.02, c.focusX || 0, 'f2') + slider('fy', 'Dikey odak', -1, 1, 0.02, c.focusY || 0, 'f2') +
      '<p class="mut small">Yatay videoyu dikey formata çevirirken kişiyi kadrajda tutmak için odak noktasını kaydırın.</p>',
      f => { c.zoom = val(f, 'z'); c.focusX = val(f, 'fx'); c.focusY = val(f, 'fy'); });
  },

  /* ------------------------------------------------ genel araçlar */
  async addMedia() {
    const it = await pick('visual', true);
    if (!it.length) return;
    this.snap();
    const at = this.sel >= 0 ? this.sel + 1 : this.P.clips.length;
    this.P.clips.splice(at, 0, ...it.map(x => clipFrom(Media.add(x))));
    this.changed();
    toast(it.length + ' medya eklendi');
  },
  textSheet(idx) {
    const isNew = idx < 0;
    const o = isNew ? { t: '', start: this.t, end: Math.min(this.T.total, this.t + 3), x: 0.5, y: 0.75, size: 0.06, font: 'bold', anim: 'pop', color: '#FFFFFF', shadow: true, stroke: 0, bg: 'none', align: 'center' } : this.P.texts[idx];
    if (isNew) { this.snap(); this.P.texts.push(o); idx = this.P.texts.length - 1; }
    const F = [['bold', 'Kalın'], ['serif', 'Klasik'], ['condensed', 'Dar'], ['mono', 'Daktilo'], ['hand', 'El yazısı'], ['script', 'Zarif'], ['light', 'İnce']];
    const AN = [['none', 'Yok'], ['fade', 'Belir'], ['pop', 'Zıpla'], ['slide', 'Kay'], ['type', 'Daktilo']];
    const BG = [['none', 'Yok'], ['box', 'Kutu'], ['pill', 'Kapsül']];
    const body = `<textarea id="tt" placeholder="Yazınızı girin">${esc(o.t)}</textarea>
      <div class="lbl" style="margin-top:12px">Yazı tipi</div><div class="chips" id="tf">${F.map(x => `<button class="chip ${x[0] === o.font ? 'on' : ''}" data-v="${x[0]}">${x[1]}</button>`).join('')}</div>
      <div class="lbl" style="margin-top:10px">Renk</div><div class="swatches" id="tc">${TXT_COLORS.map(c => `<button class="swatch ${c === o.color ? 'on' : ''}" data-v="${c}" style="background:${c}"></button>`).join('')}</div>
      ${toggleRow('tg', 'Altın degrade', '', !!o.grad)}${toggleRow('tk', 'Kontur', 'Kalın siyah çerçeve', (o.stroke || 0) > 0)}${toggleRow('ts', 'Gölge', '', o.shadow !== false)}
      <div class="lbl">Arka plan</div><div class="chips" id="tb">${BG.map(x => `<button class="chip ${x[0] === o.bg ? 'on' : ''}" data-v="${x[0]}">${x[1]}</button>`).join('')}</div>
      <div class="lbl" style="margin-top:10px">Animasyon</div><div class="chips" id="ta">${AN.map(x => `<button class="chip ${x[0] === o.anim ? 'on' : ''}" data-v="${x[0]}">${x[1]}</button>`).join('')}</div>
      ${slider('sz', 'Boyut', 0.02, 0.16, 0.002, o.size, 'f2')}${slider('px', 'Yatay konum', 0.05, 0.95, 0.01, o.x, 'f2')}${slider('py', 'Dikey konum', 0.05, 0.95, 0.01, o.y, 'f2')}
      ${slider('st', 'Başlangıç', 0, this.T.total, 0.05, o.start, 'sec')}${slider('en', 'Bitiş', 0, this.T.total, 0.05, o.end, 'sec')}
      <button class="btn danger block" id="tdel">Yazıyı sil</button>`;
    const s = this.live(isNew ? 'Yazı ekle' : 'Yazıyı düzenle', body, f => {
      const on = id => ($('#' + id + ' .on', f) || {}).dataset;
      o.t = val(f, 'tt'); o.font = on('tf') ? on('tf').v : 'bold'; o.color = on('tc') ? on('tc').v : '#FFFFFF';
      o.grad = val(f, 'tg'); o.stroke = val(f, 'tk') ? 1 : 0; o.shadow = val(f, 'ts'); o.strokeColor = o.color === '#000000' ? '#FFFFFF' : '#000000';
      o.bg = on('tb') ? on('tb').v : 'none'; o.anim = on('ta') ? on('ta').v : 'fade';
      o.size = val(f, 'sz'); o.x = val(f, 'px'); o.y = val(f, 'py');
      o.start = val(f, 'st'); o.end = Math.max(o.start + 0.3, val(f, 'en'));
      this.t = Math.min(o.end - 0.01, o.start + (o.anim === 'none' ? 0 : 0.6));
    }, f => {
      ['#tf .chip', '#tc .swatch', '#tb .chip', '#ta .chip'].forEach(q => choiceGroup(f, q));
      $('#tdel', f).onclick = () => { this.P.texts.splice(idx, 1); s.close(); };
      setTimeout(() => { if (isNew) $('#tt', f).focus(); }, 300);
    });
    const done = s.onClose;
    s.onClose = () => { if (!o.t.trim()) { const i = this.P.texts.indexOf(o); if (i >= 0) this.P.texts.splice(i, 1); } done(); };
  },
  async musicSheet() {
    const m = this.P.music;
    if (!m) { return this.pickMusic(); }
    this.live('Müzik', `<div class="row"><b class="grow ell">♪ ${esc(m.name || 'Müzik')}</b><button class="btn sm" id="mc">Değiştir</button></div>` +
      slider('v', 'Ses seviyesi', 0, 1.5, 0.05, m.vol != null ? m.vol : 0.8, 'pct') + slider('s', 'Müziğin başlangıç noktası', 0, Math.max(1, (m.dur || 60) - 1), 0.1, m.start || 0, 'sec') +
      slider('fi', 'Fade in', 0, 5, 0.1, m.fadeIn != null ? m.fadeIn : 0.5, 'sec') + slider('fo', 'Fade out', 0, 8, 0.1, m.fadeOut != null ? m.fadeOut : 2, 'sec') +
      slider('dk', 'Konuşmada müziği kıs (ducking)', 0, 20, 1, m.duck || 0, 'int') + toggleRow('lp', 'Döngü', 'Müzik videodan kısaysa başa sarar', m.loop !== false) +
      '<button class="btn danger block mt" id="mx">Müziği kaldır</button>',
      f => { Object.assign(m, { vol: val(f, 'v'), start: val(f, 's'), fadeIn: val(f, 'fi'), fadeOut: val(f, 'fo'), duck: val(f, 'dk'), loop: val(f, 'lp') }); this.syncAudio(true); },
      (f, s) => { $('#mc', f).onclick = () => { s.close(); this.pickMusic(); }; $('#mx', f).onclick = () => { this.P.music = null; s.close(); }; });
  },
  async pickMusic() {
    const s = Sheets.open({ title: 'Müzik ekle', body: `<div class="list">
      <button class="it" data-a="f" style="width:100%;text-align:left"><span class="ic">📁</span><div class="grow"><b>Telefondan seç</b><div class="mut small">MP3, M4A, WAV… veya bir videonun sesi</div></div></button>
      <button class="it" data-a="s" style="width:100%;text-align:left"><span class="ic">🎛️</span><div class="grow"><b>Stüdyodaki ses</b><div class="mut small">Düzenlediğiniz sesi müzik yapın</div></div></button></div>` });
    $('[data-a=f]', s.body).onclick = async () => { s.close(); const it = await pick('audio', false); if (it.length) this.setMusic(Media.add(it[0])); };
    $('[data-a=s]', s.body).onclick = () => { s.close(); this.useStudioAsMusic(); };
  },
  setMusic(it) {
    this.snap();
    this.P.music = { uri: it.uri, url: it.url, name: (it.name || 'Müzik').replace(/\.[^.]+$/, ''), dur: it.dur || 0, start: 0, vol: 0.8, fadeIn: 0.5, fadeOut: 2, loop: true, duck: 0 };
    this.changed();
    toast('Müzik eklendi');
  },
  useStudioAsMusic() {
    const it = json(A.studioAsset(), null);
    if (!it) { toast('Stüdyoda açık ses yok'); return; }
    if (!this.P) { toast('Önce bir video projesi oluşturun'); Tabs.go('video'); return; }
    Tabs.go('video');
    if (!this.root.classList.contains('editor')) this.editor();
    this.setMusic(it);
  },
  voiceSheet() {
    const v = this.P.voice;
    if (!v) {
      const recs = Record.list();
      const s = Sheets.open({ title: 'Seslendirme', body: `<p class="mut small">Kayıt sekmesinde seslendirmenizi kaydedin, sonra buradan ekleyin. Oynatma çizgisinin olduğu yerden başlar.</p>
        <div class="list">${recs.length ? recs.slice(0, 12).map((r, i) => `<button class="it" data-i="${i}" style="width:100%;text-align:left"><span class="ic">🎙️</span><div class="grow"><b class="ell" style="display:block">${esc(r.name)}</b><span class="mut small">${fmt(r.dur)}</span></div></button>`).join('') : '<div class="empty">Henüz kayıt yok</div>'}
        <button class="it" data-f style="width:100%;text-align:left"><span class="ic">📁</span><div class="grow"><b>Telefondan ses dosyası</b></div></button></div>`,
        foot: '<button class="btn pri" data-r>🔴 Yeni kayıt yap</button>' });
      const add = (it) => { this.snap(); this.P.voice = { uri: it.uri, url: it.url, name: it.name, dur: it.dur, at: this.t, vol: 1 }; if (this.P.music && !this.P.music.duck) this.P.music.duck = 10; this.changed(); toast('Seslendirme eklendi · müzik konuşmada kısılacak'); };
      $$('[data-i]', s.body).forEach(b => b.onclick = () => { const r = recs[+b.dataset.i]; s.close(); add({ uri: 'raw:' + r.file, url: '/ws/rec.wav?f=' + encodeURIComponent(r.file), name: r.name, dur: r.dur }); });
      $('[data-f]', s.body).onclick = async () => { s.close(); const it = await pick('audio', false); if (it.length) add(Media.add(it[0])); };
      $('[data-r]', s.foot).onclick = () => { s.close(); Record.mode = 'voice'; Tabs.go('record'); Record.render(); };
      return;
    }
    this.live('Seslendirme', `<b>🎙️ ${esc(v.name)}</b>` + slider('a', 'Başlangıç zamanı', 0, Math.max(0.1, this.T.total), 0.05, v.at || 0, 'sec') + slider('v', 'Ses seviyesi', 0, 2, 0.05, v.vol || 1, 'pct') + '<button class="btn danger block mt" id="vx">Kaldır</button>',
      f => { v.at = val(f, 'a'); v.vol = val(f, 'v'); }, (f, s) => { $('#vx', f).onclick = () => { this.P.voice = null; s.close(); }; });
  },
  formatSheet() {
    const P = this.P;
    const AR = [['9:16', 'Reels / TikTok / Shorts'], ['16:9', 'YouTube'], ['1:1', 'Kare'], ['4:5', 'Instagram gönderi'], ['21:9', 'Sinema'], ['orig', 'Orijinal']];
    const RS = [[720, '720p'], [1080, '1080p'], [1440, '2K'], [2160, '4K']];
    this.live('Format', `<div class="choices c3" id="ar">${AR.map(a => `<button class="choice ${a[0] === P.aspect ? 'on' : ''}" data-v="${a[0]}"><b>${a[0] === 'orig' ? 'Orijinal' : a[0]}</b><span>${a[1]}</span></button>`).join('')}</div>
      <div class="lbl" style="margin-top:12px">Çözünürlük</div><div class="choices c4" id="rs">${RS.map(a => `<button class="choice ${a[0] === P.res ? 'on' : ''}" data-v="${a[0]}"><b>${a[1]}</b></button>`).join('')}</div>
      <div class="lbl" style="margin-top:12px">Kare hızı</div><div class="choices c4" id="fp">${[24, 25, 30, 60].map(a => `<button class="choice ${a === P.fps ? 'on' : ''}" data-v="${a}"><b>${a} fps</b></button>`).join('')}</div>
      <div class="lbl" style="margin-top:12px">Yerleşim</div><div class="choices" id="ft"><button class="choice ${P.fit !== 'fit' ? 'on' : ''}" data-v="fill"><b>Doldur</b><span>Kenarlar kırpılır</span></button><button class="choice ${P.fit === 'fit' ? 'on' : ''}" data-v="fit"><b>Sığdır</b><span>Siyah boşluk kalır</span></button></div>
      ${toggleRow('lb', 'Sinema bantları', 'Üst ve alta siyah şerit', P.letterbox)}${toggleRow('hv', 'HEVC (H.265)', 'Aynı kalitede daha küçük dosya', P.hevc)}
      <div class="lbl">Kalite (bit hızı)</div><div class="choices c3" id="ql">${[[0.6, 'Küçük dosya'], [1, 'Yüksek'], [1.6, 'En yüksek']].map(a => `<button class="choice ${a[0] === (P.quality || 1) ? 'on' : ''}" data-v="${a[0]}"><b>${a[1]}</b></button>`).join('')}</div>`,
      f => {
        const on = id => $('#' + id + ' .on', f).dataset.v;
        P.aspect = on('ar'); P.res = +on('rs'); P.fps = +on('fp'); P.fit = on('ft'); P.letterbox = val(f, 'lb'); P.hevc = val(f, 'hv'); P.quality = +on('ql');
        if (P.aspect === 'orig') { const c = P.clips.find(x => x.srcW); if (c) { P.srcW = c.srcW; P.srcH = c.srcH; } }
        this.layout();
      }, f => ['#ar', '#rs', '#fp', '#ft', '#ql'].forEach(q => choiceGroup(f, q + ' .choice')));
  },
  fadeSheet() {
    this.live('Giriş / çıkış', slider('fi', 'Siyahtan açılış', 0, 3, 0.1, this.P.fadeIn || 0, 'sec') + slider('fo', 'Siyaha kapanış', 0, 4, 0.1, this.P.fadeOut || 0, 'sec'),
      f => { this.P.fadeIn = val(f, 'fi'); this.P.fadeOut = val(f, 'fo'); });
  },
  beatSheet() {
    const P = this.P;
    const n = (P.fx || []).length;
    const s = Sheets.open({ title: 'Ritim efektleri', body: `<p class="mut small">Müziğin vuruşlarına göre zıplama, sarsıntı ve flaş ekler. Auto Cut bunu otomatik yapar; burada mevcut müziği analiz edebilirsiniz.</p>
      <div class="choices c3" id="bt"><button class="choice on" data-v="zoom"><span class="em">💥</span><b>Zıplama</b></button><button class="choice" data-v="shake"><span class="em">📳</span><b>Sarsıntı</b></button><button class="choice" data-v="flash"><span class="em">⚡</span><b>Flaş</b></button></div>
      <div class="lbl" style="margin-top:12px">Sıklık</div><div class="choices c3" id="bf"><button class="choice" data-v="4"><b>Seyrek</b></button><button class="choice on" data-v="2"><b>Orta</b></button><button class="choice" data-v="1"><b>Her vuruş</b></button></div>
      <p class="mut small">Şu an ${n} efekt var.</p>`,
      foot: (n ? '<button class="btn danger" data-c>Temizle</button>' : '') + '<button class="btn pri" data-ok>Müziği analiz et</button>' });
    choiceGroup(s.body, '#bt .choice'); choiceGroup(s.body, '#bf .choice');
    const c = $('[data-c]', s.foot); if (c) c.onclick = () => { this.snap(); P.fx = []; this.changed(); s.close(); };
    $('[data-ok]', s.foot).onclick = async () => {
      if (!P.music) { toast('Önce müzik ekleyin'); return; }
      const type = $('#bt .on', s.body).dataset.v, every = +$('#bf .on', s.body).dataset.v;
      s.close();
      try {
        const r = await Jobs.run('beats', { uri: P.music.uri, start: P.music.start || 0, dur: this.T.total }, { title: 'Ritim analizi' });
        this.snap();
        P.fx = (r.beats || []).filter((b, i) => i % every === 0 && b > 0.2 && b < this.T.total - 0.2).map(t => ({ t, type }));
        this.changed();
        toast(Math.round(r.bpm) + ' BPM · ' + P.fx.length + ' efekt eklendi');
      } catch (e) { fail(e); }
    };
  },

  /* ------------------------------------------------ oynatma */
  el(c) {
    if (!c) return null;
    let e = this.pool[c.uri];
    if (e) { e.last = Date.now(); return e.el; }
    const it = Media.get(c.uri);
    if (!it) return null;
    let x;
    if (c.type === 'image') { x = new Image(); x.onload = () => { this.drawNow(); }; x.src = it.url; }
    else {
      x = document.createElement('video');
      x.muted = false; x.playsInline = true; x.preload = 'auto'; x.crossOrigin = 'anonymous';
      x.src = it.url;
      x.addEventListener('seeked', () => { if (!this.playing) this.drawNow(); });
      x.addEventListener('loadeddata', () => { if (!this.playing) this.drawNow(); });
      this.hidden.appendChild(x);
    }
    // havuz en fazla 5 video tutar
    const vids = Object.entries(this.pool).filter(([, v]) => v.el.tagName === 'VIDEO');
    if (vids.length >= 5) { vids.sort((a, b) => a[1].last - b[1].last); const [u, v] = vids[0]; v.el.pause(); v.el.removeAttribute('src'); v.el.load(); v.el.remove(); delete this.pool[u]; }
    this.pool[c.uri] = { el: x, last: Date.now() };
    return x;
  },
  /* oynatma çizgisini zamana göre yerleştir */
  seek(t, fromScroll) {
    if (!this.T || !this.T.clips.length) return;
    this.t = clamp(t, 0, Math.max(0, this.T.total - 0.01));
    if (!fromScroll) this.scrollTo(this.t);
    const c = clipAtT(this.T, this.t), e = this.el(c);
    if (e && e.tagName === 'VIDEO') { const want = c.in + (this.t - c.start) * c.speed; if (Math.abs(e.currentTime - want) > 0.04) { try { e.currentTime = want; } catch (x) { /* yok */ } } }
    this.drawNow();
  },
  drawNow() {
    if (!this.prev || !this.T || !this.T.clips.length) return;
    const c = clipAtT(this.T, this.t);
    this.prev.draw(this.P, this.T, c, this.el(c), this.t - c.start, this.t);
    const tc = $('#ve-tc', this.root); if (tc) tc.textContent = fmt(this.t, true) + ' / ' + fmt(this.T.total, true);
  },
  play() {
    if (!this.T.clips.length) return;
    if (this.t >= this.T.total - 0.05) this.t = 0;
    this.playing = true;
    $('#ve-play', this.root).innerHTML = ICON.pause;
    this.base = this.t; this.t0 = performance.now(); this.curClip = null;
    this.syncAudio(true);
    const tick = () => {
      if (!this.playing) return;
      this.t = this.base + (performance.now() - this.t0) / 1000;
      if (this.t >= this.T.total) { this.t = this.T.total - 0.01; this.pause(); this.drawNow(); return; }
      const c = clipAtT(this.T, this.t), e = this.el(c);
      if (c !== this.curClip) {
        if (this.curClip) { const pe = this.el(this.curClip); if (pe && pe !== e && pe.pause) pe.pause(); }
        this.curClip = c;
      }
      if (e && e.tagName === 'VIDEO') {
        const want = c.in + (this.t - c.start) * c.speed;
        e.playbackRate = clamp(c.speed, 0.0625, 16);
        e.volume = clamp(c.mute ? 0 : (c.vol != null ? c.vol : 1), 0, 1);
        if (e.paused) { e.currentTime = want; e.play().catch(() => { }); }
        else if (Math.abs(e.currentTime - want) > 0.3) e.currentTime = want;
      }
      // sonraki klibi önceden hazırla
      const nx = this.T.clips[c.idx + 1];
      if (nx && c.start + c.length - this.t < 0.8) { const ne = this.el(nx); if (ne && ne !== e && ne.tagName === 'VIDEO' && ne.paused && Math.abs(ne.currentTime - nx.in) > 0.1) ne.currentTime = nx.in; }
      this.syncAudio(false);
      this.drawNow();
      this.scrollTo(this.t);
      this.raf = requestAnimationFrame(tick);
    };
    tick();
  },
  pause() {
    if (!this.playing) return;
    this.playing = false;
    cancelAnimationFrame(this.raf);
    Object.values(this.pool).forEach(p => p.el.pause && p.el.pause());
    this.music.pause(); this.voice.pause();
    const b = $('#ve-play', this.root); if (b) b.innerHTML = ICON.play;
  },
  syncAudio(force) {
    const P = this.P, t = this.t;
    const sync = (au, o, want, vol) => {
      if (!o || !this.playing || want < 0 || (o.dur && want > o.dur)) { au.pause(); return; }
      if (au._u !== o.url) { au._u = o.url; au.src = o.url; }
      au.volume = clamp(vol, 0, 1);
      if (au.paused) { try { au.currentTime = want; } catch (e) { /* yok */ } au.play().catch(() => { }); }
      else if (force || Math.abs(au.currentTime - want) > 0.3) au.currentTime = want;
    };
    const m = P.music;
    if (m) {
      let want = (m.start || 0) + t;
      if (m.loop !== false && m.dur > 1 && want > m.dur) want = (m.start || 0) + ((want - (m.start || 0)) % Math.max(1, m.dur - (m.start || 0)));
      let vol = m.vol != null ? m.vol : 0.8;
      if (P.voice && m.duck && t >= P.voice.at && t <= P.voice.at + (P.voice.dur || 0)) vol *= Math.pow(10, -m.duck / 20);
      sync(this.music, m, want, vol);
    } else this.music.pause();
    if (P.voice) sync(this.voice, P.voice, t - (P.voice.at || 0), P.voice.vol || 1); else this.voice.pause();
  },

  /* ------------------------------------------------ dışa aktarma */
  exportSheet() {
    this.pause();
    const P = this.P;
    const s = Sheets.open({
      title: 'Dışa aktar',
      body: `<div class="field"><label>Dosya adı</label><input type="text" id="xn" value="${esc(P.name)}"></div>
        <div class="stats"><div class="stat"><b>${P.aspect === 'orig' ? 'Orij.' : P.aspect}</b><span>Format</span></div><div class="stat"><b>${resLabel(P)}</b><span>Çözünürlük</span></div><div class="stat"><b>${P.fps}</b><span>FPS</span></div><div class="stat"><b>${fmt(this.T.total)}</b><span>Süre</span></div></div>
        <button class="btn block ghost small mt" id="xf">Formatı değiştir</button>
        <p class="note">Video telefonun donanım kodlayıcısıyla oluşturulur ve <b>Filmler / Koçak Edits</b> klasörüne kaydedilir. Ekranı kapatabilirsiniz.</p>`,
      foot: `<button class="btn pri" data-go>${ICON.save} Videoyu oluştur</button>`
    });
    $('#xf', s.body).onclick = () => { s.close(); this.formatSheet(); };
    $('[data-go]', s.foot).onclick = async () => {
      const name = val(s.body, 'xn').trim() || 'Koçak Edits';
      s.close();
      const tl = JSON.parse(JSON.stringify(P));
      if (tl.aspect === 'orig') { const c = tl.clips.find(x => x.srcW); if (c) { tl.srcW = c.srcW; tl.srcH = c.srcH; } }
      try {
        const r = await Jobs.run('exportVideo', { timeline: tl, name }, { title: 'Video oluşturuluyor', stage: 'Hazırlanıyor…', note: 'Uzun videolar birkaç dakika sürebilir. Bu sırada telefon ısınabilir; bu normaldir.' });
        haptic(50);
        resultSheet('Video hazır', r, 'video/mp4');
      } catch (e) { fail(e); }
    };
  },

  /* ------------------------------------------------ Auto Cut sonucu */
  loadTimeline(tl, report) {
    const P = newProject();
    Object.assign(P, tl);
    delete P.report;
    P.name = tl.name || 'Auto Cut';
    P.clips.forEach(c => { const it = Media.get(c.uri); if (it) { c.name = it.name; if (!c.srcW && it.w) { c.srcW = it.w; c.srcH = it.h; } c.srcDur = it.dur || c.out; } });
    if (P.music) { const it = Media.get(P.music.uri); if (it) { P.music.url = it.url; P.music.dur = it.dur; } }
    this.P = P; this.hist = []; this.fut = []; this.t = 0; this.sel = -1; this.report = report;
    Tabs.go('video');
    this.editor();
  },
  showReport() {
    const r = this.report; this.report = null;
    if (!r) return;
    const s = Sheets.open({
      title: '✦ Auto Cut hazır',
      body: `<div class="report">
        <div class="stat"><b>${r.clips}</b><span>Klip</span></div><div class="stat"><b>${r.scenes}</b><span>Sahne</span></div><div class="stat"><b>${r.segments}</b><span>Kesim</span></div>
        <div class="stat"><b>${fmt(r.duration)}</b><span>Süre</span></div><div class="stat"><b>${r.bpm ? Math.round(r.bpm) : '—'}</b><span>BPM</span></div><div class="stat"><b>${r.faceFrames}</b><span>Yüz karesi</span></div></div>
        <p class="mut small">Yapay zekâ her kareyi netlik, hareket, renk, yüz ve sahne değişimi açısından puanladı; en iyi anları ${r.bpm ? 'müziğin ritmine göre ' : ''}kesti, ${styleName(r.style)} stiliyle renklendirip geçişleri ekledi. Her şeyi düzenleyebilirsiniz.</p>`,
      foot: '<button class="btn" data-e>Düzenle</button><button class="btn pri" data-x>Hemen dışa aktar</button>'
    });
    $('[data-e]', s.foot).onclick = () => { s.close(); this.play(); };
    $('[data-x]', s.foot).onclick = () => { s.close(); this.exportSheet(); };
  }
};
function resLabel(P) { return P.res >= 2160 ? '4K' : P.res >= 1440 ? '2K' : P.res + 'p'; }
function styleName(s) { return ({ dinamik: 'Dinamik', sinematik: 'Sinematik', vlog: 'Vlog', hikaye: 'Hikâye' })[s] || s; }
