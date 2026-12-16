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
import java.util.Locale;

/** Adres arama: sonuçlar ve son gidilenler. Bir sonuca dokununca rota başlar. */
final class SearchScreen extends Screen {
    private final Nav nav;
    private final Data d;
    private List<Geo.Place> results;
    private boolean loading;
    private String msg = "Adres, yer veya şehir yazın";

    SearchScreen(@NonNull CarContext c) { super(c); nav = Nav.get(c); d = Data.get(c); }

    @NonNull
    @Override
    public Template onGetTemplate() {
        SearchTemplate.Builder b = new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
            @Override public void onSearchTextChanged(@NonNull String text) { }
            @Override public void onSearchSubmitted(@NonNull String q) {
                if (q.trim().isEmpty()) return;
                loading = true; invalidate();
                nav.search(q.trim(), r -> { results = r; loading = false; msg = "Sonuç bulunamadı"; invalidate(); },
                        e -> { results = null; loading = false; msg = e; invalidate(); });
            }
        }).setHeaderAction(Action.BACK).setSearchHint("Nereye gidiyoruz?").setShowKeyboardByDefault(false);
        if (loading) return b.setLoading(true).build();

        List<Geo.Place> list = results != null ? results : nav.recent();
        ItemList.Builder il = new ItemList.Builder();
        int n = 0;
        for (Geo.Place p : list) {
            if (n++ >= 6) break;   // araç ekranı liste sınırı
            Row.Builder r = new Row.Builder().setTitle((results == null ? "🕘 " : "📍 ") + p.name);
            String sub = p.addr;
            if (d.hasPos) sub = String.format(Locale.ROOT, "%.1f km", Geo.dist(d.lat, d.lon, p.lat, p.lon) / 1000).replace('.', ',') + (sub.isEmpty() ? "" : " · " + sub);
            if (!sub.isEmpty()) r.addText(sub);
            r.setOnClickListener(() -> { nav.start(p); getScreenManager().pop(); });
            il.addItem(r.build());
        }
        il.setNoItemsMessage(results == null ? msg : "Sonuç bulunamadı");
        return b.setItemList(il.build()).build();
    }
}
