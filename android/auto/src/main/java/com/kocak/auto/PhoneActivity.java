package com.kocak.auto;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Telefondaki ekran: canlı önizleme, sürüş modu, tema, ayarlar, OBD adaptörü ve Android Auto kurulumu.
 * Asıl ekran Android Auto'da açılır; buradaki seçimler oraya anında yansır.
 */
public final class PhoneActivity extends Activity implements Data.Listener {
    private static final int BG = 0xFF06080D, CARD = 0xFF0E131C, LINE = 0x14FFFFFF, MUTED = 0xFF8592A8, SOFT = 0xFFCFD8E8;
    private Data d;
    private final Gauges thumbs = new Gauges();
    private TextView chipLoc, chipObd, chipAa, obdSt, live, limitTv;
    private LinearLayout modes, themeGrid, permCard;
    private Switch voice;
    private GaugeView prev;
    private int ac = 0xFF00E0FF;

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = Data.get(this);
        voiceSearch(getIntent());
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(22), dp(16), dp(36));
        sv.addView(col);

        // ---- başlık
        TextView brand = text("KOÇAK DRIVE", 12, MUTED, true);
        brand.setLetterSpacing(.28f);
        col.addView(brand);
        TextView title = text("Android Auto", 30, Color.WHITE, true);
        title.setPadding(0, dp(2), 0, dp(10));
        col.addView(title);
        LinearLayout chips = row();
        chipLoc = chip(); chipObd = chip(); chipAa = chip();
        chips.addView(chipLoc); chips.addView(chipObd); chips.addView(chipAa);
        col.addView(chips);

        // ---- canlı önizleme
        FrameLayout pv = new FrameLayout(this);
        prev = new GaugeView(this);
        pv.addView(prev, new FrameLayout.LayoutParams(-1, -1));
        GradientDrawable pg = new GradientDrawable(); pg.setCornerRadius(dp(20)); pg.setColor(0xFF0A0D14); pg.setStroke(dp(1), LINE);
        pv.setBackground(pg); pv.setClipToOutline(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, 0);
        plp.topMargin = dp(16);
        col.addView(pv, plp);
        pv.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            int want = Math.round((r - l) * 9f / 16f);
            if (v.getHeight() != want) { ViewGroup.LayoutParams lp = v.getLayoutParams(); lp.height = want; v.setLayoutParams(lp); }
        });
        live = text("", 13, MUTED, false);
        live.setGravity(Gravity.CENTER);
        live.setPadding(0, dp(8), 0, 0);
        col.addView(live);

        // ---- izinler (eksikse görünür)
        permCard = card(col, "İzinler", "Konum, Bluetooth ve bildirim izni gerekiyor");
        permCard.addView(button("İzinleri ver", true, v -> askPerms()));

        // ---- sürüş modu
        LinearLayout mc = card(col, "Sürüş modu", "Renkler, ibre tepkisi ve göstergeler moda göre değişir");
        modes = row();
        for (String[] m : new String[][]{{"eco", "ECO", "Verimli"}, {"normal", "NORMAL", "Dengeli"}, {"sport", "SPORT", "Performans"}}) {
            LinearLayout bx = new LinearLayout(this);
            bx.setOrientation(LinearLayout.VERTICAL); bx.setGravity(Gravity.CENTER); bx.setPadding(0, dp(12), 0, dp(12));
            TextView t1 = text(m[1], 16, Color.WHITE, true), t2 = text(m[2], 11, MUTED, false);
            t1.setGravity(Gravity.CENTER); t2.setGravity(Gravity.CENTER);
            bx.addView(t1, new LinearLayout.LayoutParams(-1, -2));
            bx.addView(t2, new LinearLayout.LayoutParams(-1, -2));
            bx.setTag(m[0]);
            bx.setOnClickListener(v -> d.set("mode", m[0]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.setMargins(dp(3), 0, dp(3), 0);
            modes.addView(bx, lp);
        }
        mc.addView(modes);

        // ---- tema ızgarası
        LinearLayout tc = card(col, "Gösterge teması", Gauges.THEMES.length + " tema · haritanın rengi de temayla değişir");
        themeGrid = new LinearLayout(this);
        themeGrid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r2 = null;
        for (int i = 0; i < Gauges.THEMES.length; i++) {
            if (i % 2 == 0) { r2 = row(); themeGrid.addView(r2); }
            Gauges.Theme t = Gauges.THEMES[i];
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.HORIZONTAL); cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(dp(8), dp(8), dp(8), dp(8));
            ImageView iv = new ImageView(this);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
            TextView nm = text(t.name, 14, Color.WHITE, true);
            nm.setPadding(dp(10), 0, 0, 0);
            cell.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            cell.setTag(t.id);
            cell.setOnClickListener(v -> d.set("theme", t.id));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            r2.addView(cell, lp);
        }
        tc.addView(themeGrid);

        // ---- ayarlar
        LinearLayout sc = card(col, "Sürüş ayarları", null);
        voice = new Switch(this);
        voice.setText(R.string.voice_label);
        voice.setTextColor(Color.WHITE); voice.setTextSize(15);
        voice.setOnCheckedChangeListener((x, on) -> { if (on != d.voice()) d.setVoice(on); });
        voice.setPadding(0, dp(6), 0, dp(10));
        sc.addView(voice);
        LinearLayout lr = row(); lr.setGravity(Gravity.CENTER_VERTICAL);
        TextView ll = text("Hız uyarısı", 15, Color.WHITE, false);
        lr.addView(ll, new LinearLayout.LayoutParams(0, -2, 1));
        limitTv = text("", 15, Color.WHITE, true);
        limitTv.setPadding(dp(14), dp(8), dp(14), dp(8));
        limitTv.setOnClickListener(v -> {
            int cur = d.limitSetting(), i = 0;
            for (int k = 0; k < MenuScreen.LIMITS.length; k++) if (MenuScreen.LIMITS[k] == cur) i = k;
            d.setLimit(MenuScreen.LIMITS[(i + 1) % MenuScreen.LIMITS.length]);
        });
        lr.addView(limitTv);
        sc.addView(lr);
        sc.addView(button("Yolculuk sayaçlarını sıfırla", false, v -> d.resetTrip()));

        // ---- kadran arka planı (Koçak Radyo'daki canlı gösterge)
        sc.addView(text(getString(R.string.bg_title), 13, SOFT, false));
        LinearLayout bgr = row(); bgr.setPadding(0, dp(4), 0, dp(4));
        bgBtns = new TextView[]{
            button(getString(R.string.bg_light), false, v -> setBg("light")),
            button(getString(R.string.bg_photo), false, v -> pickPhoto()),
            button(getString(R.string.bg_scene), false, v -> setBg("scene"))};
        for (TextView t : bgBtns) bgr.addView(t, weight());
        sc.addView(bgr);

        // ---- OBD
        LinearLayout oc = card(col, "OBD adaptörü", "Gerçek devir, motor sıcaklığı, depo, turbo, akü ve arıza kodları");
        obdSt = text("", 14, SOFT, false);
        obdSt.setPadding(0, 0, 0, dp(8));
        oc.addView(obdSt);
        LinearLayout ob = row();
        ob.addView(button("Adaptör seç", true, v -> pickObd()), weight());
        ob.addView(button("Kaldır", false, v -> d.obd.forget()), weight());
        oc.addView(ob);
        oc.addView(text("ELM327 adaptörü aracın OBD girişine takın (direksiyonun sol altı), telefonun Bluetooth ayarından eşleştirin (PIN genelde 1234 veya 0000), sonra buradan seçin. Adaptör yoksa devir hızdan tahmin edilir.", 12, MUTED, false));

        // ---- kurulum
        LinearLayout ic = card(col, "Android Auto'da açma", "Bir kerelik ayar");
        diag = text("", 12, SOFT, false);
        diag.setPadding(0, 0, 0, dp(6));
        ic.addView(diag);
        String[] steps = {
            "Telefonda Ayarlar'dan Android Auto'yu açın.",
            "En alttaki “Sürüm” yazısına 10 kez dokunun ve geliştirici ayarlarını onaylayın.",
            "Sağ üstteki üç nokta menüsünden “Geliştirici ayarları”na girip “Bilinmeyen kaynaklar”ı açın.",
            "“Başlatıcıyı özelleştir” bölümünde Koçak Drive Auto ve Koçak Radyo işaretli olsun.",
            "Telefonu araca bağlayın, ekrandaki Koçak Drive Auto simgesine dokunun.",
            "Müzik için Koçak Radyo'yu açın: Türk radyoları, favoriler (kalp düğmesi) ve telefondaki şarkılar. Navigasyon konuşurken ses kısılır.",
            "Haritalı ekran Android Auto listesinde çıkmıyorsa: Koçak Radyo → “Canlı gösterge”. Radyo çalarken de kapakta canlı hız, devir, motor ve depo görünür (kadran düğmesiyle açılıp kapanır)."};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout sr = row(); sr.setPadding(0, dp(5), 0, dp(5));
            TextView no = text(String.valueOf(i + 1), 13, Color.BLACK, true);
            no.setGravity(Gravity.CENTER);
            GradientDrawable nb = new GradientDrawable(); nb.setShape(GradientDrawable.OVAL); nb.setColor(0xFF00E0FF);
            no.setBackground(nb); no.setTag("step");
            sr.addView(no, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView st = text(steps[i], 14, SOFT, false);
            st.setPadding(dp(12), 0, 0, 0);
            sr.addView(st, new LinearLayout.LayoutParams(0, -2, 1));
            ic.addView(sr);
        }
        ic.addView(button("Android Auto ayarlarını aç", false, v -> openAuto()));

        setContentView(sv);
    }

    @Override protected void onNewIntent(android.content.Intent i) { super.onNewIntent(i); voiceSearch(i); }

    /** "Hey Google, Koçak Radyo'da Kral FM çal" → radyo servisine aranan istasyonu çaldır */
    private void voiceSearch(android.content.Intent i) {
        if (i == null || !android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(i.getAction())) return;
        String q = i.getStringExtra(android.app.SearchManager.QUERY);
        final android.media.browse.MediaBrowser[] mb = new android.media.browse.MediaBrowser[1];
        mb[0] = new android.media.browse.MediaBrowser(this, new android.content.ComponentName(this, MediaService.class), new android.media.browse.MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                new android.media.session.MediaController(PhoneActivity.this, mb[0].getSessionToken()).getTransportControls().playFromSearch(q == null ? "" : q, null);
                mb[0].disconnect();
            }
        }, null);
        mb[0].connect();
    }

    private TextView diag;
    private TextView[] bgBtns;
    private static final int PICK = 41;

    private void setBg(String m) { d.set("bg", m); markBg(); }
    private void markBg() {
        if (bgBtns == null) return;
        String m = d.prefs.getString("bg", "light");
        String[] ids = {"light", "photo", "scene"};
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(10));
            boolean on = ids[i].equals(m);
            g.setColor(on ? ac : 0xFF1A2130);
            bgBtns[i].setBackground(g); bgBtns[i].setTextColor(on ? Color.BLACK : Color.WHITE);
        }
    }
    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try { startActivityForResult(i, PICK); } catch (Exception e) { android.widget.Toast.makeText(this, R.string.bg_nopicker, android.widget.Toast.LENGTH_LONG).show(); }
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri u = data.getData();
        new Thread(() -> {
            boolean ok = savePhoto(u);
            runOnUiThread(() -> { if (ok) setBg("photo"); else android.widget.Toast.makeText(this, R.string.bg_fail, android.widget.Toast.LENGTH_LONG).show(); });
        }, "foto").start();
    }
    /** Seçilen fotoğrafı 720 piksele küçültüp uygulama klasörüne kaydeder (asıl dosyaya dokunmaz) */
    private boolean savePhoto(android.net.Uri u) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options(); o.inJustDecodeBounds = true;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
            int sample = 1; while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= 720) sample *= 2;
            o = new android.graphics.BitmapFactory.Options(); o.inSampleSize = sample;
            android.graphics.Bitmap b;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) { b = android.graphics.BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return false;
            float k = 720f / Math.min(b.getWidth(), b.getHeight());
            if (k < 1) b = android.graphics.Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(getFilesDir(), MediaService.BG_FILE))) { b.compress(b.hasAlpha() ? android.graphics.Bitmap.CompressFormat.PNG : android.graphics.Bitmap.CompressFormat.JPEG, 90, out); }   // şeffaf PNG korunur
            return true;
        } catch (Exception e) { return false; }
    }

    /** Android Auto bu uygulamayı en son ne zaman açtı/taradı: kurulum sorunlarını bulmak için */
    private void updateDiag() {
        if (diag == null) return;
        android.content.SharedPreferences t = getSharedPreferences("tani", MODE_PRIVATE);
        long car = t.getLong("car", 0), med = t.getLong("media", 0);
        diag.setText(getString(R.string.diag, ago(car), ago(med)));
    }
    private String ago(long ms) {
        if (ms == 0) return getString(R.string.diag_never);
        return android.text.format.DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
    }

    @Override protected void onResume() { super.onResume(); d.listen(this); if (Perms.location(this)) d.startLocation(); refresh(); }
    @Override protected void onPause() { super.onPause(); d.unlisten(this); ui.removeCallbacks(refreshR); }
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private long lastRefresh;
    private final Runnable refreshR = () -> { lastRefresh = System.currentTimeMillis(); refresh(); };
    @Override public void changed() {
        // konum/OBD sık geliyor: en fazla 4 kez/sn yenile, son değişiklik kaçmasın
        long now = System.currentTimeMillis(), wait = Math.max(0, 250 - (now - lastRefresh));
        ui.removeCallbacks(refreshR);
        ui.postDelayed(refreshR, wait);
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        if (Perms.location(this)) d.startLocation();
        if (Perms.bluetooth(this)) d.obd.restore();
        refresh();
    }

    private void askPerms() {
        List<String> need = new ArrayList<>();
        if (!Perms.location(this)) { need.add(Manifest.permission.ACCESS_FINE_LOCATION); need.add(Manifest.permission.ACCESS_COARSE_LOCATION); }
        if (!Perms.bluetooth(this) && Build.VERSION.SDK_INT >= 31) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!Perms.notify(this) && Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!Perms.music(this)) need.add(Perms.musicPerm());   // Koçak Radyo: telefondaki müzikler
        if (need.isEmpty()) { refresh(); return; }
        requestPermissions(need.toArray(new String[0]), 1);
    }

    private void pickObd() {
        if (!Perms.bluetooth(this)) { askPerms(); return; }
        List<String[]> list = d.obd.devices();
        if (list.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Eşleşmiş cihaz yok").setMessage("Önce adaptörü telefonun Bluetooth ayarından eşleştirin.")
                    .setPositiveButton("Bluetooth ayarları", (x, y) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))).setNegativeButton("Kapat", null).show();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i)[0] + "  ·  " + list.get(i)[1];
        new AlertDialog.Builder(this).setTitle("OBD adaptörünü seçin").setItems(names, (x, i) -> d.obd.connect(list.get(i)[1])).show();
    }

    private void openAuto() {
        // Android Auto ayarları: telefona göre farklı yerlerde
        Intent[] tries = {
            new Intent().setClassName("com.google.android.projection.gearhead", "com.google.android.apps.auto.carservice.settings.SettingsActivity"),
            getPackageManager().getLaunchIntentForPackage("com.google.android.projection.gearhead"),
            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(android.net.Uri.parse("package:com.google.android.projection.gearhead"))
        };
        for (Intent i : tries) { if (i == null) continue; try { startActivity(i); return; } catch (Exception ignored) { } }
    }

    private String shownTheme = "", shownMode = "";

    private void refresh() {
        updateDiag();
        markBg();
        String m = d.mode(), th = d.theme();
        thumbs.setup(th, m);
        ac = thumbs.accent();
        markBg();
        boolean loc = Perms.location(this), bt = Perms.bluetooth(this), nt = Perms.notify(this);
        setChip(chipLoc, d.gpsFresh() ? "● GPS" : loc ? "○ GPS bekleniyor" : "✕ Konum izni", d.gpsFresh() ? 0xFF2FD189 : loc ? 0xFFFFB020 : 0xFFFF5A6A);
        setChip(chipObd, d.obdFresh() ? "● OBD" : d.obd.saved().isEmpty() ? "○ OBD yok" : "○ OBD bağlanıyor", d.obdFresh() ? 0xFF2FD189 : MUTED);
        setChip(chipAa, "Android Auto'da açın", ac);
        permCard.setVisibility(loc && bt && nt ? View.GONE : View.VISIBLE);

        String saved = d.obd.saved();
        String st;
        switch (d.obdState) {
            case "connecting": st = "Bağlanıyor…"; break;
            case "connected": st = "Bağlandı, araç verisi bekleniyor"; break;
            case "data": st = "Gerçek veri okunuyor ✓"; break;
            case "error": st = "Bağlanamadı: " + d.obdMsg + " (kontak açıkken kendiliğinden yeniden dener)"; break;
            default: st = "";
        }
        StringBuilder ex = new StringBuilder();
        if (d.obdFresh()) {
            if (!Double.isNaN(d.volt)) ex.append("\nAkü: ").append(Gauges.num(d.volt, 1)).append(" V").append(d.lowVolt() ? " — DÜŞÜK, şarjı kontrol ettirin" : " ✓");
            double bo = d.boost();
            if (!Double.isNaN(bo)) ex.append("\nTurbo: ").append(bo >= 0 ? "+" : "").append(Gauges.num(bo, 2)).append(" bar");
            java.util.List<String> dl = d.dtcs;
            if (dl != null) ex.append("\nArıza kodları: ").append(dl.isEmpty() ? (d.mil ? "lamba yanık, kod yok" : "kayıtlı arıza yok ✓") : android.text.TextUtils.join(", ", dl) + " — servise danışın");
        }
        String head = saved.isEmpty() ? getString(R.string.obd_none) : getString(R.string.obd_state, d.obdName.isEmpty() ? saved : d.obdName, st);
        obdSt.setText(getString(R.string.obd_full, head, ex.toString()));

        double sp = d.speed();
        StringBuilder l = new StringBuilder();
        if (sp < 0 && !d.obdFresh()) l.append("Önizleme · GPS veya OBD verisi gelince canlı değerler görünür");
        else {
            l.append(Math.round(Math.max(0, sp))).append(" km/h · ").append(Math.round(d.rpm())).append(d.rpmReal() ? " rpm" : " rpm (tahmini)");
            if (d.obdFresh() && !Double.isNaN(d.coolant)) l.append(" · motor ").append(Math.round(d.coolant)).append("°C");
            if (d.obdFresh() && !Double.isNaN(d.fuel)) l.append(" · depo %").append(Math.round(d.fuel));
        }
        live.setText(l);

        for (int i = 0; i < modes.getChildCount(); i++) {
            View bx = modes.getChildAt(i);
            String id = (String) bx.getTag();
            int mcol = Gauges.modeColor(id) != 0 ? Gauges.modeColor(id) : 0xFFCFD8E8;
            boolean on = id.equals(m);
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(14));
            g.setColor(on ? (mcol & 0x00FFFFFF) | 0x33000000 : 0xFF151B26); g.setStroke(dp(on ? 2 : 1), on ? mcol : LINE);
            bx.setBackground(g);
            ((TextView) ((LinearLayout) bx).getChildAt(0)).setTextColor(on ? mcol : Color.WHITE);
        }
        boolean redraw = !th.equals(shownTheme) || !m.equals(shownMode);
        for (int i = 0; i < themeGrid.getChildCount(); i++) {
            LinearLayout r = (LinearLayout) themeGrid.getChildAt(i);
            for (int k = 0; k < r.getChildCount(); k++) {
                LinearLayout cell = (LinearLayout) r.getChildAt(k);
                String id = (String) cell.getTag();
                boolean on = id.equals(th);
                GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(14));
                g.setColor(on ? (ac & 0x00FFFFFF) | 0x26000000 : 0xFF151B26); g.setStroke(dp(on ? 2 : 1), on ? ac : LINE);
                cell.setBackground(g);
                if (redraw) ((ImageView) cell.getChildAt(0)).setImageBitmap(new Gauges().thumb(id, m, dp(52)));
            }
        }
        shownTheme = th; shownMode = m;
        if (voice.isChecked() != d.voice()) voice.setChecked(d.voice());
        int lim = d.limitSetting();
        limitTv.setText(lim <= 0 ? "Kapalı  ›" : lim + " km/h  ›");
        GradientDrawable lb = new GradientDrawable(); lb.setCornerRadius(dp(12)); lb.setColor(0xFF151B26); lb.setStroke(dp(1), LINE);
        limitTv.setBackground(lb);
        // numaralı adımlar ve vurgulu düğmeler tema rengini alır
        tint(getWindow().getDecorView());
    }

    private void tint(View v) {
        if ("step".equals(v.getTag()) && v.getBackground() instanceof GradientDrawable) ((GradientDrawable) v.getBackground()).setColor(ac);
        if ("primary".equals(v.getTag())) {
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(14)); g.setColor(ac);
            v.setBackground(g); ((TextView) v).setTextColor(Color.BLACK);
        }
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i)); }
    }

    // ---------- görünüm yardımcıları
    private TextView text(String s, float sp, int col, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(col);
        t.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
        t.setLineSpacing(0, 1.15f);
        return t;
    }
    private LinearLayout row() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); return r; }
    private LinearLayout.LayoutParams weight() { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.setMargins(dp(3), 0, dp(3), 0); return lp; }
    private TextView chip() {
        TextView t = text("", 12, Color.WHITE, true);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.setMargins(0, 0, dp(6), 0);
        t.setLayoutParams(lp);
        return t;
    }
    private void setChip(TextView t, String s, int col) {
        t.setText(s); t.setTextColor(col);
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(20)); g.setColor((col & 0x00FFFFFF) | 0x1F000000); g.setStroke(dp(1), (col & 0x00FFFFFF) | 0x55000000);
        t.setBackground(g);
    }
    private LinearLayout card(LinearLayout parent, String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(20)); g.setColor(CARD); g.setStroke(dp(1), LINE);
        c.setBackground(g);
        c.addView(text(title, 17, Color.WHITE, true));
        if (sub != null) { TextView s = text(sub, 12, MUTED, false); s.setPadding(0, dp(2), 0, 0); c.addView(s); }
        View sp = new View(this); c.addView(sp, new LinearLayout.LayoutParams(1, dp(12)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(14);
        parent.addView(c, lp);
        return c;
    }
    private TextView button(String s, boolean primary, View.OnClickListener l) {
        TextView b = text(s, 15, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(13), dp(12), dp(13));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(14)); g.setColor(0xFF1A2230); g.setStroke(dp(1), LINE);
        b.setBackground(g);
        if (primary) b.setTag("primary");
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /** Canlı önizleme: Android Auto ekranındakinin aynısı (eğik harita taklidi + temanın gösterge düzeni) */
    static final class GaugeView extends View {
        private final Data d; private final Gauges g = new Gauges();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private double v, r; private long last;
        GaugeView(Context c) { super(c); this.d = Data.get(c); }
        @Override protected void onDraw(Canvas c) {
            long now = System.currentTimeMillis();
            draw(c, now);
            postInvalidateOnAnimation();
        }
        void draw(Canvas c, long now) {
            double dt = last == 0 ? 1 : Math.min(.2, (now - last) / 1000.0); last = now;
            g.setup(d.theme(), d.mode());
            Gauges.Theme th = g.current();
            int ac = g.accent(), tint = th.tint != 0 ? th.tint : 0xFFFFFFFF;
            double sp = d.speed();
            boolean demo = sp < 0 && !d.obdFresh();
            double tv = demo ? 72 + 40 * Math.sin(now / 2600.0) : Math.max(0, sp);
            v += (tv - v) * Math.min(1, dt * 4);
            double tr = demo ? 1600 + 2400 * (0.5 + 0.5 * Math.sin(now / 1900.0)) : d.rpm();
            r += (tr - r) * Math.min(1, dt * 5);
            float w = getWidth(), h = getHeight(), den = getResources().getDisplayMetrics().density;
            // eğik harita taklidi: ufka doğru daralan yollar, akan çizgiler
            c.drawColor(0xFF0A0D14);
            float vx = w / 2, vy = -h * .35f, base = h * 1.05f;
            p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE);
            for (int i = -9; i <= 9; i++) {
                p.setStrokeWidth(i % 3 == 0 ? 2.2f * den : den); p.setColor((tint & 0xFFFFFF) | (i % 3 == 0 ? 0x30000000 : 0x18000000));
                c.drawLine(vx + i * w * .015f, h * .05f, vx + i * w * .22f, base, p);
            }
            double flow = (now / 1400.0) % 1;
            for (int k = 0; k < 9; k++) {
                double q = (k + flow) / 9; float y = (float) (h * .05f + (base - h * .05f) * q * q);
                p.setStrokeWidth(den); p.setColor((tint & 0xFFFFFF) | 0x18000000);
                c.drawLine(0, y, w, y, p);
            }
            // rota
            path.reset(); path.moveTo(vx, h * .62f); path.cubicTo(vx, h * .4f, vx + w * .05f, h * .25f, vx + w * .16f, h * .1f);
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(7 * den); p.setColor(0x99000000); c.drawPath(path, p);
            p.setStrokeWidth(4.5f * den); p.setColor(ac); p.setShadowLayer(5 * den, 0, 0, ac); c.drawPath(path, p); p.clearShadowLayer();
            // araç
            float s = 10 * den;
            path.reset(); path.moveTo(vx, h * .62f - s); path.lineTo(vx + s * .72f, h * .62f + s * .82f); path.lineTo(vx, h * .62f + s * .45f); path.lineTo(vx - s * .72f, h * .62f + s * .82f); path.close();
            p.setStyle(Paint.Style.FILL); p.setColor(ac); c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f * den); p.setColor(Color.WHITE); c.drawPath(path, p);
            // sis ve alt karartma
            p.reset(); p.setShader(new LinearGradient(0, 0, 0, h * .3f, 0xFF0A0D14, 0x000A0D14, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h * .3f, p);
            p.reset(); p.setShader(new LinearGradient(0, h * .45f, 0, h, 0x00000000, 0xB0000000, Shader.TileMode.CLAMP)); c.drawRect(0, h * .45f, w, h, p);

            Gauges.Frame f = new Gauges.Frame();
            f.v = v; f.rpm = r; f.rpmReal = d.rpmReal(); f.accel = d.accel(); f.trip = d.tripKm; f.gear = demo ? 4 : d.gear();
            f.coolant = d.obdFresh() ? d.coolant : demo ? 89 : Double.NaN; f.fuel = d.obdFresh() ? d.fuel : demo ? 64 : Double.NaN;
            f.cons = d.consumption(); if (Double.isNaN(f.cons) && demo) f.cons = 6.2; f.consUnit = d.consUnit(); f.avg = d.avgL100(); f.range = d.range();
            if (demo) { f.range = 420; f.ambient = 14; }
            f.limit = d.limit();
            if (d.obdFresh()) { f.volt = d.volt; f.boost = d.boost(); f.mil = d.mil; f.dtc = Math.max(0, d.dtcCount); f.lowVolt = d.lowVolt(); }
            else if (demo) { f.volt = 14.2; f.boost = .45; }
            g.cockpit(c, new Rect(0, 0, (int) w, (int) h), f, now, den * .62f);
        }
    }
}
