/* Medya oynatıcı: yerel dosya (USB) çalma, çalma listesi, karıştır/tekrarla,
 * 3 bantlı ekolayzır, ses görselleştirici. */
(function () {
  'use strict';

  const AUDIO_EXT = /\.(mp3|m4a|aac|wav|ogg|oga|flac|opus|webm)$/i;

  function hashColors(str) {
    let h = 0;
    for (let i = 0; i < str.length; i++) h = (h * 31 + str.charCodeAt(i)) >>> 0;
    const a = h % 360, b = (a + 60 + (h >> 8) % 90) % 360;
    return [`hsl(${a},70%,45%)`, `hsl(${b},75%,30%)`];
  }

  function parseName(fileName) {
    const base = fileName.replace(/\.[^.]+$/, '').replace(/_/g, ' ').replace(/^\d+[\s.\-]+/, '');
    const parts = base.split(' - ');
    if (parts.length >= 2) return { artist: parts[0].trim(), title: parts.slice(1).join(' - ').trim() };
    return { artist: '', title: base.trim() };
  }

  function fmtTime(s) {
    if (!isFinite(s) || s < 0) s = 0;
    const m = Math.floor(s / 60), ss = Math.floor(s % 60);
    return m + ':' + String(ss).padStart(2, '0');
  }

  function store(key, val) {
    try {
      if (val === undefined) return JSON.parse(localStorage.getItem('t7.' + key));
      localStorage.setItem('t7.' + key, JSON.stringify(val));
    } catch (e) { return null; }
  }

  class MediaPlayer {
    constructor(root) {
      this.root = root;
      this.audio = new Audio();
      this.audio.preload = 'metadata';
      this.tracks = [];
      this.index = -1;
      this.shuffle = !!store('shuffle');
      this.repeat = store('repeat') || 'off'; // off | all | one
      this.ctx = null;
      this.eq = { bass: 0, mid: 0, treble: 0, ...(store('eq') || {}) };
      const vol = store('volume');
      this.audio.volume = typeof vol === 'number' ? vol : 0.7;

      this.$ = (sel) => root.querySelector(sel);
      this.bindUI();
      this.renderAll();
    }

    // ---------- Web Audio (EQ + analizör) ----------
    ensureAudioGraph() {
      if (this.ctx) { if (this.ctx.state === 'suspended') this.ctx.resume(); return; }
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      const ctx = this.ctx = new AC();
      const src = ctx.createMediaElementSource(this.audio);
      const mk = (type, f, q) => { const n = ctx.createBiquadFilter(); n.type = type; n.frequency.value = f; if (q) n.Q.value = q; return n; };
      this.nodes = { bass: mk('lowshelf', 120), mid: mk('peaking', 1000, 0.9), treble: mk('highshelf', 6000) };
      this.analyser = ctx.createAnalyser();
      this.analyser.fftSize = 128;
      this.analyser.smoothingTimeConstant = 0.8;
      src.connect(this.nodes.bass).connect(this.nodes.mid).connect(this.nodes.treble)
        .connect(this.analyser).connect(ctx.destination);
      this.freq = new Uint8Array(this.analyser.frequencyBinCount);
      this.applyEq();
    }

    applyEq() {
      if (!this.nodes) return;
      for (const k of ['bass', 'mid', 'treble']) this.nodes[k].gain.value = this.eq[k];
    }

    // ---------- Çalma listesi ----------
    addFiles(fileList) {
      const files = Array.from(fileList).filter(f => f.type.startsWith('audio/') || AUDIO_EXT.test(f.name));
      files.sort((a, b) => a.name.localeCompare(b.name, 'tr', { numeric: true }));
      for (const f of files) {
        const meta = parseName(f.name);
        this.tracks.push({ ...meta, url: URL.createObjectURL(f), colors: hashColors(f.name), duration: 0 });
      }
      this.renderPlaylist();
      if (this.index === -1 && this.tracks.length) this.load(0, false);
      return files.length;
    }

    load(i, autoplay = true) {
      if (!this.tracks.length) return;
      this.index = (i + this.tracks.length) % this.tracks.length;
      const t = this.tracks[this.index];
      this.audio.src = t.url;
      this.renderTrack();
      this.renderPlaylist();
      if (autoplay) this.play();
    }

    play() {
      if (this.index === -1) { this.$('#file-input').click(); return; }
      this.ensureAudioGraph();
      this.audio.play().catch(() => {});
    }
    pause() { this.audio.pause(); }
    toggle() { this.audio.paused ? this.play() : this.pause(); }

    next(auto = false) {
      if (!this.tracks.length) return;
      if (auto && this.repeat === 'one') { this.audio.currentTime = 0; this.play(); return; }
      let n;
      if (this.shuffle && this.tracks.length > 1) {
        do { n = Math.floor(Math.random() * this.tracks.length); } while (n === this.index);
      } else n = this.index + 1;
      if (auto && !this.shuffle && n >= this.tracks.length && this.repeat === 'off') {
        this.audio.currentTime = 0; this.renderTrack(); return;
      }
      this.load(n);
    }

    prev() {
      if (!this.tracks.length) return;
      if (this.audio.currentTime > 3) { this.audio.currentTime = 0; return; }
      this.load(this.index - 1);
    }

    setVolume(v) {
      this.audio.volume = Math.max(0, Math.min(1, v));
      this.audio.muted = false;
      store('volume', this.audio.volume);
      this.renderVolume();
    }

    nowPlaying() {
      const t = this.tracks[this.index];
      if (!t) return null;
      return {
        title: t.title, artist: t.artist, colors: t.colors,
        current: this.audio.currentTime || 0,
        duration: this.audio.duration || t.duration || 0,
        playing: !this.audio.paused,
      };
    }

    // ---------- UI ----------
    bindUI() {
      const a = this.audio, $ = this.$;
      $('#btn-play').addEventListener('click', () => this.toggle());
      $('#btn-next').addEventListener('click', () => this.next());
      $('#btn-prev').addEventListener('click', () => this.prev());
      $('#btn-shuffle').addEventListener('click', () => { this.shuffle = !this.shuffle; store('shuffle', this.shuffle); this.renderModes(); });
      $('#btn-repeat').addEventListener('click', () => {
        this.repeat = { off: 'all', all: 'one', one: 'off' }[this.repeat];
        store('repeat', this.repeat); this.renderModes();
      });
      $('#btn-mute').addEventListener('click', () => { a.muted = !a.muted; this.renderVolume(); });
      $('#volume').addEventListener('input', (e) => this.setVolume(e.target.value / 100));
      $('#seek').addEventListener('input', (e) => {
        if (isFinite(a.duration)) a.currentTime = (e.target.value / 1000) * a.duration;
      });

      const input = $('#file-input');
      $('#btn-add').addEventListener('click', () => input.click());
      $('#btn-add-empty').addEventListener('click', () => input.click());
      input.addEventListener('change', () => { this.addFiles(input.files); input.value = ''; });

      // Sürükle bırak
      this.root.addEventListener('dragover', (e) => { e.preventDefault(); this.root.classList.add('drag'); });
      this.root.addEventListener('dragleave', () => this.root.classList.remove('drag'));
      this.root.addEventListener('drop', (e) => {
        e.preventDefault(); this.root.classList.remove('drag');
        if (e.dataTransfer && e.dataTransfer.files) this.addFiles(e.dataTransfer.files);
      });

      // Sekmeler
      this.root.querySelectorAll('.tab').forEach(tab => tab.addEventListener('click', () => {
        this.root.querySelectorAll('.tab').forEach(t => t.classList.toggle('active', t === tab));
        this.root.querySelectorAll('.pane').forEach(p => p.hidden = p.id !== tab.dataset.pane);
      }));

      // EQ
      this.root.querySelectorAll('.eq input').forEach(inp => {
        inp.value = this.eq[inp.dataset.band];
        inp.addEventListener('input', () => {
          this.eq[inp.dataset.band] = Number(inp.value);
          store('eq', this.eq); this.applyEq(); this.renderEq();
        });
      });
      this.root.querySelectorAll('[data-preset]').forEach(btn => btn.addEventListener('click', () => {
        const p = { flat: [0, 0, 0], bass: [8, 0, 2], vocal: [-2, 5, 2], rock: [5, -2, 5] }[btn.dataset.preset];
        [this.eq.bass, this.eq.mid, this.eq.treble] = p;
        store('eq', this.eq); this.applyEq(); this.renderEq();
      }));

      a.addEventListener('play', () => this.renderPlayState());
      a.addEventListener('pause', () => this.renderPlayState());
      a.addEventListener('ended', () => this.next(true));
      a.addEventListener('loadedmetadata', () => {
        const t = this.tracks[this.index];
        if (t) t.duration = a.duration;
        this.renderPlaylist();
      });
      a.addEventListener('timeupdate', () => this.renderProgress());

      // Direksiyon / klavye medya tuşları
      if ('mediaSession' in navigator) {
        const ms = navigator.mediaSession;
        ms.setActionHandler('play', () => this.play());
        ms.setActionHandler('pause', () => this.pause());
        ms.setActionHandler('nexttrack', () => this.next());
        ms.setActionHandler('previoustrack', () => this.prev());
      }
    }

    renderAll() {
      this.renderTrack(); this.renderPlaylist(); this.renderModes();
      this.renderVolume(); this.renderEq(); this.renderPlayState();
    }

    renderTrack() {
      const t = this.tracks[this.index], $ = this.$;
      const empty = !t;
      $('#np-empty').hidden = !empty;
      $('#np-info').hidden = empty;
      if (empty) return;
      $('#np-title').textContent = t.title;
      $('#np-artist').textContent = t.artist || 'Bilinmeyen sanatçı';
      const art = $('#np-art');
      art.style.background = `linear-gradient(135deg, ${t.colors[0]}, ${t.colors[1]})`;
      art.textContent = t.title.charAt(0).toUpperCase();
      $('#np-index').textContent = `${this.index + 1} / ${this.tracks.length}`;
      if ('mediaSession' in navigator && window.MediaMetadata) {
        navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist, album: 'USB' });
      }
      this.renderProgress();
    }

    renderProgress() {
      const a = this.audio, $ = this.$;
      const d = isFinite(a.duration) ? a.duration : 0;
      $('#time-cur').textContent = fmtTime(a.currentTime);
      $('#time-dur').textContent = fmtTime(d);
      if (document.activeElement !== $('#seek')) $('#seek').value = d ? (a.currentTime / d) * 1000 : 0;
    }

    renderPlayState() {
      const playing = !this.audio.paused;
      this.$('#btn-play').innerHTML = playing ? ICONS.pause : ICONS.play;
      this.$('#btn-play').setAttribute('aria-label', playing ? 'Duraklat' : 'Oynat');
      this.root.classList.toggle('playing', playing);
    }

    renderModes() {
      this.$('#btn-shuffle').classList.toggle('on', this.shuffle);
      const r = this.$('#btn-repeat');
      r.classList.toggle('on', this.repeat !== 'off');
      r.innerHTML = this.repeat === 'one' ? ICONS.repeatOne : ICONS.repeat;
      r.title = { off: 'Tekrar kapalı', all: 'Tümünü tekrarla', one: 'Bu parçayı tekrarla' }[this.repeat];
    }

    renderVolume() {
      const a = this.audio;
      this.$('#volume').value = Math.round(a.volume * 100);
      this.$('#vol-val').textContent = a.muted ? 'Sessiz' : Math.round(a.volume * 100);
      this.$('#btn-mute').innerHTML = a.muted || a.volume === 0 ? ICONS.mute : ICONS.vol;
    }

    renderEq() {
      this.root.querySelectorAll('.eq input').forEach(inp => {
        inp.value = this.eq[inp.dataset.band];
        const v = this.eq[inp.dataset.band];
        inp.parentElement.querySelector('output').textContent = (v > 0 ? '+' : '') + v + ' dB';
      });
    }

    renderPlaylist() {
      const ul = this.$('#playlist');
      ul.innerHTML = '';
      this.$('#pl-empty').hidden = this.tracks.length > 0;
      this.tracks.forEach((t, i) => {
        const li = document.createElement('li');
        li.className = i === this.index ? 'current' : '';
        const num = document.createElement('span'); num.className = 'num'; num.textContent = i === this.index ? '♪' : String(i + 1);
        const meta = document.createElement('span'); meta.className = 'meta';
        const ti = document.createElement('b'); ti.textContent = t.title;
        const ar = document.createElement('small'); ar.textContent = t.artist || '—';
        meta.append(ti, ar);
        const dur = document.createElement('span'); dur.className = 'dur'; dur.textContent = t.duration ? fmtTime(t.duration) : '';
        li.append(num, meta, dur);
        li.addEventListener('click', () => this.load(i));
        ul.appendChild(li);
      });
    }

    // ---------- Görselleştirici ----------
    drawVisualizer(canvas) {
      const c = canvas.getContext('2d');
      const w = canvas.width = canvas.clientWidth;
      const h = canvas.height = canvas.clientHeight;
      c.clearRect(0, 0, w, h);
      const bars = 48, gap = 4;
      const bw = (w - gap * (bars - 1)) / bars;
      const playing = !this.audio.paused;
      if (this.analyser && playing) this.analyser.getByteFrequencyData(this.freq);
      const t = performance.now() / 1000;
      const accent = (window.Themes && Themes.current) ? Themes.current.color : '#35b8ff';
      for (let i = 0; i < bars; i++) {
        let v;
        if (this.analyser && playing) v = this.freq[Math.floor(i * this.freq.length / bars)] / 255;
        else v = 0.04 + 0.03 * Math.sin(t * 1.5 + i * 0.4);
        const bh = Math.max(3, v * h);
        const g = c.createLinearGradient(0, h, 0, h - bh);
        g.addColorStop(0, accent + '26');
        g.addColorStop(1, accent + 'b3');
        c.fillStyle = g;
        c.fillRect(i * (bw + gap), h - bh, bw, bh);
      }
    }
  }

  const svg = (d) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${d}"/></svg>`;
  const ICONS = {
    play: svg('M8 5v14l11-7z'),
    pause: svg('M6 5h4v14H6zm8 0h4v14h-4z'),
    repeat: svg('M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2z'),
    repeatOne: svg('M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2zm-4-2V9h-1l-2 1v1h1.5v4z'),
    vol: svg('M3 9v6h4l5 5V4L7 9zm13.5 3A4.5 4.5 0 0 0 14 8v8a4.5 4.5 0 0 0 2.5-4zM14 3.2v2.1a7 7 0 0 1 0 13.4v2.1a9 9 0 0 0 0-17.6z'),
    mute: svg('M16.5 12A4.5 4.5 0 0 0 14 8v2.2l2.5 2.5zM19 12a7 7 0 0 1-.6 2.8l1.5 1.5A9 9 0 0 0 14 3.2v2.1A7 7 0 0 1 19 12zM4.3 3 3 4.3 7.7 9H3v6h4l5 5v-6.7l4.3 4.3a7 7 0 0 1-2.3 1.2v2.1a9 9 0 0 0 3.7-1.8l2 2 1.3-1.3zM12 4 9.9 6.1 12 8.2z'),
  };

  MediaPlayer.ICONS = ICONS;
  window.MediaPlayer = MediaPlayer;
})();
