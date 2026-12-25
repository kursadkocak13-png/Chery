package com.kocak.auto;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.CarAppService;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.NavigationManagerCallback;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

/** Android Auto giriş noktası: araç ekranı açılınca oturum başlar */
public final class AutoService extends CarAppService {

    /** Kişisel kullanım (Play Store dışı kurulum): bütün Android Auto sürümlerine izin ver */
    @NonNull
    @Override
    public HostValidator createHostValidator() { return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR; }

    @NonNull
    @Override
    public Session onCreateSession() {
        getSharedPreferences("tani", MODE_PRIVATE).edit().putLong("car", System.currentTimeMillis()).apply();   // telefondaki tanı satırı için
        return new DriveSession();
    }

    static final class DriveSession extends Session implements DefaultLifecycleObserver {
        private Renderer renderer;

        @NonNull
        @Override
        public Screen onCreateScreen(@NonNull Intent intent) {
            Data d = Data.get(getCarContext());
            Nav nav = Nav.get(getCarContext());
            d.startLocation();
            if (Perms.bluetooth(getCarContext())) d.obd.restore();
            DriveService.start(getCarContext());
            renderer = new Renderer(d, nav, getCarContext());
            getCarContext().getCarService(AppManager.class).setSurfaceCallback(renderer);
            getCarContext().getCarService(NavigationManager.class).setNavigationManagerCallback(new NavigationManagerCallback() {
                @Override public void onStopNavigation() { nav.stop(); }
                @Override public void onAutoDriveEnabled() { }
            });
            getLifecycle().addObserver(this);
            return new MapScreen(getCarContext(), renderer);
        }

        @Override
        public void onDestroy(@NonNull LifecycleOwner owner) {
            if (renderer != null) renderer.destroy();
            DriveService.stop(getCarContext());
        }
    }
}
