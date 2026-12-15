/* OBD-II bağlantısı (ELM327 adaptörü).
 *
 * İki bağlantı yolu var:
 *  - Android uygulaması: klasik Bluetooth (SPP) ELM327 adaptörleri. Köprü: window.Android.obd*
 *  - Tarayıcı (Chrome/Edge): Web Bluetooth ile BLE ELM327 adaptörleri (Vgate iCar Pro BLE, vb.)
 *
 * Okunan standart PID'ler: hız (0D), devir (0C), soğutma suyu (05), yakıt seviyesi (2F),
 * dış sıcaklık (46), hava akışı/MAF (10 → anlık tüketim). Vites konumu (P/R/N/D),
 * sinyal ve far bilgisi standart OBD-II'de yoktur; bunlar manuel kalır.
 */
(function () {
  'use strict';

  // Yaygın BLE ELM327 servisleri
  const BLE_SERVICES = [
    0xfff0, 0xffe0, 0x18f0,
    'e7810a71-73ae-499d-8c15-faa9aef0c3f2',
  ];

  const INIT = ['ATZ', 'ATE0', 'ATL0', 'ATS0', 'ATH0', 'ATAT1', 'ATSP0'];

  const PIDS = {
    '0D': { key: 'speed', bytes: 1, f: (a) => a },
    '0C': { key: 'rpm', bytes: 2, f: (a, b) => (a * 256 + b) / 4 },
    '05': { key: 'coolant', bytes: 1, f: (a) => a - 40 },
    '2F': { key: 'fuel', bytes: 1, f: (a) => a / 255 },
    '46': { key: 'ambient', bytes: 1, f: (a) => a - 40 },
    '10': { key: 'maf', bytes: 2, f: (a, b) => (a * 256 + b) / 100 },
  };
  const FAST = ['0D', '0C'];
  const SLOW = ['05', '2F', '46', '10'];

  /** ELM327 cevabını çözer. Örn. "410D3C" veya "41 0C 1A F8". Bulunamazsa null. */
  function parseResponse(pid, text) {
    const def = PIDS[pid];
    const lines = String(text).toUpperCase().split(/[\r\n]+/).map(l => l.replace(/[^0-9A-F]/g, ''));
    for (const l of lines) {
      const i = l.indexOf('41' + pid);
      if (i === -1) continue;
      const hex = l.slice(i + 4, i + 4 + def.bytes * 2);
      if (hex.length < def.bytes * 2) continue;
      const bytes = hex.match(/../g).map(h => parseInt(h, 16));
      return def.f(...bytes);
    }
    return null;
  }

  /** Komut kuyruğu: her komutun cevabı ELM'in '>' istemine kadar okunur. */
  class Elm327 {
    constructor(transport) {
      this.t = transport;
      this.buf = '';
      this.pending = null;
      this.unsupported = new Set();
      transport.onData = (chunk) => this._onData(chunk);
    }

    _onData(chunk) {
      this.buf += chunk;
      const idx = this.buf.indexOf('>');
      if (idx !== -1 && this.pending) {
        const resp = this.buf.slice(0, idx);
        this.buf = this.buf.slice(idx + 1);
        const p = this.pending; this.pending = null;
        clearTimeout(p.timer);
        p.resolve(resp.trim());
      }
    }

    send(cmd, timeout = 3000) {
      return new Promise((resolve, reject) => {
        if (this.pending) return reject(new Error('meşgul'));
        this.buf = '';
        this.pending = {
          resolve,
          timer: setTimeout(() => { this.pending = null; reject(new Error('zaman aşımı: ' + cmd)); }, timeout),
        };
        this.t.write(cmd + '\r');
      });
    }

    async init() {
      for (const c of INIT) {
        await this.send(c, c === 'ATZ' ? 5000 : 3000).catch(() => {});
      }
      // İlk sorgu protokol aramasını tetikler, uzun sürebilir
      const r = await this.send('0100', 12000);
      if (/UNABLE|ERROR|NO DATA/i.test(r)) throw new Error('Araç ECU cevap vermedi (kontak açık mı?)');
      return r;
    }

    async read(pid) {
      if (this.unsupported.has(pid)) return null;
      const r = await this.send('01' + pid);
      const v = parseResponse(pid, r);
      if (v === null && /NO DATA|\?/.test(r)) this.unsupported.add(pid);
      return v;
    }
  }

  // ---------- Taşıma katmanları ----------
  class WebBluetoothTransport {
    static get supported() { return !!(navigator.bluetooth && navigator.bluetooth.requestDevice); }

    async connect() {
      const device = await navigator.bluetooth.requestDevice({
        acceptAllDevices: true, optionalServices: BLE_SERVICES,
      });
      this.device = device;
      device.addEventListener('gattserverdisconnected', () => this.onClose && this.onClose());
      const server = await device.gatt.connect();
      let notify, write;
      for (const uuid of BLE_SERVICES) {
        let svc;
        try { svc = await server.getPrimaryService(uuid); } catch (e) { continue; }
        for (const ch of await svc.getCharacteristics()) {
          if (!notify && (ch.properties.notify || ch.properties.indicate)) notify = ch;
          if (!write && (ch.properties.write || ch.properties.writeWithoutResponse)) write = ch;
        }
        if (notify && write) break;
      }
      if (!notify || !write) throw new Error('Bu cihazda ELM327 servisi bulunamadı');
      this.write_ = write;
      const dec = new TextDecoder();
      notify.addEventListener('characteristicvaluechanged', (e) => this.onData && this.onData(dec.decode(e.target.value)));
      await notify.startNotifications();
      return device.name || 'BLE OBD';
    }

    write(text) {
      const data = new TextEncoder().encode(text);
      const w = this.write_;
      (w.properties.writeWithoutResponse ? w.writeValueWithoutResponse(data) : w.writeValue(data)).catch(() => {});
    }

    close() { try { this.device && this.device.gatt.disconnect(); } catch (e) { /* yok say */ } }
  }

  class AndroidTransport {
    constructor(address) {
      this.address = address;
      Native.on('obdData', (text) => !this.closed && this.onData && this.onData(text));
      Native.on('obdState', (s) => {
        if (this.closed) return;
        if (s.state === 'closed' && this.onClose) this.onClose();
        if (this._wait) {
          if (s.state === 'connected') this._wait.resolve(s.name);
          if (s.state === 'error') this._wait.reject(new Error(s.message || 'Bağlantı hatası'));
          if (s.state !== 'connecting') this._wait = null;
        }
      });
    }
    connect() {
      return new Promise((resolve, reject) => {
        this._wait = { resolve, reject };
        Native.call('obdConnect', this.address);
      });
    }
    write(text) { Native.call('obdWrite', text); }
    close() { this.closed = true; Native.call('obdDisconnect'); }
  }

  // ---------- Yönetici ----------
  class ObdManager {
    constructor(vehicle) {
      this.v = vehicle;
      this.status = 'disconnected'; // disconnected | connecting | connected | error
      this.message = '';
      this.data = {};
      this.onChange = null;
      this._run = 0;
    }

    get canConnect() { return Native.isAndroid || WebBluetoothTransport.supported; }

    pairedDevices() { return Native.callJson('obdListDevices') || []; }

    _set(status, message = '') {
      this.status = status; this.message = message;
      if (this.onChange) this.onChange(this);
    }

    async connect(address) {
      this.disconnect();
      const transport = Native.isAndroid ? new AndroidTransport(address) : new WebBluetoothTransport();
      this.transport = transport;
      const run = ++this._run;
      this._set('connecting', 'Adaptöre bağlanılıyor…');
      try {
        const name = await transport.connect();
        transport.onClose = () => { if (run === this._run) this._stop('Bağlantı kesildi'); };
        this.elm = new Elm327(transport);
        this._set('connecting', name + ': araç ile iletişim kuruluyor…');
        await this.elm.init();
        if (run !== this._run) return;
        this.deviceName = name;
        this.v.external = true;
        this._set('connected', name);
        this._loop(run);
      } catch (e) {
        if (run === this._run) { transport.close(); this.v.external = false; this._set('error', e.message || String(e)); }
      }
    }

    async _loop(run) {
      let n = 0;
      while (run === this._run) {
        const pids = FAST.concat(n % 8 === 0 ? SLOW : []);
        for (const pid of pids) {
          if (run !== this._run) return;
          try {
            const val = await this.elm.read(pid);
            if (val !== null) { this.data[PIDS[pid].key] = val; this.v.applyObd(PIDS[pid].key, val); }
          } catch (e) { /* tek okuma hatası: devam */ }
        }
        n++;
        if (this.onChange && n % 4 === 0) this.onChange(this);
      }
    }

    _stop(msg) {
      this._run++;
      this.v.external = false;
      this._set('disconnected', msg || '');
    }

    disconnect() {
      if (this.transport) { try { this.transport.close(); } catch (e) { /* yok say */ } this.transport = null; }
      if (this.status !== 'disconnected') this._stop('');
    }
  }

  ObdManager.parseResponse = parseResponse;
  ObdManager.Elm327 = Elm327;
  window.ObdManager = ObdManager;
})();
