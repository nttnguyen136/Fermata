package me.aap.fermata.addon.web;

import static java.util.concurrent.TimeUnit.SECONDS;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_AUTO_RECOVER;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE_LEFT;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE_OPACITY;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESTORE_POSITION;

import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import java.util.concurrent.ScheduledFuture;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.utils.app.App;

/** Native controls are siblings of both WebView and its custom fullscreen surface. */
final class WebRecovery {
	private final FermataWebView web;
	private final MainActivityPrefs prefs;
	private View rescue;
	private View retry;
	private ScheduledFuture<?> watchdog;
	private volatile long heartbeat;
	private long lastCrash;
	private final Runnable reopen = () -> replace(false);

	WebRecovery(FermataWebView web) {
		this.web = web;
		prefs = MainActivityDelegate.get(web.getContext()).getPrefs();
	}

	private FrameLayout host() {
		return web.getParent() instanceof FrameLayout parent ? parent : null;
	}

	void fullscreen(boolean active) {
		clearButton();
		if (!active || host() == null) return;
		heartbeat = SystemClock.uptimeMillis();
		watchdog = App.get().getScheduler().scheduleWithFixedDelay(this::checkMainThread, 2, 2, SECONDS);
		if (!prefs.getBooleanPref(WEB_RESCUE)) return;

		var context = web.getContext();
		var button = new ImageButton(context);
		rescue = button;
		button.setId(R.id.web_rescue);
		button.setImageResource(R.drawable.refresh);
		button.setColorFilter(context.getColor(R.color.nav_selected));
		var background = new GradientDrawable();
		background.setShape(GradientDrawable.OVAL);
		background.setColor(context.getColor(R.color.nav_surface));
		button.setBackground(background);
		button.setContentDescription(context.getString(R.string.web_rescue_hint));
		float opacity = Math.max(10, Math.min(100, prefs.getIntPref(WEB_RESCUE_OPACITY))) / 100f;
		button.setAlpha(opacity);
		button.setOnClickListener(v -> {
			if (v == rescue) web.getWebChromeClient().exitFullScreen();
		});
		button.setOnTouchListener((v, event) -> {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN -> {
					v.setAlpha(1f);
					v.postDelayed(reopen, 2000);
				}
				case MotionEvent.ACTION_MOVE -> {
					if (event.getX() >= 0 && event.getX() < v.getWidth() &&
							event.getY() >= 0 && event.getY() < v.getHeight()) break;
					v.removeCallbacks(reopen);
					v.setAlpha(opacity);
				}
				case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
					v.removeCallbacks(reopen);
					v.setAlpha(opacity);
				}
			}
			return false;
		});
		int size = Math.round(48 * context.getResources().getDisplayMetrics().density);
		var layout = new FrameLayout.LayoutParams(size, size, Gravity.TOP |
				(prefs.getBooleanPref(WEB_RESCUE_LEFT) ? Gravity.LEFT : Gravity.RIGHT));
		// Leave the top row available for player settings and captions.
		layout.setMargins(size / 4, size + size / 4, size / 4, 0);
		host().addView(button, layout);
	}

	private void checkMainThread() {
		long delay = SystemClock.uptimeMillis() - heartbeat;
		if (delay >= 5000) {
			if (delay < 8000) {
				var thread = Looper.getMainLooper().getThread();
				var trace = new Throwable("Fullscreen UI unresponsive for " + delay + " ms");
				trace.setStackTrace(thread.getStackTrace());
				android.util.Log.w("WebRecovery", "Main thread stalled", trace);
			}
			return;
		}
		App.get().getHandler().post(() -> heartbeat = SystemClock.uptimeMillis());
	}

	private void clearButton() {
		if (watchdog != null) watchdog.cancel(false);
		watchdog = null;
		if (rescue == null) return;
		rescue.removeCallbacks(reopen);
		if (rescue.getParent() instanceof FrameLayout parent) parent.removeView(rescue);
		rescue = null;
	}

	void responsive(boolean responsive) {
		if (responsive) {
			if (retry != null && retry.getParent() instanceof FrameLayout parent) parent.removeView(retry);
			retry = null;
		} else if (retry == null && !web.disposed) {
			prompt(R.string.web_unresponsive, reopen);
		}
	}

	private void prompt(int label, Runnable action) {
		var parent = host();
		if (parent == null) return;
		var button = new Button(web.getContext());
		retry = button;
		button.setId(R.id.web_retry);
		button.setText(label);
		button.setOnClickListener(v -> {
			responsive(true);
			action.run();
		});
		parent.addView(button, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
	}

	void dispose() {
		clearButton();
		responsive(true);
	}

	void replace(boolean crashed) {
		if (web.disposed) return;
		var parent = host();
		var chrome = web.getWebChromeClient();
		var activity = MainActivityDelegate.getActivityDelegate(web.getContext()).peek();
		boolean canRestore = parent != null && activity != null;
		String url = web.recoveryUrl;
		if (url == null) url = web.recoveryHome();
		if (!web.getAddon().allowsUrl(url)) url = web.getAddon().getHomeUrl();
		var session = canRestore ? web.restoreSession(url, prefs.getBooleanPref(WEB_RESTORE_POSITION)) : null;
		web.disposed = true;
		dispose();
		if (activity != null) chrome.releaseFullScreen(crashed);
		int index = parent == null ? -1 : parent.indexOfChild(web);
		var layout = web.getLayoutParams();
		int id = web.getId();
		if (parent != null) parent.removeView(web);
		web.releasePage();
		var next = canRestore ? web.replacement(chrome.getFullScreenView()) : null;
		web.destroy();
		if (next == null) return;

		next.setId(id);
		parent.addView(next, index, layout);
		next.recoveryUrl = url;
		long now = SystemClock.elapsedRealtime();
		next.recovery.lastCrash = crashed ? now : lastCrash;
		if (crashed && (!prefs.getBooleanPref(WEB_AUTO_RECOVER) ||
				(lastCrash != 0 && now - lastCrash < 30000))) {
			next.recovery.prompt(R.string.web_retry, () -> session.accept(next));
		} else {
			session.accept(next);
		}
	}
}
