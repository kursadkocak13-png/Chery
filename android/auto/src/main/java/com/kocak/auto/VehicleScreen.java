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
        String eng = obd && !Double.isNaN(d.coolant) ? Math.round(d.coolant) + " °C" + (d.coolant > 110 ? " — YÜKSEK!" : d.coolant < 70 ? " (ısınıyor)" : "") : "--";
        double bo = d.boost();
        if (!Double.isNaN(bo)) eng += " · turbo " + (bo >= 0 ? "+" : "") + Gauges.num(bo, 2) + " bar";
        if (obd && !Double.isNaN(d.load)) eng += " · yük %" + Math.round(d.load);
        il.addItem(row("Motor", eng, "🌡"));
        double rg = d.range(), cs = d.consumption(), av = d.avgL100();
        il.addItem(row("Depo ve tüketim", (obd && !Double.isNaN(d.fuel) ? "%" + Math.round(d.fuel) + (Double.isNaN(rg) ? "" : " · ~" + Math.round(rg) + " km") : "depo --")
                + " · " + (Double.isNaN(cs) ? "--" : n1(cs) + " " + d.consUnit()) + (Double.isNaN(av) ? "" : " · ort. " + n1(av)), "⛽"));
        il.addItem(row("Yolculuk", n1(d.tripKm) + " km" + (d.liters > 0 ? " · " + n1(d.liters) + " L yakıt" : "") + (obd && !Double.isNaN(d.ambient) ? " · dış " + Math.round(d.ambient) + " °C" : ""), "🛣"));
        il.addItem(row("Akü ve arıza kodları", health(obd), d.mil || d.lowVolt() ? "⚠" : "🔋"));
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

    /** Akü voltajı + arıza lambası + kayıtlı kodlar (ör. P0420) */
    private String health(boolean obd) {
        if (!obd) return "OBD bağlı değil";
        StringBuilder b = new StringBuilder();
        if (!Double.isNaN(d.volt)) b.append(n1(d.volt)).append(" V").append(d.lowVolt() ? " — DÜŞÜK!" : d.rpm() > 500 ? " (şarj normal)" : "");
        java.util.List<String> l = d.dtcs;
        if (b.length() > 0) b.append(" · ");
        if (l == null) b.append(d.mil ? "arıza lambası YANIK" : "kodlar okunuyor…");
        else if (l.isEmpty()) b.append(d.mil ? "arıza lambası YANIK" : "kayıtlı arıza yok ✓");
        else { b.append(l.size()).append(" kod: "); for (int i = 0; i < Math.min(4, l.size()); i++) b.append(i > 0 ? ", " : "").append(l.get(i)); }
        return b.toString();
    }

    private static Row row(String t, String v, String icon) {
        return new Row.Builder().setTitle(t).addText(v).setImage(Icons.glyph(icon)).build();
    }
}
