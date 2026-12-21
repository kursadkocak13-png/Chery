package com.kocak.auto;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;

import java.util.List;

/** Adres arama: boşken yakındaki yer kısayolları ve son gidilenler; bir sonuca dokununca rota başlar */
final class SearchScreen extends Screen {
    private final Nav nav;
    private final Data d;
    private List<Geo.Place> results;
    private String resultIcon = "📍";
    private boolean loading;
    private String msg = "Adres, yer veya şehir yazın";

    private static final String[][] NEAR = {{"⛽", "Yakındaki benzinlik", "fuel"}, {"🅿", "Yakındaki otopark", "parking"}, {"🍽", "Yakında yemek", "restaurant"}};

    SearchScreen(@NonNull CarContext c) { super(c); nav = Nav.get(c); d = Data.get(c); }

    private void run(String icon, boolean near, String q) {
        loading = true; resultIcon = icon; invalidate();
        java.util.function.Consumer<List<Geo.Place>> ok = r -> { results = r; loading = false; msg = "Sonuç bulunamadı"; invalidate(); };
        java.util.function.Consumer<String> no = e -> { results = null; loading = false; msg = e; invalidate(); };
        if (near) nav.nearby(q, ok, no); else nav.search(q, ok, no);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        SearchTemplate.Builder b = new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
            @Override public void onSearchTextChanged(@NonNull String text) { if (text.isEmpty() && results != null) { results = null; invalidate(); } }
            @Override public void onSearchSubmitted(@NonNull String q) { if (!q.trim().isEmpty()) run("📍", false, q.trim()); }
        }).setHeaderAction(Action.BACK).setSearchHint("Nereye gidiyoruz?").setShowKeyboardByDefault(false);
        if (loading) return b.setLoading(true).build();

        int limit = Math.min(6, Icons.listLimit(getCarContext()));
        ItemList.Builder il = new ItemList.Builder();
        int n = 0;
        if (results == null) {
            for (String[] k : NEAR) {
                if (n++ >= limit) break;
                il.addItem(new Row.Builder().setTitle(k[0] + "  " + k[1]).addText(d.hasPos ? "Çevrendeki en yakın yerler" : "Konum bekleniyor")
                        .setBrowsable(true).setOnClickListener(() -> run(k[0], true, k[2])).build());
            }
            for (Geo.Place p : nav.recent()) { if (n++ >= limit) break; il.addItem(place(p, "🕘")); }
        } else {
            for (Geo.Place p : results) { if (n++ >= limit) break; il.addItem(place(p, resultIcon)); }
        }
        il.setNoItemsMessage(msg);
        return b.setItemList(il.build()).build();
    }

    private Row place(Geo.Place p, String icon) {
        Row.Builder r = new Row.Builder().setTitle(icon + "  " + p.name);
        String sub = p.addr;
        if (d.hasPos) sub = Geo.fmtDist(Geo.dist(d.lat, d.lon, p.lat, p.lon)) + (sub.isEmpty() ? "" : " · " + sub);
        if (!sub.isEmpty()) r.addText(sub);
        r.setOnClickListener(() -> { nav.start(p); getScreenManager().popToRoot(); });
        return r.build();
    }
}
