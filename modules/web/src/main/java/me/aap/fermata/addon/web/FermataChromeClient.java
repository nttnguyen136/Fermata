package me.aap.fermata.addon.web;

import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.view.MotionEvent.ACTION_DOWN;
import static android.view.View.GONE;
import static android.view.View.INVISIBLE;
import static android.view.View.VISIBLE;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED;

import android.Manifest;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.log.Log;
import me.aap.utils.ui.activity.ActivityDelegate;
import me.aap.utils.ui.view.FloatingButton;

/**
 * @author Andrey Pavlenko
 */
public class FermataChromeClient extends WebChromeClient {
	private static final int EXIT_TIMEOUT_MS = 1500;
	private enum Mode { INLINE, PAGE, PLAYER }

	private final FermataWebView web;
	protected final boolean fixedNavigation;
	private final ViewGroup fullScreenView;
	private boolean pageFullScreen;
	private PlayerSession player;
	private WebVideoControls controls;
	private int videoRequest;
	private boolean paused;
	private boolean released;
	private Mode pending = Mode.INLINE;
	private final Runnable restore = this::restoreFullScreen;
	private long touchStamp;

	public FermataChromeClient(FermataWebView web, ViewGroup fullScreenView) {
		this.web = web;
		fixedNavigation = MainActivityDelegate.get(web.getContext()).usesFixedNavigation();
		this.fullScreenView = fullScreenView;
	}

	public FermataWebView getWebView() {
		return web;
	}

	@Override
	public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
		Context ctx = view.getContext();
		ActivityDelegate.get(ctx).createDialogBuilder(ctx)
				.setTitle(android.R.drawable.ic_dialog_alert, android.R.string.dialog_alert_title)
				.setMessage(message)
				.setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
				.show();
		return true;
	}

	@Override
	public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
		Context ctx = view.getContext();
		ActivityDelegate.get(ctx).createDialogBuilder(ctx)
				.setMessage(message)
				.setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
				.setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
				.show();
		return true;
	}

	@Override
	public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
		Context ctx = view.getContext();
		ActivityDelegate a = ActivityDelegate.get(ctx);
		EditText text = a.createEditText(ctx);
		text.setSingleLine();
		text.setText(defaultValue);
		a.createDialogBuilder(ctx)
				.setTitle(message).setView(text)
				.setNegativeButton(android.R.string.cancel, (d, i) -> result.cancel())
				.setPositiveButton(android.R.string.ok, (d, i) -> result.confirm(text.getText().toString())).show();
		return true;
	}

	@Override
	public boolean onJsBeforeUnload(WebView view, String url, String message, JsResult result) {
		return onJsConfirm(view, url, message, result);
	}

	@Override
	public void onShowCustomView(View view, CustomViewCallback callback) {
		if (player != null && player.view == view) return;
		if (web.isShortVideo() || !canShow() || player != null) {
			callback.onCustomViewHidden();
			return;
		}
		if (controls != null) exitFullScreen();
		if (pageFullScreen && !fixedNavigation) exitFullScreen();
		pending = Mode.INLINE;
		pageFullScreen = false;
		player = new PlayerSession(view, callback);
		if (BuildConfig.D) VideoDiagnostics.event("custom_view");
		// Phone and car players own their controls. Installing even a passive listener
		// would replace the touch handler supplied by WebView.
		if (!fixedNavigation && view instanceof ViewGroup g) {
			View focus = g.getFocusedChild();

			if (focus != null) {
				focus.setOnTouchListener(this::onTouchEvent);
			} else {
				for (int i = 0, n = g.getChildCount(); i < n; i++) {
					g.getChildAt(i).setOnTouchListener(this::onTouchEvent);
				}
			}
		}

		// Keep the inline viewport measured, but out of Android's touch dispatch.
		fullScreenView.setVisibility(VISIBLE);
		playerContainer().addView(view, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		web.setVisibility(INVISIBLE);
		updateFullScreen(true);
	}

	void videoChanged(long id) {
		if (released || web.disposed) return;
		if (id < 0) {
			if (controls != null && controls.id == -id) exitFullScreen();
			return;
		}
		if (id == 0 || (controls != null && controls.id == id)) return;
		if (web.isShortVideo() || !canShow() || player != null || controls != null) {
			WebVideoControls.close(web, id);
			return;
		}

		pending = Mode.INLINE;
		pageFullScreen = false;
		controls = new WebVideoControls(web, id);
		if (BuildConfig.D) VideoDiagnostics.event("css_open");
		fullScreenView.addView(controls);
		fullScreenView.setVisibility(VISIBLE);
		updateFullScreen(true);
		controls.start();
	}

	void pageStarted() {
		videoRequest++;
		if (controls != null) exitFullScreen();
	}

	private boolean canShow() {
		return !released && !paused && !web.disposed && fullScreenView.isAttachedToWindow() &&
				fullScreenView.getParent() instanceof View parent && parent.isShown();
	}

	private void updateFullScreen(boolean active) {
		MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
		setFullScreen(a, active);
		if (fixedNavigation) web.recovery.fullscreen(active);
		a.fireBroadcastEvent(FRAGMENT_CONTENT_CHANGED);
	}

	// WebView supplies one custom surface at a time. The callback requests an exit,
	// onHideCustomView acknowledges it (or reports an exit initiated by the site).
	private final class PlayerSession {
		final View view;
		final CustomViewCallback callback;
		final Runnable timeout = this::finish;
		Promise<Void> exiting;

		PlayerSession(View view, CustomViewCallback callback) {
			this.view = view;
			this.callback = callback;
		}

		FutureSupplier<Void> requestExit() {
			if (exiting != null) return exiting;
			exiting = new Promise<>();
			// Keep the surface attached until WebView switches back to inline input.
			// A stalled renderer may never acknowledge the request.
			App.get().getHandler().postDelayed(timeout, EXIT_TIMEOUT_MS);
			callback.onCustomViewHidden();
			return exiting;
		}

		void finish() {
			if (player != this) return;
			App.get().getHandler().removeCallbacks(timeout);
			player = null;
			touchStamp = 0;
			playerContainer().removeView(view);
			fullScreenView.setVisibility(GONE);
			if (!web.disposed) web.setVisibility(VISIBLE);
			updateFullScreen(false);
			if (exiting != null) {
				if (released || web.disposed) exiting.cancel();
				else exiting.complete(null);
			}
			restoreFullScreen();
		}
	}

	@Override
	public void onHideCustomView() {
		if (player != null) player.finish();
	}

	void releaseFullScreen(boolean rendererGone) {
		released = true;
		web.removeCallbacks(restore);
		pending = Mode.INLINE;
		if (player != null) {
			var current = player;
			if (!rendererGone) current.requestExit();
			current.finish();
		} else if (pageFullScreen || controls != null) {
			exitFullScreen();
		}
	}

	public boolean isPageFullScreen() {
		return pageFullScreen;
	}

	public boolean isFullScreen() {
		return player != null || controls != null || pageFullScreen;
	}

	public ViewGroup getFullScreenView() {
		return fullScreenView;
	}

	protected ViewGroup playerContainer() {
		return fullScreenView;
	}

	protected void setFullScreen(MainActivityDelegate a, boolean fullScreen) {
		a.setVideoMode(fullScreen, null);
		updateMenuButton(a, fullScreen);
	}

	void updateMenuButton(MainActivityDelegate a, boolean fullScreen) {
		boolean showMenu = fixedNavigation && pageFullScreen && web.isShortVideo();
		a.getFloatingButton().setVisibility(fullScreen && !showMenu ? GONE : VISIBLE);
	}

	public boolean canEnterFullScreen() {
		return true;
	}

	public void enterFullScreen() {
		if (web.isShortVideo()) return;
		if (!canShow() || isFullScreen()) return;
		pending = Mode.INLINE;
		if (web.videoScript != null) requestVideo(false);
		else requestWebFullScreen();
	}

	private void requestVideo(boolean playingOnly) {
		int request = ++videoRequest;
		web.evaluateJavascript("window.__sumicarVideo?.open(" + playingOnly + ") || 0", result -> {
			if (released || web.disposed) return;
			long id = 0;
			try {
				// WebView can serialize a JavaScript timestamp in exponential notation.
				if (result != null) id = (long) Double.parseDouble(result);
			} catch (NumberFormatException ignored) {
				// The document may have changed while the request was queued.
			}
			if (id <= 0) {
				if (!web.isShortVideo() && !playingOnly && request == videoRequest && canShow() && !isFullScreen()) {
					requestWebFullScreen();
				}
				return;
			}
			if (request == videoRequest) videoChanged(id);
			else if (controls == null || controls.id != id) WebVideoControls.close(web, id);
		});
	}

	private void requestWebFullScreen() {
		if (!web.requestFullScreen()) enterPageFullScreen();
	}

	void toggleFullScreen() {
		if (player != null && player.exiting != null) pending = Mode.PAGE;
		else if (isFullScreen()) exitFullScreen();
		else {
			enterPageFullScreen();
			// The browser's built-in video button may bypass the JavaScript Fullscreen API.
			// Offer the same native controls from the menu, but leave muted previews inline.
			if (!web.isShortVideo() && pageFullScreen && web.videoScript != null) requestVideo(true);
		}
	}

	void enterPageFullScreen() {
		if (!canShow() || isFullScreen()) return;
		pending = Mode.INLINE;
		videoRequest++;
		web.cancelFullScreenRequest();
		pageFullScreen = true;
		updateFullScreen(true);
	}

	public FutureSupplier<Void> exitFullScreen() {
		videoRequest++;
		pending = Mode.INLINE;
		if (player != null) return player.requestExit();
		if (controls != null) {
			var current = controls;
			controls = null;
			current.stop();
			if (BuildConfig.D) VideoDiagnostics.event("css_close");
			fullScreenView.removeView(current);
			fullScreenView.setVisibility(GONE);
			updateFullScreen(false);
			return completedVoid();
		}
		if (pageFullScreen) {
			pageFullScreen = false;
			touchStamp = 0;
			updateFullScreen(false);
		} else if (!web.disposed) {
			web.cancelFullScreenRequest();
		}
		return completedVoid();
	}

	void pauseFullScreen() {
		paused = true;
		if (web.shorts != null) web.shorts.pause(true);
		web.removeCallbacks(restore);
		if (pending != Mode.INLINE) return;
		Mode mode = pageFullScreen ? Mode.PAGE :
				(controls != null || (player != null && player.exiting == null)) ? Mode.PLAYER : Mode.INLINE;
		exitFullScreen();
		pending = mode;
	}

	void resumeFullScreen() {
		paused = false;
		if (web.shorts != null) web.shorts.pause(false);
		if (pending == Mode.INLINE) return;
		web.onResume();
		web.post(restore);
	}

	private void restoreFullScreen() {
		if (paused || player != null || pending == Mode.INLINE) return;
		Mode mode = pending;
		pending = Mode.INLINE;
		if (mode == Mode.PAGE) enterPageFullScreen();
		else enterFullScreen();
	}

	protected boolean onTouchEvent(View v, MotionEvent event) {
		if (fixedNavigation) return false;
		if (!isFullScreen() || (event.getAction() != ACTION_DOWN)) return false;

		MainActivityDelegate a = MainActivityDelegate.get(v.getContext());
		FloatingButton fb = a.getFloatingButton();
		long st = touchStamp = System.currentTimeMillis();

		fb.setVisibility(VISIBLE);
		App.get().getHandler().postDelayed(() -> {
			if (st == touchStamp) fb.setVisibility(GONE);
		}, 3000);

		return false;
	}

	@Override
	public void onGeolocationPermissionsHidePrompt() {
		onGeolocationPermissionsShowPrompt(null, null);
	}

	@Override
	public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
		FutureSupplier<int[]> perm = ActivityDelegate.get(getWebView().getContext()).getAppActivity()
				.checkPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION);
		if (cb != null) {
			perm.onCompletion((p, f) -> {
				if (f != null) {
					Log.e(f);
					cb.invoke(origin, false, false);
					return;
				}

				boolean ok = (p.length == 2) && ((p[0] == PERMISSION_GRANTED) || (p[1] == PERMISSION_GRANTED));
				cb.invoke(origin, ok, true);
			});
		}
	}

	@Override
	public void onPermissionRequest(PermissionRequest request) {
		Log.d("Permissions requested: ", Arrays.toString(request.getResources()));
		Map<String, String> perms = new HashMap<>();
		String[] resources = request.getResources();

		var web = getWebView();
		// Chromium can deliver a permission request after the originating tab has closed.
		var a = MainActivityDelegate.getActivityDelegate(web.getContext()).peek();
		if (web.disposed || !web.isAttachedToWindow() || a == null) {
			request.deny();
			return;
		}
		var origin = request.getOrigin();
		boolean youtube = FermataWebClient.isYoutubeUri(origin);
		if ((a.getAppActivity().isCarActivity() || BuildConfig.STANDALONE_AUTO || youtube) &&
				Arrays.asList(resources).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
			// Never give a projected page the phone microphone or start recording without a tap.
			request.deny();
			if (!web.isShown() || !"https".equals(origin.getScheme()) || origin.getHost() == null || web.getUrl() == null ||
					!origin.getHost().equalsIgnoreCase(android.net.Uri.parse(web.getUrl()).getHost())) return;
			if (youtube) {
				// Dismiss only YouTube's own voice dialog, never an unrelated page prompt.
				web.evaluateJavascript("""
						document.querySelector(
							'ytd-voice-search-dialog-renderer #exit-button button, ' +
							'ytm-voice-search-dialog-renderer .close-button, ' +
							'.ytVoiceSearchDialogViewModelCloseButton button')?.click()
						""", null);
			}
			a.confirmWebVoice(web);
			return;
		}

		for (String p : resources) {
			switch (p) {
				case PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
						perms.put(Manifest.permission.RECORD_AUDIO, p);
				case PermissionRequest.RESOURCE_VIDEO_CAPTURE -> perms.put(Manifest.permission.CAMERA, p);
				case PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> {
					request.grant(resources);
					return;
				}
			}
		}

		if (perms.isEmpty()) {
			Log.d("No permissions granted");
			request.deny();
			return;
		}

		if (BuildConfig.AUTO && a.isCarActivityNotMirror()) {
			// Activity.checkPermissions() is not supported by AA
			Log.d("Granted permissions: ", perms.values());
			request.grant(perms.values().toArray(new String[0]));
			return;
		}

		String[] keys = perms.keySet().toArray(new String[0]);
		FutureSupplier<int[]> perm = a.getAppActivity().checkPermissions(keys);
		perm.onCompletion((r, err) -> {
			if (err != null) {
				Log.e(err, "Permission request failed");
				request.deny();
			} else {
				List<String> granted = new ArrayList<>(r.length);

				for (int i = 0; i < r.length; i++) {
					if (r[i] == PERMISSION_GRANTED) granted.add(perms.get(keys[i]));
				}

				if (granted.isEmpty()) {
					Log.d("No permissions granted");
					request.deny();
				} else {
					Log.d("Granted permissions: ", granted);
					request.grant(granted.toArray(new String[0]));
				}
			}
		});
	}

	@Override
	public boolean onConsoleMessage(ConsoleMessage m) {
		Log.d("[JS:", m.lineNumber(), "] ", m.message());
		return true;
	}
}
