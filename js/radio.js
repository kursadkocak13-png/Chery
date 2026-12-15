/* İnternet radyosu: favori istasyonlar + radio-browser.info üzerinden istasyon arama.
 * Not: Gerçek FM yayını aracın kendi tuner donanımını gerektirir; burada aynı
 * istasyonların internet yayınları çalınır. */
(function () {
  'use strict';

  const API_HOSTS = ['de1.api.radio-browser.info', 'de2.api.radio-browser.info', 'fi1.api.radio-browser.info'];

  function store(key, val) {
    try {
      if (val === undefined) return JSON.parse(localStorage.getItem('t7.' + key));
      localStorage.setItem('t7.' + key, JSON.stringify(val));
    } catch (e) { return null; }
  }

  function hashColors(str) {
    let h = 0;
    for (let i = 0; i < str.length; i++) h = (h * 31 + str.charCodeAt(i)) >>> 0;
    const a = h % 360;
    return [`hsl(${a},70%,45%)`, `hsl(${(a + 70) % 360},75%,30%)`];
  }

  async function apiGet(path) {
    let lastErr;
    for (const host of API_HOSTS) {
      try {
        const ctrl = new AbortController();
        const timer = setTimeout(() => ctrl.abort(), 8000);
        const res = await fetch(`https://${host}${path}`, { signal: ctrl.signal });
        clearTimeout(timer);
        if (!res.ok) throw new Error('HTTP ' + res.status);
        return await res.json();
      } catch (e) { lastErr = e; }
    }
    throw lastErr || new Error('Bağlantı yok');
  }

  class Radio {
    constructor(root) {
      this.root = root;
      this.audio = new Audio();
      this.audio.preload = 'none';
      this.station = null;
      this.favorites = store('radioFav') || [];
      this.results = [];
      this.state = 'idle'; // idle | loading | playing | error
      const vol = store('volume');
      this.audio.volume = typeof vol === 'number' ? vol : 0.7;
      this.$ = (s) => root.querySelector(s);
      this.bind();
      this.renderFav();
      this.renderStation();
    }

    bind() {
      const a = this.audio;
      this.$('#radio-play').addEventListener('click', () => this.toggle());
      this.$('#radio-prev').addEventListener('click', () => this.step(-1));
      this.$('#radio-next').addEventListener('click', () => this.step(1));
      this.$('#radio-fav').addEventListener('click', () => this.toggleFav());
      this.$('#radio-search-form').addEventListener('submit', (e) => {
        e.preventDefault();
        this.search(this.$('#radio-q').value.trim());
      });
      this.$('#radio-volume').addEventListener('input', (e) => {
        a.volume = e.target.value / 100; store('volume', a.volume);
      });
      a.addEventListener('playing', () => this.setState('playing'));
      a.addEventListener('waiting', () => this.setState('loading'));
      a.addEventListener('pause', () => this.setState('idle'));
      a.addEventListener('error', () => { if (this.station) this.setState('error'); });
    }

    setState(s) { this.state = s; this.renderStation(); }

    play(station) {
      if (station) {
        this.station = station;
        this.audio.src = station.url;
        if (this.onActivate) this.onActivate();
        // radio-browser tıklama sayacı (popülerlik için, isteğe bağlı)
        if (station.uuid) apiGet('/json/url/' + station.uuid).catch(() => {});
      }
      if (!this.station) {
        const first = this.favorites[0] || this.results[0];
        if (first) return this.play(first);
        this.search('');
        return;
      }
      this.setState('loading');
      this.audio.play().catch(() => this.setState('error'));
      this.renderLists();
    }
    pause() { this.audio.pause(); }
    toggle() { this.audio.paused ? this.play() : this.pause(); }

    step(dir) {
      const list = this.favorites.length ? this.favorites : this.results;
      if (!list.length) return;
      const i = this.station ? list.findIndex(s => s.url === this.station.url) : -1;
      this.play(list[(i + dir + list.length) % list.length]);
    }

    isFav(st) { return !!st && this.favorites.some(f => f.url === st.url); }
    toggleFav(st = this.station) {
      if (!st) return;
      if (this.isFav(st)) this.favorites = this.favorites.filter(f => f.url !== st.url);
      else this.favorites.push(st);
      store('radioFav', this.favorites);
      this.renderFav(); this.renderStation();
    }

    async search(q) {
      const list = this.$('#radio-results');
      const status = this.$('#radio-status');
      status.textContent = 'Aranıyor…';
      list.innerHTML = '';
      const params = new URLSearchParams({
        countrycode: 'TR', order: 'clickcount', reverse: 'true', limit: '60', hidebroken: 'true',
      });
      if (q) { params.set('name', q); params.delete('countrycode'); }
      try {
        const data = await apiGet('/json/stations/search?' + params);
        // HLS (.m3u8) yayınları Android'de çalışır; bazı masaüstü tarayıcılar desteklemez
        const hlsOk = this.audio.canPlayType('application/vnd.apple.mpegurl') !== '';
        this.results = data
          .filter(s => s.url_resolved)
          .map(s => {
            const hls = s.hls === 1 || /\.m3u8(\?|$)/i.test(s.url_resolved);
            const codec = s.codec && s.codec !== 'UNKNOWN' ? s.codec : '';
            return {
              uuid: s.stationuuid, name: s.name.trim(), url: s.url_resolved, hls,
              info: [s.state || s.country, hls ? 'HLS' : codec, s.bitrate ? s.bitrate + ' kbps' : ''].filter(Boolean).join(' · '),
              tags: (s.tags || '').split(',').slice(0, 2).join(', '),
            };
          })
          .sort((a, b) => hlsOk ? 0 : (a.hls - b.hls));
        status.textContent = this.results.length ? `${this.results.length} istasyon` : 'Sonuç bulunamadı';
      } catch (e) {
        this.results = [];
        status.textContent = 'İstasyon listesi alınamadı. İnternet bağlantınızı kontrol edin.';
      }
      this.renderLists();
    }

    nowPlaying() {
      if (!this.station) return null;
      return {
        title: this.station.name,
        artist: { loading: 'Bağlanıyor…', error: 'Yayın açılamadı', playing: 'Canlı yayın', idle: 'Radyo' }[this.state],
        colors: hashColors(this.station.name),
        current: 0, duration: 0, live: true,
        playing: this.state === 'playing',
      };
    }

    // ---------- Görünüm ----------
    renderStation() {
      const st = this.station, $ = this.$;
      $('#radio-name').textContent = st ? st.name : 'İstasyon seçin';
      $('#radio-info').textContent = st ? (st.info || '') : 'Favorilerden veya aramadan bir istasyon seçin';
      const art = $('#radio-art');
      if (st) {
        const c = hashColors(st.name);
        art.style.background = `linear-gradient(135deg, ${c[0]}, ${c[1]})`;
        art.textContent = st.name.charAt(0).toUpperCase();
      }
      const badge = $('#radio-state');
      badge.textContent = { idle: '', loading: 'Bağlanıyor…', playing: '● CANLI', error: 'Yayın açılamadı' }[this.state];
      badge.className = 'live-badge ' + this.state;
      const playing = this.state === 'playing' || this.state === 'loading';
      $('#radio-play').innerHTML = playing ? MediaPlayer.ICONS.pause : MediaPlayer.ICONS.play;
      const fav = $('#radio-fav');
      fav.classList.toggle('on', this.isFav(st));
      fav.textContent = this.isFav(st) ? '★' : '☆';
      $('#radio-volume').value = Math.round(this.audio.volume * 100);
    }

    renderFav() { this.renderLists(); }

    renderLists() {
      const mk = (ul, list, emptyText) => {
        ul.innerHTML = '';
        if (!list.length && emptyText) {
          const li = document.createElement('li'); li.className = 'empty'; li.textContent = emptyText; ul.appendChild(li);
          return;
        }
        list.forEach(st => {
          const li = document.createElement('li');
          if (this.station && st.url === this.station.url) li.className = 'current';
          const meta = document.createElement('span'); meta.className = 'meta';
          const b = document.createElement('b'); b.textContent = st.name;
          const sm = document.createElement('small'); sm.textContent = [st.info, st.tags].filter(Boolean).join(' · ');
          meta.append(b, sm);
          const star = document.createElement('button');
          star.className = 'star' + (this.isFav(st) ? ' on' : '');
          star.textContent = this.isFav(st) ? '★' : '☆';
          star.setAttribute('aria-label', 'Favori');
          star.addEventListener('click', (e) => { e.stopPropagation(); this.toggleFav(st); });
          li.append(meta, star);
          li.addEventListener('click', () => this.play(st));
          ul.appendChild(li);
        });
      };
      mk(this.$('#radio-favs'), this.favorites, 'Henüz favori yok. ☆ ile ekleyin.');
      mk(this.$('#radio-results'), this.results, '');
    }
  }

  window.Radio = Radio;
})();
