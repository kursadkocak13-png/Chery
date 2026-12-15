/* Borsa Asistanı – arayüz */
(function () {
  'use strict';
  const B = window.B;
  const $ = id => document.getElementById(id);
  const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

  // ---------- Sekmeler ----------
  const tabs = Array.from(document.querySelectorAll('.tabs button'));
  function showTab(name) {
    tabs.forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === name)));
    document.querySelectorAll('.tab').forEach(s => { s.hidden = s.id !== 'tab-' + name; });
    B.store.set('tab', name);
    if (name === 'analiz' && chart) chart.draw();
    window.scrollTo(0, 0);
  }
  tabs.forEach(b => b.addEventListener('click', () => showTab(b.dataset.tab)));

  // Sembol önerileri
  $('sym-list').innerHTML = B.BIST30.map(s => `<option value="${s}">`).join('');

  // ---------- Strateji ayarları ----------
  const params = Object.assign({}, B.DEFAULTS, B.store.get('params', {}));
  const pInputs = Array.from(document.querySelectorAll('[data-p]'));
  function renderParams() {
    pInputs.forEach(i => { i.value = params[i.dataset.p]; });
    document.querySelectorAll('.v-trend').forEach(e => { e.textContent = params.trendLen; });
    document.querySelectorAll('.v-fast').forEach(e => { e.textContent = params.fastLen; });
  }
  pInputs.forEach(i => i.addEventListener('change', () => {
    const v = parseFloat(i.value);
    if (!isNaN(v)) params[i.dataset.p] = v;
    if (params.slowLen <= params.fastLen) params.slowLen = params.fastLen + 10;
    if (params.trendLen <= params.slowLen) params.trendLen = params.slowLen + 50;
    B.store.set('params', params);
    renderParams();
    if (current) analyze(current);
  }));
  $('p-reset').addEventListener('click', () => {
    Object.assign(params, B.DEFAULTS);
    B.store.set('params', params);
    renderParams();
    if (current) analyze(current);
  });
  renderParams();

  // ---------- Analiz ----------
  let chart = null;
  let current = null; // {symbol, bars, ...}
  const aStatus = (m, err) => { $('a-status').textContent = m || ''; $('a-status').classList.toggle('err', !!err); };

  $('sym-form').addEventListener('submit', e => { e.preventDefault(); load($('sym').value, $('range').value); });
  $('range').addEventListener('change', () => { if (current && current.source !== 'CSV') load(current.symbol, $('range').value); });

  async function load(symbol, range) {
    const sym = B.cleanSymbol(symbol);
    if (!sym) { aStatus('Hisse kodu girin (ör. THYAO).', true); $('sym').focus(); return; }
    $('sym').value = sym;
    aStatus(`${sym} verisi getiriliyor…`);
    try {
      const d = await B.fetchBars(sym, range);
      B.store.set('last', { symbol: sym, range });
      analyze(Object.assign({ symbol: sym }, d));
      aStatus(`${d.bars.length} günlük veri · ${B.fmtDate(d.bars[0].t)} – ${B.fmtDate(d.bars[d.bars.length - 1].t)} · ${d.source}`);
    } catch (err) {
      aStatus(err.message, true);
    }
  }

  $('csv').addEventListener('change', async () => {
    const f = $('csv').files[0];
    $('csv').value = '';
    if (!f) return;
    try {
      const d = B.parseCSV(await f.text());
      const guess = B.cleanSymbol((f.name.match(/^([A-Za-z]{3,6})/) || [])[1] || 'CSV');
      $('sym').value = guess;
      analyze(Object.assign({ symbol: guess }, d));
      aStatus(`"${f.name}" · ${d.bars.length} gün · ${B.fmtDate(d.bars[0].t)} – ${B.fmtDate(d.bars[d.bars.length - 1].t)}`);
    } catch (err) {
      aStatus(err.message, true);
    }
  });

  function analyze(d) {
    current = d;
    $('a-result').hidden = false;
    const bars = d.bars;
    if (bars.length < params.trendLen + 20) {
      aStatus(`Strateji için en az ${params.trendLen + 20} günlük veri gerekir (bulunan ${bars.length}). Daha uzun dönem seçin.`, true);
    }
    const bt = B.backtest(bars, params);
    let sig = B.signalToday(bars, params);
    const op = bt.stats.openPosition;
    if (op) {
      // strateji zaten pozisyonda: yeni alım yerine mevcut pozisyonu yönet
      sig = Object.assign({}, sig, {
        state: 'open',
        text: op.partialDone
          ? `Strateji pozisyonda; kârın bir kısmı alındı. Stop ${B.fmt(op.stop)} (başa baş). Kapanış EMA${params.fastLen} (${B.fmt(sig.emaF)}) altına inerse kalanı satılır`
          : `Strateji pozisyonda. Stop ${B.fmt(op.stop)}, hedef ${B.fmt(op.target)}. Kapanış EMA${params.slowLen} altına inerse tamamı satılır`,
      });
    }
    renderSignal(d, sig, bt);
    renderStats(bt, bars);
    renderTrades(bt, bars);
    if (!chart) chart = new B.PriceChart($('chart'));
    const levels = [];
    if (sig.state === 'setup' && !op) {
      levels.push({ price: sig.target, color: '#16a34a', label: 'Hedef' }, { price: sig.entry, color: '#2563eb', label: 'Giriş' }, { price: sig.stop, color: '#dc2626', label: 'Stop' });
    } else if (op) {
      const o = op;
      levels.push({ price: o.entry, color: '#2563eb', label: 'Alış' }, { price: o.stop, color: '#dc2626', label: 'Stop' });
      if (!o.partialDone) levels.push({ price: o.target, color: '#16a34a', label: 'Hedef' });
    }
    chart.set({ bars, ind: bt.ind, trades: bt.trades, levels, params });
    B.drawEquity($('equity'), bars, bt.equity, bt.start, params.capital);
  }

  const STATE = { setup: 'Kurulum', open: 'Pozisyonda', watch: 'Takipte', trend: 'Trend', none: 'Uzak dur' };
  function renderSignal(d, sig, bt) {
    const card = $('signal');
    card.className = 'card signal ' + sig.state;
    $('sig-sym').textContent = d.symbol + (d.name ? ' · ' + d.name : '');
    $('sig-badge').textContent = STATE[sig.state];
    $('sig-badge').className = 'badge ' + sig.state;
    $('sig-price').textContent = B.fmt(sig.close) + ' ₺';
    $('sig-text').textContent = `${B.fmtDate(sig.date)} kapanışına göre: ${sig.text}.`;
    $('sig-plan').hidden = sig.state !== 'setup';
    if (sig.state === 'setup') {
      $('sp-entry').textContent = B.fmt(sig.entry);
      $('sp-stop').textContent = B.fmt(sig.stop) + ` (${B.fmtPct(sig.stop / sig.entry - 1)})`;
      $('sp-target').textContent = B.fmt(sig.target);
      $('sp-r').textContent = String(params.targetR).replace('.', ',');
      $('sp-lot').textContent = sig.shares.toLocaleString('tr-TR');
      $('sp-risk').textContent = B.fmtTL(sig.shares * sig.risk);
    }
    const o = bt.stats.openPosition;
    $('sig-open').textContent = o
      ? `Kurallara göre ${B.fmtDate(d.bars[o.entryI].t)} tarihinde ${B.fmt(o.entry)} ₺'den alınmış olurdu (${o.shares.toLocaleString('tr-TR')} lot kaldı). Bu pozisyonda değilseniz şimdi girmeyin; bir sonraki kurulumu bekleyin.`
      : '';
  }

  function renderStats(bt, bars) {
    const s = bt.stats;
    const st = (label, val, cls) => `<div class="stat"><small>${label}</small><b class="${cls || ''}">${val}</b></div>`;
    const pf = s.profitFactor === Infinity ? '∞' : B.fmt(s.profitFactor, 2);
    let verdict, vcls = '';
    if (s.trades < 15) verdict = `Sadece ${s.trades} işlem var: sonuç istatistiksel olarak güvenilir değil. Daha uzun dönem seçin veya başka hisselerde de test edin.`;
    else if (s.profitFactor < 1) { verdict = 'Bu hissede strateji geçmişte zarar etmiş. Bu hissede uygulamayın ya da ayarları körü körüne iyileştirmeye çalışmayın (geçmişe aşırı uyum riski).'; vcls = 'bad'; }
    else if (s.profitFactor < 1.3) verdict = 'Başa baş civarı: komisyon ve kayma ile kolayca zarara dönebilir.';
    else { verdict = `Geçmişte kârlı görünüyor (her işlemde ortalama ${B.fmt(s.avgR, 2)}R). Yine de en kötü dönemde sermaye %${B.fmt(s.maxDD * 100, 0)} geriledi ve art arda ${s.maxLossStreak} kayıp yaşandı — bunlara psikolojik olarak hazır olun.`; vcls = 'good'; }
    if (s.trades >= 15 && s.totalReturn < s.buyHold) verdict += ` Not: aynı dönemde hisseyi alıp beklemek (${B.fmtPct(s.buyHold, 0)}) daha fazla kazandırmış; ama strateji bu sürenin yalnızca yüzde ${B.fmt(s.exposure * 100, 0)} kadarında piyasadaydı.`;
    $('stats').innerHTML = [
      st('İşlem sayısı', s.trades),
      st('Kazanma oranı', isNaN(s.winRate) ? '–' : '%' + B.fmt(s.winRate * 100, 0)),
      st('Ortalama R', B.fmt(s.avgR, 2), s.avgR > 0 ? 'pos' : 'neg'),
      st('Kâr faktörü', pf, s.profitFactor >= 1 ? 'pos' : 'neg'),
      st('Toplam getiri', B.fmtPct(s.totalReturn, 0), s.totalReturn >= 0 ? 'pos' : 'neg'),
      st('Yıllık (CAGR)', B.fmtPct(s.cagr, 1), s.cagr >= 0 ? 'pos' : 'neg'),
      st('En büyük düşüş', '%' + B.fmt(s.maxDD * 100, 1), 'neg'),
      st('Al-tut getirisi', B.fmtPct(s.buyHold, 0), s.buyHold >= 0 ? 'pos' : 'neg'),
      st('Piyasada kalma', '%' + B.fmt(s.exposure * 100, 0)),
      st('Ort. süre', isNaN(s.avgDays) ? '–' : B.fmt(s.avgDays, 0) + ' gün'),
      st('Art arda kayıp', s.maxLossStreak),
      st('Son sermaye', B.fmtTL(s.finalEquity)),
      `<div class="verdict ${vcls}">${esc(verdict)}</div>`,
    ].join('');
    $('bt-period').textContent = `· ${B.fmt(s.years, 1)} yıl · %${B.fmt(params.riskPct, 1)} risk · TL bazında, enflasyondan arındırılmamış`;
  }

  function renderTrades(bt, bars) {
    const tb = $('tr-table').querySelector('tbody');
    $('tr-count').textContent = bt.trades.length;
    tb.innerHTML = bt.trades.slice().reverse().map(t => `<tr>
      <td>${B.fmtDate(bars[t.entryI].t)}</td><td>${B.fmtDate(bars[t.exitI].t)}</td><td>${t.days}</td>
      <td>${B.fmt(t.entry)}</td><td>${B.fmt(t.exit)}</td>
      <td class="${t.r > 0 ? 'pos' : 'neg'}">${B.fmt(t.r, 2)}</td>
      <td class="${t.pnl > 0 ? 'pos' : 'neg'}">${B.fmtTL(t.pnl)}</td>
      <td class="l">${esc(t.why)}${t.partial ? ' <span class="tag">kısmi</span>' : ''}</td></tr>`).join('');
  }

  $('z-in').addEventListener('click', () => chart && chart.zoom(1 / 1.4));
  $('z-out').addEventListener('click', () => chart && chart.zoom(1.4));

  // ---------- Tarama ----------
  const watchEl = $('watch');
  watchEl.value = B.store.get('watch', B.BIST30.join(', '));
  watchEl.addEventListener('change', () => B.store.set('watch', watchEl.value));
  $('watch-reset').addEventListener('click', () => { watchEl.value = B.BIST30.join(', '); B.store.set('watch', watchEl.value); });
  let scanning = false;
  $('scan').addEventListener('click', async () => {
    if (scanning) { scanning = false; return; }
    const list = Array.from(new Set(watchEl.value.split(/[\s,;]+/).map(B.cleanSymbol).filter(Boolean)));
    if (!list.length) return;
    scanning = true;
    $('scan').textContent = 'Durdur';
    const table = $('scan-table'), tb = table.querySelector('tbody');
    tb.innerHTML = ''; table.hidden = false;
    const rows = [];
    let fails = 0;
    const order = { setup: 0, open: 1, watch: 2, trend: 3, none: 4, err: 5 };
    for (let k = 0; k < list.length && scanning; k++) {
      const sym = list[k];
      $('scan-status').textContent = `${k + 1} / ${list.length} · ${sym}`;
      try {
        const d = await B.fetchBars(sym, '5y');
        let sig = B.signalToday(d.bars, params);
        const bt = B.backtest(d.bars, params);
        if (bt.stats.openPosition) sig = Object.assign({}, sig, { state: 'open' });
        rows.push({ sym, sig, bt });
      } catch (e) {
        fails++;
        rows.push({ sym, err: e.message });
      }
      rows.sort((a, b) => (order[a.err ? 'err' : a.sig.state] - order[b.err ? 'err' : b.sig.state]) || ((a.sig && a.sig.dist) || 0) - ((b.sig && b.sig.dist) || 0));
      tb.innerHTML = rows.map(r => {
        if (r.err) return `<tr><td>${r.sym}</td><td class="l neg" colspan="6">${esc(r.err)}</td></tr>`;
        const s = r.sig, st = r.bt.stats;
        return `<tr class="click" data-sym="${r.sym}">
          <td><b>${r.sym}</b></td><td class="l"><span class="badge ${s.state}">${STATE[s.state]}</span></td>
          <td>${B.fmt(s.close)}</td><td>${s.dist != null ? B.fmtPct(s.dist) : (s.state === 'setup' ? B.fmtPct(s.close / s.emaF - 1) : '–')}</td>
          <td>${s.state === 'setup' ? B.fmt(s.stop) : '–'}</td><td>${s.state === 'setup' ? s.shares.toLocaleString('tr-TR') : '–'}</td>
          <td class="${st.profitFactor >= 1 ? 'pos' : 'neg'}" title="Kâr faktörü ${B.fmt(st.profitFactor, 2)}, ${st.trades} işlem">${st.trades ? B.fmtPct(st.totalReturn, 0) : '–'}</td></tr>`;
      }).join('');
    }
    const setups = rows.filter(r => r.sig && r.sig.state === 'setup').length;
    $('scan-status').textContent = (scanning ? 'Bitti' : 'Durduruldu') + ` · ${setups} kurulum` + (fails ? ` · ${fails} hisse alınamadı` : '');
    scanning = false;
    $('scan').textContent = 'Taramayı başlat';
  });
  $('scan-table').addEventListener('click', e => {
    const tr = e.target.closest('tr[data-sym]');
    if (!tr) return;
    showTab('analiz');
    load(tr.dataset.sym, '5y');
  });

  // ---------- Hesaplayıcı ----------
  const calc = B.store.get('calc', { cap: params.capital, risk: params.riskPct, entry: '', stop: '', fee: params.commission });
  const cIn = { cap: $('c-cap'), risk: $('c-risk'), entry: $('c-entry'), stop: $('c-stop'), fee: $('c-fee') };
  Object.keys(cIn).forEach(k => { cIn[k].value = calc[k]; cIn[k].addEventListener('input', runCalc); });
  function runCalc() {
    Object.keys(cIn).forEach(k => { calc[k] = cIn[k].value; });
    B.store.set('calc', calc);
    const r = B.positionSize({ capital: +calc.cap, riskPct: +calc.risk, entry: +calc.entry, stop: +calc.stop, commission: +calc.fee });
    const out = $('c-out');
    if (r.error) { out.innerHTML = `<p class="hint">${esc(r.error)}</p>`; return; }
    out.innerHTML = `
      <div class="stats">
        <div class="stat"><small>Alınacak lot</small><b class="big">${r.shares.toLocaleString('tr-TR')}</b></div>
        <div class="stat"><small>Pozisyon tutarı</small><b>${B.fmtTL(r.value)}</b></div>
        <div class="stat"><small>Sermayenin</small><b>%${B.fmt(r.pctOfCapital * 100, 1)}</b></div>
        <div class="stat"><small>Stop olursa kayıp</small><b class="neg">${B.fmtTL(r.realRisk)}</b></div>
        <div class="stat"><small>Stop mesafesi</small><b>%${B.fmt(r.stopPct * 100, 1)}</b></div>
        ${r.targets.map(t => `<div class="stat"><small>${t.r}R hedef</small><b class="pos">${B.fmt(t.price)}</b><small>+${B.fmtTL(t.gain)}</small></div>`).join('')}
      </div>
      ${r.capped ? '<p class="warn">Uyarı: Risk hesabı sermayenizden büyük pozisyon gerektiriyordu; lot sermayeyle sınırlandı. Stop çok dar olabilir.</p>' : ''}
      ${r.stopPct > 0.12 ? '<p class="warn">Stop %12\'den uzak: hisse çok oynak ya da stop geniş. Daha küçük pozisyon düşünün.</p>' : ''}
      ${r.shares === 0 ? '<p class="warn">Bu risk ile 1 lot bile alınamıyor.</p>' : ''}`;
  }
  runCalc();

  // ---------- Günlük ----------
  let journal = B.store.get('journal', []);
  $('j-date').value = new Date().toISOString().slice(0, 10);
  $('j-form').addEventListener('submit', e => {
    e.preventDefault();
    const entry = +$('j-entry').value, stop = +$('j-stop').value;
    if (!(stop < entry)) { alert('Stop, alış fiyatının altında olmalı.'); return; }
    journal.unshift({
      id: Date.now().toString(36), sym: B.cleanSymbol($('j-sym').value), date: $('j-date').value,
      qty: Math.floor(+$('j-qty').value), entry, stop, note: $('j-note').value.trim(), exit: null, exitDate: null,
    });
    saveJ();
    ['j-sym', 'j-qty', 'j-entry', 'j-stop', 'j-note'].forEach(id => { $(id).value = ''; });
  });
  function rOf(t) { return t.exit == null ? null : (t.exit - t.entry) / (t.entry - t.stop); }
  function saveJ() { B.store.set('journal', journal); renderJ(); }
  function renderJ() {
    const list = $('j-list');
    $('j-empty').hidden = journal.length > 0;
    list.innerHTML = journal.map(t => {
      const r = rOf(t);
      const pnl = t.exit == null ? null : (t.exit - t.entry) * t.qty;
      return `<li data-id="${t.id}">
        <div><span class="t">${esc(t.sym)}</span> <span class="d">${t.date.split('-').reverse().join('.')} · ${t.qty.toLocaleString('tr-TR')} lot · ${B.fmt(t.entry)} → ${t.exit == null ? 'açık' : B.fmt(t.exit)} · stop ${B.fmt(t.stop)}</span>
          ${t.note ? `<div class="d">${esc(t.note)}</div>` : ''}</div>
        <div class="r ${r == null ? '' : r > 0 ? 'pos' : 'neg'}">${r == null ? '<span class="tag">AÇIK</span>' : B.fmt(r, 2) + 'R<br><small>' + B.fmtTL(pnl) + '</small>'}</div>
        <div class="acts">
          ${t.exit == null ? `<input type="number" step="0.01" min="0" placeholder="Satış fiyatı" aria-label="Satış fiyatı"><button class="ghost small" data-act="close" type="button">Kapat</button>` : ''}
          <button class="link" data-act="del" type="button">Sil</button>
        </div></li>`;
    }).join('');
    const closed = journal.filter(t => t.exit != null);
    const rs = closed.map(rOf);
    const wins = rs.filter(r => r > 0).length;
    const total = closed.reduce((s, t) => s + (t.exit - t.entry) * t.qty, 0);
    const open = journal.filter(t => t.exit == null);
    const openRisk = open.reduce((s, t) => s + (t.entry - t.stop) * t.qty, 0);
    const st = (l, v, c) => `<div class="stat"><small>${l}</small><b class="${c || ''}">${v}</b></div>`;
    $('j-stats').innerHTML = [
      st('Kapanan işlem', closed.length),
      st('Kazanma oranı', closed.length ? '%' + B.fmt(wins / closed.length * 100, 0) : '–'),
      st('Ortalama R', rs.length ? B.fmt(rs.reduce((a, b) => a + b, 0) / rs.length, 2) : '–', rs.length && rs.reduce((a, b) => a + b, 0) > 0 ? 'pos' : ''),
      st('Toplam kâr/zarar', B.fmtTL(total), total >= 0 ? 'pos' : 'neg'),
      st('Açık pozisyon', open.length),
      st('Açık risk', B.fmtTL(openRisk), openRisk > 0 ? 'neg' : ''),
    ].join('');
  }
  $('j-list').addEventListener('click', e => {
    const b = e.target.closest('[data-act]');
    if (!b) return;
    const li = b.closest('li');
    const t = journal.find(x => x.id === li.dataset.id);
    if (!t) return;
    if (b.dataset.act === 'del') {
      if (!confirm(`${t.sym} işlemi silinsin mi?`)) return;
      journal = journal.filter(x => x !== t);
    } else if (b.dataset.act === 'close') {
      const v = parseFloat(li.querySelector('input').value);
      if (!(v > 0)) { li.querySelector('input').focus(); return; }
      t.exit = v; t.exitDate = new Date().toISOString().slice(0, 10);
    }
    saveJ();
  });
  $('j-export').addEventListener('click', () => {
    const rows = [['Hisse', 'Alış tarihi', 'Lot', 'Alış', 'Stop', 'Satış tarihi', 'Satış', 'R', 'Kâr/Zarar', 'Not']];
    journal.slice().reverse().forEach(t => {
      const r = rOf(t);
      rows.push([t.sym, t.date, t.qty, t.entry, t.stop, t.exitDate || '', t.exit == null ? '' : t.exit, r == null ? '' : r.toFixed(2), t.exit == null ? '' : ((t.exit - t.entry) * t.qty).toFixed(2), t.note]);
    });
    const csv = '﻿' + rows.map(r => r.map(v => /[;"\n]/.test(String(v)) ? '"' + String(v).replace(/"/g, '""') + '"' : v).join(';')).join('\n');
    const name = 'islem-gunlugu-' + new Date().toISOString().slice(0, 10) + '.csv';
    if (B.isAndroid && window.Android.saveText) window.Android.saveText(name, 'text/csv', csv);
    else {
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }));
      a.download = name;
      document.body.append(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(a.href), 30000);
    }
  });
  B.on('saved', d => { if (d && d.name) alert('Kaydedildi: ' + d.name); });
  renderJ();

  // ---------- Başlangıç ----------
  showTab(B.store.get('tab', 'analiz'));
  const last = B.store.get('last', null);
  if (last) { $('range').value = last.range; load(last.symbol, last.range); }
  else $('sym').value = 'THYAO';
  window.__borsa = { analyze, load, get current() { return current; }, params };
})();
