/* Borsa Asistanı – "Trendde geri çekilme" stratejisi: geriye dönük test ve bugünkü sinyal
 *
 * Kurallar (günlük mum):
 *  1. Trend: kapanış > EMA(trend) ve EMA(trend) son 10 günde yükselmiş
 *  2. Geri çekilme: son N gün içinde fiyat hızlı ortalamaya (EMA20) değmiş
 *  3. Tetik: yükselen mum (kapanış > açılış), kapanış önceki günün tepesinin ve EMA20'nin üstünde
 *  4. Giriş: ertesi gün açılış
 *  5. Stop: son N günün dibinin biraz altı; risk en az 1 ATR, en çok `atrMult` ATR
 *  6. Çıkış: yarısı `targetR` hedefte (stop başa başa çekilir), kalanı kapanış EMA20 altına inince
 *     ya da stop olunca. Hedef gelmeden kapanış EMA(yavaş)'ın altına inerse tamamı çıkar.
 */
(function () {
  'use strict';
  const B = window.B;

  B.DEFAULTS = {
    capital: 100000,   // ₺
    riskPct: 1,        // işlem başına sermayenin %'si
    trendLen: 200,
    fastLen: 20,
    slowLen: 50,
    lookback: 5,       // geri çekilme ve dip arama penceresi (gün)
    atrLen: 14,
    atrMult: 2.5,      // en geniş stop (ATR)
    targetR: 2,        // kısmi kâr hedefi (risk katı)
    partial: 50,       // hedefte satılan %
    commission: 0.15,  // alış ve satışta ayrı ayrı (%)
  };

  function indicators(bars, p) {
    const c = bars.map(b => b.c);
    return { emaT: B.ema(c, p.trendLen), emaF: B.ema(c, p.fastLen), emaS: B.ema(c, p.slowLen), atr: B.atr(bars, p.atrLen) };
  }
  B.indicators = indicators;

  /** i. günün kapanışında kurulum var mı? → {stop hesapları} veya null */
  function setupAt(bars, ind, i, p) {
    if (i < Math.max(p.trendLen, 11, p.lookback + 1)) return null;
    const b = bars[i], prev = bars[i - 1];
    const { emaT, emaF, atr } = ind;
    if (isNaN(emaT[i]) || isNaN(emaF[i]) || isNaN(atr[i])) return null;
    const trend = b.c > emaT[i] && emaT[i] > emaT[i - 10] && emaF[i] > emaT[i];
    if (!trend) return null;
    let touched = false, low = Infinity;
    for (let k = i - p.lookback + 1; k <= i; k++) {
      if (bars[k].l <= emaF[k] * 1.005) touched = true;
      low = Math.min(low, bars[k].l);
    }
    if (!touched) return null;
    const trigger = b.c > b.o && b.c > prev.h && b.c > emaF[i];
    if (!trigger) return null;
    return { low, atr: atr[i] };
  }

  function stopFor(entry, s, p) {
    let stop = Math.min(s.low * 0.995, entry - 1 * s.atr);
    stop = Math.max(stop, entry - p.atrMult * s.atr);
    return stop;
  }

  B.backtest = function (bars, params) {
    const p = Object.assign({}, B.DEFAULTS, params);
    const ind = indicators(bars, p);
    const fee = p.commission / 100;
    let cash = p.capital;
    let pos = null; // {entryI, entry, stop, risk, shares, initShares, partialDone, realized}
    const trades = [];
    const equity = new Array(bars.length);
    let peak = p.capital, maxDD = 0, daysIn = 0;

    function sell(n, price, i, why) {
      const value = n * price;
      cash += value - value * fee;
      pos.realized += value - value * fee;
      pos.shares -= n;
      pos.exits.push({ i, price, n, why });
      if (pos.shares <= 0) {
        const cost = pos.cost;
        const pnl = pos.realized - cost;
        trades.push({
          entryI: pos.entryI, exitI: i, entry: pos.entry, stop: pos.stop0, shares: pos.initShares,
          exit: pos.realized / pos.initShares / (1 - fee), pnl, r: pnl / (pos.risk * pos.initShares),
          ret: pnl / cost, days: i - pos.entryI + 1, why, exits: pos.exits, partial: pos.partialDone,
        });
        pos = null;
      }
    }

    for (let i = 0; i < bars.length; i++) {
      const b = bars[i];
      // 1) dün kurulum oluştuysa bugün açılışta al
      if (!pos && i > 0) {
        const s = setupAt(bars, ind, i - 1, p);
        if (s) {
          const entry = b.o;
          const stop = stopFor(entry, s, p);
          const risk = entry - stop;
          if (risk > 0) { // aynı gün stop olursa aşağıda zararla kapanır (geleceği bilmeden)
            const eq = cash;
            let shares = Math.floor((eq * p.riskPct / 100) / risk);
            shares = Math.min(shares, Math.floor(eq / (entry * (1 + fee))));
            if (shares > 0) {
              const cost = shares * entry * (1 + fee);
              cash -= cost;
              pos = { entryI: i, entry, stop, stop0: stop, risk, shares, initShares: shares, partialDone: false, realized: 0, cost, exits: [] };
            }
          }
        }
      }
      // 2) açık pozisyonu yönet
      if (pos) {
        daysIn++;
        const target = pos.entry + p.targetR * pos.risk;
        if (b.l <= pos.stop) {
          sell(pos.shares, Math.min(b.o, pos.stop), i, pos.partialDone ? 'Başa baş stop' : 'Stop');
        } else {
          if (!pos.partialDone && b.h >= target && pos.entryI <= i) {
            const n = Math.floor(pos.initShares * p.partial / 100);
            pos.partialDone = true;
            pos.stop = Math.max(pos.stop, pos.entry); // başa baş
            if (n > 0 && n < pos.shares) sell(n, Math.max(b.o, target), i, 'Kısmi hedef');
            else if (n >= pos.shares) sell(pos.shares, Math.max(b.o, target), i, 'Hedef');
          }
          if (pos) {
            if (pos.partialDone && b.c < ind.emaF[i]) sell(pos.shares, b.c, i, 'EMA' + p.fastLen + ' altı');
            else if (!pos.partialDone && b.c < ind.emaS[i]) sell(pos.shares, b.c, i, 'EMA' + p.slowLen + ' altı');
          }
        }
      }
      const eq = cash + (pos ? pos.shares * b.c : 0);
      equity[i] = eq;
      peak = Math.max(peak, eq);
      maxDD = Math.max(maxDD, (peak - eq) / peak);
    }

    // istatistikler
    const n = trades.length;
    const wins = trades.filter(t => t.pnl > 0);
    const losses = trades.filter(t => t.pnl <= 0);
    const gp = wins.reduce((s, t) => s + t.pnl, 0), gl = -losses.reduce((s, t) => s + t.pnl, 0);
    const finalEq = equity[equity.length - 1];
    const start = Math.max(p.trendLen, 11);
    const years = Math.max(0.1, (bars[bars.length - 1].t - bars[Math.min(start, bars.length - 1)].t) / (365.25 * 864e5));
    const bh = bars[bars.length - 1].c / bars[Math.min(start, bars.length - 1)].c - 1;
    // ardışık kayıp
    let streak = 0, maxStreak = 0;
    trades.forEach(t => { streak = t.pnl <= 0 ? streak + 1 : 0; maxStreak = Math.max(maxStreak, streak); });
    const stats = {
      trades: n,
      winRate: n ? wins.length / n : NaN,
      avgR: n ? trades.reduce((s, t) => s + t.r, 0) / n : NaN,
      bestR: n ? Math.max(...trades.map(t => t.r)) : NaN,
      worstR: n ? Math.min(...trades.map(t => t.r)) : NaN,
      profitFactor: gl > 0 ? gp / gl : (gp > 0 ? Infinity : NaN),
      totalReturn: finalEq / p.capital - 1,
      cagr: Math.pow(finalEq / p.capital, 1 / years) - 1,
      maxDD,
      buyHold: bh,
      exposure: daysIn / Math.max(1, bars.length - start),
      avgDays: n ? trades.reduce((s, t) => s + t.days, 0) / n : NaN,
      maxLossStreak: maxStreak,
      years,
      finalEquity: finalEq,
      openPosition: pos ? { entryI: pos.entryI, entry: pos.entry, stop: pos.stop, shares: pos.shares, partialDone: pos.partialDone, target: pos.entry + p.targetR * pos.risk } : null,
    };
    return { trades, equity, stats, ind, params: p, start };
  };

  /** Son günün durumu: {state: 'setup'|'watch'|'trend'|'none', text, entry, stop, target, shares} */
  B.signalToday = function (bars, params) {
    const p = Object.assign({}, B.DEFAULTS, params);
    const ind = indicators(bars, p);
    const i = bars.length - 1;
    const b = bars[i];
    const s = setupAt(bars, ind, i, p);
    const out = { close: b.c, date: b.t, emaF: ind.emaF[i], emaT: ind.emaT[i], atr: ind.atr[i] };
    if (s) {
      const entry = b.c; // yaklaşık: yarın açılış
      const stop = stopFor(entry, s, p);
      const risk = entry - stop;
      const shares = Math.max(0, Math.min(Math.floor((p.capital * p.riskPct / 100) / risk), Math.floor(p.capital / entry)));
      return Object.assign(out, {
        state: 'setup', text: 'Alım kurulumu: bir sonraki seansın açılışında giriş',
        entry, stop, target: entry + p.targetR * risk, risk, shares,
      });
    }
    if (isNaN(ind.emaT[i])) return Object.assign(out, { state: 'none', text: `Yetersiz veri (en az ${p.trendLen + 10} gün gerekir)` });
    const up = b.c > ind.emaT[i] && ind.emaT[i] > ind.emaT[i - 10];
    if (!up) return Object.assign(out, { state: 'none', text: `Trend yok: fiyat EMA${p.trendLen} altında veya ortalama düşüyor – işlem yok` });
    const dist = b.c / ind.emaF[i] - 1;
    if (dist < 0.03) return Object.assign(out, { state: 'watch', text: `Yükselen trend, fiyat EMA${p.fastLen}'ye yakın: tetik mumu bekleniyor`, dist });
    return Object.assign(out, { state: 'trend', text: `Yükselen trend ama fiyat EMA${p.fastLen}'den %${(dist * 100).toFixed(1)} uzakta: geri çekilme bekleniyor`, dist });
  };

  /** Pozisyon hesaplayıcı */
  B.positionSize = function ({ capital, riskPct, entry, stop, commission = 0.15 }) {
    const fee = commission / 100;
    const risk1 = entry - stop;
    if (!(capital > 0) || !(entry > 0) || !(stop > 0)) return { error: 'Sermaye, giriş ve stop fiyatını girin.' };
    if (risk1 <= 0) return { error: 'Stop, giriş fiyatının altında olmalı.' };
    const riskTL = capital * riskPct / 100;
    let shares = Math.floor(riskTL / (risk1 + entry * fee * 2));
    let capped = false;
    const maxShares = Math.floor(capital / (entry * (1 + fee)));
    if (shares > maxShares) { shares = maxShares; capped = true; }
    const value = shares * entry;
    return {
      shares, value, capped,
      realRisk: shares * (risk1 + entry * fee * 2),
      pctOfCapital: value / capital,
      stopPct: risk1 / entry,
      targets: [1, 2, 3].map(r => ({ r, price: entry + r * risk1, gain: shares * r * risk1 })),
    };
  };
})();
