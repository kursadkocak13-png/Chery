/* Auto Cut: klipleri ve müziği seçin, yapay zekâ videoyu kendisi kurgulasın */
'use strict';

const AC_STYLES = [
  ['dinamik', '⚡', 'Dinamik', 'Hızlı kesimler, ritim zıplamaları, flaşlar'],
  ['sinematik', '🎬', 'Sinematik', 'Ağır çekim, yumuşak geçiş, sinema bantları'],
  ['vlog', '📹', 'Vlog', 'Konuşmalar korunur, boşluklar kesilir'],
  ['hikaye', '📖', 'Hikâye', 'Sakin akış, sıcak renkler, Ken Burns'],
];

const AutoCutUI = {
  items: [], music: null, style: 'dinamik', target: 0, aspect: '9:16', title: '',

  open() {
    const s = Sheets.open({
      title: '✦ Auto Cut',
      body: `<p class="mut small" style="margin-top:0">Yapay zekâ her kareyi netlik, hareket, renk, yüz ve sahne değişimine göre puanlar; en iyi anları müziğin ritmine göre keser ve kurgular. Tamamen telefonunuzda çalışır.</p>
        <div class="lbl">1 · Videolar ve fotoğraflar</div><div class="media-grid" id="ac-m"></div>
        <div class="lbl" style="margin-top:14px">2 · Müzik (isteğe bağlı)</div><div id="ac-mu"></div>
        <div class="lbl" style="margin-top:14px">3 · Stil</div>
        <div class="choices" id="ac-s">${AC_STYLES.map(x => `<button class="choice ${x[0] === this.style ? 'on' : ''}" data-v="${x[0]}"><span class="em">${x[1]}</span><b>${x[2]}</b><span>${x[3]}</span></button>`).join('')}</div>
        <div class="lbl" style="margin-top:14px">4 · Süre</div>
        <div class="chips" id="ac-t">${[[0, 'Otomatik'], [15, '15 sn'], [30, '30 sn'], [60, '1 dk'], [90, '1.5 dk']].map(x => `<button class="chip ${x[0] === this.target ? 'on' : ''}" data-v="${x[0]}">${x[1]}</button>`).join('')}</div>
        <div class="lbl" style="margin-top:12px">Format</div>
        <div class="chips" id="ac-a">${[['9:16', '9:16 Reels/TikTok'], ['16:9', '16:9 YouTube'], ['1:1', '1:1 Kare'], ['4:5', '4:5 Gönderi']].map(x => `<button class="chip ${x[0] === this.aspect ? 'on' : ''}" data-v="${x[0]}">${x[1]}</button>`).join('')}</div>
        <div class="field"><label>Başlık yazısı (isteğe bağlı)</label><input type="text" id="ac-ti" placeholder="ör. Yaz 2026" value="${esc(this.title)}"></div>`,
      foot: `<button class="btn pri" data-go style="height:52px">${ICON.wand} Videoyu oluştur</button>`
    });
    this.s = s;
    this.renderMedia(); this.renderMusic();
    choiceGroup(s.body, '#ac-s .choice', v => { this.style = v; });
    choiceGroup(s.body, '#ac-t .chip', v => { this.target = +v; });
    choiceGroup(s.body, '#ac-a .chip', v => { this.aspect = v; });
    $('#ac-ti', s.body).oninput = e => { this.title = e.target.value; };
    $('[data-go]', s.foot).onclick = () => this.run();
  },
  renderMedia() {
    const h = $('#ac-m', this.s.body);
    h.innerHTML = this.items.map((it, i) => `<div class="mg" style="background-image:url('${it.type === 'image' ? it.url : Media.thumb(it, Math.min(1, (it.dur || 0) / 2), 200)}')">
      <span class="n">${i + 1}</span><button class="rm" data-i="${i}">✕</button>${it.dur ? '<span class="d">' + fmt(it.dur) + '</span>' : ''}</div>`).join('') + `<button class="mg add" id="ac-add">＋</button>`;
    $$('.rm', h).forEach(b => b.onclick = () => { this.items.splice(+b.dataset.i, 1); this.renderMedia(); });
    $('#ac-add', h).onclick = async () => {
      const it = await pick('visual', true);
      it.forEach(x => { if (!this.items.find(y => y.uri === x.uri)) this.items.push(Media.add(x)); });
      this.renderMedia();
    };
  },
  renderMusic() {
    const h = $('#ac-mu', this.s.body), m = this.music;
    h.innerHTML = m ? `<div class="row card" style="padding:10px 12px"><span style="font-size:20px">🎵</span><b class="grow ell">${esc(m.name)}</b><button class="btn sm" id="ac-mc">Değiştir</button><button class="ibtn" id="ac-mx" style="width:36px;height:36px">${ICON.x}</button></div>`
      : `<button class="btn block" id="ac-mc">🎵 Müzik seç</button><p class="mut small" style="margin:6px 2px 0">Müzik seçerseniz kesimler vuruşlara oturur ve şarkının en hareketli bölümü kullanılır.</p>`;
    $('#ac-mc', h).onclick = async () => { const it = await pick('audio', false); if (it.length) { this.music = Media.add(it[0]); this.renderMusic(); } };
    const x = $('#ac-mx', h); if (x) x.onclick = () => { this.music = null; this.renderMusic(); };
  },
  async run() {
    if (!this.items.length) { toast('En az bir video veya fotoğraf ekleyin'); return; }
    const req = { clips: this.items.map(it => ({ uri: it.uri, type: it.type })), style: this.style, aspect: this.aspect, target: this.target, title: this.title.trim() };
    if (this.music) req.music = { uri: this.music.uri, name: this.music.name.replace(/\.[^.]+$/, '') };
    this.s.close();
    Video.pause();
    try {
      const tl = await Jobs.run('autocut', req, { title: '✦ Yapay zekâ kurguluyor', stage: 'Klipler analiz ediliyor…', note: 'Her klip karelere ayrılıp puanlanıyor. Klip sayısına göre 10 saniye ile birkaç dakika sürer.' });
      haptic(60);
      const rep = tl.report;
      tl.name = 'Auto Cut · ' + styleName(this.style);
      Video.loadTimeline(tl, rep);
    } catch (e) { fail(e); }
  }
};
