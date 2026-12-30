package me.aap.fermata.ui;

import static android.view.KeyEvent.KEYCODE_BACK;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static me.aap.fermata.ui.WebTestSupport.asset;
import static me.aap.fermata.ui.WebTestSupport.await;
import static me.aap.fermata.ui.WebTestSupport.awaitTouchable;
import static me.aap.fermata.ui.WebTestSupport.checkFullscreen;
import static me.aap.fermata.ui.WebTestSupport.checkSound;
import static me.aap.fermata.ui.WebTestSupport.shortcut;
import static me.aap.fermata.ui.WebTestSupport.tapCenter;
import static me.aap.fermata.ui.WebTestSupport.visibleWebView;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CHECK_UPDATES;
import static me.aap.fermata.ui.activity.MainActivityPrefs.CHECK_UPDATES_STAMP;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE_LEFT;
import static me.aap.fermata.ui.activity.MainActivityPrefs.WEB_RESCUE_OPACITY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.action.Key;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.media.service.PlaybackEvent;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.SharedPreferenceStore;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.PlayUpdates;
import me.aap.fermata.ui.fragment.FloatingMenu;
import me.aap.fermata.ui.fragment.ShortVideoPrefs;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.activity.MainActivityDelegate;

@RunWith(AndroidJUnit4.class)
public class PhoneNavigationTest {
	private static final String FIRST_PAGE = "https://sumicar.test/first";
	private static final String SECOND_PAGE = "https://sumicar.test/second";

	private static final List<Runnable> restoreDomains = new ArrayList<>();

	@BeforeClass
	public static void markSuiteStart() {
		android.util.Log.i("SumicarVideo", "suite_started");
		// Local HTML fixtures use reserved .test hosts, including during renderer recovery.
		for (String name : new String[]{"web", "fpt_play", "tiktok"}) {
			var store = SharedPreferenceStore.create(getInstrumentation().getTargetContext(), name);
			var key = PreferenceStore.Pref.sa("DOMAIN_EXCEPTIONS");
			var saved = store.getStringArrayPref(key);
			restoreDomains.add(() -> store.applyStringArrayPref(key, saved));
			store.applyStringArrayPref(key, new String[]{"sumicar.test", "short-menu.test"});
		}
	}

	@AfterClass
	public static void restoreDomains() {
		restoreDomains.forEach(Runnable::run);
		restoreDomains.clear();
	}

	@Test
	public void blocksExternalNavigationInAppTabs() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.tiktok_fragment}) {
				scenario.onActivity(a -> shortcut(a, tab));
				await(scenario, a -> selected(a, tab) && visibleWebView(a) != null, "opens app tab");
				commitLocalDocument(scenario);
				String target = tab == R.id.youtube_fragment ? "https://fakeyoutube.com/" : "https://youtube.com/";
				scenario.onActivity(a -> {
					WebView web = visibleWebView(a);
					web.stopLoading();
					loadPage(web, FIRST_PAGE, "Ready");
				});
				await(scenario, a -> onPage(a, FIRST_PAGE) && "Ready".equals(visibleWebView(a).getTitle()),
						"loads an allowed exception");
				scenario.onActivity(a -> {
					WebView web = visibleWebView(a);
					web.loadUrl(target);
					web.evaluateJavascript(String.format("""
							const target = '%s';
							const link = document.createElement('a');
							link.href = target;
							link.click();
							setTimeout(() => window.open(target, '_blank'), 100);
							setTimeout(() => location.replace(target), 200);
							setTimeout(() => document.title = 'Still here', 500);
							""", target), null);
				});
				await(scenario, a -> selected(a, tab) && onPage(a, FIRST_PAGE) &&
						"Still here".equals(visibleWebView(a).getTitle()), "keeps the same page and tab");
			}
		});
	}

	@Test
	public void googlePlayUpdatePrompt() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> MainActivity.getActiveInstance() == a && visibleWebView(a) != null,
					"opens the phone WebView");
			var manager = new FakeAppUpdateManager(getInstrumentation().getTargetContext());
			var prefs = MainActivityDelegate.get(MainActivity.getActiveInstance()).getPrefs();
			boolean enabled = prefs.getBooleanPref(CHECK_UPDATES);
			long stamp = prefs.getLongPref(CHECK_UPDATES_STAMP);
			try {
				prefs.removePref(CHECK_UPDATES_STAMP);
				prefs.applyBooleanPref(CHECK_UPDATES, true);
				manager.setUpdateNotAvailable();
				scenario.onActivity(a -> PlayUpdates.check(a, manager));
				getInstrumentation().waitForIdleSync();
				assertTrue(!manager.isImmediateFlowVisible());
				assertEquals(0L, prefs.getLongPref(CHECK_UPDATES_STAMP));

				manager.setUpdateAvailable(Integer.MAX_VALUE);
				prefs.applyBooleanPref(CHECK_UPDATES, false);
				scenario.onActivity(a -> PlayUpdates.check(a, manager));
				getInstrumentation().waitForIdleSync();
				assertTrue(!manager.isImmediateFlowVisible());

				prefs.applyBooleanPref(CHECK_UPDATES, true);
				scenario.onActivity(a -> PlayUpdates.check(a, manager));
				await(scenario, a -> manager.isImmediateFlowVisible(), "offers Google Play update");
				scenario.onActivity(a -> {
					manager.userRejectsUpdate();
					PlayUpdates.check(a, manager);
				});
				getInstrumentation().waitForIdleSync();
				assertTrue(!manager.isImmediateFlowVisible());
			} finally {
				prefs.applyBooleanPref(CHECK_UPDATES, enabled);
				prefs.applyLongPref(CHECK_UPDATES_STAMP, stamp);
			}
		});
	}

	@Test
	@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
	public void stalledPageOffersRecoveryAndClearsPromptWhenResponsive() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, "Stall"));
			await(scenario, a -> "Stall".equals(visibleWebView(a).getTitle()), "loads local page");
			scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode(), "enters fullscreen");
			// Stall only the local test page. The Android UI must remain interactive.
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(
					"""
					document.title = 'Stalling';
					const deadline = performance.now() + 9000;
					while (performance.now() < deadline) {}
					document.title = 'Recovered';
					""", null));
			// The renderer watchdog needs an input event while the page is blocked.
			await(scenario, a -> "Stalling".equals(visibleWebView(a).getTitle()), "starts renderer stall");
			tapCenter(scenario);
			await(scenario, a -> a.findViewById(R.id.web_retry) != null, "offers to reopen stalled page");
			await(scenario, a -> a.findViewById(R.id.web_retry) == null, "clears prompt after recovery");
			scenario.onActivity(a -> a.findViewById(R.id.web_rescue).performClick());
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode(), "exits fullscreen");
		});
	}

	@Test
	public void floatingMenuUsesWebRecoverySettings() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, "Recovery"));
			await(scenario, a -> onPage(a, FIRST_PAGE), "loads recovery page");
			scenario.onActivity(a -> {
				var delegate = MainActivityDelegate.get(a);
				var prefs = delegate.getPrefs();
				boolean enabled = prefs.getBooleanPref(WEB_RESCUE);
				boolean left = prefs.getBooleanPref(WEB_RESCUE_LEFT);
				int opacity = prefs.getIntPref(WEB_RESCUE_OPACITY);
				try {
					assertNull(a.findViewById(R.id.nav_bar).findViewById(R.id.nav_fullscreen));
					prefs.applyBooleanPref(WEB_RESCUE, false);
					shortcut(a, R.id.nav_fullscreen);
					assertTrue(delegate.isVideoMode());
					assertNull(a.findViewById(R.id.web_rescue));
					a.getOnBackPressedDispatcher().onBackPressed();

					prefs.applyBooleanPref(WEB_RESCUE, true);
					prefs.applyBooleanPref(WEB_RESCUE_LEFT, true);
					prefs.applyIntPref(WEB_RESCUE_OPACITY, 65);
					shortcut(a, R.id.nav_fullscreen);
					View button = a.findViewById(R.id.web_rescue);
					assertEquals(0.65f, button.getAlpha(), 0.001f);
					var layout = (FrameLayout.LayoutParams) button.getLayoutParams();
					assertEquals(android.view.Gravity.TOP | android.view.Gravity.LEFT, layout.gravity);
					button.performClick();
					assertTrue(!delegate.isVideoMode());
				} finally {
					prefs.applyBooleanPref(WEB_RESCUE, enabled);
					prefs.applyBooleanPref(WEB_RESCUE_LEFT, left);
					prefs.applyIntPref(WEB_RESCUE_OPACITY, opacity);
				}
			});
		});
	}

	@Test
	public void rescueExitsOrRecreatesFullscreenPage() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] original = new WebView[1];
			scenario.onActivity(a -> {
				original[0] = visibleWebView(a);
				loadPage(original[0], FIRST_PAGE, "Recovery");
			});
			await(scenario, a -> onPage(a, FIRST_PAGE), "loads recovery page");
			for (boolean hold : new boolean[]{false, true}) {
				scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
				await(scenario, a -> {
					View button = a.findViewById(R.id.web_rescue);
					return button != null && button.isShown() && button.getWidth() > 0;
				}, "shows native recovery button");
				scenario.onActivity(a -> {
					View button = a.findViewById(R.id.web_rescue);
					int[] xy = new int[2];
					button.getLocationInWindow(xy);
					long now = SystemClock.uptimeMillis();
					for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
						MotionEvent event = MotionEvent.obtain(now, now, action,
								xy[0] + button.getWidth() / 2f, xy[1] + button.getHeight() / 2f, 0);
						a.dispatchTouchEvent(event);
						event.recycle();
						if (hold) break;
					}
				});
				await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() &&
						a.findViewById(R.id.web_rescue) == null && visibleWebView(a) != null &&
						(visibleWebView(a) != original[0]) == hold, "recovers fullscreen page");
			}
		});
	}

	@Test
	@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
	public void rendererLossRecreatesPageAndStopsCrashLoop() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] original = new WebView[1];
			for (int attempt = 0; attempt < 2; attempt++) {
				String page = attempt == 0 ? FIRST_PAGE : SECOND_PAGE;
				scenario.onActivity(a -> {
					original[0] = visibleWebView(a);
					loadPage(original[0], page, "Renderer");
				});
				await(scenario, a -> page.equals(visibleWebView(a).getUrl()) &&
						"Renderer".equals(visibleWebView(a).getTitle()), "loads page before renderer loss");
				// The first crash owns a player surface, the second owns page fullscreen.
				View[] surface = new View[1];
				if (attempt == 0) {
					scenario.onActivity(a -> {
						surface[0] = new FrameLayout(a);
						original[0].getWebChromeClient().onShowCustomView(surface[0],
								() -> fail("must not call back into a dead renderer"));
					});
				} else {
					scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
				}
				await(scenario, a -> MainActivityDelegate.get(a).isVideoMode(), "enters fullscreen");
				scenario.onActivity(a -> assertTrue(original[0].getWebViewRenderProcess().terminate()));
				await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() &&
						visibleWebView(a) != null && visibleWebView(a) != original[0], "replaces dead WebView");
				if (attempt == 0) {
					scenario.onActivity(a -> assertNull(surface[0].getParent()));
					await(scenario, a -> onPage(a, FIRST_PAGE), "finishes reopening current URL");
				} else {
					scenario.onActivity(a -> {
						View retry = a.findViewById(R.id.web_retry);
						assertTrue(retry.isShown());
						retry.performClick();
					});
					await(scenario, a -> page.equals(visibleWebView(a).getUrl()), "allows manual retry");
				}
			}
		});
	}

	@Test
	public void fullscreenPreservesPlayerTouchHandler() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			AtomicBoolean tapped = new AtomicBoolean();
			View[] target = new View[1];
			scenario.onActivity(a -> {
				var player = new FrameLayout(a);
				var controls = new View(a);
				controls.setOnTouchListener((v, event) -> {
					if (event.getActionMasked() == MotionEvent.ACTION_UP) tapped.set(true);
					return true;
				});
				player.addView(controls);
				visibleWebView(a).getWebChromeClient().onShowCustomView(player, () -> {});
				target[0] = controls;
			});
			await(scenario, a -> target[0].isShown() && target[0].getWidth() > 0, "lays out fullscreen controls");
			tapCenter(scenario);
			assertTrue("WebView player receives the entire gesture", tapped.get());
			scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
		});
	}

	@Test
	public void fullscreenSessionOwnsSurfaceUntilWebViewHidesIt() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> {
				var web = visibleWebView(a);
				var chrome = web.getWebChromeClient();
				var first = new FrameLayout(a);
				int[] requests = {0};
				chrome.onShowCustomView(first, () -> requests[0]++);
				chrome.onHideCustomView();
				assertEquals("a browser exit must not request another exit", 0, requests[0]);
				assertNull(first.getParent());

				var second = new FrameLayout(a);
				chrome.onShowCustomView(second, () -> {
					assertTrue("player still mounted during exit request", second.isAttachedToWindow());
					requests[0]++;
				});
				a.findViewById(R.id.web_rescue).performClick();
				a.getOnBackPressedDispatcher().onBackPressed();
				assertEquals("one exit request per player", 1, requests[0]);
				assertTrue(second.isAttachedToWindow());
				chrome.onHideCustomView();
				assertNull(second.getParent());
				assertTrue(web.isShown());
				assertNull(a.findViewById(R.id.web_rescue));

				var third = new FrameLayout(a);
				chrome.onShowCustomView(third, () -> {
					requests[0]++;
					chrome.onHideCustomView();
					shortcut(a, R.id.nav_fullscreen);
				});
				a.getOnBackPressedDispatcher().onBackPressed();
				assertNull(third.getParent());
				assertEquals(2, requests[0]);
				chrome.onHideCustomView();
				assertTrue("page still owns fullscreen", MainActivityDelegate.get(a).isVideoMode());
			});
		});
	}

	@Test
	public void pendingExitSurvivesPauseAndMissingAcknowledgement() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			View[] oldPlayer = new View[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				oldPlayer[0] = new FrameLayout(a);
				web[0].getWebChromeClient().onShowCustomView(oldPlayer[0], () -> {});
				a.findViewById(R.id.web_rescue).performClick();
			});
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
			scenario.onActivity(a -> {
				var late = new FrameLayout(a);
				AtomicBoolean rejected = new AtomicBoolean();
				web[0].getWebChromeClient().onShowCustomView(late, () -> rejected.set(true));
				assertTrue(rejected.get());
				assertNull(late.getParent());
			});
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
			await(scenario, a -> oldPlayer[0].getParent() == null && web[0].isShown() &&
					!MainActivityDelegate.get(a).isVideoMode(), "recovers when the renderer never responds");
			scenario.onActivity(a -> {
				shortcut(a, R.id.nav_fullscreen);
				web[0].getWebChromeClient().onHideCustomView();
				assertTrue(MainActivityDelegate.get(a).isVideoMode());
			});
		});
	}

	private static void enableCarWebView(WebView web) {
		// Exercise the car WebView branch on the phone emulator.
		try {
			var car = web.getClass().getSuperclass().getDeclaredField("isCar");
			car.setAccessible(true);
			car.setBoolean(web, true);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void reloadRestoresVideoSound() {
		checkSound();
	}

	@Test
	public void menuExpandsPlayingBrowserVideo() {
		checkFullscreen();
	}

	@Test
	public void shortsStayInlineAndRestorePage() {
		WebTestSupport.checkShorts();
	}

	@Test
	public void fullscreenSurvivesFiftyCycles() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				web[0].loadDataWithBaseURL(FIRST_PAGE, """
						<meta name="viewport" content="width=device-width">
						<video id="movie" muted playsinline style="width:160px"></video>
						<button style="position:fixed;inset:0" onclick="movie.requestFullscreen()">Open</button>
						<script>
						const canvas = document.createElement('canvas');
						movie.srcObject = canvas.captureStream(5);
						setInterval(() => canvas.getContext('2d').fillRect(0, 0, 80, 80), 200);
						movie.onplaying = () => document.title = 'playing';
						movie.play();
						</script>
						""", "text/html", "UTF-8", FIRST_PAGE);
			});
			await(scenario, a -> "playing".equals(web[0].getTitle()), "starts test stream");
			for (int i = 1; i <= 50; i++) {
				tapCenter(scenario);
				await(scenario, a -> a.findViewById(R.id.web_panel) != null &&
						a.findViewById(R.id.web_panel).getHeight() > 0 &&
						!a.findViewById(R.id.web_seek).isEnabled() && web[0].isShown(), "opens cycle " + i);
				tapBackdrop(scenario);
				await(scenario, a -> !a.findViewById(R.id.web_panel).isShown(), "hides controls " + i);
				tapBackdrop(scenario);
				awaitTouchable(scenario, R.id.web_toggle);
				getInstrumentation().waitForIdleSync();
				scenario.onActivity(a -> a.findViewById(R.id.web_exit).performClick());
				await(scenario, a -> a.findViewById(R.id.web_controls) == null &&
						!MainActivityDelegate.get(a).isVideoMode() && visibleWebView(a) == web[0], "exits cycle " + i);
				scenario.onActivity(a -> web[0].evaluateJavascript("""
						if (!movie.paused && movie.offsetWidth === 160 && !document.fullscreenElement)
						  document.title = 'inline' + (window.cycles = (window.cycles || 0) + 1);
						""", null));
				String expected = "inline" + i;
				await(scenario, a -> expected.equals(web[0].getTitle()), "restores inline playback " + i);
			}
			android.util.Log.i("SumicarVideo", "cycles_completed count=50");
		});
	}

	@Test
	public void nativeVideoControlsExitWhileScriptIsBusy() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				web[0].loadDataWithBaseURL(FIRST_PAGE, """
						<meta name="viewport" content="width=device-width">
						<div style="position:fixed;inset:0" onclick="this.requestFullscreen()">
						  <video id="movie" muted playsinline style="width:160px"></video>
						</div>
						<script>
						movie.srcObject = document.createElement('canvas').captureStream(5);
						requestAnimationFrame(() => requestAnimationFrame(() => document.title = 'ready'));
						</script>
						""", "text/html", "UTF-8", FIRST_PAGE);
			});
			await(scenario, a -> "ready".equals(web[0].getTitle()), "loads local video");
			tapCenter(scenario);
			await(scenario, a -> a.findViewById(R.id.web_controls) != null, "enters CSS fullscreen");
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
			await(scenario, a -> a.findViewById(R.id.web_controls) == null, "detaches controls on pause");
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
			// The first player state arrives asynchronously after the overlay is attached.
			await(scenario, a -> {
				TextView speed = a.findViewById(R.id.web_speed);
				return a.hasWindowFocus() && speed != null && speed.isShown() && speed.length() > 0 &&
						a.findViewById(R.id.web_exit).getWidth() > 0;
			}, "restores CSS fullscreen and receives player state");
			scenario.onActivity(a -> web[0].evaluateJavascript("""
					document.title = 'busy';
					setTimeout(() => {
					  const end = performance.now() + 2500;
					  while (performance.now() < end) {}
					  document.title = 'responsive';
					}, 0);
					""", null));
			await(scenario, a -> "busy".equals(web[0].getTitle()), "starts busy script");
			tapBackdrop(scenario);
			await(scenario, a -> !a.findViewById(R.id.web_panel).isShown(), "hides controls while busy");
			tapBackdrop(scenario);
			tap(awaitTouchable(scenario, R.id.web_exit));
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() &&
					a.findViewById(R.id.web_controls) == null, "removes overlay without waiting for JS");
			scenario.onActivity(a -> assertEquals("busy", web[0].getTitle()));
			await(scenario, a -> "responsive".equals(web[0].getTitle()), "finishes busy script");
			scenario.onActivity(a -> web[0].evaluateJavascript(
					"if (movie.offsetWidth === 160) document.title = 'inline'", null));
			await(scenario, a -> "inline".equals(web[0].getTitle()), "restores CSS after the stall");
		});
	}

	@Test
	public void phoneWebVideoControls() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.tiktok_fragment, R.id.web_browser_fragment}) {
				scenario.onActivity(a -> {
					if (!selected(a, tab)) shortcut(a, tab);
				});
				await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == tab && visibleWebView(a) != null, "opens web tab");
				scenario.onActivity(a -> {
					web[0] = visibleWebView(a);
					web[0].loadDataWithBaseURL(FIRST_PAGE, """
							<meta name="viewport" content="width=device-width">
							<title>ready</title>
							<div style="transform:translate(4px, 8px);overflow:hidden;width:160px">
							  <video hidden></video>
							  <video id="media" style="width:150px;height:90px"></video>
							</div>
							<button style="position:fixed;inset:0" onclick="media.requestFullscreen()">Open</button>
							<script>
							let t = 30, paused = true;
							Object.defineProperties(media, {
							  duration: {value: 100},
							  paused: {get: () => paused},
							  currentTime: {get: () => t, set: value => {t = value; document.title = 'at' + Math.round(t);}}
							});
							media.onratechange = () => document.title = 'speed' + media.playbackRate;
							media.playbackRate = 1.25;
							media.play = () => {paused = false; document.title = 'play'; return Promise.resolve();};
							media.pause = () => {paused = true; document.title = 'pause';};
							</script>
							""", "text/html", "UTF-8", FIRST_PAGE);
				});
				await(scenario, a -> "speed1.25".equals(web[0].getTitle()), "opens test video");
				// A title change can precede the first frame with a working hit target.
				AtomicBoolean drawn = new AtomicBoolean();
				scenario.onActivity(a -> web[0].postVisualStateCallback(0, new WebView.VisualStateCallback() {
					@Override
					public void onComplete(long requestId) {
						web[0].postOnAnimation(() -> drawn.set(true));
					}
				}));
				await(scenario, a -> drawn.get() && web[0].isShown(), "draws the video button");
				tapCenter(scenario);
				await(scenario, a -> web[0].isShown(), "shows WebView");
				Rect button = awaitTouchable(scenario, R.id.web_toggle);
				tap(button);
				await(scenario, a -> "play".equals(web[0].getTitle()), "plays the selected video");
				tap(awaitTouchable(scenario, R.id.web_toggle));
				await(scenario, a -> "pause".equals(web[0].getTitle()), "pauses the same video");
				scenario.onActivity(a -> {
					assertTrue(!a.findViewById(R.id.web_previous).isShown());
					assertTrue(!a.findViewById(R.id.web_next).isShown());
					Rect row = new Rect();
					assertTrue(a.findViewById(R.id.web_seek).getGlobalVisibleRect(row));
					for (int id : new int[]{R.id.web_speed, R.id.web_exit}) {
						Rect edge = new Rect();
						assertTrue(a.findViewById(id).getGlobalVisibleRect(edge));
						assertEquals(row.centerY(), edge.centerY(), 1);
					}
					web[0].evaluateJavascript("""
							const player = media.parentElement;
							player.id = 'movie_player';
							player.insertAdjacentHTML('beforeend', '<button class="ytp-prev-button"></button>');
							player.lastElementChild.onclick = () => document.title = 'previous';
							player.nextVideo = () => document.title = 'next';
							""", null);
				});
				Rect track = awaitTouchable(scenario, R.id.web_next);
				assertEquals(button.centerY(), track.centerY(), 1);
				tap(track);
				await(scenario, a -> "next".equals(web[0].getTitle()), "plays next without closing");
				track = awaitTouchable(scenario, R.id.web_previous);
				assertEquals(button.centerY(), track.centerY(), 1);
				tap(track);
				await(scenario, a -> "previous".equals(web[0].getTitle()), "plays previous without closing");
				scenario.onActivity(a -> {
					for (int i = 0; i < 3; i++) {
						tapVideo(a, MotionEvent.ACTION_DOWN);
						tapVideo(a, MotionEvent.ACTION_UP);
					}
				});
				await(scenario, a -> "at50".equals(web[0].getTitle()), "rapid taps skip twice");
				scenario.onActivity(a -> tapVideo(a, MotionEvent.ACTION_DOWN));
				await(scenario, a -> "speed2".equals(web[0].getTitle()), "hold temporarily doubles speed");
				scenario.onActivity(a -> tapVideo(a, MotionEvent.ACTION_CANCEL));
				await(scenario, a -> "speed1.25".equals(web[0].getTitle()), "cancel restores the previous speed");
				tapCenter(scenario);
				tap(awaitTouchable(scenario, R.id.web_seek));
				await(scenario, a -> "at50".equals(web[0].getTitle()), "seeks to midpoint");
				tapBackdrop(scenario);
				await(scenario, a -> !a.findViewById(R.id.web_toggle).isShown(), "hides transport");
				tap(track);
				tap(track);
				await(scenario, a -> "at40".equals(web[0].getTitle()), "double tap over previous rewinds");
				scenario.onActivity(a -> a.findViewById(R.id.web_forward).performClick());
				await(scenario, a -> "at50".equals(web[0].getTitle()), "forward restores midpoint");
				scenario.onActivity(a -> web[0].evaluateJavascript(
						"media.parentElement.lastElementChild.disabled = true", null));
				await(scenario, a -> !a.findViewById(R.id.web_previous).isShown() &&
						a.findViewById(R.id.web_next).isShown(), "hides only the unavailable direction");
				scenario.onActivity(a -> a.findViewById(R.id.web_exit).performClick());
				await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() &&
						a.findViewById(R.id.web_controls) == null, "exits video mode");
				scenario.onActivity(a -> web[0].evaluateJavascript("""
						if (!document.fullscreenElement && media.offsetWidth === 150 && Math.round(media.currentTime) === 50)
						  document.title = 'inline';
						""", null));
				await(scenario, a -> "inline".equals(web[0].getTitle()), "restores the original inline player");
			}
		});
	}

	private static void tapBackdrop(ActivityScenario<MainActivity> scenario) {
		Rect bounds = new Rect();
		scenario.onActivity(a -> assertTrue(a.findViewById(R.id.web_controls).getGlobalVisibleRect(bounds)));
		bounds.bottom = bounds.centerY();
		tap(bounds);
	}

	private static void tapVideo(MainActivity activity, int action) {
		View overlay = activity.findViewById(R.id.web_controls);
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, overlay.getWidth() * 0.75f,
				overlay.getHeight() / 4f, 0);
		overlay.dispatchTouchEvent(event);
		event.recycle();
	}

	@Test
	public void carRescueThenYouTubeFullscreen() {
		var prefs = getInstrumentation().getTargetContext().getSharedPreferences("web", 0);
		String previous = prefs.getString("VIDEO_SCALE", null);
		prefs.edit().putString("VIDEO_SCALE", "none").apply();
		try {
			WebTestSupport.withActivity(scenario -> {
				await(scenario, a -> visibleWebView(a) != null, "opens WebView");
				WebView[] web = new WebView[1];
				scenario.onActivity(a -> {
					web[0] = visibleWebView(a);
					enableCarWebView(web[0]);
					web[0].loadDataWithBaseURL("https://m.youtube.com/watch?v=test", """
							<meta name="viewport" content="width=device-width">
							<style>
							#player-container-id, button {position:fixed;inset:0}
							#player-container-id video {object-fit:cover !important}
							:fullscreen button {inset:auto 0 0 auto}
							</style>
							<div id="player-container-id">
							  <video muted playsinline></video>
							  <button class="fullscreen-icon">Fullscreen</button>
							</div>
							<script>
							const player = document.querySelector('div');
							const video = document.querySelector('video');
							const canvas = document.createElement('canvas');
							video.srcObject = canvas.captureStream(10);
							setInterval(() => canvas.getContext('2d').fillRect(0, 0, 80, 80), 100);
							video.onplaying = () => document.title = 'playing';
							video.play();
							let exits = 0, enteredAt, exitRequested = false;
							// After exit the site switches layouts without the Fullscreen API.
							player.onclick = () => {
							  if (!exits) player.requestFullscreen();
							  else document.title = 'site-controls';
							};
							setInterval(() => {
							  const r = video.getBoundingClientRect();
							  if (video.paused || document.fullscreenElement) return;
							  if (r.width >= innerWidth - 2 && r.height >= innerHeight - 2) {
							    if (enteredAt == null) enteredAt = video.currentTime;
							    if (video.currentTime > enteredAt && getComputedStyle(video).objectFit === 'scale-down')
							      document.title = 'expanded';
							  } else if (enteredAt != null) {
							    enteredAt = null;
							    // A viewport resize during entry is not a rescue-button exit.
							    if (!exitRequested) return;
							    exitRequested = false;
							    const button = player.querySelector('button');
							    button.replaceWith(button.cloneNode(true));
							    player.style.cssText = "transform:scale(1);transition:all 0.2s";
							    document.title = 'inline' + (++exits);
							  }
							}, 60);
							</script>
							""", "text/html", "UTF-8", "https://m.youtube.com/watch?v=test");
				});
				// YouTube may enter fullscreen on playback before the first tap.
				await(scenario, a -> "playing".equals(web[0].getTitle()) ||
						"expanded".equals(web[0].getTitle()), "starts YouTube video");
				for (int i = 0; i < 3; i++) {
					boolean[] inline = new boolean[1];
					scenario.onActivity(a -> inline[0] = a.findViewById(R.id.web_controls) == null);
					if (inline[0]) tapCenter(scenario);
					await(scenario, a -> "expanded".equals(web[0].getTitle()), "opens YouTube player");
					await(scenario, a -> a.findViewById(R.id.web_controls) != null &&
							a.findViewById(R.id.web_toggle).isShown() && web[0].isShown(), "native controls over video");
					tapBackdrop(scenario);
					await(scenario, a -> !a.findViewById(R.id.web_panel).isShown(), "tap hides native controls");
					tapBackdrop(scenario);
					await(scenario, a -> a.findViewById(R.id.web_panel).isShown(), "non-seekable live controls return");
					String expected = "inline" + (i + 1);
					AtomicBoolean armed = new AtomicBoolean();
					scenario.onActivity(a -> web[0].evaluateJavascript("exitRequested = true",
							result -> armed.set("true".equals(result))));
					await(scenario, a -> armed.get(), "arms inline playback check");
					tap(awaitTouchable(scenario, R.id.web_rescue));
					await(scenario, a -> expected.equals(web[0].getTitle()) && web[0].isShown() &&
							!MainActivityDelegate.get(a).isVideoMode(), "returns to inline playback");
				}
			});
		} finally {
			prefs.edit().putString("VIDEO_SCALE", previous).apply();
		}
	}

	@Test
	public void carYoutubeNextKeepsPlaying() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment) && visibleWebView(a) != null &&
					visibleWebView(a).getUrl() != null,
					"opens YouTube WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				// Let WebView commit a local document before replacing the initial network navigation.
				loadPage(web[0], FIRST_PAGE, "Initial");
			});
			await(scenario, a -> "Initial".equals(web[0].getTitle()) && web[0].getProgress() == 100,
					"finishes the initial navigation");
			scenario.onActivity(a -> {
				enableCarWebView(web[0]);
				String url = "https://m.youtube.com/watch?v=abcdefghijk";
				web[0].loadDataWithBaseURL(url, """
						<meta name="viewport" content="width=device-width">
						<div id="movie_player"><video></video><video></video><video></video></div>
						<script>
						(() => {
						  const player = document.getElementById('movie_player');
						  const clips = Array.from(player.querySelectorAll('video'));
						  const canvas = document.createElement('canvas');
						  const ctx = canvas.getContext('2d');
						  let index = 0, startTime, frame = 0;
						  function play(clip) {
						    clip.srcObject = canvas.captureStream(10);
						    return clip.play();
						  }
						  player.playVideo = () => play(clips[0]);
						  player.nextVideo = () => {
						    const previous = clips[index++];
						    startTime = undefined;
						    play(clips[index]).then(() => previous.pause());
						  };
						  setInterval(() => {
						    ctx.fillStyle = ++frame % 2 ? '#456' : '#567';
						    ctx.fillRect(0, 0, 80, 80);
						    const current = clips[index];
						    if (!current.srcObject) {
						      if (clips.every(v => v.hasAttribute('FermataAttached'))) document.title = 'ready';
						      return;
						    }
						    if (!current.hasAttribute('data-sumicar-video')) return;
						    if (current.paused) document.title = 'paused' + index;
						    else {
						      startTime ??= current.currentTime;
						      if (current.currentTime - startTime >= 0.5) document.title = 'playing' + index;
						    }
						  }, 100);
						})();
						</script>
						""", "text/html", "UTF-8", url);
			});
			await(scenario, a -> "ready".equals(web[0].getTitle()), "attaches all YouTube listeners");
			scenario.onActivity(a -> web[0].evaluateJavascript(
					"document.getElementById('movie_player').playVideo()", null));
			Object[] previous = new Object[1];
			for (int i = 0; i < 3; i++) {
				String expected = "playing" + i;
				await(scenario, a -> {
					var cb = MainActivityDelegate.get(a).getMediaSessionCallback();
					return expected.equals(web[0].getTitle()) && cb.isPlaying() &&
							cb.getCurrentItem() != null && cb.getCurrentItem() != previous[0];
				}, "video clock advances on a new playing session item after " + i + " skips");
				scenario.onActivity(a -> previous[0] = MainActivityDelegate.get(a)
						.getMediaSessionCallback().getCurrentItem());
				if (i == 0) tap(awaitTouchable(scenario, R.id.web_next));
				else if (i == 1) scenario.onActivity(a -> MainActivityDelegate.get(a)
						.getMediaSessionCallback().onSkipToNext());
			}
			scenario.onActivity(a -> MainActivityDelegate.get(a).getMediaSessionCallback().onPause());
			await(scenario, a -> "paused2".equals(web[0].getTitle()) &&
					!MainActivityDelegate.get(a).getMediaSessionCallback().isPlaying(),
					"manual pause still targets the new clip");
		});
	}

	@Test
	public void carPlayerSwipeDown() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment) && visibleWebView(a) != null,
					"opens YouTube WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				enableCarWebView(web[0]);
				web[0].loadDataWithBaseURL(FIRST_PAGE, """
						<meta name="viewport" content="width=device-width">
						<div style="position:fixed;inset:0;overflow:hidden" onclick="if (!document.fullscreenElement) this.requestFullscreen()">
						  <video muted playsinline></video>
						</div>
						<script>
						const media = document.querySelector('video');
						let position = 30;
						Object.defineProperties(media, {
						  duration: {value: 60},
						  currentTime: {get: () => position, set: t => {position = t; document.title = 'at' + t;}}
						});
						media.play = () => {document.title = 'play'; return Promise.resolve();};
						media.onratechange = () => document.title = 'speed' + media.playbackRate;
						requestAnimationFrame(() => requestAnimationFrame(() => document.title = 'ready'));
						</script>
						""", "text/html", "UTF-8", FIRST_PAGE);
			});
			await(scenario, a -> "ready".equals(web[0].getTitle()), "loads player");
			tapCenter(scenario);
			await(scenario, a -> a.findViewById(R.id.web_controls) != null && web[0].isShown(), "opens fullscreen player");
			Rect bounds = new Rect();
			// Swipe on the video, including when a short car display has the panel open.
			await(scenario, a -> {
				Rect panel = new Rect();
				if (!a.findViewById(R.id.web_panel).getGlobalVisibleRect(panel) ||
						!a.findViewById(R.id.web_controls).getGlobalVisibleRect(bounds)) return false;
				bounds.bottom = bounds.centerY() - Math.round(32 * web[0].getResources().getDisplayMetrics().density);
				return bounds.height() > 0;
			}, "finds unobstructed video area");
			float distance = 90 * web[0].getResources().getDisplayMetrics().density;
			swipe(bounds, 0, -distance);
			await(scenario, a -> a.findViewById(R.id.web_rate_options).isShown(), "opens video settings");
			swipe(bounds, -distance / 2, 0);
			swipe(bounds, -distance, 0);
			await(scenario, a -> "at20".equals(web[0].getTitle()), "rewinds ten seconds");
			swipe(bounds, distance, 0);
			await(scenario, a -> "at30".equals(web[0].getTitle()), "advances ten seconds");

			var store = (PreferenceStore) AddonManager.get().getAddon("me.aap.fermata.addon.web.yt.YoutubeAddon");
			var up = PreferenceStore.Pref.i("YT_SWIPE_UP", 2);
			int previous = store.getIntPref(up);
			try {
				scenario.onActivity(a -> store.applyIntPref(up, 0));
				swipe(bounds, 0, -distance);
				scenario.onActivity(a -> assertEquals("at30", web[0].getTitle()));
				scenario.onActivity(a -> store.applyIntPref(up, 7));
				swipe(bounds, 0, -distance);
				await(scenario, a -> "play".equals(web[0].getTitle()), "requests playback");
				scenario.onActivity(a -> store.applyIntPref(up, 5));
				swipe(bounds, 0, -distance);
				await(scenario, a -> "speed1.25".equals(web[0].getTitle()), "applies faster without reloading");
				scenario.onActivity(a -> store.applyIntPref(up, 6));
				swipe(bounds, 0, -distance);
				await(scenario, a -> "speed1".equals(web[0].getTitle()), "applies slower without reloading");
			} finally {
				scenario.onActivity(a -> store.applyIntPref(up, previous));
			}
			swipe(bounds, 0, distance);
			await(scenario, a -> a.findViewById(R.id.web_controls) == null && web[0].isShown(),
					"exits player fullscreen after a downward swipe");
			for (int i = 0; i < 4; i++) {
				tapCenter(scenario);
				await(scenario, a -> a.findViewById(R.id.web_controls) != null && web[0].isShown(), "reopens after swipe " + i);
				swipe(bounds, 0, -distance);
				await(scenario, a -> a.findViewById(R.id.web_rate_options).isShown(), "controls work after swipe " + i);
				swipe(bounds, 0, distance);
				await(scenario, a -> a.findViewById(R.id.web_controls) == null && web[0].isShown(),
						"returns to inline player " + i);
			}
		});
	}

	private static void tap(Rect bounds) {
		long down = SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
					bounds.centerX(), bounds.centerY(), 0);
			getInstrumentation().sendPointerSync(event);
			event.recycle();
		}
	}

	private static void swipe(Rect bounds, float dx, float dy) {
		long down = SystemClock.uptimeMillis();
		for (int i = 0; i <= 10; i++) {
			int action = i == 0 ? MotionEvent.ACTION_DOWN :
					i == 10 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
			MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
					bounds.centerX() + dx * (i - 5) / 10, bounds.centerY() + dy * (i - 5) / 10, 0);
			getInstrumentation().sendPointerSync(event);
			event.recycle();
			SystemClock.sleep(16);
		}
	}

	@Test
	public void reopenActivePlayerAfterPreviewAdded() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				web[0].loadDataWithBaseURL(FIRST_PAGE, """
						<meta name="viewport" content="width=device-width">
						<div id="player-container-id" style="position:fixed;inset:0">
						  <video muted playsinline></video>
						  <button class="fullscreen-icon"></button>
						</div>
						<script>
						const player = document.querySelector('div');
						player.onclick = () => {
						  if (!document.fullscreenElement) player.requestFullscreen();
						  else document.title = 'tapped';
						};
						document.onfullscreenchange = () => {
						  if (document.fullscreenElement) {
						    document.title = document.fullscreenElement === player ? 'expanded' : 'wrong player';
						  } else {
						    const preview = document.createElement('video');
						    preview.hidden = true;
						    document.body.prepend(preview);
						    document.title = 'inline';
						  }
						};
						requestAnimationFrame(() => requestAnimationFrame(() => document.title = 'ready'));
						</script>
						""", "text/html", "UTF-8", FIRST_PAGE);
			});
			await(scenario, a -> "ready".equals(web[0].getTitle()), "loads player");
			tapCenter(scenario);
			await(scenario, a -> "expanded".equals(web[0].getTitle()), "opens fullscreen player");
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED);
			await(scenario, a -> "inline".equals(web[0].getTitle()), "exits to inline player");
			scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
			await(scenario, a -> "expanded".equals(web[0].getTitle()), "reopens visible player");
			tapCenter(scenario);
			await(scenario, a -> "tapped".equals(web[0].getTitle()), "reopened player receives tap");
		});
	}

	@Test
	public void fullscreenPlayerReceivesTaps() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			scenario.onActivity(a -> {
				web[0] = visibleWebView(a);
				web[0].loadDataWithBaseURL(FIRST_PAGE, """
						<title>ready</title>
						<div style="position:fixed;inset:0" onclick="
						  if (document.fullscreenElement) document.title = 'tapped';
						  else this.requestFullscreen()">
						  <video muted playsinline></video>
						</div>
						<script>
						document.onfullscreenchange = () => document.title =
						  document.fullscreenElement ? 'expanded' : 'ready';
						</script>
						""", "text/html", "UTF-8", FIRST_PAGE);
			});
			await(scenario, a -> "ready".equals(web[0].getTitle()), "loads player");
			scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode(), "enters page fullscreen");
			for (int i = 0; i < 6; i++) {
				tapCenter(scenario);
				await(scenario, a -> "expanded".equals(web[0].getTitle()), "opens fullscreen player " + i);
				tapCenter(scenario);
				await(scenario, a -> "tapped".equals(web[0].getTitle()), "player receives tap " + i);
				int exit = i % 3;
				scenario.onActivity(a -> {
					if (exit == 0) {
						a.findViewById(R.id.web_rescue).performClick();
						shortcut(a, R.id.nav_fullscreen);
						// A late hide from the player must not close the new page fullscreen.
						web[0].getWebChromeClient().onHideCustomView();
					} else if (exit == 1) web[0].evaluateJavascript("document.exitFullscreen()", null);
					else a.getOnBackPressedDispatcher().onBackPressed();
				});
				await(scenario, a -> "ready".equals(web[0].getTitle()) && web[0].isShown() &&
						MainActivityDelegate.get(a).isVideoMode() == (exit == 0), "returns to the page " + i);
			}
		});
	}

	@Test
	public void youtubePageFullscreenWithInlinePreview() {
		WebTestSupport.withActivity(scenario -> {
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
				shortcut(a, R.id.nav_fullscreen);
			});
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.control_panel).isShown() &&
					visibleWebView(a) != null && "page".equals(visibleWebView(a).getTitle()),
					"YouTube page expands while the preview stays inline");
			// Android's first-use immersive mode tutorial can intercept an injected key event.
			scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.nav_bar).isShown() && visibleWebView(a) != null &&
					"playing".equals(visibleWebView(a).getTitle()) && selected(a, R.id.youtube_fragment),
					"Back exits fullscreen on YouTube");
		});
	}

	@Test
	public void pageFullscreenWithoutVideo() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.tiktok_fragment}) {
				scenario.onActivity(a -> {
					if (!selected(a, tab)) shortcut(a, tab);
				});
				await(scenario, a -> selected(a, tab) && visibleWebView(a) != null, "opens web tab");
				String title = "Page without video " + tab;
				scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, title));
				Predicate<MainActivity> loaded = a -> visibleWebView(a) != null &&
						title.equals(visibleWebView(a).getTitle());
				await(scenario, loaded, "loads " + title);
				scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
				await(scenario, a -> MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.control_panel).isShown() && loaded.test(a),
						"shows the page fullscreen without a video");
				scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
				await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.nav_bar).isShown() && selected(a, tab) &&
						loaded.test(a), "Back restores the same page and tab");
			}
		});
	}

	private static void loadShortVideoSite(ActivityScenario<MainActivity> scenario, String url) {
		await(scenario, a -> visibleWebView(a) != null && visibleWebView(a).getUrl() != null,
				"starts initial navigation");
		commitLocalDocument(scenario);
		scenario.onActivity(a -> loadPage(visibleWebView(a), url, "Short video menu"));
	}

	@Test
	public void shortVideoMenuTogglesOnlyCurrentHost() {
		var prefs = getInstrumentation().getTargetContext().getSharedPreferences("short_phone", 0);
		String key = "site.short-menu.test";
		int saved = prefs.getInt(key, -1);
		prefs.edit().remove(key).apply();
		try {
			WebTestSupport.withActivity(scenario -> {
				String url = "https://short-menu.test/feed";
				loadShortVideoSite(scenario, url);
				await(scenario, a -> onPage(a, url), "loads local site");
				scenario.onActivity(a -> shortcut(a, R.id.nav_short_video));
				await(scenario, a -> MainActivityDelegate.get(a).isVideoMode(), "expands the page");
				scenario.onActivity(a -> {
					var d = MainActivityDelegate.get(a);
					assertEquals("on", ShortVideoPrefs.config(d, "short-menu.test").optString("mode"));
					assertEquals("auto", ShortVideoPrefs.config(d, "another.test").optString("mode"));
				});
				tap(awaitTouchable(scenario, R.id.floating_button));
				tap(awaitTouchable(scenario, R.id.nav_short_video));
				await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode(), "turns off Shorts from menu");
				scenario.onActivity(a -> {
					assertEquals("off", ShortVideoPrefs.config(MainActivityDelegate.get(a),
							"short-menu.test").optString("mode"));
				});
			});
		} finally {
			if (saved < 0) prefs.edit().remove(key).apply();
			else prefs.edit().putInt(key, saved).apply();
		}
	}

	@Test
	public void shortVideoMenuOpensSiteSettings() {
		WebTestSupport.withActivity(scenario -> {
			loadShortVideoSite(scenario, FIRST_PAGE);
			await(scenario, a -> onPage(a, FIRST_PAGE), "loads local site");
			scenario.onActivity(a -> a.findViewById(R.id.floating_button).performClick());
			await(scenario, a -> a.findViewById(R.id.nav_short_video) != null, "shows short video action");
			scenario.onActivity(a -> assertTrue(a.findViewById(R.id.nav_short_video).performLongClick()));
			await(scenario, a -> settingsPage(a, R.string.short_video) &&
					preference(a, "sumicar.test") != null, "opens settings for the current website");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> settingsPage(a, R.string.settings), "returns to settings");
		});
	}

	@Test
	public void settingsNavigation() {
		WebTestSupport.withActivity(scenario -> {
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
			scenario.onActivity(a -> {
				ViewGroup header = (ViewGroup) a.findViewById(R.id.settings_title).getParent();
				assertEquals(2, header.getChildCount());
				a.findViewById(R.id.settings_back).performClick();
			});
			await(scenario, a -> settingsPage(a, R.string.settings), "returns to Settings");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> visibleWebView(a) != null && a.findViewById(R.id.floating_button).isShown() &&
					!MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.nav_bar).isShown(), "restores only the floating button on YouTube");
		});
	}

	@Test
	public void playbackDiagnosticsCanBeEnabledClearedAndStopped() {
		try {
			WebTestSupport.withActivity(scenario -> {
				await(scenario, a -> a.findViewById(R.id.floating_button).isShown(), "shows menu button");
				scenario.onActivity(a -> shortcut(a, R.id.settings_fragment));
				await(scenario, a -> settingsPage(a, R.string.settings), "opens Settings");
				scenario.onActivity(a -> {
					RecyclerView list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
					list.scrollToPosition(list.getAdapter().getItemCount() - 1);
				});
				await(scenario, a -> preference(a, a.getString(R.string.other)) != null, "shows Other");
				scenario.onActivity(a -> preference(a, a.getString(R.string.other)).performClick());
				await(scenario, a -> settingsPage(a, R.string.other) &&
						preference(a, a.getString(R.string.playback_diagnostics)) != null, "shows diagnostics");
				assertTrue(!PlaybackEvent.isEnabled());
				openDiagnostics(scenario);
				scenario.onActivity(a -> a.findViewById(android.R.id.button1).performClick());
				await(scenario, a -> PlaybackEvent.isEnabled(), "starts recording");
				PlaybackEvent.SESSION_NEXT.record();
				openDiagnostics(scenario);
				scenario.onActivity(a -> {
					TextView message = a.findViewById(android.R.id.message);
					assertTrue(message.getText().toString().contains("SESSION_NEXT"));
					a.findViewById(android.R.id.button3).performClick();
				});
				assertTrue(PlaybackEvent.isEnabled() && PlaybackEvent.snapshot().isEmpty());
				PlaybackEvent.SESSION_PREVIOUS.record();
				openDiagnostics(scenario);
				scenario.onActivity(a -> a.findViewById(android.R.id.button1).performClick());
				assertTrue(!PlaybackEvent.isEnabled() && PlaybackEvent.snapshot().isEmpty());
			});
		} finally {
			PlaybackEvent.setEnabled(false);
		}
	}

	private static void openDiagnostics(ActivityScenario<MainActivity> scenario) {
		await(scenario, a -> a.findViewById(android.R.id.button1) == null, "previous dialog dismissed");
		scenario.onActivity(a -> preference(a, a.getString(R.string.playback_diagnostics)).performClick());
		await(scenario, a -> a.findViewById(android.R.id.button1) != null, "opens diagnostics dialog");
	}

	@Test
	public void changeDoubleClickBindingByTouch() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> a.findViewById(R.id.floating_button).isShown(), "shows menu button");
			scenario.onActivity(a -> shortcut(a, R.id.settings_fragment));
			await(scenario, a -> settingsPage(a, R.string.settings), "opens Settings");
			clickPreference(scenario, getInstrumentation().getTargetContext().getString(R.string.key_bindings));
			await(scenario, a -> settingsPage(a, R.string.key_bindings), "opens key bindings");
			var key = Key.MEDIA_PLAY_PAUSE;
			clickPreference(scenario, key.name());
			await(scenario, a -> preference(a, a.getString(R.string.key_on_dbl_click)) != null,
					"shows double click binding");
			var pref = key.getDblActionPref();
			int original = Key.getPrefs().getIntPref(pref);
			try {
				scenario.onActivity(a -> {
					Key.getPrefs().applyIntPref(pref, Action.NONE.ordinal());
					preference(a, a.getString(R.string.key_on_dbl_click)).performClick();
				});
				await(scenario, a -> a.findViewById(R.id.settings_popup).isShown() &&
						!a.findViewById(R.id.settings_popup).isLayoutRequested(), "shows actions");
				scenario.onActivity(a -> {
					View item = a.findViewById(R.id.settings_popup).findViewById(Action.NEXT.ordinal());
					Rect bounds = new Rect();
					assertTrue(item.getGlobalVisibleRect(bounds));
					long time = SystemClock.uptimeMillis();
					for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
						var event = MotionEvent.obtain(time, time, action, bounds.centerX(), bounds.centerY(), 0);
						a.dispatchTouchEvent(event);
						event.recycle();
					}
				});
				getInstrumentation().waitForIdleSync();
				assertEquals(Action.NEXT, key.getDblClickAction());
				scenario.onActivity(a -> assertTrue(preference(a, a.getString(R.string.action_next)) != null));
			} finally {
				scenario.onActivity(a -> Key.getPrefs().applyIntPref(pref, original));
			}
		});
	}

	private static void clickPreference(ActivityScenario<MainActivity> scenario, String label) {
		await(scenario, a -> {
			RecyclerView list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
			if (list == null || list.isLayoutRequested() || list.isComputingLayout()) return false;
			View row = preference(a, label);
			if (row != null && row.isShown() && row.isEnabled()) return row.performClick();
			// RecyclerView only binds rows near the viewport, especially on short displays.
			if (list.canScrollVertically(1)) list.scrollBy(0, Math.max(1, list.getHeight() / 2));
			return false;
		}, "clicks preference " + label);
	}

	private static View preference(MainActivity a, String label) {
		ViewGroup list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
		for (int i = 0; i < list.getChildCount(); i++) {
			View row = list.getChildAt(i);
			TextView title = row.findViewById(me.aap.utils.R.id.pref_title);
			TextView subtitle = row.findViewById(me.aap.utils.R.id.pref_subtitle);
			if (label.contentEquals(title.getText()) ||
					(subtitle != null && label.contentEquals(subtitle.getText()))) return row;
		}
		return null;
	}

	private static boolean settingsPage(MainActivity a, int label) {
		TextView title = a.findViewById(R.id.settings_title);
		ViewGroup list = a.findViewById(me.aap.utils.R.id.prefs_list_view);
		return title != null && title.isShown() && a.getString(label).contentEquals(title.getText()) &&
				list.getChildCount() > 0 && a.findViewById(R.id.nav_bar).getVisibility() == View.GONE;
	}

	@Test
	public void youtubeStartsAtHomeWithSavedVideoByDefault() {
		var prefs = getInstrumentation().getTargetContext().getSharedPreferences("web", 0);
		String previous = prefs.getString("YT_LAST_VIDEO_URL", null);
		boolean configured = prefs.contains("YT_RESUME_LAST");
		boolean resume = prefs.getBoolean("YT_RESUME_LAST", false);
		prefs.edit().remove("YT_RESUME_LAST")
				.putString("YT_LAST_VIDEO_URL", "https://m.youtube.com/watch?v=abcdefghijk").apply();
		try {
			WebTestSupport.withActivity(scenario -> {
				await(scenario, a -> visibleWebView(a) != null && visibleWebView(a).getUrl() != null,
						"loads YouTube");
				getInstrumentation().waitForIdleSync();
				scenario.onActivity(a -> assertEquals("https://m.youtube.com/",
						visibleWebView(a).getUrl()));
			});
		} finally {
			var editor = prefs.edit().putString("YT_LAST_VIDEO_URL", previous);
			if (configured) editor.putBoolean("YT_RESUME_LAST", resume);
			else editor.remove("YT_RESUME_LAST");
			editor.apply();
		}
	}

	@Test
	public void floatingButtonDoubleTapKeepsYoutubeOpen() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment) &&
					a.findViewById(R.id.floating_button).isShown(), "shows menu button on YouTube");
			scenario.onActivity(a -> {
				View button = a.findViewById(R.id.floating_button);
				long now = SystemClock.uptimeMillis();
				for (long down : new long[]{now - 120, now - 20}) {
					for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
						long time = action == MotionEvent.ACTION_DOWN ? down : down + 20;
						var event = MotionEvent.obtain(down, time, action, 10, 10, 0);
						button.dispatchTouchEvent(event);
						event.recycle();
					}
				}
			});
			getInstrumentation().waitForIdleSync();
			scenario.onActivity(a -> assertEquals(R.id.youtube_fragment,
					MainActivityDelegate.get(a).getActiveFragmentId()));
		});
	}

	@Test
	public void appShortcutsOpenHome() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment) && visibleWebView(a) != null, "opens YouTube");
			for (int id : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.tiktok_fragment}) {
				String home = id == R.id.youtube_fragment ? "https://m.youtube.com/" :
						id == R.id.tiktok_fragment ? "https://www.tiktok.com/" : "https://fptplay.vn/";
				scenario.onActivity(a -> shortcut(a, id));
				await(scenario, a -> selected(a, id) && home.equals(visibleWebView(a).getUrl()), "opens " + home);
				for (boolean switchAway : new boolean[]{false, true}) {
					scenario.onActivity(a -> {
						visibleWebView(a).stopLoading();
						loadPage(visibleWebView(a), home + "watch?v=12345678901", "Video");
					});
					await(scenario, a -> "Video".equals(visibleWebView(a).getTitle()) &&
							!home.equals(visibleWebView(a).getUrl()), "opens video on " + home);
					if (switchAway) {
						scenario.onActivity(a -> shortcut(a, R.id.web_browser_fragment));
						await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == R.id.web_browser_fragment,
								"switches to Browser");
					}
					scenario.onActivity(a -> shortcut(a, id));
					await(scenario, a -> selected(a, id) && home.equals(visibleWebView(a).getUrl()), "returns to " + home);
				}
			}
		});
	}

	@Test
	public void fptRedirectWithoutHistory() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> shortcut(a, R.id.fpt_play_fragment));
			awaitFptHome(scenario);
			String html = asset("redirect.html");
			String home = "https://fptplay.vn/";
			scenario.onActivity(a -> {
				WebView web = visibleWebView(a);
				web.stopLoading();
				web.loadDataWithBaseURL(home + "watch", html, "text/html", "UTF-8", home + "watch");
			});
			await(scenario, a -> "redirected".equals(visibleWebView(a).getTitle()), "replaces FPT location");
			scenario.onActivity(a -> visibleWebView(a).clearHistory());
			await(scenario, a -> !visibleWebView(a).canGoBack(), "redirect has no history");
			scenario.onActivity(a -> shortcut(a, R.id.nav_back));
			await(scenario, a -> home.equals(visibleWebView(a).getUrl()), "returns to FPT home");
		});
	}

	@Test
	public void mainTabsAndBackNavigation() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			scenario.onActivity(a -> {
				assertTrue(!a.findViewById(R.id.nav_bar).isShown());
				assertTrue(!a.findViewById(R.id.control_panel).isShown());
				shortcut(a, R.id.fpt_play_fragment);
			});
			// The shortcut can still be opening home after the selected tab changes.
			awaitFptHome(scenario);
			commitLocalDocument(scenario);
			scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, "FPT home"));
			await(scenario, a -> onPage(a, FIRST_PAGE), "loads FPT home");
			scenario.onActivity(a -> loadPage(visibleWebView(a), SECOND_PAGE, "FPT video"));
			await(scenario, a -> onPage(a, SECOND_PAGE) && visibleWebView(a).canGoBack(), "FPT navigation");
			scenario.onActivity(a -> {
				var prefs = FloatingMenu.prefs(a, false);
				try {
					prefs.edit().putBoolean("BACK", false).apply();
					a.findViewById(R.id.floating_button).performClick();
					View menu = a.findViewById(R.id.nav_menu_view);
					assertTrue(menu.isShown());
					assertNull(menu.findViewById(R.id.nav_back));
					a.getOnBackPressedDispatcher().onBackPressed();
				} finally {
					prefs.edit().remove("BACK").apply();
				}
			});
			scenario.onActivity(a -> shortcut(a, R.id.nav_back));
			await(scenario, a -> onPage(a, FIRST_PAGE), "returns to FPT home");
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
		});
	}

	@Test
	public void menuProfilesAndSettingsAccess() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens YouTube");
			scenario.onActivity(a -> {
				var phone = FloatingMenu.prefs(a, false);
				var car = FloatingMenu.prefs(a, true);
				try {
					for (var action : FloatingMenu.Action.values())
						phone.edit().putBoolean(action.name(), false).apply();
					assertTrue(!car.contains("YOUTUBE"));
					a.findViewById(R.id.floating_button).performClick();
					View menu = a.findViewById(R.id.nav_menu_view);
					assertNull(menu.findViewById(R.id.youtube_fragment));
					assertNull(menu.findViewById(R.id.bookmarks));
					menu.findViewById(R.id.settings_fragment).performClick();
				} finally {
					phone.edit().clear().apply();
				}
			});
			await(scenario, a -> settingsPage(a, R.string.settings), "always opens settings");
			scenario.onActivity(a -> ((ViewGroup) a.findViewById(me.aap.utils.R.id.prefs_list_view))
					.getChildAt(1).performClick());
			await(scenario, a -> settingsPage(a, R.string.floating_menu), "opens menu editor");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> settingsPage(a, R.string.settings), "returns from editor");
		});
	}

	@Test
	public void autoHideAndWake() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens YouTube");
			scenario.onActivity(a -> FloatingMenu.prefs(a, false).edit().putInt("timeout", 3).apply());
			await(scenario, a -> a.findViewById(R.id.floating_button).getVisibility() == View.INVISIBLE,
					"hides the idle button");
			scenario.onActivity(a -> {
				var root = a.findViewById(R.id.main_activity);
				long now = SystemClock.uptimeMillis();
				for (int event : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_CANCEL}) {
					var e = android.view.MotionEvent.obtain(now, now, event, 10, 10, 0);
					root.dispatchTouchEvent(e);
					e.recycle();
				}
				FloatingMenu.prefs(a, false).edit().remove("timeout").apply();
				assertTrue(a.findViewById(R.id.floating_button).isShown());
			});
		});
	}

	@Test
	public void controlsOnlyOverlayNativeFullscreen() {
		WebTestSupport.withActivity(scenario -> {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens YouTube");
			scenario.onActivity(a -> {
				var d = MainActivityDelegate.get(a);
				d.getControlPanel().setVisibility(View.VISIBLE);
				assertTrue(!d.getControlPanel().isShown());
				d.getBody().setMode(BodyLayout.Mode.VIDEO);
			});
			await(scenario, a -> a.findViewById(R.id.control_panel).isShown() &&
					a.findViewById(R.id.control_panel).getHeight() > 0, "displays native controls");
			scenario.onActivity(a -> {
				var d = MainActivityDelegate.get(a);
				assertTrue(!d.getFloatingButton().isShown());
				assertTrue(d.getBody().getBottom() > d.getControlPanel().getBottom());
				d.getBody().setMode(BodyLayout.Mode.BOTH);
				assertTrue(!d.getControlPanel().isShown());
				d.getBody().setMode(BodyLayout.Mode.FRAME);
			});
		});
	}

	private static void awaitFptHome(ActivityScenario<MainActivity> scenario) {
		await(scenario, a -> {
			WebView web = visibleWebView(a);
			return selected(a, R.id.fpt_play_fragment) && web != null &&
					"https://fptplay.vn/".equals(web.getUrl());
		}, "opens FPT Play home before injecting local history");
	}

	// When replacing a pending network load, WebView may report the first local
	// document as data:. Wait for that document before building the test history.
	private static void commitLocalDocument(ActivityScenario<MainActivity> scenario) {
		scenario.onActivity(a -> {
			WebView web = visibleWebView(a);
			web.stopLoading();
			loadPage(web, "https://sumicar.test/initial", "Initial");
		});
		await(scenario, a -> "Initial".equals(visibleWebView(a).getTitle()) &&
				visibleWebView(a).getProgress() == 100, "commits the initial document");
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
		View tab = activity.findViewById(R.id.nav_bar).findViewById(id);
		return (tab != null) && tab.isSelected();
	}
}
