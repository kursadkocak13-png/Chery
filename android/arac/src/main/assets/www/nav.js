/* Koçak Drive navigasyon çekirdeği: adres arama (OpenStreetMap Nominatim), rota (OSRM),
 * rota üzerinde ilerleme ve Türkçe yön tarifi. Ana ekran ve gösterge ortak kullanır. */
(function () {
  'use strict';
  const R = 6371000, rad = d => d * Math.PI / 180;
  function dist(a, b, c, d) { // iki nokta arası metre (haversine)
    const x = rad(c - a), y = rad(d - b);
    const h = Math.sin(x / 2) ** 2 + Math.cos(rad(a)) * Math.cos(rad(c)) * Math.sin(y / 2) ** 2;
    return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
  }
  function bearing(a, b, c, d) {
    const y = Math.sin(rad(d - b)) * Math.cos(rad(c));
    const x = Math.cos(rad(a)) * Math.sin(rad(c)) - Math.sin(rad(a)) * Math.cos(rad(c)) * Math.cos(rad(d - b));
    return (Math.atan2(y, x) * 180 / Math.PI + 360) % 360;
  }

  const ARROW = { left: '←', right: '→', 'slight left': '↖', 'slight right': '↗', 'sharp left': '↙', 'sharp right': '↘', straight: '↑', uturn: '⤺' };
  const YON = { left: 'sola', right: 'sağa', 'slight left': 'hafif sola', 'slight right': 'hafif sağa', 'sharp left': 'keskin sola', 'sharp right': 'keskin sağa', straight: 'düz', uturn: 'U dönüşü yapın' };
  const sira = n => ['', 'birinci', 'ikinci', 'üçüncü', 'dördüncü', 'beşinci', 'altıncı', 'yedinci', 'sekizinci'][n] || n + '.';

  /** OSRM adımını Türkçe cümleye çevirir */
  function text(st) {
    const m = st.maneuver || {}, mod = m.modifier || 'straight', yol = st.name ? ' ' + st.name + (st.ref ? ' (' + st.ref + ')' : '') : '';
    const t = m.type;
    if (t === 'depart') return 'Yola çıkın' + (yol ? ',' + yol + ' üzerinde ilerleyin' : '');
    if (t === 'arrive') return 'Varış noktasına ulaştınız';
    if (t === 'roundabout' || t === 'rotary' || t === 'roundabout turn') return 'Döner kavşakta ' + sira(m.exit || 1) + ' çıkıştan çıkın' + (yol ? ',' + yol : '');
    if (t === 'exit roundabout' || t === 'exit rotary') return 'Kavşaktan çıkın' + (yol ? ',' + yol : '');
    if (mod === 'uturn') return 'U dönüşü yapın';
    if (t === 'merge') return (mod.includes('left') ? 'Sola' : mod.includes('right') ? 'Sağa' : '') + ' katılın' + (yol ? ',' + yol : '');
    if (t === 'on ramp') return 'Bağlantı yoluna ' + (YON[mod] || '') + ' girin' + (yol ? ',' + yol : '');
    if (t === 'off ramp') return 'Çıkıştan ' + (YON[mod] || '') + ' çıkın' + (yol ? ',' + yol : '');
    if (t === 'fork') return 'Yol ayrımında ' + (mod.includes('left') ? 'soldan' : 'sağdan') + ' devam edin' + (yol ? ',' + yol : '');
    if (t === 'end of road') return 'Yolun sonunda ' + (YON[mod] || '') + ' dönün' + (yol ? ',' + yol : '');
    if (t === 'continue' || t === 'new name' || mod === 'straight') return 'Düz devam edin' + (yol ? ',' + yol : '');
    return (YON[mod] ? YON[mod][0].toUpperCase() + YON[mod].slice(1) + ' dönün' : 'Devam edin') + (yol ? ',' + yol + ' yoluna' : '');
  }
  function arrow(st) {
    const m = st.maneuver || {};
    if (m.type === 'arrive') return '🏁';
    if (/roundabout|rotary/.test(m.type)) return '⟳';
    return ARROW[m.modifier] || '↑';
  }

  async function search(q, near) {
    let u = 'https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=0&limit=8&accept-language=tr&q=' + encodeURIComponent(q);
    if (near && near.lat != null) u += '&viewbox=' + (near.lon - 1) + ',' + (near.lat + 1) + ',' + (near.lon + 1) + ',' + (near.lat - 1);
    const r = await fetch(u, { headers: { 'Accept': 'application/json' } });
    if (!r.ok) throw new Error('Arama hatası (' + r.status + ')');
    const a = await r.json();
    return a.map(x => {
      const parts = String(x.display_name).split(',');
      return { name: (x.name || parts[0]).trim(), addr: parts.slice(1, 4).join(',').trim(), lat: +x.lat, lon: +x.lon,
        km: near && near.lat != null ? dist(near.lat, near.lon, +x.lat, +x.lon) / 1000 : null };
    });
  }

  async function route(from, to) {
    const u = 'https://router.project-osrm.org/route/v1/driving/' + from.lon + ',' + from.lat + ';' + to.lon + ',' + to.lat + '?overview=full&geometries=geojson&steps=true';
    const r = await fetch(u);
    if (!r.ok) throw new Error('Rota sunucusu cevap vermedi (' + r.status + ')');
    const j = await r.json();
    if (j.code !== 'Ok' || !j.routes || !j.routes.length) throw new Error('Rota bulunamadı');
    const rt = j.routes[0];
    const coords = rt.geometry.coordinates.map(c => [Math.round(c[1] * 1e5) / 1e5, Math.round(c[0] * 1e5) / 1e5]);
    // her noktaya kadar birikmiş mesafe
    const cum = [0];
    for (let i = 1; i < coords.length; i++) cum.push(cum[i - 1] + dist(coords[i - 1][0], coords[i - 1][1], coords[i][0], coords[i][1]));
    const steps = [];
    let ci = 0;
    rt.legs[0].steps.forEach(s => {
      const [lon, lat] = s.maneuver.location;
      // manevra noktasına en yakın rota noktası (ileriye doğru arar)
      let best = ci, bd = 1e12;
      for (let i = ci; i < Math.min(coords.length, ci + 3000); i++) { const d = dist(lat, lon, coords[i][0], coords[i][1]); if (d < bd) { bd = d; best = i; } if (d > bd + 2000) break; }
      ci = best;
      steps.push({ i: best, text: text(s), arrow: arrow(s), name: s.name || '', type: s.maneuver.type });
    });
    return { to: { name: to.name || 'Hedef', lat: to.lat, lon: to.lon }, coords, cum, steps, dist: rt.distance, dur: rt.duration, t: Date.now() };
  }

  /** Mevcut konuma göre rota ilerlemesi */
  function progress(rt, lat, lon, hint) {
    const c = rt.coords;
    let best = 0, bd = 1e12;
    const from = Math.max(0, (hint || 0) - 50), to = hint != null ? Math.min(c.length, hint + 400) : c.length;
    for (let i = from; i < to; i++) { const d = dist(lat, lon, c[i][0], c[i][1]); if (d < bd) { bd = d; best = i; } }
    if (bd > 200 && hint != null) return progress(rt, lat, lon, null); // geniş arama
    const total = rt.cum[rt.cum.length - 1];
    const here = rt.cum[best];
    const remain = Math.max(0, total - here);
    let s = rt.steps.findIndex(x => x.i > best + 1);
    if (s < 0) s = rt.steps.length - 1;
    const st = rt.steps[s];
    const toNext = Math.max(0, rt.cum[st.i] - here);
    const eta = rt.dur * (remain / Math.max(1, total));
    const ahead = c[Math.min(c.length - 1, best + 1)];
    return { idx: best, off: bd, remain, eta, step: s, next: st, toNext, after: rt.steps[s + 1] || null, routeBearing: bearing(c[best][0], c[best][1], ahead[0], ahead[1]), arrived: remain < 30 };
  }

  const fmtDist = m => m >= 1000 ? (m / 1000).toFixed(m >= 10000 ? 0 : 1).replace('.', ',') + ' km' : (m >= 100 ? Math.round(m / 10) * 10 : Math.round(m)) + ' m';
  const fmtTime = s => { const m = Math.round(s / 60); return m >= 60 ? Math.floor(m / 60) + ' sa ' + (m % 60) + ' dk' : m + ' dk'; };
  const fmtEta = s => { const d = new Date(Date.now() + s * 1000); return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); };

  window.Nav = { dist, bearing, search, route, progress, fmtDist, fmtTime, fmtEta };
  window.NAV_TILES = { url: 'https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', opt: { subdomains: 'abcd', maxZoom: 19, attribution: '© OpenStreetMap © CARTO' } };
})();
