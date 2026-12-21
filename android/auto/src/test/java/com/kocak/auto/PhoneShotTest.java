package com.kocak.auto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/** Telefon ekranının tam sayfa görüntüsü (tasarım kontrolü) */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
public class PhoneShotTest {
    @Test public void phone() throws Exception {
        for (String[] tm : new String[][]{{"neon", "normal"}, {"pist", "sport"}}) {
            PhoneActivity a = Robolectric.buildActivity(PhoneActivity.class).setup().get();
            Data d = Data.get(a);
            d.set("theme", tm[0]); d.set("mode", tm[1]);
            a.changed();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            ViewGroup root = (ViewGroup) a.findViewById(android.R.id.content);
            View content = ((ViewGroup) root.getChildAt(0)).getChildAt(0);
            int w = 800;
            for (int i = 0; i < 3; i++) {
                content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                content.layout(0, 0, w, content.getMeasuredHeight());
                org.robolectric.shadows.ShadowLooper.idleMainLooper();
            }
            Bitmap b = Bitmap.createBitmap(w, content.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF06080D);
            content.draw(c);
            File out = new File(System.getProperty("shots", "/tmp"), "phone_" + tm[0] + ".png");
            try (FileOutputStream o = new FileOutputStream(out)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
    }
}
