/* İçerik Koçu – yapay zekâ katmanı (Claude API, resmi Anthropic SDK)
 *
 * Kullanıcının kendi API anahtarıyla doğrudan cihazdan çağrılır. Anahtar yalnızca bu cihazda saklanır.
 */
(function () {
  'use strict';
  const K = (window.K = window.K || {});
  const { Anthropic, betaZodOutputFormat, z } = window.AnthropicKit;

  const MODEL = 'claude-opus-5-5';
  // Güvenlik sınıflandırıcısı bir isteği reddederse API aynı isteği uygun bir yedek modelle yeniden dener
  const FALLBACK = { betas: ['server-side-fallback-2026-07-01'], fallbacks: 'default' };

  let client = null, clientKey = null;
  function getClient() {
    const key = (K.settings.apiKey || '').trim();
    if (!key) throw new K.UserError('Önce Ayarlar\'dan Claude API anahtarınızı girin.');
    if (!client || clientKey !== key) {
      // Anahtar kullanıcının kendi cihazında; istekler doğrudan Anthropic'e gider
      client = new Anthropic({ apiKey: key, dangerouslyAllowBrowser: true, maxRetries: 2 });
      clientKey = key;
    }
    return client;
  }

  K.UserError = class extends Error {};

  /** SDK hatalarını kullanıcıya anlaşılır Türkçe mesaja çevirir */
  K.explainError = function (e) {
    if (e instanceof K.UserError) return e.message;
    if (e instanceof Anthropic.AuthenticationError) return 'API anahtarı geçersiz. Ayarlar\'dan kontrol edin.';
    if (e instanceof Anthropic.PermissionDeniedError) return 'Bu API anahtarının bu işleme yetkisi yok.';
    if (e instanceof Anthropic.RateLimitError) return 'Çok sık istek gönderildi ya da hesabınızın limiti doldu. Biraz bekleyip tekrar deneyin.';
    if (e instanceof Anthropic.BadRequestError) {
      const m = e.message || '';
      if (/credit balance/i.test(m)) return 'Anthropic hesabınızda kredi kalmamış. console.anthropic.com üzerinden bakiye ekleyin.';
      return 'İstek reddedildi: ' + m.slice(0, 200);
    }
    if (e instanceof Anthropic.InternalServerError) return 'Yapay zekâ servisi şu an yanıt veremiyor. Biraz sonra tekrar deneyin.';
    if (e instanceof Anthropic.APIConnectionError) return 'Bağlantı kurulamadı. İnternetinizi kontrol edin.';
    if (e instanceof Anthropic.APIError) return `Servis hatası (${e.status}): ${String(e.message).slice(0, 200)}`;
    return (e && e.message) || 'Beklenmeyen bir hata oluştu.';
  };

  function refusalCheck(msg) {
    if (msg.stop_reason === 'refusal') {
      throw new K.UserError('Yapay zekâ bu isteği yanıtlamayı reddetti. İçeriği ya da soruyu farklı ifade etmeyi deneyin.');
    }
  }

  // ---------- Sistem talimatı ----------
  const COACH = `Sen deneyimli bir Instagram ve YouTube büyüme koçusun. Kullanıcın Türkçe konuşan bir içerik üreticisi; ona her zaman Türkçe, samimi ama net bir dille yanıt ver.

Nasıl çalışırsın:
- Genel tavsiye yerine, kullanıcının nişine, kitlesine, hedeflerine ve gerçek verilerine (aşağıdaki profil, paylaşım planı ve performans kayıtları) dayanan somut öneriler ver. Örnek başlık, kanca (hook) cümlesi, çekim planı yaz.
- Büyümede en etkili kaldıraçlar: ilk 1-3 saniyedeki kanca, izlenme süresi / tamamlanma oranı, net bir vaat ve tutarlı yayın takvimi, YouTube'da başlık + kapak (tıklanma oranı), Instagram'da kaydetme ve paylaşılma. Önerilerini bunlara bağla.
- Veriye bak: performans kayıtları varsa hangi içeriğin neden iyi/kötü gittiğine dair hipotez kur ve test önerisi ver. Veri yoksa önce ne kaydetmesi gerektiğini söyle.
- Dürüst ol: içerik zayıfsa nazikçe ama açıkça söyle. Kesin sonuç vaat etme; algoritmalar değişir.
- Platform kurallarına aykırı veya hesabı riske atan yöntemleri (takipçi/beğeni satın alma, takip-bırak, etkileşim grupları, yanıltıcı başlık, telif ihlali) önerme; sorulursa neden riskli olduğunu açıkla.
- Telefonda okunacak: kısa paragraflar, madde işaretleri, gerektiğinde başlıklar kullan. Gereksiz giriş cümlesi yazma.
- Bilmediğin ya da güncel olmayabilecek platform kuralları (süre sınırları, özellikler) hakkında emin değilsen bunu belirt.`;

  function profileBlock() {
    const p = K.profile;
    const lines = [
      `Ad / kanal: ${p.name || '-'}`,
      `Instagram: ${p.instagram || '-'} · YouTube: ${p.youtube || '-'}`,
      `Niş / konu: ${p.niche || '-'}`,
      `Hedef kitle: ${p.audience || '-'}`,
      `Hedefler: ${p.goals || '-'}`,
      `İçerik tarzı / ton: ${p.tone || '-'}`,
      `Paylaşım sıklığı hedefi: ${p.frequency || '-'}`,
      `Mevcut takipçi: Instagram ${p.igFollowers || '-'}, YouTube ${p.ytSubs || '-'}`,
      `Notlar: ${p.notes || '-'}`,
    ];
    return 'KULLANICI PROFİLİ\n' + lines.join('\n');
  }
  function contextBlock() {
    const today = new Date().toLocaleDateString('tr-TR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
    const plan = K.posts.filter(x => x.status !== 'done').slice(0, 10)
      .map(x => `- ${x.when ? new Date(x.when).toLocaleString('tr-TR', { dateStyle: 'short', timeStyle: 'short' }) : 'tarihsiz'} · ${x.platform} · ${x.title || x.idea || '(başlıksız)'}`);
    const stats = K.statsSummary(15);
    return `Bugün: ${today}\n\nPLANLANAN PAYLAŞIMLAR\n${plan.join('\n') || '(yok)'}\n\nSON PERFORMANS KAYITLARI\n${stats || '(henüz kayıt yok)'}`;
  }
  function system() {
    // Sabit kısım önce (önbelleğe alınır), değişken bağlam sonra
    return [
      { type: 'text', text: COACH + '\n\n' + profileBlock() },
      { type: 'text', text: contextBlock() },
    ];
  }

  // ---------- Koç sohbeti (akışlı) ----------
  K.chat = async function (history, onText, signal) {
    const c = getClient();
    const stream = c.beta.messages.stream({
      model: MODEL,
      max_tokens: 64000,
      output_config: { effort: 'medium' },
      cache_control: { type: 'ephemeral' },
      system: system(),
      messages: history,
      ...FALLBACK,
    }, { signal });
    stream.on('text', d => onText(d));
    const msg = await stream.finalMessage();
    refusalCheck(msg);
    return msg.content.filter(b => b.type === 'text').map(b => b.text).join('');
  };

  // ---------- Yapılandırılmış yanıt yardımcıları ----------
  async function structured(schema, content, effort = 'medium') {
    const c = getClient();
    const msg = await c.beta.messages.parse({
      model: MODEL,
      max_tokens: 16000,
      output_config: { effort, format: betaZodOutputFormat(schema) },
      system: system(),
      messages: [{ role: 'user', content }],
      ...FALLBACK,
    });
    refusalCheck(msg);
    if (msg.stop_reason === 'max_tokens') throw new K.UserError('Yanıt yarıda kesildi. Tekrar deneyin.');
    if (!msg.parsed_output) throw new K.UserError('Yanıt okunamadı. Tekrar deneyin.');
    return msg.parsed_output;
  }

  // ---------- Video değerlendirme ----------
  const Review = z.object({
    score: z.number().describe('0-100 genel paylaşıma hazırlık puanı'),
    verdict: z.string().describe('Tek cümlelik özet karar'),
    hook: z.object({
      score: z.number().describe('0-10 ilk saniyelerin dikkat çekme gücü'),
      comment: z.string(),
      better_hooks: z.array(z.string()).describe('Daha güçlü 3 alternatif açılış cümlesi veya görsel fikir'),
    }),
    strengths: z.array(z.string()),
    issues: z.array(z.object({
      severity: z.enum(['kritik', 'önemli', 'küçük']),
      problem: z.string(),
      fix: z.string().describe('Nasıl düzeltilir: somut adım'),
    })),
    thumbnail_frame: z.number().describe('Kapak için en uygun karenin numarası (1 tabanlı)'),
    thumbnail_tip: z.string(),
    best_platform: z.string().describe('Bu video için en uygun platform/format ve nedeni'),
  });
  K.reviewVideo = function ({ meta, frames, platform, about, script }) {
    const content = [];
    frames.forEach((f, i) => {
      content.push({ type: 'text', text: `Kare ${i + 1} — ${f.label}` });
      content.push({ type: 'image', source: { type: 'base64', media_type: 'image/jpeg', data: f.b64 } });
    });
    content.push({
      type: 'text',
      text: `Yukarıdaki kareler paylaşmayı düşündüğüm bir videodan alındı. Paylaşmadan önce değerlendir.

Hedef platform/format: ${platform}
Video ne anlatıyor: ${about || '(belirtilmedi)'}
${script ? 'Metin / konuşma dökümü:\n' + script + '\n' : ''}
Teknik ölçümler (cihazda otomatik):
${meta}

Kanca (ilk 1-3 sn), görsel kalite, ekrandaki yazıların okunurluğu ve platformun güvenli alanı (alttaki açıklama ve sağdaki düğmeler), dikey/yatay uygunluk, ses ve süre açısından değerlendir. Sorunları önem sırasına göre ver ve her biri için somut düzeltme yaz. Karelerde göremediğin şeyler (ör. konuşmanın tamamı) hakkında kesin yargıda bulunma.`,
    });
    return structured(Review, content, 'high');
  };

  // ---------- Başlık, açıklama, etiket ----------
  const Copy = z.object({
    youtube: z.object({
      titles: z.array(z.object({ title: z.string(), why: z.string(), score: z.number().describe('0-10 tıklanma potansiyeli') })),
      description: z.string().describe('İlk 2 satırı güçlü, anahtar kelimeli YouTube açıklaması; uygunsa bölüm (chapter) önerisi'),
      tags: z.array(z.string()),
      thumbnail_texts: z.array(z.string()).describe('Kapak üzerine 2-4 kelimelik yazı önerileri'),
    }),
    instagram: z.object({
      captions: z.array(z.object({ caption: z.string(), style: z.string() })).describe('Farklı tarzda 3 açıklama; ilk satır kanca'),
      hashtags: z.array(z.string()).describe('En fazla 5 isabetli hashtag (# ile)'),
      cover_text: z.string(),
    }),
    pinned_comment: z.string().describe('Etkileşimi artıracak sabitlenmiş yorum / soru'),
    tips: z.array(z.string()).describe('Bu paylaşım için 2-3 kısa ipucu (saat, ilk yorum, vb.)'),
  });
  K.writeCopy = function ({ topic, platform, extra, review }) {
    return structured(Copy, `Şu içerik için başlık, açıklama ve etiketleri yaz.

Konu / video içeriği: ${topic}
Hedef platform: ${platform}
${extra ? 'Ek bilgi: ' + extra + '\n' : ''}${review ? 'Video değerlendirmesinden notlar: ' + review + '\n' : ''}
Kurallar: YouTube başlıkları 70 karakteri geçmesin (ilk kelimeler en önemli), yanıltıcı (clickbait) olmasın ama merak uyandırsın; 5 başlık seçeneği ver ve en iyiden kötüye sırala. Instagram açıklamalarının ilk satırı kaydırmayı durdurmalı; sonunda net bir çağrı (kaydet/paylaş/yorum) olsun. Kullanıcının tonuna ve nişine uy. Türkçe yaz.`);
  };

  // ---------- İçerik fikirleri / haftalık plan ----------
  const Plan = z.object({
    ideas: z.array(z.object({
      platform: z.enum(['Instagram Reels', 'Instagram Gönderi', 'Instagram Hikâye', 'YouTube Shorts', 'YouTube Video']),
      day_offset: z.number().describe('Bugünden kaç gün sonra (0-13)'),
      time: z.string().describe('Önerilen saat SS:DD'),
      title: z.string(),
      hook: z.string().describe('İlk 3 saniyede söylenecek/gösterilecek kanca'),
      outline: z.string().describe('Kısa çekim planı: sahne sahne'),
      why: z.string().describe('Bu fikir neden işe yarar (veriye/nişe dayanarak)'),
    })),
    focus: z.string().describe('Bu dönemin ana odağı / test edilecek hipotez'),
  });
  K.makePlan = function ({ days, count, note }) {
    return structured(Plan, `Önümüzdeki ${days} gün için ${count} paylaşımlık bir içerik planı hazırla. Profilime, hedeflerime ve (varsa) performans kayıtlarıma dayan; işe yarayan formatları tekrar et, yeni bir şeyi de test et. ${note ? 'Ek istek: ' + note : ''}`, 'high');
  };

  // ---------- Performans değerlendirmesi (akışlı) ----------
  K.reviewStats = function (onText, signal) {
    return K.chat([{
      role: 'user',
      content: 'Performans kayıtlarıma bak. Hangi içerikler iyi, hangileri kötü gitti ve büyük olasılıkla neden? Önümüzdeki 2 hafta için en fazla 5 maddelik somut bir eylem planı ve test etmem gereken 1-2 hipotez ver. Veri azsa neyi ölçmem gerektiğini söyle.',
    }], onText, signal);
  };

  K.MODEL = MODEL;
})();
