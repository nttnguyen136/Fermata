package me.aap.fermata.addon.web;

import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import me.aap.fermata.addon.web.yt.YoutubeWebView;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.ShortVideoPrefs;

/** One session per WebView. Only the visible page can own controls or advance a feed. */
final class ShortVideoSession implements MediaSessionCallback.WebControls {
	private final FermataWebView web;
	private final MainActivityDelegate activity;
	final Runnable refresh = this::configure;
	private String host = "";
	private JSONObject options = new JSONObject();
	boolean active;
	private boolean paused, ownsPage, mediaOwner, resumePage;
	private int revision, gesture;
	private ShortVideoButtons buttons;

	ShortVideoSession(FermataWebView web) {
		this.web = web;
		activity = MainActivityDelegate.get(web.getContext());
	}

	private boolean visible() {
		return !paused && !web.disposed && web.isAttachedToWindow() && web.isShown() &&
				web.getWindowVisibility() == android.view.View.VISIBLE;
	}

	void pause(boolean value) {
		paused = value;
		if (value) hide();
		else web.post(refresh);
	}

	void hide() {
		revision++;
		resumePage |= ownsPage && web.getWebChromeClient().isPageFullScreen();
		// Visibility can change while the parent is iterating its children.
		if (buttons != null) {
			var old = buttons;
			buttons = null;
			old.post(old::remove);
		}
		if (!web.disposed) web.evaluateJavascript("window.SumicarShort?.suspend()", null);
	}

	void reset() {
		revision++;
		mediaOwner = resumePage = false;
		removeButtons();
		restorePage();
		setActive(false);
	}

	private void setActive(boolean enabled) {
		if (active == enabled) return;
		active = enabled;
		// A manually expanded page can enter or leave Shorts without changing fullscreen state.
		var chrome = web.getWebChromeClient();
		if (chrome.isPageFullScreen() && visible()) chrome.updateMenuButton(activity, true);
	}

	private void configure() {
		if (!visible()) return;
		String url = web.getUrl();
		String name = url == null ? null : Uri.parse(url).getHost();
		host = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
		options = ShortVideoPrefs.config(activity, host);
		ShortVideoPrefs.update(activity, host, active, refresh);
		int request = ++revision;
		web.evaluateJavascript("(() => {const s=window.SumicarShort;if(!s)return -1;" +
				"s.configure(" + options + ");return s.active?(s.playing?2:1):0})()", result -> {
			if (request != revision || !visible() || "-1".equals(result)) return;
			apply("1".equals(result) || "2".equals(result), "2".equals(result));
		});
	}

	void event(String event) {
		if (!visible()) return;
		switch (event) {
			case "ready", "on", "off" -> configure();
			case "playing" -> claimMedia();
			case "next", "previous" -> {
				if (active) swipe(event.equals("next"));
			}
			case "failed" -> {
				if (active) Toast.makeText(web.getContext(), R.string.short_move_failed, Toast.LENGTH_SHORT).show();
			}
		}
	}

	private void apply(boolean enabled, boolean playing) {
		boolean entering = enabled && (!active || resumePage);
		resumePage = false;
		setActive(enabled);
		ShortVideoPrefs.update(activity, host, active, refresh);
		if (!enabled) {
			reset();
			return;
		}
		var chrome = web.getWebChromeClient();
		if (chrome.isFullScreen() && !chrome.isPageFullScreen()) {
			resumePage = true;
			chrome.exitFullScreen().thenRun(refresh);
			return;
		}
		if (!options.optBoolean("fullscreen")) restorePage();
		else if (entering && !chrome.isFullScreen()) {
			chrome.enterPageFullScreen();
			ownsPage = chrome.isPageFullScreen();
		}
		if (playing) claimMedia();
		if (!options.optBoolean("buttons")) removeButtons();
		else if (buttons == null && web.getParent() instanceof FrameLayout parent) {
			buttons = new ShortVideoButtons(parent, this::send);
		}
	}

	private void restorePage() {
		if (!ownsPage) return;
		ownsPage = false;
		var chrome = web.getWebChromeClient();
		if (chrome.isPageFullScreen()) chrome.exitFullScreen();
	}

	private void claimMedia() {
		if (!active || !options.optBoolean("media") || activity.getMediaServiceBinder() == null) return;
		mediaOwner = true;
		activity.getMediaSessionCallback().setWebControls(this);
	}

	@Override
	public boolean command(String command) {
		if (!mediaOwner || !active || !visible() || !options.optBoolean("media") ||
				activity.getMediaServiceBinder() == null) return false;
		var cb = activity.getMediaSessionCallback();
		if (web instanceof YoutubeWebView yt) {
			if (!yt.ownsPlayback(cb)) return false;
		} else if (cb.isPlaying()) return false;
		send(command);
		return true;
	}

	private void send(String command) {
		if (active && visible()) web.evaluateJavascript("window.SumicarShort?.command(" +
				JSONObject.quote(command) + ")", null);
	}

	void touched() {
		gesture++;
		if (buttons != null) buttons.show();
	}

	private void removeButtons() {
		if (buttons != null) buttons.remove();
		buttons = null;
	}

	// Limit fallback gestures to the page itself. Never inject input into the activity.
	private void swipe(boolean next) {
		int request = revision, swipe = ++gesture;
		web.evaluateJavascript("window.SumicarShort?.nativeSwipe(" + (next ? 1 : -1) + ")", result -> {
			if (!"true".equals(result)) return;
			if (swipe != gesture || request != revision || !active || !visible()) return;
			long start = SystemClock.uptimeMillis();
			for (int i = 0; i <= 8; i++) {
				int step = i;
				web.postDelayed(() -> {
					if (swipe != gesture || request != revision || !active || !visible()) return;
					int action = step == 0 ? MotionEvent.ACTION_DOWN :
							step == 8 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
					float y = .5f + (next ? 1 : -1) * (.3f - step * .075f);
					var touch = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
							web.getWidth() / 2f, web.getHeight() * y, 0);
					web.swipeTouch(touch);
					touch.recycle();
				}, i * 20L);
			}
		});
	}
}
