/* Uygulama başlangıcı */
'use strict';
(function () {
  $$('#tabs button').forEach(b => b.onclick = () => { haptic(8); Tabs.go(b.dataset.tab); });
  Tabs.reg('separate', Separate); Tabs.reg('studio', Studio); Tabs.reg('record', Record); Tabs.reg('video', Video);
  [Separate, Studio, Record, Video].forEach(m => { try { m.init(); } catch (e) { console.error(e); } });
  $('#topAuto').onclick = () => { haptic(10); Tabs.go('video'); AutoCutUI.open(); };
  // başka uygulamadan paylaşılan dosya
  Bus.on('shared', it => {
    Media.add(it);
    if (it.type === 'video' || it.type === 'image') {
      const s = Sheets.open({ title: 'Paylaşılan dosya', body: '<p class="mut">' + esc(it.name) + '</p>', foot: '<button class="btn" data-a>Sesini düzenle</button><button class="btn pri" data-v>Video projesine ekle</button>' });
      $('[data-a]', s.foot).onclick = () => { s.close(); Tabs.go('studio'); Jobs.run('load', { uri: it.uri, name: it.name.replace(/\.[^.]+$/, '') }, { title: 'Açılıyor' }).then(() => Studio.refresh(), fail); };
      $('[data-v]', s.foot).onclick = () => { s.close(); if (!Video.P) Video.P = newProject(); Video.P.clips.push(clipFrom(it)); Tabs.go('video'); Video.editor(); };
    } else {
      const s = Sheets.open({ title: 'Paylaşılan ses', body: '<p class="mut">' + esc(it.name) + '</p>', foot: '<button class="btn" data-s>Kanallara ayır</button><button class="btn pri" data-a>Stüdyoda aç</button>' });
      $('[data-s]', s.foot).onclick = () => { s.close(); Separate.song = it; Tabs.go('separate'); Separate.render(); };
      $('[data-a]', s.foot).onclick = () => { s.close(); Tabs.go('studio'); Jobs.run('load', { uri: it.uri, name: it.name.replace(/\.[^.]+$/, '') }, { title: 'Açılıyor' }).then(() => Studio.refresh(), fail); };
    }
  });
  // devam eden iş varsa sekme işareti
  Bus.on('job', j => { $('#tabs').classList.toggle('working', Jobs.running > 0); });
  Tabs.go(store('tab') || 'separate');
})();
