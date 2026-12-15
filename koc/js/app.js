/* İçerik Koçu – arayüz */
(function () {
  'use strict';
  const K = window.K;
  const $ = id => document.getElementById(id);
  const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  // ---------- Yardımcılar ----------
  let toastT = 0;
  function toast(msg, ms = 2600) {
    const t = $('toast');
    t.textContent = msg; t.classList.add('on');
    clearTimeout(toastT); toastT = setTimeout(() => t.classList.remove('on'), ms);
  }
  async function copyText(text, btn) {
    let ok = false;
    if (K.isAndroid && window.Android.copy) { window.Android.copy(text); ok = true; }
    else { try { await navigator.clipboard.writeText(text); ok = true; } catch (e) { ok = false; } }
    if (btn) { btn.textContent = ok ? 'Kopyalandı ✓' : 'Kopyalanamadı'; btn.classList.toggle('done', ok); setTimeout(() => { btn.textContent = 'Kopyala'; btn.classList.remove('done'); }, 1800); }
    else toast(ok ? 'Kopyalandı' : 'Kopyalanamadı');
    return ok;
  }
  function copyBtn(text) {
    const b = document.createElement('button');
    b.type = 'button'; b.className = 'copy'; b.textContent = 'Kopyala';
    b.addEventListener('click', () => copyText(text, b));
    return b;
  }
  function setStatus(el, msg, kind) {
    el.textContent = msg || '';
    el.className = 'status' + (kind ? ' ' + kind : '');
  }

  /** Basit ve güvenli Markdown → HTML (önce kaçış, sonra biçim) */
  function md(src) {
    const inline = s => esc(s)
      .replace(/`([^`]+)`/g, '<code>$1</code>')
      .replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>')
      .replace(/(^|[\s(])\*([^*\n]+)\*(?=[\s).,!?:;]|$)/g, '$1<i>$2</i>');
    const lines = String(src).replace(/\r/g, '').split('\n');
    let html = '', list = null, para = [];
    const flushP = () => { if (para.length) { html += '<p>' + para.map(inline).join('<br>') + '</p>'; para = []; } };
    const flushL = () => { if (list) { html += `<${list.t}>` + list.items.map(i => '<li>' + inline(i) + '</li>').join('') + `</${list.t}>`; list = null; } };
    for (const raw of lines) {
      const l = raw.trimEnd();
      let m;
      if (!l.trim()) { flushP(); flushL(); continue; }
      if ((m = /^#{1,6}\s+(.*)$/.exec(l))) { flushP(); flushL(); html += '<h4>' + inline(m[1]) + '</h4>'; continue; }
      if ((m = /^\s*[-*•]\s+(.*)$/.exec(l))) { flushP(); if (!list || list.t !== 'ul') { flushL(); list = { t: 'ul', items: [] }; } list.items.push(m[1]); continue; }
      if ((m = /^\s*\d+[.)]\s+(.*)$/.exec(l))) { flushP(); if (!list || list.t !== 'ol') { flushL(); list = { t: 'ol', items: [] }; } list.items.push(m[1]); continue; }
      if ((m = /^>\s?(.*)$/.exec(l))) { flushP(); flushL(); html += '<blockquote>' + inline(m[1]) + '</blockquote>'; continue; }
      if (/^(-{3,}|\*{3,})$/.test(l.trim())) { flushP(); flushL(); continue; }
      flushL(); para.push(l);
    }
    flushP(); flushL();
    return html;
  }
  K.md = md;

  // ---------- Sekmeler ----------
  const tabs = Array.from(document.querySelectorAll('.bottom button'));
  function showTab(name) {
    tabs.forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === name)));
    document.querySelectorAll('.tab').forEach(s => { s.hidden = s.id !== 'tab-' + name; });
    K.set('tab', name);
    window.scrollTo(0, 0);
    if (name === 'coach') scrollChat();
  }
  tabs.forEach(b => b.addEventListener('click', () => showTab(b.dataset.tab)));

  // ---------- Ayarlar / profil ----------
  const sheet = $('settings');
  const pfInputs = Array.from(document.querySelectorAll('[data-pf]'));
  function openSettings() {
    pfInputs.forEach(i => { i.value = K.profile[i.dataset.pf] || ''; });
    $('set-key').value = K.settings.apiKey || '';
    $('set-model').textContent = K.MODEL;
    sheet.hidden = false;
  }
  function closeSettings() { sheet.hidden = true; }
  $('btn-settings').addEventListener('click', openSettings);
  document.querySelectorAll('[data-open-settings]').forEach(b => b.addEventListener('click', openSettings));
  $('set-close').addEventListener('click', closeSettings);
  sheet.addEventListener('click', e => { if (e.target === sheet) closeSettings(); });
  $('set-key-show').addEventListener('click', () => {
    const k = $('set-key'); const show = k.type === 'password';
    k.type = show ? 'text' : 'password'; $('set-key-show').textContent = show ? 'Gizle' : 'Göster';
  });
  $('set-form').addEventListener('submit', e => {
    e.preventDefault();
    pfInputs.forEach(i => { K.profile[i.dataset.pf] = i.value.trim(); });
    K.settings.apiKey = $('set-key').value.trim();
    K.save.profile(); K.save.settings();
    closeSettings();
    renderOnboard();
    toast('Kaydedildi');
  });
  function renderOnboard() { $('onboard').hidden = !!(K.settings.apiKey && K.profile.niche); }
  $('set-export').addEventListener('click', () => {
    const data = JSON.stringify({ app: 'icerik-kocu', v: 1, profile: K.profile, posts: K.posts, stats: K.stats }, null, 2);
    const name = 'icerik-kocu-yedek-' + new Date().toISOString().slice(0, 10) + '.json';
    if (K.isAndroid && window.Android.saveText) window.Android.saveText(name, 'application/json', data);
    else { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([data], { type: 'application/json' })); a.download = name; a.click(); }
  });
  $('set-import').addEventListener('change', async () => {
    const f = $('set-import').files[0]; $('set-import').value = '';
    if (!f) return;
    try {
      const d = JSON.parse(await f.text());
      if (d.app !== 'icerik-kocu') throw new Error();
      if (!confirm('Mevcut profil, plan ve veriler yedektekilerle değiştirilsin mi?')) return;
      Object.assign(K.profile, d.profile || {}); K.posts = d.posts || []; K.stats = d.stats || [];
      K.save.profile(); K.save.posts(); K.save.stats();
      openSettings(); renderPosts(); renderStats(); toast('Yedek geri yüklendi');
    } catch (e) { toast('Geçersiz yedek dosyası'); }
  });

  // ---------- Koç sohbeti ----------
  const chatEl = $('chat');
  let busy = null; // AbortController
  function scrollChat() { requestAnimationFrame(() => window.scrollTo(0, document.body.scrollHeight)); }
  function bubble(role, text, extraClass) {
    const d = document.createElement('div');
    d.className = 'msg ' + (role === 'user' ? 'user' : 'bot md') + (extraClass ? ' ' + extraClass : '');
    if (role === 'user') d.textContent = text; else d.innerHTML = md(text);
    chatEl.append(d);
    return d;
  }
  function renderChat() {
    chatEl.textContent = '';
    if (!K.chatLog.length) {
      bubble('assistant', `Merhaba${K.profile.name ? ' ' + K.profile.name : ''}! Ben içerik koçunum. Instagram ve YouTube'da büyümen için fikir, kanca, başlık, paylaşım planı ve videolarının değerlendirmesinde yardımcı olurum. Aşağıdaki önerilerden birine dokun ya da istediğini sor.`);
    }
    K.chatLog.forEach(m => {
      const b = bubble(m.role, m.content);
      if (m.role === 'assistant') addMsgActions(b, m.content);
    });
    scrollChat();
  }
  function addMsgActions(b, text) {
    const a = document.createElement('div'); a.className = 'actions';
    a.append(copyBtn(text));
    b.append(a);
  }
  const chatIn = $('chat-in');
  chatIn.addEventListener('input', () => { chatIn.style.height = 'auto'; chatIn.style.height = Math.min(160, chatIn.scrollHeight) + 'px'; });
  chatIn.addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey && !K.isAndroid) { e.preventDefault(); $('chat-form').requestSubmit(); } });
  $('chips').addEventListener('click', e => { const b = e.target.closest('button'); if (b) send(b.textContent); });
  $('chat-form').addEventListener('submit', e => {
    e.preventDefault();
    if (busy) { busy.abort(); return; }
    send(chatIn.value);
  });
  $('chat-clear').addEventListener('click', () => {
    if (!K.chatLog.length || !confirm('Sohbet geçmişi silinsin mi?')) return;
    K.chatLog = []; K.save.chat(); renderChat();
  });

  async function send(text) {
    text = (text || '').trim();
    if (!text || busy) return;
    chatIn.value = ''; chatIn.style.height = 'auto';
    K.chatLog.push({ role: 'user', content: text });
    bubble('user', text);
    const out = bubble('assistant', '', 'typing');
    scrollChat();
    busy = new AbortController();
    $('chat-send').classList.add('stop');
    $('chat-send').setAttribute('aria-label', 'Durdur');
    let acc = '', raf = 0;
    try {
      // API ilk mesajın kullanıcıdan olmasını ister; son 20 mesaj yeter
      let hist = K.chatLog.slice(-20);
      while (hist.length && hist[0].role !== 'user') hist = hist.slice(1);
      const final = await K.chat(hist.map(m => ({ role: m.role, content: m.content })), d => {
        acc += d;
        if (!raf) raf = requestAnimationFrame(() => { raf = 0; out.innerHTML = md(acc); scrollChat(); });
      }, busy.signal);
      cancelAnimationFrame(raf);
      out.classList.remove('typing');
      out.innerHTML = md(final);
      addMsgActions(out, final);
      K.chatLog.push({ role: 'assistant', content: final });
      K.save.chat();
    } catch (e) {
      cancelAnimationFrame(raf);
      out.classList.remove('typing');
      if (busy && busy.signal.aborted) {
        if (acc) { out.innerHTML = md(acc + '\n\n_(durduruldu)_'); K.chatLog.push({ role: 'assistant', content: acc }); K.save.chat(); }
        else { out.remove(); K.chatLog.pop(); K.save.chat(); }
      } else {
        out.classList.add('err');
        out.textContent = K.explainError(e);
        K.chatLog.pop(); // başarısız soruyu geçmişte tutma (tekrar sorulabilir)
        chatIn.value = text;
      }
    } finally {
      busy = null;
      $('chat-send').classList.remove('stop');
      $('chat-send').setAttribute('aria-label', 'Gönder');
      scrollChat();
    }
  }

  // ---------- Video ----------
  let vid = null;        // {src, name, size, uri}
  let inspection = null; // K.inspect sonucu
  let lastReview = null;
  const vStatus = $('v-status');
  $('v-pick').addEventListener('click', () => {
    if (K.isAndroid && window.Android.pickVideo) window.Android.pickVideo();
    else $('v-file').click();
  });
  $('v-file').addEventListener('change', () => {
    const f = $('v-file').files[0];
    if (!f) return;
    if (vid && vid.src.startsWith('blob:')) URL.revokeObjectURL(vid.src);
    setVideo({ src: URL.createObjectURL(f), name: f.name, size: f.size, uri: null, file: f });
  });
  K.on('video', d => { if (d && d.url) setVideo({ src: d.url, name: d.name, size: d.size, uri: d.uri }); });
  function setVideo(v) {
    vid = v; inspection = null; lastReview = null;
    $('v-name').textContent = `${v.name || 'video'} · ${(v.size / 1048576).toFixed(1)} MB`;
    const p = $('v-preview'); p.src = v.src; p.hidden = false;
    $('v-check').disabled = $('v-ai').disabled = false;
    $('v-checks').hidden = true; $('v-review').hidden = true;
    setStatus(vStatus, '');
  }
  async function runInspect() {
    setStatus(vStatus, 'Video inceleniyor…', 'busy');
    inspection = await K.inspect(vid.src, { size: vid.size }, $('v-format').value, s => setStatus(vStatus, s, 'busy'));
    const list = $('v-check-list');
    list.innerHTML = inspection.checks.map(c => `<li class="${c.level}">${esc(c.text)}</li>`).join('');
    $('v-frames').innerHTML = inspection.frames.map((f, i) => `<figure><img src="${f.url}" alt="Kare ${i + 1}" data-i="${i}"><figcaption>${i + 1} · ${esc(f.label)}</figcaption></figure>`).join('');
    $('v-checks').hidden = false;
    const bad = inspection.checks.filter(c => c.level === 'bad').length, warn = inspection.checks.filter(c => c.level === 'warn').length;
    setStatus(vStatus, bad ? `${bad} ciddi sorun, ${warn} uyarı bulundu.` : warn ? `${warn} uyarı var, ciddi sorun yok.` : 'Teknik olarak hazır görünüyor.');
  }
  $('v-format').addEventListener('change', () => { if (inspection) runInspect().catch(e => setStatus(vStatus, e.message, 'err')); });
  $('v-check').addEventListener('click', () => runInspect().catch(e => setStatus(vStatus, e.message, 'err')));
  $('v-ai').addEventListener('click', async () => {
    const btn = $('v-ai');
    btn.disabled = true;
    try {
      if (!K.settings.apiKey) throw new K.UserError('Yapay zekâ için önce Ayarlar\'dan API anahtarını girin.');
      if (!inspection) await runInspect();
      setStatus(vStatus, 'Yapay zekâ videoyu değerlendiriyor… (20-60 sn)', 'busy');
      const fmt = K.FORMATS[$('v-format').value];
      const r = await K.reviewVideo({
        meta: inspection.summary, frames: inspection.frames, platform: fmt.name,
        about: $('v-about').value.trim(), script: $('v-script').value.trim(),
      });
      lastReview = r;
      renderReview(r);
      setStatus(vStatus, '');
    } catch (e) {
      setStatus(vStatus, K.explainError(e), 'err');
    } finally { btn.disabled = false; }
  });
  function ringColor(p) { return p >= 75 ? 'var(--ok)' : p >= 50 ? 'var(--warn)' : 'var(--bad)'; }
  function renderReview(r) {
    const box = $('v-review');
    const score = Math.max(0, Math.min(100, Math.round(r.score)));
    const order = { kritik: 0, 'önemli': 1, 'küçük': 2 };
    const issues = r.issues.slice().sort((a, b) => order[a.severity] - order[b.severity]);
    box.innerHTML = `
      <h2>Yapay zekâ değerlendirmesi</h2>
      <div class="score"><div class="ring" style="--p:${score};--c:${ringColor(score)}"><b>${score}</b></div><div><b>${esc(r.verdict)}</b><div class="hint">${esc(r.best_platform)}</div></div></div>
      <h3>Kanca (ilk saniyeler) · ${Math.round(r.hook.score)}/10</h3>
      <p>${esc(r.hook.comment)}</p>
      <div id="rv-hooks"></div>
      ${issues.length ? '<h3>Düzeltilecekler</h3>' + issues.map(i => `<div class="issue"><span class="sev ${esc(i.severity)}">${esc(i.severity)}</span>${esc(i.problem)}<div class="fix">${esc(i.fix)}</div></div>`).join('') : ''}
      ${r.strengths.length ? '<h3>İyi olanlar</h3><ul>' + r.strengths.map(s => `<li>${esc(s)}</li>`).join('') + '</ul>' : ''}
      <h3>Kapak</h3><p>Önerilen kare: <b>${Math.round(r.thumbnail_frame)}</b>. ${esc(r.thumbnail_tip)}</p>
      <div class="row"><button id="rv-copy" class="primary" type="button">Başlık ve açıklama yaz</button><button id="rv-plan" class="ghost" type="button">Plana ekle</button></div>`;
    const hk = box.querySelector('#rv-hooks');
    r.hook.better_hooks.forEach(h => {
      const d = document.createElement('div'); d.className = 'opt';
      d.innerHTML = `<div class="t">“${esc(h)}”</div>`;
      d.append(copyBtn(h)); hk.append(d);
    });
    document.querySelectorAll('#v-frames img').forEach(img => img.classList.toggle('best', +img.dataset.i === Math.round(r.thumbnail_frame) - 1));
    box.hidden = false;
    box.querySelector('#rv-copy').addEventListener('click', () => {
      $('c-topic').value = $('v-about').value.trim() || r.verdict;
      $('c-platform').value = { reels: 'Instagram Reels', shorts: 'YouTube Shorts', youtube: 'YouTube video' }[$('v-format').value];
      reviewNote = `Puan ${score}/100. ${r.verdict} Kanca önerisi: ${r.hook.better_hooks[0] || ''}`;
      showTab('copy');
      $('c-form').requestSubmit();
    });
    box.querySelector('#rv-plan').addEventListener('click', () => {
      const platform = { reels: 'Instagram Reels', shorts: 'YouTube Shorts', youtube: 'YouTube Video' }[$('v-format').value];
      addPost({ platform, title: $('v-about').value.trim() || 'Yeni video', status: 'ready', video: vid && vid.uri ? { uri: vid.uri, name: vid.name } : null, hook: r.hook.better_hooks[0] || '' });
      showTab('plan');
      toast(vid && vid.uri ? 'Video plana eklendi' : 'Plana eklendi (tarayıcıda video dosyası plana bağlanamaz)');
    });
    box.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  // ---------- Yazı: başlık / açıklama / etiket ----------
  let reviewNote = '';
  $('c-form').addEventListener('submit', async e => {
    e.preventDefault();
    const st = $('c-status');
    const btn = $('c-form').querySelector('button[type=submit]');
    btn.disabled = true;
    setStatus(st, 'Yazılıyor… (15-40 sn)', 'busy');
    try {
      const r = await K.writeCopy({ topic: $('c-topic').value.trim(), platform: $('c-platform').value, extra: $('c-extra').value.trim(), review: reviewNote });
      reviewNote = '';
      renderCopy(r);
      setStatus(st, '');
    } catch (err) {
      setStatus(st, K.explainError(err), 'err');
    } finally { btn.disabled = false; }
  });
  function section(title) { const c = document.createElement('div'); c.className = 'card'; c.innerHTML = `<h2>${esc(title)}</h2>`; return c; }
  function option(text, why, score, extra) {
    const d = document.createElement('div'); d.className = 'opt';
    d.innerHTML = `<div class="t">${esc(text)}</div>${score != null ? `<span class="s">${Math.round(score)}/10</span>` : '<span></span>'}${why ? `<div class="w">${esc(why)}</div>` : ''}`;
    const acts = document.createElement('div'); acts.style.display = 'flex'; acts.style.gap = '6px'; acts.style.gridColumn = '2'; acts.style.gridRow = '2';
    acts.append(copyBtn(text));
    if (extra) acts.append(extra);
    d.append(acts);
    return d;
  }
  function planBtn(fields) {
    const b = document.createElement('button'); b.type = 'button'; b.className = 'copy'; b.textContent = '+ Plan';
    b.addEventListener('click', () => { addPost(fields); toast('Plana eklendi'); });
    return b;
  }
  function renderCopy(r) {
    const out = $('c-out'); out.textContent = ''; out.hidden = false;
    const pf = $('c-platform').value;
    const wantYT = /YouTube|ve/.test(pf), wantIG = /Instagram/.test(pf);
    const topic = $('c-topic').value.trim();
    if (wantYT) {
      const s = section('YouTube başlıkları');
      r.youtube.titles.forEach(t => {
        const o = option(t.title, t.why, t.score, planBtn({ platform: /Shorts/.test(pf) ? 'YouTube Shorts' : 'YouTube Video', title: t.title, caption: r.youtube.description, tags: r.youtube.tags.join(', '), idea: topic }));
        const cc = document.createElement('span'); cc.className = 'charcount' + (t.title.length > 70 ? ' over' : ''); cc.textContent = t.title.length + ' karakter';
        o.querySelector('.w') ? o.querySelector('.w').append(' · ', cc) : o.append(cc);
        s.append(o);
      });
      out.append(s);
      const d = section('YouTube açıklaması');
      const blk = document.createElement('div'); blk.className = 'block'; blk.textContent = r.youtube.description;
      d.append(blk, rowOf(copyBtn(r.youtube.description)));
      out.append(d);
      const tg = section('Etiketler ve kapak yazısı');
      tg.insertAdjacentHTML('beforeend', `<div class="tags">${r.youtube.tags.map(t => `<span class="tag">${esc(t)}</span>`).join('')}</div>`);
      tg.append(rowOf(copyBtn(r.youtube.tags.join(', '))));
      r.youtube.thumbnail_texts.forEach(t => tg.append(option(t, 'Kapak yazısı')));
      out.append(tg);
    }
    if (wantIG) {
      const s = section('Instagram açıklamaları');
      const tags = r.instagram.hashtags.slice(0, 5).map(h => (h.startsWith('#') ? h : '#' + h).replace(/\s+/g, ''));
      r.instagram.captions.forEach(c => {
        const full = c.caption + '\n\n' + tags.join(' ');
        s.append(option(full, c.style, null, planBtn({ platform: 'Instagram Reels', title: topic.slice(0, 60), caption: full, idea: topic })));
      });
      s.insertAdjacentHTML('beforeend', `<p class="hint">Kapak yazısı: <b>${esc(r.instagram.cover_text)}</b></p>`);
      out.append(s);
    }
    const ex = section('Ek öneriler');
    ex.append(option(r.pinned_comment, 'Sabitlenecek yorum'));
    ex.insertAdjacentHTML('beforeend', '<ul>' + r.tips.map(t => `<li>${esc(t)}</li>`).join('') + '</ul>');
    out.append(ex);
    out.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }
  function rowOf(...els) { const r = document.createElement('div'); r.className = 'row'; r.append(...els); return r; }

  // ---------- Plan ----------
  const PLATFORMS = ['Instagram Reels', 'Instagram Gönderi', 'Instagram Hikâye', 'YouTube Shorts', 'YouTube Video'];
  let openId = null;
  function addPost(f) {
    const p = Object.assign({ id: K.uid(), platform: 'Instagram Reels', when: null, title: '', caption: '', tags: '', idea: '', hook: '', outline: '', why: '', video: null, status: 'idea', reminder: false }, f);
    K.posts.push(p); K.save.posts(); renderPosts();
    return p;
  }
  function fmtWhen(ms) {
    if (!ms) return '<b>–</b>tarih yok';
    const d = new Date(ms);
    return `<b>${d.getDate()}</b>${d.toLocaleDateString('tr-TR', { month: 'short' })} ${d.toLocaleTimeString('tr-TR', { hour: '2-digit', minute: '2-digit' })}`;
  }
  const toLocalInput = ms => { if (!ms) return ''; const d = new Date(ms); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); };
  function renderPosts() {
    const ul = $('p-list');
    $('p-empty').hidden = K.posts.length > 0;
    const now = Date.now();
    ul.innerHTML = K.posts.map(p => `
      <li class="post ${p.when && p.when < now ? 'past' : ''} ${p.status === 'done' ? 'isdone' : ''}" data-id="${p.id}">
        <button class="head" type="button" aria-expanded="${openId === p.id}">
          <span class="when">${fmtWhen(p.when)}</span>
          <span class="ttl">${esc(p.title || p.idea || '(başlıksız)')}</span>
          <span class="badge ${p.status}">${{ idea: 'FİKİR', ready: 'HAZIR', done: 'PAYLAŞILDI' }[p.status]}</span>
          <span class="pf">${esc(p.platform)}${p.video ? ' · 🎬 video ekli' : ''}${p.reminder && p.status !== 'done' ? ' · 🔔' : ''}</span>
        </button>
        ${openId === p.id ? postBody(p) : ''}
      </li>`).join('');
  }
  function postBody(p) {
    const opt = PLATFORMS.map(x => `<option ${x === p.platform ? 'selected' : ''}>${x}</option>`).join('');
    return `<div class="body">
      ${p.hook ? `<p class="hint"><b>Kanca:</b> ${esc(p.hook)}</p>` : ''}
      ${p.outline ? `<p class="hint"><b>Çekim planı:</b> ${esc(p.outline)}</p>` : ''}
      ${p.why ? `<p class="hint"><b>Neden:</b> ${esc(p.why)}</p>` : ''}
      <div class="grid2">
        <label>Zaman<input data-f="when" type="datetime-local" value="${toLocalInput(p.when)}"></label>
        <label>Platform<select data-f="platform">${opt}</select></label>
      </div>
      <label>Başlık<input data-f="title" type="text" value="${esc(p.title)}"></label>
      <label>Açıklama (paylaşırken panoya kopyalanır)<textarea data-f="caption" rows="4">${esc(p.caption)}</textarea></label>
      ${/YouTube/.test(p.platform) ? `<label>Etiketler<input data-f="tags" type="text" value="${esc(p.tags)}"></label>` : ''}
      <div class="row">
        <span class="hint small">${p.video ? '🎬 ' + esc(p.video.name || 'video') : 'Video eklenmedi'}</span>
        <button class="ghost small" data-act="video" type="button">${p.video ? 'Videoyu değiştir' : 'Video ekle'}</button>
      </div>
      <div class="row">
        <button class="primary" data-act="share" type="button">Paylaş</button>
        <button class="ghost small" data-act="done" type="button">${p.status === 'done' ? 'Paylaşılmadı say' : 'Paylaşıldı ✓'}</button>
        <button class="ghost small" data-act="ask" type="button">Koça sor</button>
        <button class="link" data-act="del" type="button">Sil</button>
      </div>
    </div>`;
  }
  function getPost(el) { const li = el.closest('.post'); return li && K.posts.find(p => p.id === li.dataset.id); }
  $('p-list').addEventListener('click', e => {
    const head = e.target.closest('button.head');
    if (head) { const p = getPost(head); openId = openId === p.id ? null : p.id; renderPosts(); return; }
    const b = e.target.closest('[data-act]');
    if (!b) return;
    const p = getPost(b);
    const act = b.dataset.act;
    if (act === 'del') {
      if (!confirm('Bu paylaşım plandan silinsin mi?')) return;
      K.native('cancel', p.id);
      K.posts = K.posts.filter(x => x !== p); K.save.posts(); renderPosts();
    } else if (act === 'done') {
      p.status = p.status === 'done' ? 'ready' : 'done';
      if (p.status === 'done') { K.native('cancel', p.id); p.doneAt = Date.now(); toast('Harika! 2-3 gün sonra sonuçlarını Veriler sekmesine ekle.', 3500); }
      K.save.posts(); renderPosts();
    } else if (act === 'video') {
      pendingVideoFor = p.id;
      if (K.isAndroid && window.Android.pickVideo) window.Android.pickVideo();
      else toast('Videoyu plana bağlamak Android uygulamasında çalışır.');
    } else if (act === 'share') {
      sharePost(p);
    } else if (act === 'ask') {
      showTab('coach');
      send(`Şu planlı paylaşımımı değerlendir ve iyileştir:\nPlatform: ${p.platform}\nBaşlık: ${p.title || p.idea}\n${p.hook ? 'Kanca: ' + p.hook + '\n' : ''}${p.caption ? 'Açıklama: ' + p.caption : ''}`);
    }
  });
  $('p-list').addEventListener('change', e => {
    const f = e.target.dataset.f;
    if (!f) return;
    const p = getPost(e.target);
    if (f === 'when') p.when = e.target.value ? new Date(e.target.value).getTime() : null;
    else p[f] = e.target.value;
    if (p.status === 'idea' && (p.caption || p.video)) p.status = 'ready';
    scheduleReminder(p);
    K.save.posts();
    if (f === 'when' || f === 'platform') renderPosts();
  });
  let pendingVideoFor = null;
  K.on('video', d => {
    if (!pendingVideoFor || !d) return;
    const p = K.posts.find(x => x.id === pendingVideoFor);
    pendingVideoFor = null;
    if (!p) return;
    p.video = { uri: d.uri, name: d.name };
    if (p.status === 'idea') p.status = 'ready';
    K.save.posts(); renderPosts(); toast('Video eklendi');
  });
  function scheduleReminder(p) {
    if (!K.isAndroid) return;
    if (p.when && p.when > Date.now() && p.status !== 'done') {
      window.Android.schedule(p.id, p.when, 'Paylaşım zamanı: ' + p.platform, p.title || p.idea || 'Planlı paylaşımın hazır');
      p.reminder = true;
    } else { K.native('cancel', p.id); p.reminder = false; }
  }
  function shareText(p) {
    if (/YouTube/.test(p.platform)) return [p.title, p.caption, p.tags ? '\nEtiketler: ' + p.tags : ''].filter(Boolean).join('\n\n');
    return p.caption || p.title || '';
  }
  function sharePost(p) {
    const text = shareText(p);
    const target = /YouTube/.test(p.platform) ? 'youtube' : 'instagram';
    if (K.isAndroid && window.Android.share) {
      window.Android.share(target, p.video ? p.video.uri : '', text);
      toast(text ? 'Açıklama panoya kopyalandı – paylaşım ekranında yapıştır.' : 'Paylaşım ekranı açılıyor…', 3500);
    } else {
      copyText(text).then(() => toast('Metin kopyalandı. Otomatik paylaşım ekranı Android uygulamasında açılır.', 3500));
    }
  }
  K.on('openPost', id => {
    const p = K.posts.find(x => x.id === id);
    if (!p) return;
    showTab('plan'); openId = id; renderPosts();
    const li = document.querySelector(`.post[data-id="${id}"]`);
    if (li) li.scrollIntoView({ block: 'center' });
  });
  $('p-new').addEventListener('click', () => {
    const p = addPost({ title: '', when: null });
    openId = p.id; renderPosts();
  });
  $('p-ai').addEventListener('click', () => { $('p-ai-form').hidden = !$('p-ai-form').hidden; });
  $('p-ai-form').addEventListener('submit', async e => {
    e.preventDefault();
    const st = $('p-status');
    const btn = $('p-ai-form').querySelector('button[type=submit]');
    btn.disabled = true;
    setStatus(st, 'Plan hazırlanıyor… (30-90 sn)', 'busy');
    try {
      const days = +$('p-days').value, count = Math.max(2, Math.min(14, +$('p-count').value || 6));
      const r = await K.makePlan({ days, count, note: $('p-note').value.trim() });
      const base = new Date(); base.setSeconds(0, 0);
      r.ideas.forEach(i => {
        const d = new Date(base);
        d.setDate(d.getDate() + Math.max(0, Math.min(days - 1, Math.round(i.day_offset))));
        const m = /^(\d{1,2})[:.](\d{2})/.exec(i.time || '');
        d.setHours(m ? +m[1] : 19, m ? +m[2] : 0, 0, 0);
        const p = addPost({ platform: i.platform, title: i.title, hook: i.hook, outline: i.outline, why: i.why, idea: i.title, when: d.getTime() > Date.now() ? d.getTime() : null });
        scheduleReminder(p);
      });
      K.save.posts(); renderPosts();
      $('p-focus').textContent = '🎯 ' + r.focus; $('p-focus').hidden = false;
      $('p-ai-form').hidden = true;
      setStatus(st, '');
      toast(`${r.ideas.length} paylaşım plana eklendi`);
    } catch (err) {
      setStatus(st, K.explainError(err), 'err');
    } finally { btn.disabled = false; }
  });

  // ---------- Veriler ----------
  $('s-add').addEventListener('click', () => {
    $('s-form').hidden = false;
    $('s-date').value = new Date().toISOString().slice(0, 10);
    $('s-form').scrollIntoView({ behavior: 'smooth' });
  });
  $('s-cancel').addEventListener('click', () => { $('s-form').hidden = true; });
  $('s-form').addEventListener('submit', e => {
    e.preventDefault();
    const n = id => { const v = $(id).value; return v === '' ? null : Math.max(0, +v); };
    K.stats.push({
      id: K.uid(), date: $('s-date').value, platform: $('s-platform').value, title: $('s-title').value.trim(),
      views: n('s-views'), likes: n('s-likes'), comments: n('s-comments'), saves: n('s-saves'), shares: n('s-shares'),
      retention: n('s-retention'), follows: n('s-follows'), note: $('s-note').value.trim(),
    });
    K.save.stats(); renderStats();
    $('s-form').reset(); $('s-form').hidden = true;
    toast('Sonuç kaydedildi');
  });
  $('s-list').addEventListener('click', e => {
    const b = e.target.closest('[data-del]');
    if (!b || !confirm('Bu kayıt silinsin mi?')) return;
    K.stats = K.stats.filter(s => s.id !== b.dataset.del); K.save.stats(); renderStats();
  });
  const fmtN = v => (v == null ? '–' : Number(v).toLocaleString('tr-TR'));
  function renderStats() {
    const S = K.stats;
    const max = Math.max(1, ...S.map(s => s.views || 0));
    $('s-list').innerHTML = S.map(s => {
      const eng = s.views ? ((s.likes || 0) + (s.comments || 0) * 2 + (s.saves || 0) * 3 + (s.shares || 0) * 3) / s.views * 100 : 0;
      return `<li><div><b>${esc(s.title)}</b><div class="m">${s.date.split('-').reverse().join('.')} · ${esc(s.platform)}${s.note ? ' · ' + esc(s.note) : ''}</div>
        <div class="m">👁 ${fmtN(s.views)} · ❤ ${fmtN(s.likes)} · 💬 ${fmtN(s.comments)} · 🔖 ${fmtN(s.saves)} · ↗ ${fmtN(s.shares)}${s.retention != null ? ' · ⏱ %' + s.retention : ''}${s.follows ? ' · +' + s.follows + ' takipçi' : ''}</div>
        <div class="bar" style="width:${Math.max(2, (s.views || 0) / max * 100)}%"></div></div>
        <div style="text-align:right"><b>%${eng.toFixed(1)}</b><div class="m">etkileşim</div><button class="link small" data-del="${s.id}" type="button">Sil</button></div></li>`;
    }).join('');
    const by = {};
    S.forEach(s => { const k = /YouTube/.test(s.platform) ? 'YouTube' : 'Instagram'; (by[k] = by[k] || []).push(s); });
    const avg = a => a.reduce((x, s) => x + (s.views || 0), 0) / a.length;
    const best = S.slice().sort((a, b) => (b.views || 0) - (a.views || 0))[0];
    const stat = (l, v) => `<div class="stat"><small>${l}</small><b>${v}</b></div>`;
    $('s-summary').innerHTML = S.length ? [
      stat('Kayıt', S.length),
      ...Object.keys(by).map(k => stat(k + ' ort. izlenme', fmtN(Math.round(avg(by[k]))))),
      stat('Toplam yeni takipçi', fmtN(S.reduce((x, s) => x + (s.follows || 0), 0))),
      best ? stat('En iyi', esc(best.title.slice(0, 26))) : '',
    ].join('') : '';
  }
  $('s-ai').addEventListener('click', async () => {
    const out = $('s-ai-out');
    if (!K.stats.length) { toast('Önce birkaç sonuç ekle.'); return; }
    const btn = $('s-ai'); btn.disabled = true;
    out.hidden = false; out.innerHTML = '<p class="status busy">Analiz ediliyor…</p>';
    let acc = '';
    try {
      const final = await K.reviewStats(d => { acc += d; out.innerHTML = md(acc); });
      out.innerHTML = md(final);
      out.append(rowOf(copyBtn(final)));
    } catch (e) {
      out.innerHTML = `<p class="status err">${esc(K.explainError(e))}</p>`;
    } finally { btn.disabled = false; }
  });

  // ---------- Başlangıç ----------
  K.on('saved', d => toast('Kaydedildi: ' + (d && d.name ? d.name : 'dosya')));
  K.on('toast', d => d && d.text && toast(d.text, 3500));
  renderOnboard();
  renderChat();
  renderPosts();
  renderStats();
  showTab(K.get('tab', 'coach'));
  if (K.isAndroid) {
    const pid = K.native('takeOpenPost');
    if (pid) window.__native.emit('openPost', pid);
    // eski hatırlatıcıları (yeniden başlatma sonrası) yeniden kur
    K.posts.forEach(p => { if (p.reminder) scheduleReminder(p); });
    K.save.posts();
  }
  window.__koc = { send, showTab, addPost, renderCopy, renderReview };
})();
