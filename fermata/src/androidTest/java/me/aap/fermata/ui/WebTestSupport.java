package me.aap.fermata.ui;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import androidx.test.core.app.ActivityScenario;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;

final class WebTestSupport {
	private static boolean title(MainActivity a, String prefix) {
		WebView web = visibleWebView(a);
		return web != null && String.valueOf(web.getTitle()).startsWith(prefix);
	}

	static String asset(String name) {
		try (var input = getInstrumentation().getContext().getAssets().open(name)) {
			return new String(input.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static void player(ActivityScenario<MainActivity> scenario) {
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

	private static void unmute(ActivityScenario<MainActivity> scenario) {
		scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(
				"video.volume = 0.5; video.muted = false", null));
		await(scenario, a -> title(a, "audible-0.5/"), "enables sound on main player");
	}

	static void checkSound() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	static void checkFullscreen() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
				scenario.onActivity(a -> visibleWebView(a).evaluateJavascript("""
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
						""".formatted(size, size), null));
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
		}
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
		return findWebView(activity.findViewById(R.id.frame_layout));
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
