package com.kocak.auto;

import android.app.Application;

import androidx.car.app.model.Template;
import androidx.car.app.testing.TestCarContext;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import static org.junit.Assert.assertNotNull;

/** Android Auto şablonları kütüphanenin kurallarına uyuyor mu (kurulurken doğrulanır) */
@RunWith(RobolectricTestRunner.class)
public class TemplateTest {
    @Test public void maneuvers() {
        String[] types = {"depart", "arrive", "turn", "new name", "continue", "merge", "on ramp", "off ramp", "fork", "end of road", "roundabout", "rotary", "exit roundabout", "roundabout turn"};
        String[] mods = {"left", "right", "slight left", "slight right", "sharp left", "sharp right", "straight", "uturn"};
        for (String t : types) for (String m : mods) {
            Geo.Step s = new Geo.Step(); s.type = t; s.mod = m; s.name = "Yol"; s.exit = 2; s.text = Geo.text(s, "");
            new androidx.car.app.navigation.model.Step.Builder(s.text).setManeuver(Icons.maneuver(s)).build();
        }
    }

    @Test public void dtc() {
        // ISO 15765 (CAN) tek çerçeve: 43 02 01 33 04 20 → P0133, P0420
        org.junit.Assert.assertEquals(java.util.Arrays.asList("P0133", "P0420"), Obd.parseDtc("43 02 01 33 04 20 \r"));
        // çok çerçeveli
        org.junit.Assert.assertEquals(java.util.Arrays.asList("P0300", "C1234", "U0100"), Obd.parseDtc("00A\r0: 43 03 03 00 52 34\r1: C1 00 00 00 00 00 00\r"));
        org.junit.Assert.assertTrue(Obd.parseDtc("NO DATA").isEmpty());
        org.junit.Assert.assertTrue(Obd.parseDtc("43 00").isEmpty());
    }
    @Test public void oldHost() throws Exception { run(1); }
    @Test public void screens() throws Exception { run(7); }

    void run(int api) throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        TestCarContext cc = TestCarContext.createCarContext(app);
        java.lang.reflect.Field f = androidx.car.app.CarContext.class.getDeclaredField("mCarAppApiLevel");
        f.setAccessible(true); f.setInt(cc, api);
        Data d = Data.get(app);
        Nav nav = Nav.get(app);
        ShotTest st = new ShotTest();
        st.data(d, 87, 2400);
        Renderer r = new Renderer(d, nav, app);
        for (String m : new String[]{"eco", "normal", "sport"}) {
            d.prefs.edit().putString("mode", m).commit();
            // rota yok
            nav.route = null; nav.prog = null; nav.busy = false;
            Template t = new MapScreen(cc, r).onGetTemplate(); assertNotNull(t);
            // rota hesaplanıyor
            nav.busy = true; assertNotNull(new MapScreen(cc, r).onGetTemplate());
            // rotada
            nav.busy = false; nav.route = st.route(); nav.prog = Geo.progress(nav.route, ShotTest.LAT, ShotTest.LON, -1);
            assertNotNull(new MapScreen(cc, r).onGetTemplate());
        }
        assertNotNull(new MenuScreen(cc).onGetTemplate());
        d.setLimit(0); assertNotNull(new MenuScreen(cc).onGetTemplate());
        assertNotNull(new ThemeScreen(cc, 0).onGetTemplate());
        assertNotNull(new ThemeScreen(cc, 5).onGetTemplate());
        assertNotNull(new VehicleScreen(cc).onGetTemplate());
        d.obdT = 0; d.obdState = "error"; d.obdMsg = "zaman aşımı";
        assertNotNull(new VehicleScreen(cc).onGetTemplate());
        assertNotNull(new SearchScreen(cc).onGetTemplate());
        r.destroy();
    }
}
