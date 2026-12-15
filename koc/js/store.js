/* İçerik Koçu – veriler (yalnızca bu cihazda) ve Android köprüsü */
(function () {
  'use strict';
  const K = (window.K = window.K || {});

  const get = (k, d) => { try { const v = localStorage.getItem('koc.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } };
  const set = (k, v) => { try { localStorage.setItem('koc.' + k, JSON.stringify(v)); } catch (e) { /* yok say */ } };
  K.get = get; K.set = set;

  K.settings = Object.assign({ apiKey: '' }, get('settings', {}));
  K.profile = Object.assign({ name: '', instagram: '', youtube: '', niche: '', audience: '', goals: '', tone: '', frequency: '', igFollowers: '', ytSubs: '', notes: '' }, get('profile', {}));
  K.posts = get('posts', []);
  K.stats = get('stats', []);
  K.chatLog = get('chat', []);

  K.save = {
    settings() { set('settings', K.settings); },
    profile() { set('profile', K.profile); },
    posts() { K.posts.sort((a, b) => (a.when || 9e15) - (b.when || 9e15)); set('posts', K.posts); },
    stats() { K.stats.sort((a, b) => (b.date || '').localeCompare(a.date || '')); set('stats', K.stats); },
    chat() { K.chatLog = K.chatLog.slice(-40); set('chat', K.chatLog); },
  };
  K.uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 6);

  K.statsSummary = function (n) {
    return K.stats.slice(0, n).map(s => {
      const parts = [`${s.date} · ${s.platform} · "${s.title}"`, `izlenme ${s.views || 0}`];
      if (s.likes) parts.push(`beğeni ${s.likes}`);
      if (s.comments) parts.push(`yorum ${s.comments}`);
      if (s.saves) parts.push(`kaydetme ${s.saves}`);
      if (s.shares) parts.push(`paylaşma ${s.shares}`);
      if (s.retention) parts.push(`ort. izlenme %${s.retention}`);
      if (s.follows) parts.push(`+${s.follows} takipçi`);
      if (s.note) parts.push(`not: ${s.note}`);
      return '- ' + parts.join(', ');
    }).join('\n');
  };

  // ---------- Android köprüsü ----------
  const listeners = {};
  K.isAndroid = typeof window.Android !== 'undefined';
  window.__native = { emit(ev, d) { (listeners[ev] || []).forEach(f => { try { f(d); } catch (e) { console.error(e); } }); } };
  K.on = (ev, f) => { (listeners[ev] = listeners[ev] || []).push(f); };
  if (K.isAndroid) document.documentElement.classList.add('is-android');
  K.native = (m, ...a) => (K.isAndroid && typeof window.Android[m] === 'function' ? window.Android[m](...a) : undefined);
})();
