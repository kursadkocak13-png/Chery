package com.kokpit.duvar;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Renk seçimi, önizleme ve "duvar kağıdı olarak ayarla". */
public class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private Preview preview;
    private TextView colorName;
    private final View[] chips = new View[Renderer.KEYS.length];

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(KokpitWallpaper.PREFS, MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(28));

        TextView title = text("Kokpit Duvar Kağıdı", 24, 0xFFE8EEFC);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);
        TextView sub = text("İbre pil seviyesini gösterir; ortada saat ve tarih yer alır.", 14, 0x99C9D3EA);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        preview = new Preview(this);
        int ph = Math.round(getResources().getDisplayMetrics().heightPixels * 0.5f);
        root.addView(preview, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ph));

        TextView label = text("RENK", 13, 0x99C9D3EA);
        label.setPadding(0, dp(20), 0, dp(8));
        root.addView(label);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < Renderer.KEYS.length; i++) {
            final int idx = i;
            View chip = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            chip.setContentDescription(Renderer.NAMES[i]);
            chip.setOnClickListener(v -> select(idx));
            chips[i] = chip;
            row.addView(chip, lp);
        }
        root.addView(row);
        colorName = text("", 15, 0xFFE8EEFC);
        colorName.setPadding(0, dp(8), 0, dp(8));
        root.addView(colorName);

        Switch anim = new Switch(this);
        anim.setText(R.string.anim_label);
        anim.setTextColor(0xFFE8EEFC);
        anim.setTextSize(15);
        anim.setChecked(prefs.getBoolean(KokpitWallpaper.KEY_ANIM, true));
        anim.setOnCheckedChangeListener((b, on) -> {
            prefs.edit().putBoolean(KokpitWallpaper.KEY_ANIM, on).apply();
            if (on) preview.replay();
        });
        anim.setPadding(0, dp(8), 0, dp(8));
        root.addView(anim);

        Button set = new Button(this);
        set.setText(R.string.set_wallpaper);
        set.setAllCaps(false);
        set.setTextSize(16);
        set.setOnClickListener(v -> applyWallpaper());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        blp.topMargin = dp(12);
        root.addView(set, blp);

        TextView info = text("Android 12 ve üzeri: Ayarlar → Duvar kağıdı ve stil bölümünde \"Duvar kağıdı renkleri\" "
                + "seçiliyse menüler, düğmeler ve hızlı ayarlar da seçtiğiniz renge uyar.", 13, 0x99C9D3EA);
        info.setPadding(0, dp(16), 0, 0);
        root.addView(info);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        select(indexOf(prefs.getString(KokpitWallpaper.KEY_COLOR, Renderer.KEYS[0])));
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private static int indexOf(String key) {
        for (int i = 0; i < Renderer.KEYS.length; i++) if (Renderer.KEYS[i].equals(key)) return i;
        return 0;
    }

    private void select(int idx) {
        prefs.edit().putString(KokpitWallpaper.KEY_COLOR, Renderer.KEYS[idx]).apply();
        for (int i = 0; i < chips.length; i++) {
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(Renderer.COLORS[i]);
            d.setStroke(dp(i == idx ? 3 : 0), Color.WHITE);
            chips[i].setBackground(d);
            chips[i].setScaleX(i == idx ? 1f : 0.8f);
            chips[i].setScaleY(i == idx ? 1f : 0.8f);
        }
        colorName.setText(Renderer.NAMES[idx]);
        preview.setAccent(Renderer.COLORS[idx]);
    }

    private void applyWallpaper() {
        ComponentName cn = new ComponentName(this, KokpitWallpaper.class);
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, cn);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
                Toast.makeText(this, "Listeden \"Kokpit Duvar Kağıdı\"nı seçin", Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException e2) {
                Toast.makeText(this, "Bu cihaz hareketli duvar kağıdı desteklemiyor", Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Duvar kağıdının telefon oranında küçük önizlemesi. */
    private static final class Preview extends View {
        private final Renderer r = new Renderer();
        private long start = SystemClock.uptimeMillis();
        private int battery = -1;
        private boolean charging;

        Preview(Context c) {
            super(c);
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) battery = Math.round(level * 100f / scale);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            }
        }

        void setAccent(int c) { r.setAccent(c); replay(); }

        void replay() { start = SystemClock.uptimeMillis(); invalidate(); }

        @Override
        protected void onDraw(Canvas canvas) {
            int h = getHeight();
            int w = Math.min(getWidth(), Math.round(h * 9f / 19.5f)); // telefon oranı
            canvas.save();
            canvas.translate((getWidth() - w) / 2f, 0);
            canvas.clipRect(0, 0, w, h);
            long el = SystemClock.uptimeMillis() - start;
            float target = battery < 0 ? 0.75f : battery / 100f;
            r.draw(getContext(), canvas, w, h, KokpitWallpaper.sweepValue(el, target), battery, charging);
            canvas.restore();
            if (el < 1400) postInvalidateOnAnimation();
        }
    }
}
