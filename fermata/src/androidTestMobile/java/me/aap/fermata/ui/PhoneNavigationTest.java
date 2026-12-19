package me.aap.fermata.ui;

import static android.view.KeyEvent.KEYCODE_BACK;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;

@RunWith(AndroidJUnit4.class)
public class PhoneNavigationTest {
	private static final String FIRST_PAGE = "https://sumicar.test/first";
	private static final String SECOND_PAGE = "https://sumicar.test/second";

	@Test
	public void youtubePageFullscreenWithInlinePreview() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment) && visibleWebView(a) != null,
					"opens YouTube WebView");
			scenario.onActivity(a -> visibleWebView(a).loadDataWithBaseURL(FIRST_PAGE, """
					<video hidden></video><video id="preview" muted playsinline></video>
					<script>
					const initialHeight = innerHeight;
					const canvas = document.createElement('canvas');
					const video = document.getElementById('preview');
					video.srcObject = canvas.captureStream(10);
					setInterval(() => canvas.getContext('2d').fillRect(0, 0, 100, 100), 100);
					video.onplaying = () => document.title = 'playing';
					setInterval(() => {
					  if (video.paused) return;
					  const r = video.getBoundingClientRect();
					  document.title = r.width >= innerWidth - 1 && r.height >= innerHeight - 1 ? 'expanded' :
					    innerHeight > initialHeight ? 'page' : 'playing';
					}, 100);
					video.play();
					</script>
					""", "text/html", "UTF-8", FIRST_PAGE));
			await(scenario, a -> visibleWebView(a) != null && "playing".equals(visibleWebView(a).getTitle()),
					"muted inline preview is playing");
			scenario.onActivity(a -> {
				ViewGroup button = a.findViewById(R.id.nav_fullscreen);
				assertEquals(a.getString(R.string.nav_fullscreen), button.getContentDescription());
				assertEquals(View.GONE, button.getChildAt(1).getVisibility());
				button.performClick();
			});
			await(scenario, a -> !a.findViewById(R.id.nav_bar).isShown() &&
					visibleWebView(a) != null && "page".equals(visibleWebView(a).getTitle()),
					"YouTube page expands while the preview stays inline");
			// Android's first-use immersive mode tutorial can intercept an injected key event.
			scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
			await(scenario, a -> a.findViewById(R.id.nav_bar).isShown() && visibleWebView(a) != null &&
					"playing".equals(visibleWebView(a).getTitle()) && selected(a, R.id.youtube_fragment),
					"Back exits fullscreen on YouTube");
		}
	}

	@Test
	public void pageFullscreenWithoutVideo() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment}) {
				scenario.onActivity(a -> {
					if (!selected(a, tab)) a.findViewById(tab).performClick();
				});
				await(scenario, a -> selected(a, tab) && visibleWebView(a) != null, "opens web tab");
				String title = "Page without video " + tab;
				scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, title));
				Predicate<MainActivity> loaded = a -> visibleWebView(a) != null &&
						title.equals(visibleWebView(a).getTitle());
				await(scenario, loaded, "loads " + title);
				scenario.onActivity(a -> a.findViewById(R.id.nav_fullscreen).performClick());
				await(scenario, a -> !a.findViewById(R.id.nav_bar).isShown() && loaded.test(a),
						"shows the page fullscreen without a video");
				scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
				await(scenario, a -> a.findViewById(R.id.nav_bar).isShown() && selected(a, tab) &&
						loaded.test(a), "Back restores the same page and tab");
			}
		}
	}

	@Test
	public void settingsNavigationAndMenu() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			scenario.onActivity(a -> a.findViewById(R.id.floating_button).performClick());
			await(scenario, a -> a.findViewById(R.id.settings_fragment) != null, "shows Settings in menu");
			scenario.onActivity(a -> a.findViewById(R.id.settings_fragment).performClick());
			await(scenario, a -> settingsPage(a, R.string.settings), "opens Settings");
			scenario.onActivity(a -> {
				assertTrue(!a.findViewById(R.id.floating_button).isShown());
				ViewGroup list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
				list.getChildAt(0).performClick();
			});
			await(scenario, a -> settingsPage(a, R.string.interface_prefs), "opens Interface");
			scenario.onActivity(a -> a.findViewById(R.id.settings_menu).performClick());
			await(scenario, a -> a.findViewById(R.id.settings_popup).isShown(), "opens Settings menu");
			scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
			await(scenario, a -> !a.findViewById(R.id.settings_popup).isShown() &&
					settingsPage(a, R.string.interface_prefs), "dismisses only the menu");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> settingsPage(a, R.string.settings), "returns to Settings");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> visibleWebView(a) != null && a.findViewById(R.id.floating_button).isShown() &&
					a.findViewById(R.id.nav_bar).isShown(), "restores both navigation controls on YouTube");
		}
	}

	private static boolean settingsPage(MainActivity a, int label) {
		TextView title = a.findViewById(R.id.settings_title);
		ViewGroup list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
		return title != null && title.isShown() && a.getString(label).contentEquals(title.getText()) &&
				list.getChildCount() > 0 && a.findViewById(R.id.nav_bar).getVisibility() == View.GONE;
	}

	@Test
	public void mainTabsAndBackNavigation() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			scenario.onActivity(a -> {
				ViewGroup bar = a.findViewById(R.id.nav_bar);
				int[] ids = {R.id.nav_fullscreen, R.id.youtube_fragment, R.id.fpt_play_fragment};
				assertEquals(ids.length, bar.getChildCount());
				assertTrue(bar.getLeft() > 0 && bar.getRight() < ((View) bar.getParent()).getWidth());
				assertNull(bar.findViewById(R.id.menu));
				for (int i = 0; i < ids.length; i++) assertEquals(ids[i], bar.getChildAt(i).getId());
				assertNull(bar.findViewById(R.id.web_browser_fragment));
				a.findViewById(R.id.fpt_play_fragment).performClick();
			});
			await(scenario, a -> selected(a, R.id.fpt_play_fragment), "selects FPT Play");
			scenario.onActivity(a -> {
				View menu = a.findViewById(R.id.floating_button);
				assertTrue(menu.isShown());
				assertEquals(a.getString(R.string.menu), menu.getContentDescription());
				menu.performClick();
			});
			await(scenario, a -> a.findViewById(R.id.web_browser_fragment) != null, "Browser in floating menu");
			scenario.onActivity(a -> a.findViewById(R.id.web_browser_fragment).performClick());
			await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == R.id.web_browser_fragment
					&& visibleWebView(a) != null,
					"switches to Browser");

			scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, "First page"));
			await(scenario, a -> onPage(a, FIRST_PAGE), "loads first local page");
			scenario.onActivity(a -> visibleWebView(a).clearHistory());
			await(scenario, a -> onPage(a, FIRST_PAGE) && !visibleWebView(a).canGoBack(),
					"first local page is the root");
			scenario.onActivity(a -> loadPage(visibleWebView(a), SECOND_PAGE, "Second page"));
			await(scenario, a -> onPage(a, SECOND_PAGE) && visibleWebView(a).canGoBack(),
					"loads second local page and records history");

			getInstrumentation().sendKeyDownUpSync(KEYCODE_BACK);
			await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == R.id.web_browser_fragment
					&& onPage(a, FIRST_PAGE),
					"one Back stays in Browser and returns to the first page");
			getInstrumentation().sendKeyDownUpSync(KEYCODE_BACK);
			await(scenario, a -> selected(a, R.id.youtube_fragment) && a.hasWindowFocus(),
					"one Back from Browser root returns to foreground YouTube");
		}
	}

	private static void loadPage(WebView web, String url, String title) {
		web.loadDataWithBaseURL(url, "<html><title>" + title + "</title><p>" + title + "</p></html>",
				"text/html", "UTF-8", url);
	}

	private static boolean onPage(MainActivity activity, String url) {
		WebView web = visibleWebView(activity);
		return (web != null) && url.equals(web.getUrl()) && (web.getProgress() == 100);
	}

	private static boolean selected(MainActivity activity, int id) {
		View tab = activity.findViewById(id);
		return (tab != null) && tab.isSelected();
	}

	private static WebView visibleWebView(MainActivity activity) {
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

	private static void await(ActivityScenario<MainActivity> scenario,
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
