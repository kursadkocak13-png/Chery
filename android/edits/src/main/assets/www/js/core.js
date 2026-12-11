/* Koçak Edits — çekirdek: yerel köprü, olaylar, işler, pencereler */
'use strict';

const A = window.Android;
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));

/* ---------------------------------------------------------------- olaylar */
const Bus = {
  h: {},
  on(ev, fn) { (this.h[ev] = this.h[ev] || []).push(fn); return () => this.off(ev, fn); },
  off(ev, fn) { this.h[ev] = (this.h[ev] || []).filter(f => f !== fn); },
  emit(ev, d) { (this.h[ev] || []).slice().forEach(f => { try { f(d); } catch (e) { console.error(e); } }); }
};
window.__native = { emit: (ev, d) => Bus.emit(ev, d) };

/* ---------------------------------------------------------------- yardımcılar */
function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c])); }
function fmt(t, ms) {
  if (!isFinite(t) || t < 0) t = 0;
  const m = Math.floor(t / 60), s = Math.floor(t % 60), cs = Math.floor((t * 100) % 100);
  return m + ':' + String(s).padStart(2, '0') + (ms ? '.' + String(cs).padStart(2, '0') : '');
}
function fmtDur(t) { return t >= 60 ? Math.floor(t / 60) + ' dk ' + Math.round(t % 60) + ' sn' : (Math.round(t * 10) / 10) + ' sn'; }
function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
function haptic(ms) { try { A && A.haptic(ms || 12); } catch (e) { /* yok */ } }
function json(s, d) { try { return JSON.parse(s); } catch (e) { return d; } }
function el(html) { const t = document.createElement('template'); t.innerHTML = html.trim(); return t.content.firstElementChild; }
function store(k, v) { try { if (v === undefined) return json(localStorage.getItem('ke_' + k), null); localStorage.setItem('ke_' + k, JSON.stringify(v)); } catch (e) { return null; } }

const ICON = {
  play: '<svg viewBox="0 0 24 24"><path d="M8 5.5v13l10.5-6.5z" fill="currentColor"/></svg>',
  pause: '<svg viewBox="0 0 24 24"><path d="M7 5h3.5v14H7zm6.5 0H17v14h-3.5z" fill="currentColor"/></svg>',
  x: '<svg viewBox="0 0 24 24"><path d="m6.4 5 5.6 5.6L17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4-5.6-5.6L6.4 19 5 17.6l5.6-5.6L5 6.4z" fill="currentColor"/></svg>',
  undo: '<svg viewBox="0 0 24 24"><path d="M12.5 8c-2.6 0-5 1-6.9 2.6L2 7v9h9l-3.6-3.6A8 8 0 0 1 20.2 16l2.4-.8A10.5 10.5 0 0 0 12.5 8z" fill="currentColor"/></svg>',
  redo: '<svg viewBox="0 0 24 24"><path d="M18.4 10.6A10.5 10.5 0 0 0 1.4 15.2l2.4.8A8 8 0 0 1 16.6 12.4L13 16h9V7z" fill="currentColor"/></svg>',
  file: '<svg viewBox="0 0 24 24"><path d="M12 3v10.6A4 4 0 1 0 14 17V7h4V3z" fill="currentColor"/></svg>',
  save: '<svg viewBox="0 0 24 24"><path d="M12 16 7 11l1.4-1.4 2.6 2.6V4h2v8.2l2.6-2.6L17 11zM5 18h14v2H5z" fill="currentColor"/></svg>',
  back: '<svg viewBox="0 0 24 24"><path d="M15.4 5.4 14 4l-8 8 8 8 1.4-1.4L8.8 12z" fill="currentColor"/></svg>',
  start: '<svg viewBox="0 0 24 24"><path d="M6 6h2v12H6zm3.5 6L18 18V6z" fill="currentColor"/></svg>',
  loop: '<svg viewBox="0 0 24 24"><path d="M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2z" fill="currentColor"/></svg>',
  wand: '<svg viewBox="0 0 24 24"><path d="M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8zM19 14l.9 2.1L22 17l-2.1.9L19 20l-.9-2.1L16 17l2.1-.9z" fill="currentColor"/></svg>',
  plus: '<svg viewBox="0 0 24 24"><path d="M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z" fill="currentColor"/></svg>',
};

/* ---------------------------------------------------------------- bildirim */
let toastT = 0;
function toast(msg, ms) {
  const t = $('#toast');
  t.textContent = msg;
  t.classList.add('on');
  clearTimeout(toastT);
  toastT = setTimeout(() => t.classList.remove('on'), ms || 2600);
}
Bus.on('toast', m => toast(m));

/* ---------------------------------------------------------------- alt pencereler */
const Sheets = {
  stack: [],
  open({ title, body, foot, onClose, cls, noClose }) {
    const w = el(`<div class="sheet-wrap"><div class="sheet ${cls || ''}"><div class="grab"></div>
      <div class="sh-h"><h2>${title || ''}</h2>${noClose ? '' : '<button class="x" data-x>' + ICON.x + '</button>'}</div>
      <div class="sh-b"></div>${foot ? '<div class="sh-f"></div>' : ''}</div></div>`);
    const b = $('.sh-b', w);
    if (typeof body === 'string') b.innerHTML = body; else if (body) b.appendChild(body);
    if (foot) { const f = $('.sh-f', w); if (typeof foot === 'string') f.innerHTML = foot; else f.appendChild(foot); }
    const s = { w, body: b, foot: $('.sh-f', w), onClose, noClose, close: () => Sheets.close(s) };
    w.addEventListener('click', e => { if (e.target === w && !noClose) s.close(); });
    const x = $('[data-x]', w); if (x) x.onclick = () => s.close();
    $('#sheets').appendChild(w);
    requestAnimationFrame(() => requestAnimationFrame(() => w.classList.add('in')));
    this.stack.push(s);
    bindRanges(w);
    return s;
  },
  close(s) {
    const i = this.stack.indexOf(s);
    if (i < 0) return;
    this.stack.splice(i, 1);
    s.w.classList.remove('in');
    setTimeout(() => s.w.remove(), 260);
    if (s.onClose) s.onClose();
  },
  top() { return this.stack[this.stack.length - 1]; }
};

/* kaydırıcıların dolgu rengi ve değer göstergesi */
function paintRange(r) {
  const p = (r.value - r.min) / ((r.max - r.min) || 1) * 100;
  r.style.setProperty('--p', p + '%');
  const o = r.dataset.out ? (r.closest('.field, .eq5 > div, .stem') || r.parentNode).querySelector('output') : null;
  if (o) o.textContent = r.dataset.fmt ? FMT[r.dataset.fmt](+r.value) : r.value;
}
const FMT = {
  db: v => (v > 0 ? '+' : '') + (+v).toFixed(1) + ' dB',
  pct: v => Math.round(v * 100) + '%',
  x: v => (+v).toFixed(2) + '×',
  st: v => (v > 0 ? '+' : '') + v + ' yarım ton',
  sec: v => (+v).toFixed(1) + ' sn',
  ms: v => Math.round(v) + ' ms',
  hz: v => v >= 1000 ? (v / 1000).toFixed(1) + ' kHz' : Math.round(v) + ' Hz',
  int: v => String(Math.round(v)),
  f2: v => (+v).toFixed(2),
  lufs: v => v + ' LUFS',
};
function bindRanges(root) {
  $$('input[type=range]', root).forEach(r => {
    if (r._b) return; r._b = 1;
    paintRange(r);
    r.addEventListener('input', () => paintRange(r));
  });
}
/* "label + output + range" kısa yolu */
function slider(id, label, min, max, step, val, f) {
  return `<div class="field"><label>${label}<output></output></label><input type="range" id="${id}" min="${min}" max="${max}" step="${step}" value="${val}" data-out="1" data-fmt="${f || ''}"></div>`;
}
function toggleRow(id, title, sub, on) {
  return `<div class="toggle"><div class="t"><b>${title}</b>${sub ? '<span>' + sub + '</span>' : ''}</div><label class="sw"><input type="checkbox" id="${id}" ${on ? 'checked' : ''}><span></span></label></div>`;
}
function choiceGroup(root, sel, cb) {
  $$(sel, root).forEach(b => b.addEventListener('click', () => {
    $$(sel, root).forEach(x => x.classList.toggle('on', x === b));
    haptic(8);
    cb && cb(b.dataset.v, b);
  }));
}
function val(root, id) { const e = root.querySelector('#' + id); return e.type === 'checkbox' ? e.checked : e.type === 'range' ? +e.value : e.value; }

/* ---------------------------------------------------------------- dosya seçici */
let pickSeq = 0;
const pickWait = {};
function pick(kind, multiple) {
  return new Promise(res => {
    const req = 'p' + (++pickSeq);
    pickWait[req] = res;
    A.pick(req, kind, !!multiple);
  });
}
Bus.on('picked', d => { const f = pickWait[d.req]; delete pickWait[d.req]; if (f) f(d.items || []); });

/* ---------------------------------------------------------------- uzun işler */
const Jobs = {
  w: {},
  running: 0,
  /* işi başlatır; pencere ile ilerleme gösterir. Söz (promise) sonucu döndürür. */
  run(type, args, opt) {
    opt = opt || {};
    return new Promise((resolve, reject) => {
      const id = A.submit(type, JSON.stringify(args || {}));
      if (!id) { reject(new Error('İş başlatılamadı')); return; }
      let sheet = null;
      if (!opt.silent) {
        const body = el(`<div class="job ${opt.indet ? 'indet' : ''}"><div class="ring"><svg viewBox="0 0 120 120"><circle cx="60" cy="60" r="52" stroke="#1f2330" stroke-width="10" fill="none"/>
          <circle class="arc" cx="60" cy="60" r="52" stroke="url(#jg)" stroke-width="10" fill="none" stroke-linecap="round" stroke-dasharray="326.7" stroke-dashoffset="326.7"/>
          <defs><linearGradient id="jg"><stop offset="0" stop-color="#8B5CF6"/><stop offset=".6" stop-color="#FF3D7F"/><stop offset="1" stop-color="#FF7A1A"/></linearGradient></defs></svg>
          <div class="pct">0%</div></div><div class="stage">${esc(opt.stage || 'Hazırlanıyor…')}</div>
          ${opt.note ? '<div class="note">' + opt.note + '</div>' : ''}</div>`);
        sheet = Sheets.open({ title: opt.title || 'İşleniyor', body, foot: '<button class="btn danger" data-c>İptal</button>', noClose: true });
        $('[data-c]', sheet.foot).onclick = () => { A.cancel(id); $('.stage', body).textContent = 'İptal ediliyor…'; };
      }
      this.running++;
      $('#tabs').classList.add('working');
      this.w[id] = {
        sheet, opt,
        upd: (j) => {
          if (sheet) {
            const p = clamp(j.progress || 0, 0, 1);
            $('.arc', sheet.body).style.strokeDashoffset = 326.7 * (1 - p);
            $('.pct', sheet.body).textContent = Math.floor(p * 100) + '%';
            if (j.stage) $('.stage', sheet.body).textContent = j.stage;
          }
          opt.onProgress && opt.onProgress(j);
        },
        end: (j) => {
          this.running--;
          if (sheet) sheet.close();
          if (j.state === 'done') resolve(j.result);
          else { const e = new Error(j.state === 'cancelled' ? 'İptal edildi' : (j.error || 'Hata')); e.cancelled = j.state === 'cancelled'; reject(e); }
        }
      };
    });
  }
};
Bus.on('job', j => {
  const w = Jobs.w[j.id];
  if (!w) return;
  if (j.state === 'progress' || j.state === 'start') w.upd(j);
  else { delete Jobs.w[j.id]; w.end(j); }
});
/* ortak hata gösterimi */
function fail(e) { if (e && e.cancelled) toast('İptal edildi'); else toast((e && e.message) || 'Bir hata oluştu', 4200); }

/* ---------------------------------------------------------------- medya */
const Media = {
  byUri: {},
  add(it) { if (it && it.uri) this.byUri[it.uri] = it; return it; },
  get(uri) {
    if (!this.byUri[uri]) { const d = json(A.describe(uri), null); if (d && d.uri) this.byUri[uri] = d; }
    return this.byUri[uri];
  },
  thumb(it, t, s) { return it ? '/thumb?id=' + encodeURIComponent(it.id) + '&t=' + (+t || 0).toFixed(2) + '&s=' + (s || 160) : ''; }
};

/* ---------------------------------------------------------------- sekmeler */
const Tabs = {
  cur: null, mods: {},
  reg(name, mod) { this.mods[name] = mod; },
  go(name) {
    if (this.cur === name) return;
    const prev = this.mods[this.cur];
    if (prev && prev.hide) prev.hide();
    this.cur = name;
    $$('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === name));
    $$('.view').forEach(v => v.classList.toggle('on', v.id === 'v-' + name));
    const m = this.mods[name];
    if (m && m.show) m.show();
    store('tab', name);
  }
};

/* geri tuşu: önce açık pencere, sonra modülün kendi geri davranışı */
window.__back = function () {
  const s = Sheets.top();
  if (s) { if (!s.noClose) s.close(); return true; }
  const m = Tabs.mods[Tabs.cur];
  if (m && m.back && m.back()) return true;
  return false;
};

/* emin misiniz penceresi */
function confirmSheet(title, text, okLabel, danger) {
  return new Promise(res => {
    let done = false;
    const s = Sheets.open({ title, body: '<p class="mut" style="margin:4px 0 6px">' + text + '</p>', foot: `<button class="btn" data-n>Vazgeç</button><button class="btn ${danger ? 'danger' : 'pri'}" data-y>${okLabel || 'Tamam'}</button>`, onClose: () => { if (!done) res(false); } });
    $('[data-n]', s.foot).onclick = () => s.close();
    $('[data-y]', s.foot).onclick = () => { done = true; res(true); s.close(); };
  });
}

/* dışa aktarılmış dosya için sonuç penceresi */
function resultSheet(title, r, mime) {
  const s = Sheets.open({
    title,
    body: `<div class="center" style="padding:8px 0 4px"><div style="font-size:46px">✅</div><p class="mut">${esc(r.name || '')}<br>Telefonunuzda <b>${mime.startsWith('video') ? 'Filmler' : 'Müzik'} / Koçak Edits</b> klasörüne kaydedildi.</p></div>`,
    foot: '<button class="btn" data-o>Aç</button><button class="btn pri" data-s>Gönder</button>'
  });
  $('[data-o]', s.foot).onclick = () => A.open(r.uri, mime);
  $('[data-s]', s.foot).onclick = () => A.share(r.uri, mime);
}
