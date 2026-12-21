package com.kocak.auto;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

/** Gösterge teması seçimi: küçük resimli liste; araç ekranı sınırına göre sayfalara bölünür */
final class ThemeScreen extends Screen {
    private final Data d;
    private final int start;
    private final Gauges g = new Gauges();

    ThemeScreen(@NonNull CarContext c, int start) { super(c); d = Data.get(c); this.start = start; }

    private static String desc(Gauges.Theme t) {
        switch (t.id) {
            case "neon": return "Cam yüzey, parlayan halkalar";
            case "spor": return "Karbon fiber, kırmızı ibre";
            case "klasik": return "Krom çerçeve, turuncu ibre";
            case "luks": return "Altın detaylar, ince çizgiler";
            case "retro": return "Kehribar dijital segmentler";
            case "hud": return "Altıgen HUD, kesikli çentikler";
            case "gece": return "Gece mavisi, yumuşak ışık";
            case "pist": return "Vites ışıkları ve yarış panelleri";
            case "minimal": return "Sade dijital paneller";
            case "harita": return "Harita önde, küçük göstergeler";
            default: return "";
        }
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        int limit = Icons.listLimit(getCarContext());
        int n = Gauges.THEMES.length;
        boolean more = start + limit < n;
        int end = more ? start + limit - 1 : n;     // son satır "Diğer temalar" için
        ItemList.Builder il = new ItemList.Builder();
        String cur = d.theme(), mode = d.mode();
        for (int i = start; i < end; i++) {
            Gauges.Theme t = Gauges.THEMES[i];
            boolean sel = t.id.equals(cur);
            il.addItem(new Row.Builder().setTitle((sel ? "✓ " : "") + t.name).addText(sel ? "Seçili · " + desc(t) : desc(t))
                    .setImage(Icons.bitmap(g.thumb(t.id, mode, 160)), Row.IMAGE_TYPE_LARGE)
                    .setOnClickListener(() -> { d.set("theme", t.id); invalidate(); }).build());
        }
        if (more) il.addItem(new Row.Builder().setTitle("Diğer temalar").addText((n - end) + " tema daha").setBrowsable(true)
                .setOnClickListener(() -> getScreenManager().push(new ThemeScreen(getCarContext(), end))).build());
        return new ListTemplate.Builder().setTitle(start == 0 ? "Gösterge teması" : "Diğer temalar").setHeaderAction(Action.BACK).setSingleList(il.build()).build();
    }
}
