/* Bluetooth / telefon medyası: Android cihazda çalan medyayı (Bluetooth ses,
 * Spotify, YouTube Music vb.) gösterir ve kontrol eder. Android'in medya oturumu
 * (MediaSession) bilgisi kullanılır; bunun için "Bildirim erişimi" izni gerekir. */
(function () {
  'use strict';

  function hashColors(str) {
    let h = 0;
    for (let i = 0; i < str.length; i++) h = (h * 31 + str.charCodeAt(i)) >>> 0;
    const a = h % 360;
    return [`hsl(${a},70%,45%)`, `hsl(${(a + 70) % 360},75%,30%)`];
  }
  function fmtTime(s) {
    if (!isFinite(s) || s < 0) s = 0;
    return Math.floor(s / 60) + ':' + String(Math.floor(s % 60)).padStart(2, '0');
  }

  class BtMedia {
    constructor(root) {
      this.root = root;
      this.info = null;     // {title, artist, app, playing, position, duration, art}
      this.infoAt = 0;
      this.$ = (s) => root.querySelector(s);

      this.$('#bt-prev').addEventListener('click', () => this.control('prev'));
      this.$('#bt-play').addEventListener('click', () => this.control(this.info && this.info.playing ? 'pause' : 'play'));
      this.$('#bt-next').addEventListener('click', () => this.control('next'));
      this.$('#bt-grant').addEventListener('click', () => Native.call('mediaRequestAccess'));
      this.$('#bt-settings').addEventListener('click', () => Native.call('openBluetoothSettings'));

      Native.on('media', (data) => { this.info = data && data.title ? data : null; this.infoAt = performance.now(); this.render(); });
      Native.on('mediaAccess', () => this.render());
      this.render();
      if (Native.isAndroid) setInterval(() => this.tick(), 1000);
    }

    get available() { return Native.isAndroid; }
    get hasAccess() { return !!Native.call('mediaHasAccess'); }

    control(action) {
      Native.call('mediaControl', action);
      if (action === 'play' || action === 'pause') this.activate();
    }
    activate() { if (this.onActivate) this.onActivate(); }
    pause() { if (this.info && this.info.playing) Native.call('mediaControl', 'pause'); }
    toggle() { this.control(this.info && this.info.playing ? 'pause' : 'play'); }
    next() { this.control('next'); }
    prev() { this.control('prev'); }

    position() {
      if (!this.info) return 0;
      let p = this.info.position || 0;
      if (this.info.playing) p += (performance.now() - this.infoAt) / 1000;
      return Math.min(p, this.info.duration || p);
    }

    nowPlaying() {
      if (!this.info) return null;
      return {
        title: this.info.title, artist: this.info.artist || this.info.app || '',
        colors: hashColors(this.info.title), current: this.position(),
        duration: this.info.duration || 0, playing: !!this.info.playing,
      };
    }

    tick() {
      if (!this.info) return;
      const d = this.info.duration || 0, p = this.position();
      this.$('#bt-cur').textContent = fmtTime(p);
      this.$('#bt-dur').textContent = fmtTime(d);
      this.$('#bt-progress').style.width = d ? (p / d * 100) + '%' : '0%';
    }

    render() {
      const $ = this.$;
      const mode = !this.available ? 'web' : (!this.hasAccess ? 'access' : (this.info ? 'playing' : 'waiting'));
      this.root.dataset.mode = mode;
      const msg = {
        web: 'Bluetooth ve telefon medyası yalnızca Android uygulamasında çalışır. Tarayıcı, cihazın Bluetooth ses yayınına erişemez.',
        access: 'Telefonunuzda veya tablette çalan müziği burada göstermek için uygulamaya "Bildirim erişimi" izni verin.',
        waiting: 'Çalan medya yok. Telefonunuzu Bluetooth ile bağlayın veya bir müzik uygulamasında çalmayı başlatın.',
        playing: '',
      }[mode];
      $('#bt-msg').textContent = msg;
      $('#bt-msg').hidden = !msg;
      $('#bt-grant').hidden = mode !== 'access';
      $('#bt-settings').hidden = mode === 'web';
      $('#bt-now').hidden = mode !== 'playing';
      if (this.info) {
        $('#bt-title').textContent = this.info.title;
        $('#bt-artist').textContent = this.info.artist || '';
        $('#bt-app').textContent = this.info.app || 'Bluetooth';
        const art = $('#bt-art');
        if (this.info.art) {
          art.style.background = `center / cover url("${this.info.art}")`;
          art.textContent = '';
        } else {
          const c = hashColors(this.info.title);
          art.style.background = `linear-gradient(135deg, ${c[0]}, ${c[1]})`;
          art.textContent = this.info.title.charAt(0).toUpperCase();
        }
        $('#bt-play').innerHTML = this.info.playing ? MediaPlayer.ICONS.pause : MediaPlayer.ICONS.play;
        this.tick();
      }
    }
  }

  window.BtMedia = BtMedia;
})();
