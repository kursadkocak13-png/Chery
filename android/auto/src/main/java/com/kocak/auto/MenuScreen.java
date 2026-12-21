package com.kocak.auto;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;

/** Araç ekranındaki menü: tema, araç bilgisi, sesli yönlendirme, hız uyarısı */
final class MenuScreen extends Screen {
    private final Data d;
    private final Gauges g = new Gauges();
    static final int[] LIMITS = {0, 50, 70, 90, 110, 120, 140};

    MenuScreen(@NonNull CarContext c) { super(c); d = Data.get(c); }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder il = new ItemList.Builder();
        Gauges.Theme t = Gauges.theme(d.theme());
        il.addItem(new Row.Builder().setTitle("Gösterge teması").addText(t.name + " · " + Gauges.modeName(d.mode()))
                .setImage(Icons.bitmap(g.thumb(t.id, d.mode(), 160)), Row.IMAGE_TYPE_LARGE)
                .setBrowsable(true).setOnClickListener(() -> getScreenManager().push(new ThemeScreen(getCarContext(), 0))).build());

        String info = d.obdFresh()
                ? (Double.isNaN(d.coolant) ? "" : "Motor " + Math.round(d.coolant) + "°C") + (Double.isNaN(d.fuel) ? "" : " · Depo %" + Math.round(d.fuel))
                : d.obd.saved().isEmpty() ? "OBD adaptörü yok · telefondan bağlayın" : "OBD bağlanıyor…";
        il.addItem(new Row.Builder().setTitle("Araç bilgisi").addText(info.isEmpty() ? "Canlı veriler" : info)
                .setImage(Icons.glyph("ⓘ")).setBrowsable(true)
                .setOnClickListener(() -> getScreenManager().push(new VehicleScreen(getCarContext()))).build());

        il.addItem(new Row.Builder().setTitle("Sesli yönlendirme").addText(d.voice() ? "Açık · Türkçe" : "Kapalı")
                .setImage(Icons.glyph("♪"))
                .setToggle(new Toggle.Builder(on -> { d.setVoice(on); invalidate(); }).setChecked(d.voice()).build()).build());

        int lim = d.limitSetting();
        il.addItem(new Row.Builder().setTitle("Hız uyarısı").addText(lim <= 0 ? "Kapalı · dokunarak değiştirin" : lim + " km/h üstünde uyar · dokunarak değiştirin")
                .setImage(Icons.glyph("⚠"))
                .setOnClickListener(() -> {
                    int i = 0;
                    for (int k = 0; k < LIMITS.length; k++) if (LIMITS[k] == lim) i = k;
                    d.setLimit(LIMITS[(i + 1) % LIMITS.length]);
                    invalidate();
                }).build());

        return new ListTemplate.Builder().setTitle("Koçak Drive").setHeaderAction(Action.BACK).setSingleList(il.build()).build();
    }
}
