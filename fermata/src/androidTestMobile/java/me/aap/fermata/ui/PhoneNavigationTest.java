package me.aap.fermata.ui;

import static android.view.KeyEvent.KEYCODE_BACK;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static me.aap.fermata.ui.WebTestSupport.asset;
import static me.aap.fermata.ui.WebTestSupport.await;
import static me.aap.fermata.ui.WebTestSupport.checkFullscreen;
import static me.aap.fermata.ui.WebTestSupport.checkSound;
import static me.aap.fermata.ui.WebTestSupport.shortcut;
import static me.aap.fermata.ui.WebTestSupport.tapCenter;
import static me.aap.fermata.ui.WebTestSupport.visibleWebView;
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

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.action.Key;
import me.aap.fermata.addon.AddonManager;
import me.aap.utils.pref.PreferenceStore;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.fragment.FloatingMenu;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.activity.MainActivityDelegate;

@RunWith(AndroidJUnit4.class)
public class PhoneNavigationTest {
	private static final String FIRST_PAGE = "https://sumicar.test/first";
	private static final String SECOND_PAGE = "https://sumicar.test/second";

	@BeforeClass
	public static void markSuiteStart() {
		android.util.Log.i("SumicarVideo", "suite_started");
	}

	@Test
	@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
	public void stalledPageOffersRecoveryAndClearsPromptWhenResponsive() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> loadPage(visibleWebView(a), FIRST_PAGE, "Stall"));
			await(scenario, a -> "Stall".equals(visibleWebView(a).getTitle()), "loads local page");
			scenario.onActivity(a -> shortcut(a, R.id.nav_fullscreen));
			await(scenario, a -> MainActivityDelegate.get(a).isVideoMode(), "enters fullscreen");
			// Stall only the local test page. The Android UI must remain interactive.
			scenario.onActivity(a -> visibleWebView(a).evaluateJavascript(
					"(()=>{const end=performance.now()+9000; while(performance.now()<end){} })()", null));
			tapCenter(scenario);
			await(scenario, a -> a.findViewById(R.id.web_retry) != null, "offers to reopen stalled page");
			await(scenario, a -> a.findViewById(R.id.web_retry) == null, "clears prompt after recovery");
			scenario.onActivity(a -> a.findViewById(R.id.web_rescue).performClick());
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode(), "exits fullscreen");
		}
	}

	@Test
	public void rescueExitsOrRecreatesFullscreenPage() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	@androidx.test.filters.SdkSuppress(minSdkVersion = 29)
	public void rendererLossRecreatesPageAndStopsCrashLoop() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void fullscreenPreservesPlayerTouchHandler() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void fullscreenSessionOwnsSurfaceUntilWebViewHidesIt() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void pendingExitSurvivesPauseAndMissingAcknowledgement() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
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
	public void fullscreenSurvivesFiftyCycles() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
				await(scenario, a -> a.findViewById(R.id.web_toggle).getGlobalVisibleRect(new Rect()),
						"restores controls " + i);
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
		}
	}

	@Test
	public void nativeVideoControlsExitWhileScriptIsBusy() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
			await(scenario, a -> a.findViewById(R.id.web_controls) != null &&
					a.findViewById(R.id.web_exit).getWidth() > 0, "restores CSS fullscreen");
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
			scenario.onActivity(a -> assertTrue(!a.findViewById(R.id.web_panel).isShown()));
			tapBackdrop(scenario);
			Rect exit = new Rect();
			await(scenario, a -> a.findViewById(R.id.web_exit).getGlobalVisibleRect(exit), "responds to tap");
			tap(exit);
			await(scenario, a -> !MainActivityDelegate.get(a).isVideoMode() &&
					a.findViewById(R.id.web_controls) == null, "removes overlay without waiting for JS");
			scenario.onActivity(a -> assertEquals("busy", web[0].getTitle()));
			await(scenario, a -> "responsive".equals(web[0].getTitle()), "finishes busy script");
			scenario.onActivity(a -> web[0].evaluateJavascript(
					"if (movie.offsetWidth === 160) document.title = 'inline'", null));
			await(scenario, a -> "inline".equals(web[0].getTitle()), "restores CSS after the stall");
		}
	}

	@Test
	public void phoneWebVideoControls() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			WebView[] web = new WebView[1];
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.web_browser_fragment}) {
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
				tapCenter(scenario);
				Rect button = new Rect();
				await(scenario, a -> a.findViewById(R.id.web_toggle) != null && web[0].isShown() &&
						a.findViewById(R.id.web_toggle).getGlobalVisibleRect(button), "lays out native playback");
				tap(button);
				await(scenario, a -> "play".equals(web[0].getTitle()), "plays the selected video");
				tap(button);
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
				Rect track = new Rect();
				await(scenario, a -> a.findViewById(R.id.web_next).isShown() &&
						a.findViewById(R.id.web_next).getGlobalVisibleRect(track), "shows next");
				assertEquals(button.centerY(), track.centerY(), 1);
				tap(track);
				await(scenario, a -> "next".equals(web[0].getTitle()), "plays next without closing");
				await(scenario, a -> a.findViewById(R.id.web_previous).isShown() &&
						a.findViewById(R.id.web_previous).getGlobalVisibleRect(track), "shows previous");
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
				await(scenario, a -> a.findViewById(R.id.web_seek).getGlobalVisibleRect(button), "shows timeline");
				tap(button);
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
		}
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
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
						let exits = 0, enteredAt;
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
				Rect rescue = new Rect();
				await(scenario, a -> {
					View button = a.findViewById(R.id.web_rescue);
					return button != null && button.getGlobalVisibleRect(rescue);
				}, "lays out rescue button");
				tap(rescue);
				await(scenario, a -> expected.equals(web[0].getTitle()) && web[0].isShown() &&
						!MainActivityDelegate.get(a).isVideoMode(), "returns to inline playback");
			}
		} finally {
			prefs.edit().putString("VIDEO_SCALE", previous).apply();
		}
	}

	@Test
	public void carPlayerSwipeDown() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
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
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void fullscreenPlayerReceivesTaps() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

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
		}
	}

	@Test
	public void pageFullscreenWithoutVideo() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			for (int tab : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment}) {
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
		}
	}

	@Test
	public void settingsNavigation() {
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
			scenario.onActivity(a -> {
				ViewGroup header = (ViewGroup) a.findViewById(R.id.settings_title).getParent();
				assertEquals(2, header.getChildCount());
				a.findViewById(R.id.settings_back).performClick();
			});
			await(scenario, a -> settingsPage(a, R.string.settings), "returns to Settings");
			scenario.onActivity(a -> a.findViewById(R.id.settings_back).performClick());
			await(scenario, a -> visibleWebView(a) != null && a.findViewById(R.id.floating_button).isShown() &&
					!MainActivityDelegate.get(a).isVideoMode() && !a.findViewById(R.id.nav_bar).isShown(), "restores only the floating button on YouTube");
		}
	}

	@Test
	public void changeDoubleClickBindingByTouch() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> a.findViewById(R.id.floating_button).isShown(), "shows menu button");
			scenario.onActivity(a -> shortcut(a, R.id.settings_fragment));
			await(scenario, a -> settingsPage(a, R.string.settings), "opens Settings");
			scenario.onActivity(a -> preference(a, a.getString(R.string.key_bindings)).performClick());
			await(scenario, a -> settingsPage(a, R.string.key_bindings), "opens key bindings");
			var key = Key.MEDIA_PLAY_PAUSE;
			scenario.onActivity(a -> preference(a, key.name()).performClick());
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
		}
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
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> visibleWebView(a) != null && visibleWebView(a).getUrl() != null,
					"loads YouTube");
			getInstrumentation().waitForIdleSync();
			scenario.onActivity(a -> assertEquals("https://m.youtube.com/",
					visibleWebView(a).getUrl()));
		} finally {
			var editor = prefs.edit().putString("YT_LAST_VIDEO_URL", previous);
			if (configured) editor.putBoolean("YT_RESUME_LAST", resume);
			else editor.remove("YT_RESUME_LAST");
			editor.apply();
		}
	}

	@Test
	public void floatingButtonDoubleTapKeepsYoutubeOpen() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void appShortcutsOpenHome() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment) && visibleWebView(a) != null, "opens YouTube");
			for (int id : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment}) {
				String home = id == R.id.youtube_fragment ? "https://m.youtube.com/" : "https://fptplay.vn/";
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
		}
	}

	@Test
	public void fptRedirectWithoutHistory() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> shortcut(a, R.id.fpt_play_fragment));
			await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() == R.id.fpt_play_fragment &&
					visibleWebView(a) != null, "opens FPT Play");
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
		}
	}

	@Test
	public void mainTabsAndBackNavigation() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
			await(scenario, a -> selected(a, R.id.youtube_fragment), "opens on YouTube");
			scenario.onActivity(a -> {
				assertTrue(!a.findViewById(R.id.nav_bar).isShown());
				assertTrue(!a.findViewById(R.id.control_panel).isShown());
				shortcut(a, R.id.fpt_play_fragment);
			});
			await(scenario, a -> selected(a, R.id.fpt_play_fragment) && visibleWebView(a) != null &&
					MainActivityDelegate.get(a).getActiveFragmentId() == R.id.fpt_play_fragment, "selects FPT Play");
			scenario.onActivity(a -> {
				visibleWebView(a).stopLoading();
				loadPage(visibleWebView(a), FIRST_PAGE, "FPT home");
			});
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
		}
	}

	@Test
	public void menuProfilesAndSettingsAccess() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void autoHideAndWake() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		}
	}

	@Test
	public void controlsOnlyOverlayNativeFullscreen() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
		View tab = activity.findViewById(R.id.nav_bar).findViewById(id);
		return (tab != null) && tab.isSelected();
	}
}
