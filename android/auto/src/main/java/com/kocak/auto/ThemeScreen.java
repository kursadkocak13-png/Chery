package com.kocak.auto;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

/** Gösterge teması seçimi (araç ekranından) */
final class ThemeScreen extends Screen {
    private final Data d;

    ThemeScreen(@NonNull CarContext c) { super(c); d = Data.get(c); }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder il = new ItemList.Builder();
        int sel = 0;
        for (int i = 0; i < Gauges.THEMES.length; i++) {
            Gauges.Theme t = Gauges.THEMES[i];
            if (t.id.equals(d.theme())) sel = i;
            il.addItem(new Row.Builder().setTitle(t.name).build());
        }
        il.setSelectedIndex(sel);
        il.setOnSelectedListener(i -> { d.set("theme", Gauges.THEMES[i].id); invalidate(); });
        return new ListTemplate.Builder().setTitle("Gösterge teması").setHeaderAction(Action.BACK).setSingleList(il.build()).build();
    }
}
