package com.kocak.edits;

import org.json.JSONObject;

/**
 * Renk görünümleri (filtreler) ve ayarlar: tek kaynaktan hem dışa aktarım (Media3 SingleColorLut küpü)
 * hem önizleme (WebGL'in okuduğu PNG) üretilir; böylece önizleme ile çıktı birebir aynıdır.
 * LUT düzeni Media3 ile aynı: genişlik N (mavi), yükseklik N*N (satır = R*N + G).
 */
public final class Looks {
    private Looks() { }

    public static final int N = 33;

    public static final String[][] FILTERS = {
            {"yok", "Orijinal"}, {"sinematik", "Sinematik"}, {"altin", "Altın Saat"}, {"kodak", "Film 400"},
            {"vintage", "Vintage"}, {"soluk", "Soluk Film"}, {"canli", "Canlı"}, {"soguk", "Soğuk"},
            {"gece", "Gece Mavisi"}, {"drama", "Drama"}, {"retro", "Retro"}, {"pastel", "Pastel"},
            {"pembe", "Rüya"}, {"matrix", "Matrix"}, {"siyahbeyaz", "Siyah-Beyaz"}, {"noir", "Noir"},
            {"sepya", "Sepya"}, {"tropik", "Tropik"}
    };

    /** Ayarlar: {f, i (yoğunluk 0..1), exp, con, sat, vib, warm, tint, hl, sh, fade} (çoğu -1..1) */
    public static final class Params {
        String f = "yok";
        double i = 1, exp, con, sat, vib, warm, tint, hl, sh, fade;

        public static Params of(JSONObject o) {
            Params p = new Params();
            if (o == null) return p;
            p.f = o.optString("f", "yok");
            p.i = o.optDouble("i", 1);
            p.exp = o.optDouble("exp", 0); p.con = o.optDouble("con", 0); p.sat = o.optDouble("sat", 0);
            p.vib = o.optDouble("vib", 0); p.warm = o.optDouble("warm", 0); p.tint = o.optDouble("tint", 0);
            p.hl = o.optDouble("hl", 0); p.sh = o.optDouble("sh", 0); p.fade = o.optDouble("fade", 0);
            return p;
        }

        public boolean identity() {
            return ("yok".equals(f) || i == 0) && exp == 0 && con == 0 && sat == 0 && vib == 0 && warm == 0 && tint == 0 && hl == 0 && sh == 0 && fade == 0;
        }

        public String key() {
            return f + "_" + i + "_" + exp + "_" + con + "_" + sat + "_" + vib + "_" + warm + "_" + tint + "_" + hl + "_" + sh + "_" + fade;
        }
    }

    static double clamp(double v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    static double luma(double r, double g, double b) { return 0.2126 * r + 0.7152 * g + 0.0722 * b; }

    static double smooth(double e0, double e1, double x) { double t = clamp((x - e0) / (e1 - e0)); return t * t * (3 - 2 * t); }

    /** S eğrisi: k>0 kontrast artar */
    static double scurve(double x, double k) {
        double y = x + k * (x - 0.5) * (1 - Math.abs(2 * x - 1)) * 1.0;
        return clamp(y);
    }

    /** Tek bir rengi dönüştürür: out[0..2] */
    public static void apply(Params p, double r, double g, double b, double[] out) {
        // 1) pozlama (EV) ve beyaz dengesi
        double e = Math.pow(2, p.exp * 1.5);
        r *= e; g *= e; b *= e;
        r *= 1 + 0.12 * p.warm; b *= 1 - 0.12 * p.warm; g *= 1 - 0.08 * p.tint; r *= 1 + 0.03 * p.tint; b *= 1 + 0.03 * p.tint;
        // 2) gölgeler / parlak alanlar
        double y = luma(r, g, b);
        if (p.sh != 0) { double w = 1 - smooth(0, 0.55, y); double d = 0.25 * p.sh * w; r += d; g += d; b += d; }
        if (p.hl != 0) { double w = smooth(0.45, 1, y); double d = 0.25 * p.hl * w; r += d; g += d; b += d; }
        r = clamp(r); g = clamp(g); b = clamp(b);
        // 3) kontrast
        if (p.con != 0) { r = scurve(r, p.con); g = scurve(g, p.con); b = scurve(b, p.con); }
        // 4) doygunluk + canlılık
        y = luma(r, g, b);
        double s = 1 + p.sat;
        if (p.vib != 0) {
            double mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            double cur = mx - mn;
            s *= 1 + p.vib * (1 - cur) * 0.9;
        }
        r = clamp(y + (r - y) * s); g = clamp(y + (g - y) * s); b = clamp(y + (b - y) * s);
        // 5) görünüm
        double[] f = {r, g, b};
        look(p.f, f);
        double k = clamp(p.i);
        r = r + (f[0] - r) * k; g = g + (f[1] - g) * k; b = b + (f[2] - b) * k;
        // 6) solma (siyahları kaldır)
        if (p.fade != 0) {
            double a = 0.12 * p.fade;
            r = a + r * (1 - a * 1.4); g = a + g * (1 - a * 1.4); b = a + b * (1 - a * 1.2);
        }
        out[0] = clamp(r); out[1] = clamp(g); out[2] = clamp(b);
    }

    static void look(String name, double[] c) {
        double r = c[0], g = c[1], b = c[2], y = luma(r, g, b);
        switch (name) {
            case "sinematik": { // turkuaz gölge, turuncu ten
                double sh = 1 - smooth(0.05, 0.6, y), hi = smooth(0.35, 1, y);
                r += -0.06 * sh + 0.07 * hi; g += 0.02 * sh + 0.015 * hi; b += 0.07 * sh - 0.07 * hi;
                y = luma(r, g, b);
                r = y + (r - y) * 0.92; g = y + (g - y) * 0.92; b = y + (b - y) * 0.92;
                r = scurve(clamp(r), 0.25); g = scurve(clamp(g), 0.25); b = scurve(clamp(b), 0.25);
                break;
            }
            case "altin": {
                r = r * 1.08 + 0.03; g = g * 1.02 + 0.015; b = b * 0.86;
                r = scurve(clamp(r), -0.1); g = scurve(clamp(g), -0.1); b = scurve(clamp(b), -0.1);
                double l = luma(r, g, b); r = l + (r - l) * 1.1; g = l + (g - l) * 1.1; b = l + (b - l) * 1.1;
                break;
            }
            case "kodak": { // sıcak ten, yumuşak yeşil, kalkık siyah
                r = 0.03 + r * 0.98 + 0.04 * smooth(0.3, 0.9, y);
                g = 0.025 + g * 0.96;
                b = 0.04 + b * 0.88;
                double l = luma(r, g, b);
                g = l + (g - l) * 0.85;
                r = scurve(clamp(r), 0.12); g = scurve(clamp(g), 0.12); b = scurve(clamp(b), 0.08);
                break;
            }
            case "vintage": {
                double l = y;
                r = l + (r - l) * 0.65; g = l + (g - l) * 0.65; b = l + (b - l) * 0.65;
                r = 0.08 + r * 0.88 + 0.04; g = 0.07 + g * 0.85 + 0.03; b = 0.1 + b * 0.7;
                r = scurve(clamp(r), -0.15); g = scurve(clamp(g), -0.15); b = scurve(clamp(b), -0.15);
                break;
            }
            case "soluk": {
                r = 0.1 + r * 0.82; g = 0.1 + g * 0.82; b = 0.12 + b * 0.8;
                double l = luma(r, g, b); r = l + (r - l) * 0.8; g = l + (g - l) * 0.8; b = l + (b - l) * 0.8;
                break;
            }
            case "canli": {
                double l = y; r = l + (r - l) * 1.35; g = l + (g - l) * 1.3; b = l + (b - l) * 1.3;
                r = scurve(clamp(r), 0.25); g = scurve(clamp(g), 0.25); b = scurve(clamp(b), 0.25);
                break;
            }
            case "soguk": { r = r * 0.9; g = g * 0.98 + 0.01; b = b * 1.1 + 0.03; r = scurve(clamp(r), 0.1); g = scurve(clamp(g), 0.1); b = scurve(clamp(b), 0.1); break; }
            case "gece": {
                double l = y; r = l + (r - l) * 0.7; g = l + (g - l) * 0.7; b = l + (b - l) * 0.7;
                r = r * 0.82; g = g * 0.93 + 0.02; b = b * 1.05 + 0.06;
                r = scurve(clamp(r), 0.2); g = scurve(clamp(g), 0.2); b = scurve(clamp(b), 0.15);
                break;
            }
            case "drama": { // bleach bypass
                double l = y; r = l + (r - l) * 0.45; g = l + (g - l) * 0.45; b = l + (b - l) * 0.5;
                r = scurve(clamp(r), 0.55); g = scurve(clamp(g), 0.55); b = scurve(clamp(b), 0.5);
                break;
            }
            case "retro": { // çapraz işlem
                r = scurve(clamp(r * 1.05), 0.35); g = scurve(clamp(g * 1.05 + 0.02), 0.25); b = clamp(0.12 + b * 0.75);
                double l = luma(r, g, b); r = l + (r - l) * 1.15; g = l + (g - l) * 1.15; b = l + (b - l) * 1.15;
                break;
            }
            case "pastel": {
                r = 0.16 + r * 0.8; g = 0.15 + g * 0.8; b = 0.18 + b * 0.8;
                double l = luma(r, g, b); r = l + (r - l) * 0.75 + 0.02; g = l + (g - l) * 0.75; b = l + (b - l) * 0.75 + 0.03;
                break;
            }
            case "pembe": { r = r * 1.06 + 0.04; g = g * 0.95 + 0.02; b = b * 1.02 + 0.05; r = scurve(clamp(r), -0.12); g = scurve(clamp(g), -0.12); b = scurve(clamp(b), -0.12); break; }
            case "matrix": { r = r * 0.78; g = g * 1.08 + 0.02; b = b * 0.75; r = scurve(clamp(r), 0.3); g = scurve(clamp(g), 0.3); b = scurve(clamp(b), 0.3); break; }
            case "siyahbeyaz": { double l = scurve(y, 0.15); r = g = b = l; break; }
            case "noir": { double l = scurve(scurve(y, 0.5), 0.4); r = g = b = l; break; }
            case "sepya": {
                double l = y;
                r = l * 1.07 + 0.08; g = l * 0.95 + 0.04; b = l * 0.75;
                r = scurve(clamp(r), -0.05); g = scurve(clamp(g), -0.05); b = scurve(clamp(b), -0.05);
                break;
            }
            case "tropik": {
                double l = y; r = l + (r - l) * 1.25; g = l + (g - l) * 1.35; b = l + (b - l) * 1.2;
                r = r * 1.03; b = b * 1.05; g = g * 1.02;
                r = scurve(clamp(r), 0.15); g = scurve(clamp(g), 0.15); b = scurve(clamp(b), 0.15);
                break;
            }
            default: break;
        }
        c[0] = clamp(r); c[1] = clamp(g); c[2] = clamp(b);
    }

    /** Media3 SingleColorLut.createFromCube için [R][G][B] ARGB küpü */
    public static int[][][] cube(Params p) {
        int[][][] c = new int[N][N][N];
        double[] o = new double[3];
        for (int r = 0; r < N; r++) for (int g = 0; g < N; g++) for (int b = 0; b < N; b++) {
            apply(p, r / (double) (N - 1), g / (double) (N - 1), b / (double) (N - 1), o);
            c[r][g][b] = 0xFF000000 | (int) Math.round(o[0] * 255) << 16 | (int) Math.round(o[1] * 255) << 8 | (int) Math.round(o[2] * 255);
        }
        return c;
    }

    /** Önizleme için aynı küpün N x N*N piksel dizisi (satır = R*N + G, sütun = B) */
    public static int[] pixels(Params p) {
        int[][][] c = cube(p);
        int[] px = new int[N * N * N];
        for (int r = 0; r < N; r++) for (int g = 0; g < N; g++) System.arraycopy(c[r][g], 0, px, (r * N + g) * N, N);
        return px;
    }
}
