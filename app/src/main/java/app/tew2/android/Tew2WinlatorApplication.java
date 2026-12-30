package app.tew2.android;

import android.app.Application;
import android.content.res.Configuration;
import android.os.LocaleList;

import com.winlator.cmod.core.WinlatorLogcatLogger;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.ui.UiStrings;

/**
 * TEW2-owned Application that preserves the pinned Winlator startup hooks
 * without replacing TEW2's package identity or subclassing the final
 * upstream WinlatorApplication class.
 */
public final class Tew2WinlatorApplication extends Application {
    private LocaleList locales;

    @Override
    public void onCreate() {
        super.onCreate();
        UiStrings.install(this);
        ExternalController.initializeBlockedDevices(this);
        WinlatorLogcatLogger.syncAppSession(this);
        locales = getResources().getConfiguration().getLocales();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (!configuration.getLocales().equals(locales)) {
            locales = configuration.getLocales();
            UiStrings.invalidate();
        }
    }
}
