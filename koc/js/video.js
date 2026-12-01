/* İçerik Koçu – videonun cihazda teknik incelemesi (yapay zekâya gerek yok) ve kare yakalama */
(function () {
  'use strict';
  const K = (window.K = window.K || {});

  // Platform gereksinimleri (genel kabul görmüş değerler; platformlar zaman zaman değiştirir)
  K.FORMATS = {
    reels: { name: 'Instagram Reels', ratio: 9 / 16, maxSec: 180, minH: 1080, vertical: true },
    shorts: { name: 'YouTube Shorts', ratio: 9 / 16, maxSec: 180, minH: 1080, vertical: true },
    youtube: { name: 'YouTube video (yatay)', ratio: 16 / 9, maxSec: Infinity, minH: 1080, vertical: false },
  };

  function once(el, ev) { return new Promise((res, rej) => { el.addEventListener(ev, res, { once: true }); el.addEventListener('error', () => rej(new Error('Video açılamadı (biçim desteklenmiyor olabilir).')), { once: true }); }); }

  /** src: video URL (blob: ya da https://app.local/media/...) */
  K.loadVideo = async function (src) {
    const v = document.createElement('video');
    v.muted = true; v.playsInline = true; v.preload = 'auto'; v.crossOrigin = 'anonymous';
    v.src = src;
    await once(v, 'loadedmetadata');
    if (!v.videoWidth) await once(v, 'loadeddata');
    return v;
  };

  async function seek(v, t) {
    t = Math.max(0, Math.min(v.duration - 0.05, t));
    if (Math.abs(v.currentTime - t) < 0.01 && v.readyState >= 2) return;
    const p = once(v, 'seeked');
    v.currentTime = t;
    await p;
  }

  /** Belirli zamanlarda kareler: [{t, label, b64, url}] — yapay zekâ için küçültülmüş JPEG */
  K.grabFrames = async function (v, times, maxLong = 960) {
    const out = [];
    const k = Math.min(1, maxLong / Math.max(v.videoWidth, v.videoHeight));
    const w = Math.round(v.videoWidth * k), h = Math.round(v.videoHeight * k);
    const c = document.createElement('canvas');
    c.width = w; c.height = h;
    const x = c.getContext('2d');
    for (const { t, label } of times) {
      await seek(v, t);
      x.drawImage(v, 0, 0, w, h);
      const url = c.toDataURL('image/jpeg', 0.72);
      out.push({ t, label, url, b64: url.split(',')[1], bright: brightness(x, w, h) });
    }
    return out;
  };
  function brightness(x, w, h) {
    const d = x.getImageData(0, 0, w, h).data;
    let s = 0, n = 0;
    for (let i = 0; i < d.length; i += 4 * 37) { s += 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2]; n++; }
    return s / n / 255;
  }

  /** Ses: tepe ve ortalama seviye (dBFS), başta sessizlik, patlama oranı */
  K.analyzeAudio = async function (src, size) {
    if (size > 200 * 1024 * 1024) return { skipped: 'Dosya büyük olduğu için ses analizi atlandı.' };
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return { skipped: 'Bu cihaz ses analizini desteklemiyor.' };
    let buf;
    try {
      const ab = await (await fetch(src)).arrayBuffer();
      const ctx = new AC();
      buf = await ctx.decodeAudioData(ab);
      ctx.close && ctx.close();
    } catch (e) {
      return { none: true };
    }
    const ch = buf.getChannelData(0);
    const sr = buf.sampleRate;
    let peak = 0, sum = 0, clip = 0;
    const step = Math.max(1, Math.floor(ch.length / 2e6));
    let n = 0;
    for (let i = 0; i < ch.length; i += step) {
      const a = Math.abs(ch[i]);
      if (a > peak) peak = a;
      if (a > 0.985) clip++;
      sum += a * a; n++;
    }
    const rms = Math.sqrt(sum / n);
    // başta ilk yüksek sesin geldiği an
    let lead = 0;
    const win = Math.floor(sr * 0.05);
    for (let i = 0; i + win < ch.length; i += win) {
      let s = 0;
      for (let k = i; k < i + win; k += 4) s += ch[k] * ch[k];
      if (Math.sqrt(s / (win / 4)) > 0.03) { lead = i / sr; break; }
      lead = (i + win) / sr;
    }
    const db = v => (v > 0 ? 20 * Math.log10(v) : -Infinity);
    return { peakDb: db(peak), rmsDb: db(rms), clipPct: clip / n * 100, leadSilence: lead };
  };

  /** Tam teknik inceleme → {checks:[{ok, level, text}], summary, frames, thumbs} */
  K.inspect = async function (src, file, fmtKey, onStep) {
    const f = K.FORMATS[fmtKey];
    onStep && onStep('Video açılıyor…');
    const v = await K.loadVideo(src);
    const W = v.videoWidth, H = v.videoHeight, D = v.duration;
    if (!isFinite(D) || !W) throw new Error('Video bilgileri okunamadı.');
    onStep && onStep('Kareler alınıyor…');
    const times = [
      { t: 0.1, label: 'açılış (0. sn)' }, { t: 1, label: '1. saniye' }, { t: Math.min(3, D * 0.2), label: '3. saniye' },
      { t: D * 0.35, label: '%35' }, { t: D * 0.6, label: '%60' }, { t: D * 0.85, label: '%85' }, { t: Math.max(0, D - 0.3), label: 'son' },
    ].filter((x, i, a) => i === 0 || x.t > a[i - 1].t + 0.2);
    const frames = await K.grabFrames(v, times);
    onStep && onStep('Ses inceleniyor…');
    const audio = await K.analyzeAudio(src, file ? file.size : 0);
    v.removeAttribute('src'); v.load();

    const checks = [];
    const add = (level, text) => checks.push({ level, text }); // level: ok | warn | bad
    const ratio = W / H;
    const vertical = H > W;
    const sec = Math.round(D);
    const fmtT = s => (s >= 60 ? Math.floor(s / 60) + ' dk ' + (Math.round(s % 60) ? Math.round(s % 60) + ' sn' : '') : s + ' sn');
    // en-boy
    if (f.vertical) {
      if (Math.abs(ratio - 9 / 16) < 0.03) add('ok', `Dikey 9:16 (${W}×${H}) – ${f.name} için ideal.`);
      else if (vertical) add('warn', `Dikey ama 9:16 değil (${W}×${H}). Kenarlarda boşluk ya da kırpma olabilir.`);
      else add('bad', `Video yatay (${W}×${H}). ${f.name} dikey (9:16) ister; yatay video küçük görünür ve daha az izlenir.`);
    } else {
      if (Math.abs(ratio - 16 / 9) < 0.03) add('ok', `Yatay 16:9 (${W}×${H}) – YouTube için ideal.`);
      else if (vertical) add('warn', `Video dikey. 3 dakikadan kısaysa YouTube onu Shorts olarak gösterebilir; uzun video için yatay çekin.`);
      else add('warn', `En-boy oranı 16:9 değil (${W}×${H}); oynatıcıda siyah kenar oluşur.`);
    }
    // çözünürlük
    const short = Math.min(W, H);
    if (short >= 1080) add('ok', `Çözünürlük yeterli (${short}p).`);
    else if (short >= 720) add('warn', `Çözünürlük ${short}p. 1080p ile yüklemek daha net görünür.`);
    else add('bad', `Çözünürlük düşük (${short}p). Video bulanık görünecek.`);
    // süre
    if (D > f.maxSec) add('bad', `Süre ${fmtT(sec)}: ${f.name} için uzun (en fazla ${fmtT(f.maxSec)}).`);
    else if (f.vertical && D > 60) add('warn', `Süre ${fmtT(sec)}. Kısa videolarda tamamlanma oranı önemli; 15-45 sn genelde daha iyi tutar.`);
    else if (f.vertical && D < 5) add('warn', `Süre çok kısa (${sec} sn). Mesaj anlaşılmayabilir.`);
    else add('ok', `Süre ${fmtT(sec)}.`);
    // dosya boyutu
    if (file && file.size) {
      const mb = file.size / 1048576;
      const mbps = (file.size * 8) / D / 1e6;
      if (mbps < 2 && short >= 1080) add('warn', `Bit hızı düşük (~${mbps.toFixed(1)} Mbit/sn, ${mb.toFixed(0)} MB): sıkıştırma kaybı olabilir.`);
      else add('ok', `Dosya ${mb.toFixed(1)} MB, ~${mbps.toFixed(1)} Mbit/sn.`);
    }
    // parlaklık
    const dark = frames.filter(x => x.bright < 0.16).length;
    if (dark >= Math.ceil(frames.length / 2)) add('warn', 'Videonun büyük kısmı karanlık. Daha iyi ışık izlenmeyi artırır.');
    if (frames[0] && frames[0].bright < 0.06) add('bad', 'Video siyah ekranla başlıyor. İlk kare boş olmamalı – kaydırıp geçerler.');
    // ses
    if (audio.skipped) add('warn', audio.skipped);
    else if (audio.none) add('warn', 'Videoda ses bulunamadı ya da çözümlenemedi. Sessiz video ise altyazı veya müzik ekleyin.');
    else {
      if (audio.rmsDb < -32) add('bad', `Ses çok kısık (ortalama ${audio.rmsDb.toFixed(0)} dBFS). Sesi yükseltin.`);
      else if (audio.rmsDb < -24) add('warn', `Ses biraz kısık (ortalama ${audio.rmsDb.toFixed(0)} dBFS).`);
      else add('ok', `Ses seviyesi iyi (ortalama ${audio.rmsDb.toFixed(0)} dBFS).`);
      if (audio.clipPct > 0.1) add('warn', `Ses yer yer patlıyor (örneklerin %${audio.clipPct.toFixed(1)}'i tavanda).`);
      if (audio.leadSilence > 1.2) add('bad', `İlk ${audio.leadSilence.toFixed(1)} saniye sessiz. Kancayı ilk saniyede başlatın.`);
    }
    const summary = [
      `Çözünürlük: ${W}×${H} (${vertical ? 'dikey' : 'yatay'}), süre: ${D.toFixed(1)} sn`,
      file && file.size ? `Dosya: ${(file.size / 1048576).toFixed(1)} MB` : '',
      audio.rmsDb != null ? `Ses: ortalama ${audio.rmsDb.toFixed(1)} dBFS, tepe ${audio.peakDb.toFixed(1)} dBFS, ilk ${audio.leadSilence.toFixed(1)} sn sessiz` : 'Ses: ölçülemedi',
      `Kare parlaklıkları: ${frames.map(x => Math.round(x.bright * 100)).join(', ')} (0-100)`,
      'Otomatik kontroller: ' + checks.map(c => (c.level === 'ok' ? '✓ ' : c.level === 'warn' ? '! ' : '✗ ') + c.text).join(' | '),
    ].filter(Boolean).join('\n');
    return { W, H, D, checks, summary, frames, audio };
  };
})();
