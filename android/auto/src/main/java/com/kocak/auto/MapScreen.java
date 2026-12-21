package com.kocak.auto;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.DateTimeWithZone;
import androidx.car.app.model.Distance;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.model.Destination;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.RoutingInfo;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.navigation.model.Trip;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.TimeZone;

/** Android Auto ana ekranı: harita yüzeyi + üst düğmeler (Ara, Mod, Menü, Bitir) + dönüş bilgisi */
final class MapScreen extends Screen implements Nav.Listener, DefaultLifecycleObserver {
    private final Renderer renderer;
    private final Data d;
    private final Nav nav;
    private long lastInv;
    private boolean navStarted;
    private String lastError = "";

    MapScreen(@NonNull CarContext c, Renderer r) {
        super(c);
        renderer = r;
        d = Data.get(c);
        nav = Nav.get(c);
        nav.listen(this);
        getLifecycle().addObserver(this);
    }

    @Override public void onDestroy(@NonNull LifecycleOwner o) { nav.unlisten(this); endNav(); }

    @Override
    public void nav(boolean structural) {
        if (!nav.error.isEmpty() && !nav.error.equals(lastError)) { CarToast.makeText(getCarContext(), nav.error, CarToast.LENGTH_LONG).show(); }
        lastError = nav.error;
        updateTrip();
        long now = System.currentTimeMillis();
        // şablon yenileme kotası: mesafe güncellemeleri saniyede en fazla bir kez
        if (structural || now - lastInv > 1000) { lastInv = now; invalidate(); }
    }

    private NavigationManager nm() { return getCarContext().getCarService(NavigationManager.class); }

    /** Navigasyon bilgisini araca gönderir: destekleyen araçlarda göstergede de dönüş bilgisi çıkar */
    private void updateTrip() {
        try {
            if (nav.active() && nav.prog != null) {
                if (!navStarted) { nm().navigationStarted(); navStarted = true; }
                Geo.Progress p = nav.prog;
                Trip.Builder tb = new Trip.Builder()
                        .addStep(step(p.next), estimate(p.toNext, p.toNext / Math.max(1, nav.route.dist) * nav.route.dur))
                        .addDestination(new Destination.Builder().setName(nav.route.to.name).setAddress(nav.route.to.addr.isEmpty() ? " " : nav.route.to.addr).build(), estimate(p.remain, p.eta));
                if (!p.next.name.isEmpty()) tb.setCurrentRoad(p.next.name);
                nm().updateTrip(tb.build());
            } else endNav();
        } catch (Exception ignored) { }
    }

    private void endNav() { if (navStarted) { try { nm().navigationEnded(); } catch (Exception ignored) { } navStarted = false; } }

    private static Distance distance(double m) {
        if (m >= 1000) return Distance.create(Math.round(m / 100) / 10.0, Distance.UNIT_KILOMETERS);
        return Distance.create(m >= 100 ? Math.round(m / 10) * 10 : Math.round(m), Distance.UNIT_METERS);
    }

    private static TravelEstimate estimate(double meters, double seconds) {
        long arrive = System.currentTimeMillis() + (long) (seconds * 1000);
        return new TravelEstimate.Builder(distance(meters), DateTimeWithZone.create(arrive, TimeZone.getDefault()))
                .setRemainingTimeSeconds(Math.max(0, Math.round(seconds))).build();
    }

    private static Step step(Geo.Step s) {
        Step.Builder b = new Step.Builder(s.text).setManeuver(Icons.maneuver(s));
        if (!s.name.isEmpty()) b.setRoad(s.name);
        return b.build();
    }

    private String nextMode() { String m = d.mode(); return m.equals("eco") ? "normal" : m.equals("normal") ? "sport" : "eco"; }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ActionStrip.Builder as = new ActionStrip.Builder();
        as.addAction(new Action.Builder().setTitle("Ara").setIcon(Icons.glyph("⌕"))
                .setOnClickListener(() -> getScreenManager().push(new SearchScreen(getCarContext()))).build());
        String m0 = d.mode();
        int mc = Gauges.modeColor(m0) != 0 ? Gauges.modeColor(m0) : 0xFFCFD8E8;
        as.addAction(new Action.Builder().setTitle(Gauges.modeName(m0)).setIcon(Icons.badge(m0.equals("eco") ? "E" : m0.equals("sport") ? "S" : "N", mc))
                .setOnClickListener(() -> {
                    String m = nextMode();
                    d.set("mode", m);
                    nav.say(m.equals("eco") ? "Eko mod" : m.equals("sport") ? "Spor mod" : "Normal mod");
                    invalidate();
                }).build());
        as.addAction(new Action.Builder().setTitle("Menü").setIcon(Icons.glyph("☰"))
                .setOnClickListener(() -> getScreenManager().push(new MenuScreen(getCarContext()))).build());
        if (nav.active() || nav.busy)
            as.addAction(new Action.Builder().setTitle("Bitir").setIcon(Icons.glyph("✕")).setOnClickListener(() -> { nav.stop(); invalidate(); }).build());

        NavigationTemplate.Builder b = new NavigationTemplate.Builder().setActionStrip(as.build());

        // harita düğmeleri (yakınlaştır, uzaklaştır, ortala, kaydır)
        if (getCarContext().getCarAppApiLevel() >= 2) {
            ActionStrip.Builder ms = new ActionStrip.Builder();
            ms.addAction(Action.PAN);
            ms.addAction(new Action.Builder().setIcon(Icons.glyph("+")).setOnClickListener(renderer::zoomIn).build());
            ms.addAction(new Action.Builder().setIcon(Icons.glyph("−")).setOnClickListener(renderer::zoomOut).build());
            ms.addAction(new Action.Builder().setIcon(Icons.glyph("◎")).setOnClickListener(renderer::recenter).build());
            b.setMapActionStrip(ms.build());
            b.setPanModeListener(inPan -> { });
        }

        Geo.Progress p = nav.prog;
        if (nav.busy) {
            b.setNavigationInfo(new RoutingInfo.Builder().setLoading(true).build());
        } else if (nav.active() && p != null) {
            RoutingInfo.Builder ri = new RoutingInfo.Builder().setCurrentStep(step(p.next), distance(p.toNext));
            if (p.after != null && p.toNext < 1500) ri.setNextStep(step(p.after));
            b.setNavigationInfo(ri.build());
            b.setDestinationTravelEstimate(estimate(p.remain, p.eta));
            b.setBackgroundColor(CarColor.createCustom(0xFF00627F, 0xFF00627F));
        }
        return b.build();
    }
}
