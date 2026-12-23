package me.aap.fermata.ui.activity;

import static com.google.android.play.core.install.model.AppUpdateType.IMMEDIATE;
import static com.google.android.play.core.install.model.UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS;
import static com.google.android.play.core.install.model.UpdateAvailability.UPDATE_AVAILABLE;
import static java.util.concurrent.TimeUnit.DAYS;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CHECK_UPDATES;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CHECK_UPDATES_STAMP;

import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateOptions;

import me.aap.fermata.FermataApplication;
import me.aap.utils.log.Log;

public final class PlayUpdates {
	private PlayUpdates() {}

	public static void check(MainActivity activity, AppUpdateManager manager) {
		var prefs = MainActivityDelegate.Prefs.instance;
		if (!prefs.getBooleanPref(CHECK_UPDATES) || FermataApplication.get().isMirroringMode()) return;

		manager.getAppUpdateInfo().addOnSuccessListener(activity, info -> {
			if (MainActivity.getActiveInstance() != activity || activity.isFinishing() ||
					FermataApplication.get().isMirroringMode() || !prefs.getBooleanPref(CHECK_UPDATES)) return;

			// Always resume an accepted update. Limit only new prompts to once a day.
			if (info.updateAvailability() != DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
				if (info.updateAvailability() != UPDATE_AVAILABLE || !info.isUpdateTypeAllowed(IMMEDIATE)) return;
				long now = System.currentTimeMillis();
				long last = prefs.getLongPref(CHECK_UPDATES_STAMP);
				if (last <= now && now - last < DAYS.toMillis(1)) return;
				prefs.applyLongPref(CHECK_UPDATES_STAMP, now);
			}

			manager.startUpdateFlow(info, activity, AppUpdateOptions.defaultOptions(IMMEDIATE))
					.addOnFailureListener(err -> Log.w(err, "Google Play update failed"));
		}).addOnFailureListener(err -> Log.d(err, "Google Play update check unavailable"));
	}
}
