package com.kocak.auto;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Telefondaki ayar ekranı: izinler, OBD adaptörü, tema/mod, kurulum adımları ve kadran önizlemesi.
 * Asıl ekran Android Auto'da açılır.
 */
public final class PhoneActivity extends Activity implements Data.Listener {
    private Data d;
    private TextView perm, obdSt, live;
    private LinearLayout modes, themes;
    private GaugeView prev;

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = Data.get(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(22), dp(18), dp(30));
        sv.addView(col);

        col.addView(title("Koçak Drive Auto", 26));
        col.addView(text("Android Auto ekranında harita, hız, devir, motor sıcaklığı, depo ve yakıt tüketimi.", 14, 0xFF8592A8));

        prev = new GaugeView(this, d);
        col.addView(prev, new LinearLayout.LayoutParams(-1, dp(190)));
        live = text("", 13, 0xFFCFD8E8);
        col.addView(live);

        col.addView(head("1 · İzinler"));
        perm = text("", 14, Color.WHITE);
        col.addView(perm);
        col.addView(button("İzinleri ver", v -> askPerms()));

        col.addView(head("2 · OBD adaptörü (gerçek devir, yakıt, sıcaklık)"));
        obdSt = text("", 14, Color.WHITE);
        col.addView(obdSt);
        LinearLayout ob = row();
        ob.addView(button("Adaptör seç", v -> pickObd()), new LinearLayout.LayoutParams(0, -2, 1));
        ob.addView(button("Kaldır", v -> d.obd.forget()), new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(ob);
        col.addView(text("Adaptörü aracın OBD girişine takın, telefonun Bluetooth ayarından eşleştirin (PIN genelde 1234 veya 0000), sonra buradan seçin. Adaptör yoksa devir hızdan tahmin edilir.", 13, 0xFF8592A8));

        col.addView(head("3 · Sürüş modu"));
        modes = row();
        for (String[] m : new String[][]{{"eco", "🍃 ECO"}, {"normal", "NORMAL"}, {"sport", "⚡ SPORT"}})
            modes.addView(button(m[1], v -> d.set("mode", m[0])), new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(modes);

        col.addView(head("4 · Gösterge teması"));
        themes = new LinearLayout(this);
        themes.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r2 = null;
        for (int i = 0; i < Gauges.THEMES.length; i++) {
            if (i % 2 == 0) { r2 = row(); themes.addView(r2); }
            Gauges.Theme t = Gauges.THEMES[i];
            Button bt = button(t.name, v -> d.set("theme", t.id));
            bt.setTag(t.id);
            r2.addView(bt, new LinearLayout.LayoutParams(0, -2, 1));
        }
        col.addView(themes);

        Switch voice = new Switch(this);
        voice.setText("Sesli yönlendirme (Türkçe)");
        voice.setTextColor(Color.WHITE);
        voice.setChecked(d.voice());
        voice.setOnCheckedChangeListener((x, on) -> d.setVoice(on));
        voice.setPadding(0, dp(14), 0, dp(6));
        col.addView(voice);

        col.addView(head("5 · Android Auto'da açma (bir kerelik)"));
        col.addView(text(
                "1) Telefonda Ayarlar → Android Auto'yu açın (veya Android Auto uygulaması).\n" +
                "2) En alttaki “Sürüm” yazısına 10 kez dokunun → “Geliştirici ayarları açılsın mı?” → Tamam.\n" +
                "3) Sağ üstteki ⋮ menüsünden “Geliştirici ayarları”na girin, “Bilinmeyen kaynaklar” seçeneğini açın.\n" +
                "4) Android Auto ayarlarında “Başlatıcıyı özelleştir” bölümünde Koçak Drive Auto'nun işaretli olduğuna bakın.\n" +
                "5) Telefonu araca bağlayın; Android Auto ekranında Koçak Drive Auto simgesine dokunun.", 14, 0xFFCFD8E8));
        col.addView(button("Android Auto ayarlarını aç", v -> openAuto()));

        setContentView(sv);
        getWindow().getDecorView().setBackgroundColor(0xFF05070C);
    }

    @Override protected void onResume() { super.onResume(); d.listen(this); if (Perms.location(this)) d.startLocation(); refresh(); }
    @Override protected void onPause() { super.onPause(); d.unlisten(this); }
    @Override public void changed() { runOnUiThread(this::refresh); }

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
        if (!Perms.bluetooth(this)) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!Perms.notify(this)) need.add(Manifest.permission.POST_NOTIFICATIONS);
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

    private void refresh() {
        String ok = "✓", no = "✗";
        perm.setText("Konum " + (Perms.location(this) ? ok : no) + "    Bluetooth " + (Perms.bluetooth(this) ? ok : no) + "    Bildirim " + (Perms.notify(this) ? ok : no));
        String saved = d.obd.saved();
        String st;
        switch (d.obdState) {
            case "connecting": st = "Bağlanıyor…"; break;
            case "connected": st = "Bağlandı, araç verisi okunuyor"; break;
            case "data": st = "Gerçek veri okunuyor ✓"; break;
            case "error": st = "Bağlanamadı: " + d.obdMsg + " (kontak açıkken kendiliğinden yeniden dener)"; break;
            default: st = "";
        }
        obdSt.setText(saved.isEmpty() ? "Adaptör seçilmedi: devir tahmini" : (d.obdName.isEmpty() ? saved : d.obdName) + " — " + st);
        double sp = d.speed();
        StringBuilder l = new StringBuilder();
        l.append("Hız ").append(sp < 0 ? "--" : String.valueOf(Math.round(sp))).append(" km/h · Devir ").append(Math.round(d.rpm())).append(d.rpmReal() ? " rpm" : " rpm (tahmini)");
        if (d.obdFresh()) {
            if (!Double.isNaN(d.coolant)) l.append(" · Motor ").append(Math.round(d.coolant)).append("°C");
            if (!Double.isNaN(d.fuel)) l.append(" · Depo %").append(Math.round(d.fuel));
        }
        live.setText(l);
        String m = d.mode(), th = d.theme();
        int ac = Gauges.modeColor(m) != 0 ? Gauges.modeColor(m) : Gauges.theme(th).col != null ? Gauges.theme(th).col : 0xFF00E0FF;
        for (int i = 0; i < modes.getChildCount(); i++) style((Button) modes.getChildAt(i), i == (m.equals("eco") ? 0 : m.equals("sport") ? 2 : 1), ac);
        for (int i = 0; i < themes.getChildCount(); i++) {
            LinearLayout r = (LinearLayout) themes.getChildAt(i);
            for (int k = 0; k < r.getChildCount(); k++) { Button bt = (Button) r.getChildAt(k); style(bt, th.equals(bt.getTag()), ac); }
        }
    }

    // ---------- basit görünüm yardımcıları
    private TextView title(String s, float sp) { TextView t = text(s, sp, Color.WHITE); t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); return t; }
    private TextView head(String s) { TextView t = text(s, 15, 0xFF00E0FF); t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); t.setPadding(0, dp(20), 0, dp(6)); return t; }
    private TextView text(String s, float sp, int col) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(col); t.setPadding(0, dp(4), 0, dp(4)); return t; }
    private LinearLayout row() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); return r; }
    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextColor(Color.WHITE); b.setOnClickListener(l);
        style(b, false, 0xFF00E0FF); return b;
    }
    private void style(Button b, boolean on, int ac) {
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(12));
        g.setColor(on ? ac : 0xFF1D2533); g.setStroke(dp(1), on ? ac : 0x22FFFFFF);
        b.setBackground(g); b.setTextColor(on ? Color.BLACK : Color.WHITE);
        LinearLayout.LayoutParams lp = b.getLayoutParams() instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) b.getLayoutParams() : null;
        if (lp != null) { lp.setMargins(dp(3), dp(3), dp(3), dp(3)); }
    }

    /** Telefonda kadran önizlemesi (Android Auto ekranındakinin aynısı) */
    static final class GaugeView extends View {
        private final Data d; private final Gauges g = new Gauges();
        private double v, r; private long last;
        GaugeView(Context c, Data d) { super(c); this.d = d; setLayerType(LAYER_TYPE_SOFTWARE, null); }
        @Override protected void onDraw(Canvas c) {
            long now = System.currentTimeMillis();
            double dt = last == 0 ? 0 : Math.min(.2, (now - last) / 1000.0); last = now;
            g.setup(d.theme(), d.mode());
            double sp = d.speed();
            boolean demo = sp < 0;
            double tv = demo ? 70 + 55 * Math.sin(now / 2200.0) : sp;
            v += (tv - v) * Math.min(1, dt * 4);
            double tr = demo ? 1500 + 2600 * (0.5 + 0.5 * Math.sin(now / 1700.0)) : d.rpm();
            r += (tr - r) * Math.min(1, dt * 5);
            Gauges.Frame f = new Gauges.Frame();
            f.v = v; f.rpm = r; f.rpmReal = d.rpmReal(); f.accel = d.accel(); f.trip = d.tripKm;
            f.coolant = d.obdFresh() ? d.coolant : demo ? 89 : Double.NaN; f.fuel = d.obdFresh() ? d.fuel : demo ? 64 : Double.NaN;
            f.cons = d.consumption(); if (Double.isNaN(f.cons) && demo) f.cons = 6.2; f.consUnit = d.consUnit(); f.avg = d.avgL100(); f.range = d.range();
            c.drawColor(0xFF0A0D14);
            float w = getWidth(), h = getHeight();
            if (g.current().face.equals("minimal")) {
                g.minimalLeft(c, w * .03f, h * .05f, w * .45f, h * .9f, f);
                g.minimalRight(c, w * .52f, h * .05f, w * .45f, h * .9f, f);
            } else {
                float rr = Math.min(h * .44f, w * .22f);
                g.speedDial(c, w * .25f, h * .5f, rr, f, (now / 400) % 2 == 0);
                g.rpmDial(c, w * .75f, h * .5f, rr, f, now);
            }
            if (demo) g.text(c, "önizleme (GPS yok)", w / 2, h - 10, 11 * getResources().getDisplayMetrics().density, 0x88FFFFFF, 500);
            postInvalidateOnAnimation();
        }
    }
}
