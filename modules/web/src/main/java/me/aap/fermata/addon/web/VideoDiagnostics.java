package me.aap.fermata.addon.web;

import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import androidx.core.view.OneShotPreDrawListener;

/** Debug-only events. No page URLs, titles, media positions or JavaScript results. */
final class VideoDiagnostics {
	private static final String TAG = "SumicarVideo";

	static void event(String name) {
		Log.i(TAG, name);
	}

	static void elapsed(String name, long start) {
		Log.i(TAG, name + " ms=" + (SystemClock.uptimeMillis() - start));
	}

	static void panelShown(View panel, long touchUp) {
		OneShotPreDrawListener.add(panel, () -> {
			if (panel.isShown()) elapsed("panel", touchUp);
		});
	}
}
