/* Yapay zekâ (bulut) sesleri: Microsoft Azure, Google Cloud, ElevenLabs, OpenAI.
 *
 * Her servis kullanıcının kendi API anahtarıyla çalışır. Anahtar yalnızca bu cihazda (localStorage)
 * saklanır ve doğrudan ilgili servise gönderilir.
 *
 * İstekler tarayıcıda fetch ile, Android uygulamasında yerel köprü (Android.http) ile yapılır;
 * böylece WebView'in CORS kısıtlamalarına takılmaz.
 *
 * CloudEngine cihaz motoruyla aynı arayüzü sunar (speak/stop) ve ayrıca prefetch() ile
 * sıradaki cümleleri önceden hazırlar. Kelime vurgusu, sesin çalınan oranına göre tahmin edilir
 * (handlers.onFraction).
 */
(function () {
  'use strict';

  const { isAndroid, on } = window.TTS;

  // ---------- HTTP ----------
  class HttpError extends Error {
    constructor(status, message) { super(message); this.status = status; }
  }

  let httpSeq = 0;
  const pending = {};
  on('http', d => {
    const p = d && pending[d.id];
    if (!p) return;
    delete pending[d.id];
    if (d.error) p.reject(new HttpError(0, d.error));
    else p.resolve({ status: d.status, bytes: d.b64 ? b64ToBytes(d.body) : null, text: d.b64 ? null : d.body });
  });

  /** {method, url, headers, body, binary} → {status, bytes (binary ve başarılıysa), text} */
  function http(req) {
    const method = req.method || 'GET';
    const headers = req.headers || {};
    const binary = !!req.binary;
    if (isAndroid && typeof window.Android.http === 'function') {
      return new Promise((resolve, reject) => {
        const id = String(++httpSeq);
        pending[id] = { resolve, reject };
        window.Android.http(id, method, req.url, JSON.stringify(headers), req.body == null ? '' : req.body, binary);
      });
    }
    return fetch(req.url, { method, headers, body: req.body == null ? undefined : req.body })
      .catch(() => { throw new HttpError(0, 'network'); })
      .then(async r => {
        if (binary && r.ok) return { status: r.status, bytes: new Uint8Array(await r.arrayBuffer()), text: null };
        return { status: r.status, bytes: null, text: await r.text() };
      });
  }

  function b64ToBytes(b64) {
    const s = atob(b64);
    const out = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
    return out;
  }
  function bytesToB64(bytes) {
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }

  /** Servis yanıtından anlaşılır Türkçe hata mesajı */
  function explain(err, providerName) {
    if (!(err instanceof HttpError)) return (err && err.message) || 'Beklenmeyen hata';
    const st = err.status;
    if (st === 0) {
      return isAndroid
        ? 'Servise bağlanılamadı. İnternet bağlantınızı kontrol edin.'
        : 'Servise bağlanılamadı: internet yok ya da tarayıcı isteği engelledi. Android uygulamasında deneyin.';
    }
    if (st === 401 || st === 403) return `${providerName} API anahtarı geçersiz veya bu işlem için yetkisi yok.`;
    if (st === 402 || st === 429) return `${providerName} kotanız/limitiniz doldu ya da çok sık istek gönderildi.`;
    if (st === 404) return `${providerName}: ses veya bölge bulunamadı. Ayarları kontrol edin.`;
    let detail = '';
    try {
      const j = JSON.parse(err.message);
      detail = (j.error && (j.error.message || j.error)) || (j.detail && (j.detail.message || j.detail)) || '';
      if (typeof detail !== 'string') detail = JSON.stringify(detail);
    } catch (e) { detail = (err.message || '').slice(0, 160); }
    return `${providerName} hatası (${st})${detail ? ': ' + detail : ''}`;
  }

  function check(r) {
    if (r.status < 200 || r.status >= 300) throw new HttpError(r.status, r.text || '');
    return r;
  }

  // ---------- Metin biçimleme ----------
  // Dışa aktarmada duraklamalar metne bu işaretle gömülür: \u0001P<ms>\u0001
  const MARK = /\u0001P(\d+)\u0001/g;
  const xml = s => s.replace(/[<>&"']/g, c => ({ '<': '&lt;', '>': '&gt;', '&': '&amp;', '"': '&quot;', "'": '&apos;' }[c]));
  function asSsml(text) {
    return text.split(MARK).map((part, i) => (i % 2 ? `<break time="${Math.min(+part, 5000)}ms"/>` : xml(part))).join('');
  }
  function asPlain(text) { return text.replace(MARK, ' … '); }
  const pct = v => (v >= 0 ? '+' : '') + Math.round(v) + '%';
  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  const gender = g => (/^f/i.test(g || '') ? 'Kadın' : /^m/i.test(g || '') ? 'Erkek' : '');

  // ---------- Servisler ----------
  const OPENAI_VOICES = ['alloy', 'ash', 'ballad', 'coral', 'echo', 'fable', 'nova', 'onyx', 'sage', 'shimmer', 'verse'];

  const PROVIDERS = {
    azure: {
      name: 'Microsoft Azure',
      pitch: true,
      styles: true,
      region: true,
      maxChars: 2500,
      info: 'Türkçede en doğal seçeneklerden (ör. Emel, Ahmet). Azure portalında "Speech" kaynağı oluşturup anahtar ve bölgeyi (ör. westeurope) girin. Ücretsiz katmanda aylık kota vardır.',
      async voices(cfg) {
        const r = check(await http({
          url: `https://${cfg.region}.tts.speech.microsoft.com/cognitiveservices/voices/list`,
          headers: { 'Ocp-Apim-Subscription-Key': cfg.key },
        }));
        return JSON.parse(r.text).map(v => ({
          id: v.ShortName,
          name: [v.LocalName || v.DisplayName, gender(v.Gender)].filter(Boolean).join(' · '),
          lang: v.Locale,
          styles: v.StyleList || [],
        }));
      },
      async synth(cfg, text, o) {
        const lang = (o.voiceObj && o.voiceObj.lang) || 'tr-TR';
        let body = asSsml(text);
        body = `<prosody rate="${pct((o.rate - 1) * 100)}" pitch="${pct((o.pitch - 1) * 50)}">${body}</prosody>`;
        if (o.style) body = `<mstts:express-as style="${xml(o.style)}">${body}</mstts:express-as>`;
        const ssml = `<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xmlns:mstts="https://www.w3.org/2001/mstts" xml:lang="${xml(lang)}">`
          + `<voice name="${xml(o.voice)}">${body}</voice></speak>`;
        const r = check(await http({
          method: 'POST',
          url: `https://${cfg.region}.tts.speech.microsoft.com/cognitiveservices/v1`,
          headers: {
            'Ocp-Apim-Subscription-Key': cfg.key,
            'Content-Type': 'application/ssml+xml',
            'X-Microsoft-OutputFormat': 'audio-24khz-96kbitrate-mono-mp3',
          },
          body: ssml,
          binary: true,
        }));
        return r.bytes;
      },
    },

    google: {
      name: 'Google Cloud',
      pitch: true,
      maxChars: 2000,
      info: 'Google Cloud konsolunda "Text-to-Speech API"yi açıp bir API anahtarı oluşturun. Aylık ücretsiz kota vardır; WaveNet ve Neural2 sesleri daha doğaldır.',
      async voices(cfg) {
        const r = check(await http({ url: 'https://texttospeech.googleapis.com/v1/voices?key=' + encodeURIComponent(cfg.key) }));
        return (JSON.parse(r.text).voices || []).map(v => ({
          id: v.name,
          name: [v.name.replace(/^[a-z]{2,3}-[A-Z]{2}-/, ''), gender(v.ssmlGender)].filter(Boolean).join(' · '),
          lang: (v.languageCodes || [])[0] || '',
        }));
      },
      async synth(cfg, text, o) {
        const lang = (o.voiceObj && o.voiceObj.lang) || 'tr-TR';
        // Chirp sesleri SSML ve ton ayarını desteklemez
        const chirp = /chirp/i.test(o.voice);
        const audioConfig = { audioEncoding: 'MP3', speakingRate: clamp(o.rate, 0.25, 4) };
        if (!chirp) audioConfig.pitch = clamp((o.pitch - 1) * 10, -20, 20);
        const r = check(await http({
          method: 'POST',
          url: 'https://texttospeech.googleapis.com/v1/text:synthesize?key=' + encodeURIComponent(cfg.key),
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            input: chirp ? { text: asPlain(text) } : { ssml: `<speak>${asSsml(text)}</speak>` },
            voice: { languageCode: lang, name: o.voice },
            audioConfig,
          }),
        }));
        return b64ToBytes(JSON.parse(r.text).audioContent || '');
      },
    },

    elevenlabs: {
      name: 'ElevenLabs',
      pitch: false,
      maxChars: 2500,
      info: 'Çok doğal, çok dilli sesler (Türkçe dahil). elevenlabs.io hesabınızda Profil → API Keys bölümünden anahtar alın. Ücretsiz planda aylık küçük bir kota vardır.',
      async voices(cfg) {
        const r = check(await http({ url: 'https://api.elevenlabs.io/v1/voices', headers: { 'xi-api-key': cfg.key } }));
        return (JSON.parse(r.text).voices || []).map(v => {
          const l = v.labels || {};
          return {
            id: v.voice_id,
            name: [v.name, gender(l.gender), l.accent].filter(Boolean).join(' · '),
            lang: 'mul',
          };
        });
      },
      async synth(cfg, text, o) {
        const r = check(await http({
          method: 'POST',
          url: `https://api.elevenlabs.io/v1/text-to-speech/${encodeURIComponent(o.voice)}?output_format=mp3_44100_128`,
          headers: { 'xi-api-key': cfg.key, 'Content-Type': 'application/json', Accept: 'audio/mpeg' },
          body: JSON.stringify({
            text: text.replace(MARK, (m, ms) => ` <break time="${Math.min(+ms / 1000, 3).toFixed(1)}s" /> `),
            model_id: 'eleven_multilingual_v2',
            voice_settings: { stability: 0.5, similarity_boost: 0.75, speed: clamp(o.rate, 0.7, 1.2) },
          }),
          binary: true,
        }));
        return r.bytes;
      },
    },

    openai: {
      name: 'OpenAI',
      pitch: false,
      instructions: true,
      maxChars: 2500,
      info: 'platform.openai.com üzerinden API anahtarı alın (ücretli). "Konuşma tarzı" alanına ör. "sakin ve sıcak bir sesle, masal anlatır gibi" yazarak tonu yönlendirebilirsiniz.',
      async voices() {
        return OPENAI_VOICES.map(v => ({ id: v, name: v[0].toUpperCase() + v.slice(1), lang: 'mul' }));
      },
      async synth(cfg, text, o) {
        const body = {
          model: 'gpt-4o-mini-tts',
          voice: o.voice,
          input: asPlain(text),
          response_format: 'mp3',
          speed: clamp(o.rate, 0.25, 4),
        };
        if (o.instructions) body.instructions = o.instructions;
        const r = check(await http({
          method: 'POST',
          url: 'https://api.openai.com/v1/audio/speech',
          headers: { Authorization: 'Bearer ' + cfg.key, 'Content-Type': 'application/json' },
          body: JSON.stringify(body),
          binary: true,
        }));
        return r.bytes;
      },
    },
  };

  // ---------- Oynatıcı ----------
  const CloudEngine = {
    kind: 'cloud',
    available: true,
    provider: null,   // PROVIDERS anahtarı
    cfg: {},          // {key, region}
    onUsage: null,    // (sağlayıcı, karakter) → kullanım sayacı
    _tok: 0,
    _audio: null,
    _url: null,
    _raf: 0,
    _cache: new Map(),

    configure(provider, cfg) {
      if (provider !== this.provider || JSON.stringify(cfg) !== JSON.stringify(this.cfg)) this._clearCache();
      this.provider = provider;
      this.cfg = Object.assign({}, cfg);
    },

    get info() { return PROVIDERS[this.provider]; },

    /** Aynı metin/ayar için ses bir kez üretilir (tekrar dinlemek ücret/kota harcamaz). */
    synth(text, o) {
      const p = PROVIDERS[this.provider];
      if (!p) return Promise.reject(new Error('Ses servisi seçilmedi'));
      if (!this.cfg.key) return Promise.reject(new Error(`${p.name} için API anahtarı girin.`));
      if (p.region && !this.cfg.region) return Promise.reject(new Error('Azure bölgesini girin (ör. westeurope).'));
      if (!o.voice) return Promise.reject(new Error('Önce bir ses seçin.'));
      const key = JSON.stringify([this.provider, o.voice, o.rate, o.pitch, o.style || '', o.instructions || '', text]);
      let job = this._cache.get(key);
      if (!job) {
        const provider = this.provider;
        job = p.synth(this.cfg, text, o).then(bytes => {
          if (!bytes || !bytes.length) throw new Error(`${p.name} boş ses döndürdü.`);
          if (this.onUsage) this.onUsage(provider, text.replace(MARK, '').length);
          return bytes;
        });
        job.catch(() => this._cache.delete(key));
        this._cache.set(key, job);
        if (this._cache.size > 80) this._cache.delete(this._cache.keys().next().value);
      }
      return job.catch(e => { throw new Error(explain(e, p.name)); });
    },

    prefetch(text, o) { this.synth(text, o).catch(() => { /* çalınırken tekrar denenir */ }); },

    speak(text, o, h) {
      this.stop();
      const tok = this._tok;
      if (h.onLoading) h.onLoading();
      this.synth(text, o).then(bytes => {
        if (tok !== this._tok) return;
        const a = this._audio || (this._audio = new Audio());
        this._url = URL.createObjectURL(new Blob([bytes], { type: 'audio/mpeg' }));
        a.src = this._url;
        a.onended = () => { if (tok === this._tok) { this._stopLoop(); h.onEnd(); } };
        a.onerror = () => { if (tok === this._tok) h.onError('Ses çalınamadı.'); };
        const loop = () => {
          if (tok !== this._tok) return;
          if (a.duration > 0 && h.onFraction) h.onFraction(a.currentTime / a.duration);
          this._raf = requestAnimationFrame(loop);
        };
        a.play().then(() => {
          if (tok !== this._tok) return;
          h.onStart();
          loop();
        }).catch(e => {
          if (tok !== this._tok) return;
          h.onError(e && e.name === 'NotAllowedError' ? 'Tarayıcı sesi engelledi, ▶ tuşuna tekrar dokunun.' : 'Ses çalınamadı.');
        });
      }).catch(e => { if (tok === this._tok) h.onError(e.message); });
    },

    _stopLoop() { cancelAnimationFrame(this._raf); this._raf = 0; },

    stop() {
      this._tok++;
      this._stopLoop();
      if (this._audio) { this._audio.pause(); this._audio.removeAttribute('src'); this._audio.load(); }
      if (this._url) { URL.revokeObjectURL(this._url); this._url = null; }
    },

    _clearCache() { this._cache.clear(); },
  };

  window.Cloud = { PROVIDERS, engine: CloudEngine, http, HttpError, explain, bytesToB64, MARK_PAUSE: ms => `\u0001P${Math.round(ms)}\u0001` };
})();
