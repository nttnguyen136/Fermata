package me.aap.fermata.ui;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Rect;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;

final class WebTestSupport {
	private static boolean title(MainActivity a, String prefix) {
		WebView web = visibleWebView(a);
		return web != null && String.valueOf(web.getTitle()).startsWith(prefix);
	}

	private static String readText(InputStream input) throws IOException {
		var output = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		for (int n; (n = input.read(buffer)) != -1; ) output.write(buffer, 0, n);
		return output.toString(StandardCharsets.UTF_8.name());
	}

	static String asset(String name) {
		try (var input = getInstrumentation().getContext().getAssets().open(name)) {
			return readText(input);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	static void player(ActivityScenario<MainActivity> scenario) {
		String html = asset("player.html");
		await(scenario, a -> visibleWebView(a) != null, "opens WebView");
		scenario.onActivity(a -> {
			if (MainActivityDelegate.get(a).getActiveFragmentId() != R.id.web_browser_fragment)
				shortcut(a, R.id.web_browser_fragment);
		});
		await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == R.id.web_browser_fragment &&
				visibleWebView(a) != null, "opens browser");
		scenario.onActivity(a -> {
			var web = visibleWebView(a);
			web.stopLoading();
			web.loadData(android.util.Base64.encodeToString(html.getBytes(StandardCharsets.UTF_8),
					android.util.Base64.NO_WRAP), "text/html", "base64");
		});
		await(scenario, a -> title(a, "muted/"), "plays muted video and preview");
	}

	static void unmute(ActivityScenario<MainActivity> scenario) {
		scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(
				"video.volume = 0.5; video.muted = false", null));
		await(scenario, a -> title(a, "audible-0.5/"), "enables sound on main player");
	}

	// Do not restore the synthetic audio stream into the next test's browser tab.
	static void closePlayer(ActivityScenario<MainActivity> scenario) {
		scenario.onActivity(a -> visibleWebView(a).loadUrl("about:blank"));
		await(scenario, a -> "about:blank".equals(visibleWebView(a).getUrl()) &&
				visibleWebView(a).getProgress() == 100, "unloads test player");
	}

	static void checkSound() {
		WebTestSupport.withActivity(scenario -> {
			player(scenario);
			for (String state : new String[]{"muted/", "audible-0.5/"}) {
				if (state.startsWith("audible")) unmute(scenario);
				String[] before = new String[1];
				scenario.onActivity(a -> {
					before[0] = visibleWebView(a).getTitle();
					// Feed previews can change the video count and index across reloads.
					visibleWebView(a).evaluateJavascript(
								"document.body.prepend(document.createElement('video'))", null);
					visibleWebView(a).reload();
				});
				await(scenario, a -> title(a, state) && !before[0].equals(visibleWebView(a).getTitle()) &&
						visibleWebView(a).getProgress() == 100, "reload keeps video " + state);
			}
			closePlayer(scenario);
		});
	}

	static void checkShorts() {
		withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			String url = "https://m.youtube.com/shorts/local";
			scenario.onActivity(a -> visibleWebView(a).loadDataWithBaseURL(url, """
					<meta name="viewport" content="width=device-width">
					<video id="clip" muted playsinline></video>
					<button data-action="next-video" onclick="document.title='advanced'">Next</button>
					<button style="position:fixed;inset:0" onclick="clip.requestFullscreen().then(() => {
					  if (!document.fullscreenElement && !clip.hasAttribute('data-sumicar-video'))
					    document.title = 'inline';
					})">Expand</button>
					""", "text/html", "UTF-8", url));
			await(scenario, a -> visibleWebView(a) != null && url.equals(visibleWebView(a).getUrl()) &&
					visibleWebView(a).getProgress() == 100 && MainActivityDelegate.get(a).isVideoMode(),
					"expands the Shorts page");
			awaitTouchable(scenario, R.id.floating_button);
			tapCenter(scenario);
			await(scenario, a -> visibleWebView(a) != null && "inline".equals(visibleWebView(a).getTitle())
					&& a.findViewById(R.id.web_controls) == null, "keeps video inline");
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript("""
					const clip = document.querySelector('video');
					Object.defineProperty(clip, 'ended', {value: true, configurable: true});
					clip.dispatchEvent(new Event('ended'));
					Object.defineProperty(clip, 'ended', {value: false});
					Object.defineProperty(clip, 'paused', {value: false});
					clip.dispatchEvent(new Event('seeking'));
					clip.dispatchEvent(new Event('waiting'));
					""", null));
			await(scenario, a -> title(a, "advanced"), "moves to the next clip");
			navigateYouTube(scenario, "/watch?v=local");
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode(), "leaves Shorts");
			scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode() &&
					!a.findViewById(R.id.floating_button).isShown(), "hides menu on ordinary fullscreen page");
			navigateYouTube(scenario, "/shorts/local");
			awaitTouchable(scenario, R.id.floating_button);
			navigateYouTube(scenario, "/watch?v=local");
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode() &&
					!a.findViewById(R.id.floating_button).isShown(), "preserves manual fullscreen after Shorts");
		});
	}

	private static void navigateYouTube(ActivityScenario<MainActivity> scenario, String path) {
		scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(String.format("""
				history.pushState({}, '', '%s');
				window.dispatchEvent(new Event('yt-navigate-finish'));
				""", path), null));
	}

	static void checkFullscreen() {
		WebTestSupport.withActivity(scenario -> {
			player(scenario);
			unmute(scenario);
			scenario.onActivity(a -> visibleWebView(a).zoomBy(2));
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(
					"const check = setInterval(() => { if (visualViewport.width < innerWidth * 0.8) {" +
							" clearInterval(check); document.title = 'zoomed'; } }, 50)", null));
			await(scenario, a -> "zoomed".equals(visibleWebView(a).getTitle()), "zooms page before fullscreen");
			scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
			await(scenario, a -> a.findViewById(R.id.web_controls) != null && visibleWebView(a) != null,
					"expands video from the menu");
			for (String size : new String[]{"320,180", "180,320", "320,240"}) {
				scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(String.format("""
						(() => {
						  size(%s);
						  const checkSize = setInterval(() => {
						    const box = video.getBoundingClientRect();
						    if (video.videoWidth !== canvas.width || video.videoHeight !== canvas.height ||
						        Math.abs(box.width - visualViewport.width) > 2 ||
						        Math.abs(box.height - visualViewport.height) > 2 ||
						        getComputedStyle(video).objectFit !== 'contain') return;
						    clearInterval(checkSize);
						    document.title = 'fit-%s';
						  }, 50);
						})()
						""", size, size), null));
				await(scenario, a -> title(a, "fit-" + size), "fits " + size);
			}
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript("""
					document.documentElement.style.setProperty('--sumicar-fit', 'fill');
					if (getComputedStyle(video).objectFit === 'fill') document.title = 'fit-changed';
					""", null));
			await(scenario, a -> title(a, "fit-changed"), "applies scaling changes during playback");
			await(scenario, a -> !a.findViewById(R.id.web_panel).isShown(), "hides controls while playing");
			tapCenter(scenario);
			await(scenario, a -> a.findViewById(R.id.web_panel).isShown(), "tap brings back native controls");
			scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
			await(scenario, a -> a.findViewById(R.id.web_controls) == null &&
					!MainActivityDelegate.get(a).isVideoMode(), "Back exits CSS fullscreen");
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript("""
					if (getComputedStyle(video).objectFit === 'cover') document.title = 'inline-restored';
					""", null));
			await(scenario, a -> title(a, "inline-restored"), "restores inline player styling");
			closePlayer(scenario);
		});
	}

	static void tapCenter(ActivityScenario<MainActivity> scenario) {
		scenario.onActivity(a -> {
			View root = a.getWindow().getDecorView();
			long now = SystemClock.uptimeMillis();
			for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
				MotionEvent event = MotionEvent.obtain(now, now, action, root.getWidth() / 2f,
						root.getHeight() / 2f, 0);
				a.dispatchTouchEvent(event);
				event.recycle();
			}
		});
	}

	static void shortcut(MainActivity a, int id) {
		a.findViewById(R.id.floating_button).performClick();
		View menu = a.findViewById(R.id.nav_menu_view);
		assertTrue(menu.isShown());
		View item = menu.findViewById(id);
		assertTrue(item != null && item.isShown());
		if (id == R.id.nav_fullscreen) assertTrue(item instanceof me.aap.utils.ui.menu.OverlayMenuItem);
		item.performClick();
	}

	static WebView visibleWebView(MainActivity activity) {
		var fragment = MainActivityDelegate.get(activity).getActiveFragment();
		return fragment == null || fragment.isHidden() ? null : findWebView(fragment.getView());
	}

	private static WebView findWebView(View view) {
		if ((view == null) || (view.getVisibility() != View.VISIBLE)) return null;
		if (view instanceof WebView web) return web;
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); i++) {
				WebView web = findWebView(group.getChildAt(i));
				if (web != null) return web;
			}
		}
		return null;
	}

	static void withActivity(Consumer<ActivityScenario<MainActivity>> test) {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			try {
				test.accept(scenario);
			} catch (AssertionError | RuntimeException failure) {
				// Capture before ActivityScenario.close() tears down the failing UI.
				try {
					String run = InstrumentationRegistry.getArguments().getString("sumicarRun");
					if (run != null && run.matches("[0-9a-f]{32}")) {
						String file = "/data/local/tmp/sumicar-" + run + "/" + SystemClock.uptimeMillis() + ".png";
						var fd = getInstrumentation().getUiAutomation().executeShellCommand("screencap -p " + file);
						try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
							Log.e("SumicarVideo", "Failure screenshot " + file + " " +
									readText(stream));
						}
					}
				} catch (Exception error) {
					failure.addSuppressed(error);
				}
				try {
					scenario.onActivity(activity -> {
						var fragment = MainActivityDelegate.get(activity).getActiveFragment();
						WebView web = visibleWebView(activity);
						String url = web == null ? null : web.getUrl();
						Uri uri = url == null ? Uri.EMPTY : Uri.parse(url);
						// Only include paths from local test pages. Exclude credentials and query strings.
						String page = uri.getHost() == null ? uri.getScheme() :
								uri.getScheme() + "://" + uri.getHost() +
										("sumicar.test".equals(uri.getHost()) ? uri.getPath() : "");
						Log.e("SumicarVideo", "fragment=" + fragment + " url=" + page +
								" progress=" + (web == null ? "none" : web.getProgress()));
					});
				} catch (Exception error) {
					failure.addSuppressed(error);
				}
				throw failure;
			}
		}
	}

	static Rect awaitTouchable(ActivityScenario<MainActivity> scenario, int id) {
		Rect bounds = new Rect();
		await(scenario, a -> {
			View v = a.findViewById(id);
			return v != null && v.isShown() && v.isEnabled() && v.getGlobalVisibleRect(bounds) && !bounds.isEmpty();
		}, "touchable " + getInstrumentation().getTargetContext().getResources().getResourceEntryName(id));
		return bounds;
	}

	static void await(ActivityScenario<MainActivity> scenario,
														Predicate<MainActivity> condition, String expectation) {
		long deadline = SystemClock.uptimeMillis() + 15_000;
		AtomicBoolean satisfied = new AtomicBoolean();
		do {
			scenario.onActivity(activity -> satisfied.set(condition.test(activity)));
			if (satisfied.get()) return;
			SystemClock.sleep(100);
		} while (SystemClock.uptimeMillis() < deadline);
		fail("Expected Sumicar " + expectation);
	}
}
