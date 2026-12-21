package com.kocak.auto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import androidx.car.app.model.CarIcon;
import androidx.car.app.navigation.model.Maneuver;
import androidx.core.graphics.drawable.IconCompat;

import java.util.HashMap;
import java.util.Map;

/** Android Auto simgeleri: harf/ok karakterinden çizilen beyaz simgeler (ek resim dosyası gerekmez) */
final class Icons {
    private Icons() { }
    private static final Map<String, CarIcon> cache = new HashMap<>();

    static synchronized CarIcon glyph(String g) {
        CarIcon ic = cache.get(g);
        if (ic != null) return ic;
        int s = 128;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(s * .78f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(g, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2, p);
        ic = new CarIcon.Builder(IconCompat.createWithBitmap(b)).build();
        cache.put(g, ic);
        return ic;
    }

    /** Renkli yuvarlak simge (mod düğmesi gibi) */
    static synchronized CarIcon badge(String g, int color) {
        String key = "b" + g + color;
        CarIcon ic = cache.get(key);
        if (ic != null) return ic;
        int s = 128;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color); c.drawCircle(s / 2f, s / 2f, s * .46f, p);
        p.setColor(Color.BLACK); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(s * .5f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(g, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2, p);
        ic = new CarIcon.Builder(IconCompat.createWithBitmap(b)).build();
        cache.put(key, ic);
        return ic;
    }

    /** Hazır resimden simge (tema küçük resimleri) */
    static CarIcon bitmap(Bitmap b) { return new CarIcon.Builder(IconCompat.createWithBitmap(b)).build(); }

    /** Araç ekranındaki liste satırı sınırı */
    static int listLimit(androidx.car.app.CarContext c) {
        try {
            if (c.getCarAppApiLevel() >= 2)
                return Math.max(3, c.getCarService(androidx.car.app.constraints.ConstraintManager.class).getContentLimit(androidx.car.app.constraints.ConstraintManager.CONTENT_LIMIT_TYPE_LIST));
        } catch (Exception ignored) { }
        return 6;
    }

    /** OSRM manevrası → Android Auto manevrası (göstergeye/HUD'a da gider) */
    static Maneuver maneuver(Geo.Step s) {
        String t = s.type, m = s.mod;
        int type; String g;
        boolean left = m.contains("left"), right = m.contains("right");
        if (t.equals("depart")) { type = Maneuver.TYPE_DEPART; g = "↑"; }
        else if (t.equals("arrive")) { type = Maneuver.TYPE_DESTINATION; g = "⚑"; }
        else if (t.startsWith("roundabout") || t.startsWith("rotary")) {
            // Türkiye'de trafik sağdan: kavşak saat yönünün tersine döner
            Maneuver.Builder b = new Maneuver.Builder(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW).setRoundaboutExitNumber(Math.max(1, s.exit)).setIcon(glyph("⟲"));
            return b.build();
        }
        else if (t.startsWith("exit ")) { type = Maneuver.TYPE_ROUNDABOUT_EXIT_CCW; g = "↗"; }
        else if (m.equals("uturn")) { type = Maneuver.TYPE_U_TURN_LEFT; g = "↶"; }
        else if (t.equals("merge")) { type = left ? Maneuver.TYPE_MERGE_LEFT : right ? Maneuver.TYPE_MERGE_RIGHT : Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED; g = left ? "↖" : "↗"; }
        else if (t.equals("on ramp")) { type = left ? Maneuver.TYPE_ON_RAMP_NORMAL_LEFT : Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT; g = left ? "↖" : "↗"; }
        else if (t.equals("off ramp")) { type = left ? Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT : Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT; g = left ? "↖" : "↗"; }
        else if (t.equals("fork")) { type = left ? Maneuver.TYPE_FORK_LEFT : Maneuver.TYPE_FORK_RIGHT; g = left ? "↖" : "↗"; }
        else if (m.equals("straight") || t.equals("continue") || t.equals("new name")) { type = t.equals("new name") ? Maneuver.TYPE_NAME_CHANGE : Maneuver.TYPE_STRAIGHT; g = "↑"; }
        else if (m.equals("slight left")) { type = Maneuver.TYPE_TURN_SLIGHT_LEFT; g = "↖"; }
        else if (m.equals("slight right")) { type = Maneuver.TYPE_TURN_SLIGHT_RIGHT; g = "↗"; }
        else if (m.equals("sharp left")) { type = Maneuver.TYPE_TURN_SHARP_LEFT; g = "↙"; }
        else if (m.equals("sharp right")) { type = Maneuver.TYPE_TURN_SHARP_RIGHT; g = "↘"; }
        else if (left) { type = Maneuver.TYPE_TURN_NORMAL_LEFT; g = "←"; }
        else if (right) { type = Maneuver.TYPE_TURN_NORMAL_RIGHT; g = "→"; }
        else { type = Maneuver.TYPE_STRAIGHT; g = "↑"; }
        return new Maneuver.Builder(type).setIcon(glyph(g)).build();
    }
}
