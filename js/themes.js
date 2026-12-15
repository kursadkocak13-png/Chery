/* Renk temaları: arayüz vurgu rengi + kadranın NORMAL mod rengi. */
(function () {
  'use strict';

  const THEMES = [
    { id: 'okyanus', name: 'Okyanus Mavisi', color: '#35b8ff' },
    { id: 'kirmizi', name: 'Spor Kırmızı',  color: '#ff4d5e' },
    { id: 'zumrut',  name: 'Zümrüt Yeşil',  color: '#3ddc97' },
    { id: 'amber',   name: 'Amber',         color: '#ffb020' },
    { id: 'ametist', name: 'Ametist',       color: '#a78bfa' },
    { id: 'buz',     name: 'Buz Beyazı',    color: '#dfe7f5' },
  ];

  function load() { try { return localStorage.getItem('t7.theme'); } catch (e) { return null; } }
  function save(id) { try { localStorage.setItem('t7.theme', id); } catch (e) { /* yok say */ } }

  const Themes = {
    list: THEMES,
    current: null,
    apply(id) {
      const t = THEMES.find(x => x.id === id) || THEMES[0];
      this.current = t;
      document.documentElement.style.setProperty('--accent', t.color);
      if (window.Vehicle) Vehicle.MODES.NORMAL.color = t.color;
      save(t.id);
      document.querySelectorAll('[data-theme-id]').forEach(b =>
        b.classList.toggle('on', b.dataset.themeId === t.id));
      return t;
    },
    render(container) {
      container.innerHTML = '';
      THEMES.forEach(t => {
        const b = document.createElement('button');
        b.className = 'swatch';
        b.dataset.themeId = t.id;
        b.title = t.name;
        b.setAttribute('aria-label', t.name);
        b.style.setProperty('--sw', t.color);
        b.addEventListener('click', () => this.apply(t.id));
        container.appendChild(b);
      });
      this.apply(load() || THEMES[0].id);
    },
  };

  window.Themes = Themes;
})();
