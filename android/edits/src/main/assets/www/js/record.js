/* Kayıt: temiz kayıt modları, seviye göstergesi, altyapı ile karaoke */
'use strict';

const Record = {
  root: null, mode: 'natural', stereo: false, sysNs: false, backing: null, backVol: 0.8,
  rec: false, paused: false, sec: 0, peakHold: 0, lv: [], au: null, playing: null,

  init() {
    this.root = $('#v-record');
    const o = store('recOpts') || {};
    Object.assign(this, { mode: o.mode || 'natural', stereo: !!o.stereo, sysNs: !!o.sysNs });
    this.au = new Audio();
    this.au.onended = () => { this.playing = null; this.renderList(); };
    Bus.on('level', d => this.onLevel(d));
    Bus.on('recState', () => { this.rec = true; this.paused = false; this.sec = 0; this.lv = []; this.render(); });
    Bus.on('recError', m => { this.rec = false; toast(m, 4500); this.render(); });
    this.rec = A.recording();
    this.render();
  },
  show() { },
  hide() { this.au.pause(); this.playing = null; },
  back() { return false; },
  list() { return store('recs') || []; },
  saveOpts() { store('recOpts', { mode: this.mode, stereo: this.stereo, sysNs: this.sysNs }); },

  render() {
    const r = this.root;
    if (this.rec) {
      r.innerHTML = `<div class="card" style="text-align:center;padding:20px 14px">
        <div class="mut small" style="text-transform:uppercase;letter-spacing:1.2px;font-weight:700">${this.paused ? 'Duraklatıldı' : '● Kayıt yapılıyor'}</div>
        <div class="rectime" id="rc-t">${fmt(this.sec, true)}</div>
        <canvas id="rc-live" class="live" style="width:100%"></canvas>
        <div class="meter"><i id="rc-rms"></i><b id="rc-pk"></b></div>
        <div class="meter-scale"><span>−60</span><span>−30</span><span>−18</span><span>−6</span><span>0 dB</span></div>
        <div class="row" style="justify-content:center;gap:26px;margin-top:14px">
          <button class="ibtn" id="rc-pause" style="width:56px;height:56px;border-radius:50%">${this.paused ? ICON.play : ICON.pause}</button>
          <button class="recbig on" id="rc-stop"></button>
          <span style="width:56px"></span>
        </div>
        <p class="mut small" id="rc-hint">${this.backing ? 'Kulaklık takılı olmalı: altyapı kulaklıkta çalıyor.' : 'Seviye çubuğu sarıda kalsın; kırmızıya çıkıyorsa mikrofondan biraz uzaklaşın.'}</p></div>`;
      $('#rc-stop', r).onclick = () => this.stop();
      $('#rc-pause', r).onclick = () => { this.paused = !this.paused; A.recPause(this.paused); this.render(); };
      this.liveCv = $('#rc-live', r);
      return;
    }
    const M = [['natural', '🎙️', 'Doğal', 'Şarkı ve enstrüman için'], ['voice', '🗣️', 'Konuşma', 'Telefonun gürültü filtresiyle'], ['raw', '🎚️', 'Ham (stüdyo)', 'İşlenmemiş, en yüksek kalite']];
    r.innerHTML = `
      <h2>Temiz Kayıt</h2>
      <p class="sub">Kaydedin, tek dokunuşla temizleyin ve stüdyoda düzenleyin.</p>
      <div class="card">
        <div class="lbl">Mikrofon modu</div>
        <div class="choices c3" id="rc-m">${M.map(m => `<button class="choice ${m[0] === this.mode ? 'on' : ''}" data-v="${m[0]}"><span class="em">${m[1]}</span><b>${m[2]}</b><span>${m[3]}</span></button>`).join('')}</div>
        ${toggleRow('rc-st', 'Stereo', 'Telefonda iki mikrofon varsa', this.stereo)}
        ${toggleRow('rc-ns', 'Telefonun gürültü engelleyicisi', 'Kayıt sırasında (sonradan temizleme ayrıca yapılır)', this.sysNs)}
      </div>
      <div class="card">
        <div class="row"><div class="grow"><b>🎵 Altyapı ile kayıt (karaoke / cover)</b><div class="mut small" id="rc-bk">${this.backing ? esc(this.backing.name) : 'Kulaklıkta altyapı çalarken şarkı söyleyin'}</div></div>
          <button class="btn sm" id="rc-bpick">${this.backing ? 'Değiştir' : 'Seç'}</button>${this.backing ? '<button class="ibtn" id="rc-bx" style="width:36px;height:36px">' + ICON.x + '</button>' : ''}</div>
        ${this.backing ? slider('rc-bv', 'Kulaklıktaki altyapı seviyesi', 0.1, 1, 0.05, this.backVol, 'pct') : ''}
        ${this.backing ? '<p class="note" style="margin-bottom:0">İpucu: Altyapıyı vokalsiz istiyorsanız önce “Ses Ayır” ile müzik kanalını kaydedin.</p>' : ''}
      </div>
      <div style="text-align:center;margin:18px 0 4px"><button class="recbig" id="rc-go"></button><div class="mut small">Kayda başla</div></div>
      <h3>Kayıtlarım</h3><div class="card list" id="rc-list"></div>`;
    choiceGroup(r, '#rc-m .choice', v => { this.mode = v; this.saveOpts(); });
    $('#rc-st', r).onchange = e => { this.stereo = e.target.checked; this.saveOpts(); };
    $('#rc-ns', r).onchange = e => { this.sysNs = e.target.checked; this.saveOpts(); };
    $('#rc-bpick', r).onclick = async () => { const it = await pick('audio', false); if (it.length) { this.backing = Media.add(it[0]); this.render(); } };
    const bx = $('#rc-bx', r); if (bx) bx.onclick = () => { this.backing = null; this.render(); };
    const bv = $('#rc-bv', r); if (bv) bv.oninput = () => { this.backVol = +bv.value; };
    $('#rc-go', r).onclick = () => this.start();
    bindRanges(r);
    this.renderList();
  },
  start() {
    haptic(30);
    this.au.pause();
    A.recStart(JSON.stringify({ mode: this.mode, stereo: this.stereo, sysNs: this.sysNs, backing: this.backing ? this.backing.uri : '', backingVol: this.backVol }));
  },
  stop() {
    const r = json(A.recStop(), null);
    this.rec = false; this.paused = false;
    haptic(30);
    if (r && r.file) {
      const L = this.list();
      const d = new Date();
      const it = { file: r.file, dur: r.dur, backing: r.backing || '', backingName: this.backing ? this.backing.name : '', name: 'Kayıt ' + d.toLocaleDateString('tr-TR') + ' ' + d.toLocaleTimeString('tr-TR', { hour: '2-digit', minute: '2-digit' }) };
      L.unshift(it);
      store('recs', L.slice(0, 40));
      this.render();
      this.after(it);
    } else this.render();
  },
  onLevel(d) {
    if (!this.rec) return;
    this.sec = d.sec;
    const db = v => v > 0 ? 20 * Math.log10(v) : -90;
    const pos = v => clamp((db(v) + 60) / 60, 0, 1) * 100;
    const t = $('#rc-t', this.root); if (t) t.textContent = fmt(d.sec, true);
    const rm = $('#rc-rms', this.root); if (rm) rm.style.width = pos(d.rms * 1.4) + '%';
    this.peakHold = Math.max(d.peak, this.peakHold * 0.94);
    const pk = $('#rc-pk', this.root); if (pk) { pk.style.left = pos(this.peakHold) + '%'; pk.style.background = d.peak > 0.97 ? '#ff4d5e' : '#fff'; }
    this.lv.push(d.peak); if (this.lv.length > 160) this.lv.shift();
    const cv = this.liveCv;
    if (cv && cv.isConnected) {
      const dpr = devicePixelRatio || 1, W = cv.clientWidth * dpr, H = cv.clientHeight * dpr;
      if (cv.width !== W) { cv.width = W; cv.height = H; }
      const g = cv.getContext('2d'); g.clearRect(0, 0, W, H);
      const bw = W / 160;
      const grad = g.createLinearGradient(0, 0, W, 0); grad.addColorStop(0, '#8b5cf6'); grad.addColorStop(1, '#ff3d7f');
      g.fillStyle = grad;
      this.lv.forEach((v, i) => { const h = Math.max(2 * dpr, Math.pow(v, 0.6) * H * 0.95); g.fillRect(i * bw + (160 - this.lv.length) * bw, (H - h) / 2, Math.max(1, bw - dpr), h); });
    }
  },
  renderList() {
    const h = $('#rc-list', this.root);
    if (!h) return;
    const L = this.list();
    if (!L.length) { h.innerHTML = '<div class="empty">Henüz kayıt yok</div>'; return; }
    h.innerHTML = L.map((x, i) => `<div class="it"><button class="ic" data-p="${i}">${this.playing === x.file ? '⏸' : '▶'}</button>
      <div class="grow" data-o="${i}"><b class="ell" style="display:block">${esc(x.name)}</b><span class="mut small">${fmt(x.dur)}${x.backing ? ' · 🎵 altyapılı' : ''}</span></div>
      <button class="btn sm" data-o="${i}">Kullan</button></div>`).join('');
    $$('[data-p]', h).forEach(b => b.onclick = () => {
      const x = L[+b.dataset.p];
      if (this.playing === x.file) { this.au.pause(); this.playing = null; }
      else { this.au.src = '/ws/rec.wav?f=' + encodeURIComponent(x.file); this.au.play().catch(() => toast('Kayıt dosyası bulunamadı')); this.playing = x.file; }
      this.renderList();
    });
    $$('[data-o]', h).forEach(b => b.onclick = () => this.after(L[+b.dataset.o]));
  },
  /* kayıttan sonra: temizle / stüdyoya al / karaoke karışımı */
  after(x) {
    this.au.pause(); this.playing = null;
    const s = Sheets.open({
      title: '🎙️ ' + esc(x.name),
      body: `<div id="af-w"></div><div class="row" style="margin:10px 0"><button class="ibtn" id="af-p">${ICON.play}</button><span class="mut small">${fmt(x.dur, true)}</span></div>
        ${x.backing ? `<div class="card" style="background:var(--s2)"><b>🎵 Karaoke karışımı</b><p class="mut small" style="margin:4px 0">Sesiniz altyapıyla birleştirilir; vokal stüdyo efektiyle işlenir.</p>
          ${slider('af-bv', 'Altyapı', 0, 1.5, 0.05, 0.8, 'pct')}${slider('af-vv', 'Vokal', 0, 2, 0.05, 1, 'pct')}${slider('af-lat', 'Senkron düzeltme (gecikme)', 0, 400, 5, 120, 'ms')}
          ${toggleRow('af-vc', 'Vokali parlat', 'Stüdyo vokal zinciri', true)}<button class="btn pri block" id="af-k">Karışımı oluştur</button></div>` : ''}
        ${slider('af-s', 'Temizlik gücü', 0, 1, 0.05, 0.55, 'pct')}`,
      foot: '<button class="btn" data-raw>Olduğu gibi aç</button><button class="btn pri" data-cl>✨ Temizle ve aç</button>',
      onClose: () => au.pause()
    });
    const au = new Audio('/ws/rec.wav?f=' + encodeURIComponent(x.file));
    const w = new Wave($('#af-w', s.body), { mini: true, onSeek: t => { au.currentTime = t; } });
    w.host.style.height = '64px';
    loadPeaks('rec:' + x.file, 500).then(p => w.set(p.peaks, p.dur));
    let raf = 0;
    const tick = () => { w.setTime(au.currentTime); if (!au.paused) raf = requestAnimationFrame(tick); };
    $('#af-p', s.body).onclick = e => { if (au.paused) { au.play(); e.currentTarget.innerHTML = ICON.pause; tick(); } else { au.pause(); e.currentTarget.innerHTML = ICON.play; cancelAnimationFrame(raf); } };
    au.onended = () => { const b = $('#af-p', s.body); if (b) b.innerHTML = ICON.play; };
    const go = async (clean) => {
      s.close();
      try {
        await Jobs.run('recClean', { file: x.file, clean, strength: val(s.body, 'af-s'), name: x.name }, { title: clean ? 'Kayıt temizleniyor' : 'Açılıyor' });
        Studio.sel = null; Studio.analysis = null;
        Tabs.go('studio'); Studio.refresh();
      } catch (e) { fail(e); }
    };
    $('[data-raw]', s.foot).onclick = () => go(false);
    $('[data-cl]', s.foot).onclick = () => go(true);
    const k = $('#af-k', s.body);
    if (k) k.onclick = async () => {
      const a = { file: x.file, backing: x.backing, latencyMs: val(s.body, 'af-lat'), clean: val(s.body, 'af-vc'), backVol: val(s.body, 'af-bv'), voxVol: val(s.body, 'af-vv'), name: (x.backingName || 'Cover').replace(/\.[^.]+$/, '') + ' (cover)' };
      s.close();
      try {
        await Jobs.run('karaoke', a, { title: 'Karaoke karışımı' });
        Studio.sel = null; Studio.analysis = null;
        Tabs.go('studio'); Studio.refresh();
        toast('Karışım hazır · Dışa aktar ile kaydedin');
      } catch (e) { fail(e); }
    };
  }
};
