package com.kocak.auto;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

/** Canlı araç bilgisi (OBD): 2 saniyede bir yenilenir; satır sayısı sabit kalır (şablon kotası) */
final class VehicleScreen extends Screen implements DefaultLifecycleObserver {
    private final Data d;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { @Override public void run() { invalidate(); h.postDelayed(this, 2000); } };

    VehicleScreen(@NonNull CarContext c) { super(c); d = Data.get(c); getLifecycle().addObserver(this); }

    @Override public void onStart(@NonNull LifecycleOwner o) { h.postDelayed(tick, 2000); }
    @Override public void onStop(@NonNull LifecycleOwner o) { h.removeCallbacks(tick); }

    private static String n1(double v) { return Gauges.num(v, 1); }

    @NonNull
    @Override
    public Template onGetTemplate() {
        boolean obd = d.obdFresh();
        double sp = d.speed();
        ItemList.Builder il = new ItemList.Builder();
        il.addItem(row("Hız ve devir", (sp < 0 ? "--" : Math.round(sp)) + " km/h · " + Math.round(d.rpm()) + " rpm" + (d.rpmReal() ? "" : " (tahmini)")
                + (d.gear() > 0 ? " · " + d.gear() + ". vites" : ""), "⏱"));
        il.addItem(row("Motor sıcaklığı", obd && !Double.isNaN(d.coolant) ? Math.round(d.coolant) + " °C" + (d.coolant > 110 ? " — YÜKSEK!" : d.coolant < 70 ? " — motor ısınıyor" : " — normal") : "--", "🌡"));
        double rg = d.range();
        il.addItem(row("Depo", obd && !Double.isNaN(d.fuel) ? "%" + Math.round(d.fuel) + (Double.isNaN(rg) ? "" : " · yaklaşık " + Math.round(rg) + " km menzil") : "--", "⛽"));
        double cs = d.consumption(), av = d.avgL100();
        il.addItem(row("Yakıt tüketimi", (Double.isNaN(cs) ? "--" : n1(cs) + " " + d.consUnit()) + (Double.isNaN(av) ? "" : " · ortalama " + n1(av) + " L/100 km"), "💧"));
        il.addItem(row("Yolculuk", n1(d.tripKm) + " km" + (d.liters > 0 ? " · " + n1(d.liters) + " L yakıt" : "") + (obd && !Double.isNaN(d.ambient) ? " · dış " + Math.round(d.ambient) + " °C" : ""), "🛣"));
        String st;
        switch (d.obdState) {
            case "data": st = "Bağlı · " + (d.obdName.isEmpty() ? "ELM327" : d.obdName); break;
            case "connecting": st = "Bağlanıyor…"; break;
            case "connected": st = "Bağlandı, veri bekleniyor"; break;
            case "error": st = "Bağlanamadı: " + d.obdMsg; break;
            default: st = d.obd.saved().isEmpty() ? "Adaptör seçilmedi — telefondaki uygulamadan seçin" : "Kapalı";
        }
        il.addItem(row("OBD adaptörü", st, "🔌"));
        ActionStrip as = new ActionStrip.Builder().addAction(new Action.Builder().setTitle("Yolculuğu sıfırla")
                .setOnClickListener(() -> { d.resetTrip(); CarToast.makeText(getCarContext(), "Yolculuk sıfırlandı", CarToast.LENGTH_SHORT).show(); invalidate(); }).build()).build();
        return new ListTemplate.Builder().setTitle("Araç bilgisi").setHeaderAction(Action.BACK).setActionStrip(as).setSingleList(il.build()).build();
    }

    private static Row row(String t, String v, String icon) {
        return new Row.Builder().setTitle(t).addText(v).setImage(Icons.glyph(icon)).build();
    }
}
