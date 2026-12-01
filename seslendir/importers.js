/* Belgeden metin çıkarma: .txt, .pdf (pdf.js), .docx (Word) ve web sayfası.
 * window.Importers = { readFile(file) → Promise<{text, info}>, readUrl(url) → Promise<{text, info}> }
 */
(function () {
  'use strict';

  const ERR_EMPTY = 'Belgede okunabilir metin bulunamadı.';

  // ---------- Ortak ----------
  /** Satır sonu tirelerini ve paragraf içi satır kırılmalarını düzeltir (PDF'lerde yaygın). */
  function tidy(t) {
    return t
      .replace(/\r\n?/g, '\n')
      .replace(/[ \t ]+/g, ' ')
      .replace(/ *\n */g, '\n')
      .replace(/(\p{L})[-­]\n(\p{Ll})/gu, '$1$2')
      .replace(/([^\n.!?:…;])\n(?=[\p{Ll}\d(])/gu, '$1 ')
      .replace(/\n{3,}/g, '\n\n')
      .trim();
  }

  function loadScript(src) {
    return new Promise((resolve, reject) => {
      const s = document.createElement('script');
      s.src = src;
      s.onload = resolve;
      s.onerror = () => reject(new Error('PDF okuyucu yüklenemedi.'));
      document.head.append(s);
    });
  }

  // ---------- TXT ----------
  function decodeText(buf) {
    let t = new TextDecoder('utf-8').decode(buf);
    // UTF-8 değilse eski Türkçe Windows kodlamasını dene
    if (t.includes('�')) {
      try { t = new TextDecoder('windows-1254').decode(buf); } catch (e) { /* utf-8 kalsın */ }
    }
    return t.replace(/^﻿/, '');
  }

  // ---------- PDF ----------
  async function pdfText(buf) {
    if (!window.pdfjsLib) {
      // Çalışan (worker) ana iş parçacığında yüklenir: file:// altında (Android) Worker açılamaz
      await loadScript('vendor/pdfjs/pdf.worker.min.js');
      await loadScript('vendor/pdfjs/pdf.min.js');
    }
    const lib = window.pdfjsLib;
    lib.GlobalWorkerOptions.workerSrc = 'vendor/pdfjs/pdf.worker.min.js';
    let doc;
    try {
      doc = await lib.getDocument({ data: new Uint8Array(buf), isEvalSupported: false }).promise;
    } catch (e) {
      if (e && e.name === 'PasswordException') throw new Error('Bu PDF şifreli; açılamadı.');
      throw new Error('PDF okunamadı (dosya bozuk olabilir).');
    }
    const pages = [];
    for (let i = 1; i <= doc.numPages; i++) {
      const page = await doc.getPage(i);
      const c = await page.getTextContent();
      let s = '';
      let lastY = null;
      c.items.forEach(it => {
        if (typeof it.str !== 'string') return;
        const y = it.transform ? Math.round(it.transform[5]) : null;
        if (lastY != null && y != null && Math.abs(y - lastY) > 2 && !s.endsWith('\n')) s += '\n';
        s += it.str;
        if (it.hasEOL) s += '\n';
        lastY = y;
      });
      pages.push(s);
      page.cleanup();
    }
    const n = doc.numPages;
    doc.destroy();
    const text = tidy(pages.join('\n\n'));
    if (!text) throw new Error('Bu PDF\'de metin yok (taranmış bir görüntü olabilir).');
    return { text, info: `${n} sayfa` };
  }

  // ---------- DOCX (zip içindeki word/document.xml) ----------
  async function unzipEntry(buf, wanted) {
    const dv = new DataView(buf);
    const bytes = new Uint8Array(buf);
    let e = buf.byteLength - 22;
    while (e >= 0 && dv.getUint32(e, true) !== 0x06054b50) e--;
    if (e < 0) throw new Error('Word dosyası okunamadı (bozuk veya eski .doc biçimi).');
    const count = dv.getUint16(e + 10, true);
    let p = dv.getUint32(e + 16, true);
    const dec = new TextDecoder();
    for (let i = 0; i < count; i++) {
      if (dv.getUint32(p, true) !== 0x02014b50) break;
      const method = dv.getUint16(p + 10, true);
      const csize = dv.getUint32(p + 20, true);
      const nlen = dv.getUint16(p + 28, true);
      const xlen = dv.getUint16(p + 30, true);
      const clen = dv.getUint16(p + 32, true);
      const off = dv.getUint32(p + 42, true);
      const name = dec.decode(bytes.subarray(p + 46, p + 46 + nlen));
      if (name === wanted) {
        const start = off + 30 + dv.getUint16(off + 26, true) + dv.getUint16(off + 28, true);
        const data = bytes.subarray(start, start + csize);
        if (method === 0) return data;
        if (method !== 8) throw new Error('Desteklenmeyen sıkıştırma.');
        if (typeof DecompressionStream === 'undefined') throw new Error('Bu cihaz Word dosyalarını açamıyor (Android System WebView\'i güncelleyin).');
        const ds = new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
        return new Uint8Array(await new Response(ds).arrayBuffer());
      }
      p += 46 + nlen + xlen + clen;
    }
    throw new Error('Word belgesinin içeriği bulunamadı.');
  }

  async function docxText(buf) {
    const xmlBytes = await unzipEntry(buf, 'word/document.xml');
    const doc = new DOMParser().parseFromString(new TextDecoder().decode(xmlBytes), 'application/xml');
    const W = 'http://schemas.openxmlformats.org/wordprocessingml/2006/main';
    const paras = [];
    Array.from(doc.getElementsByTagNameNS(W, 'p')).forEach(p => {
      let s = '';
      const walk = n => {
        for (let c = n.firstChild; c; c = c.nextSibling) {
          if (c.nodeType !== 1) continue;
          if (c.namespaceURI === W) {
            if (c.localName === 't') { s += c.textContent; continue; }
            if (c.localName === 'tab') { s += ' '; continue; }
            if (c.localName === 'br' || c.localName === 'cr') { s += '\n'; continue; }
            if (c.localName === 'p') continue; // iç içe paragraf (tablo vb.) ayrıca işlenir
            if (c.localName === 'delText' || c.localName === 'instrText') continue;
          }
          walk(c);
        }
      };
      walk(p);
      paras.push(s);
    });
    const text = tidy(paras.join('\n'));
    if (!text) throw new Error(ERR_EMPTY);
    return { text, info: `${paras.filter(x => x.trim()).length} paragraf` };
  }

  // ---------- Dosya ----------
  async function readFile(file) {
    const name = (file.name || '').toLowerCase();
    const buf = await file.arrayBuffer();
    const head = new Uint8Array(buf.slice(0, 5));
    const isPdf = name.endsWith('.pdf') || file.type === 'application/pdf' || String.fromCharCode.apply(null, head) === '%PDF-';
    const isZip = head[0] === 0x50 && head[1] === 0x4b;
    if (isPdf) return pdfText(buf);
    if (name.endsWith('.docx') || (isZip && /word/i.test(file.type || ''))) return docxText(buf);
    if (name.endsWith('.doc')) throw new Error('Eski .doc biçimi desteklenmiyor. Word\'de "Farklı kaydet → .docx" ile kaydedin.');
    if (isZip) return docxText(buf);
    const text = decodeText(buf);
    if (!text.trim()) throw new Error(ERR_EMPTY);
    return { text, info: '' };
  }

  // ---------- Web sayfası ----------
  function htmlToText(html, url) {
    const doc = new DOMParser().parseFromString(html, 'text/html');
    doc.querySelectorAll('script,style,noscript,template,svg,nav,header,footer,aside,form,iframe,button,figure figcaption,[aria-hidden="true"],.share,.social,.comments,.related,.advert,.ads')
      .forEach(n => n.remove());
    // En çok paragraf metni içeren kapsayıcı = asıl içerik
    let root = doc.querySelector('article') || doc.querySelector('main') || doc.body;
    if (!root) throw new Error(ERR_EMPTY);
    let best = null;
    let bestLen = 0;
    root.querySelectorAll('div,section,article,main').forEach(c => {
      let n = 0;
      c.querySelectorAll(':scope > p').forEach(p => { n += p.textContent.trim().length; });
      if (n > bestLen) { bestLen = n; best = c; }
    });
    if (best && bestLen > 400) root = best;

    const blocks = [];
    const title = (doc.querySelector('h1') || doc.querySelector('title'));
    const tt = title ? title.textContent.trim() : '';
    if (tt) blocks.push(tt);
    root.querySelectorAll('h1,h2,h3,h4,p,li,blockquote,pre').forEach(n => {
      if (n.closest('li') && n.tagName !== 'LI') return;
      const t = n.textContent.replace(/\s+/g, ' ').trim();
      if (t.length < 2 || t === tt) return;
      blocks.push(t);
    });
    let text = blocks.join('\n\n');
    if (text.length < 80) text = root.textContent.replace(/[ \t]+/g, ' ').replace(/\n\s*\n+/g, '\n\n').trim();
    if (!text) throw new Error(ERR_EMPTY);
    let host = '';
    try { host = new URL(url).hostname; } catch (e) { /* yok say */ }
    return { text, info: host };
  }

  async function readUrl(raw) {
    let url = (raw || '').trim();
    if (!url) throw new Error('Bir web adresi girin.');
    if (!/^https?:\/\//i.test(url)) url = 'https://' + url;
    try { new URL(url); } catch (e) { throw new Error('Geçersiz web adresi.'); }
    let r;
    try {
      r = await window.Cloud.http({ url, headers: { 'Accept': 'text/html,application/xhtml+xml', 'Accept-Language': 'tr-TR,tr;q=0.9' } });
    } catch (e) {
      throw new Error(window.TTS.isAndroid
        ? 'Sayfa açılamadı. Adresi ve internet bağlantısını kontrol edin.'
        : 'Tarayıcı başka sitelerin sayfalarını okumaya izin vermiyor. Bu özellik Android uygulamasında çalışır; tarayıcıda metni kopyalayıp yapıştırın.');
    }
    if (r.status >= 400) throw new Error(`Sayfa açılamadı (hata ${r.status}).`);
    return htmlToText(r.text || '', url);
  }

  window.Importers = { readFile, readUrl, tidy, htmlToText, docxText, pdfText };
})();
