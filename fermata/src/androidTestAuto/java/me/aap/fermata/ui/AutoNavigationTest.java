package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.media.engine.BitmapCache;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.VoiceCommand;
import me.aap.fermata.ui.activity.VoicePanelTestSupport;
import me.aap.fermata.auto.CarSpeechTestSupport;

@RunWith(AndroidJUnit4.class)
public class AutoNavigationTest {
	@BeforeClass
	public static void markSuiteStart() {
		android.util.Log.i("SumicarVideo", "suite_started");
	}

	@Test
	public void autoReloadSound() {
		WebTestSupport.checkSound();
	}

	@Test
	public void autoShortsStayInlineAndRestorePage() {
		WebTestSupport.checkShorts();
	}

	@Test
	public void autoFullscreenAndBack() {
		WebTestSupport.checkFullscreen();
	}

	@Test
	public void cachedCoverKeepsOriginalAndThumbnailSeparate() throws Exception {
		var app = FermataApplication.get();
		File file = File.createTempFile("cover", ".jpg", app.getCacheDir());
		try {
			try (var out = new FileOutputStream(file)) {
				Bitmap cover = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888);
				assertTrue(cover.compress(Bitmap.CompressFormat.JPEG, 90, out));
			}
			String uri = Uri.fromFile(file).toString();
			// Cache once, then force the next lookup through the on-disk thumbnail.
			var first = new BitmapCache().getBitmap(app, uri, true, true).get(5, TimeUnit.SECONDS);
			assertTrue(first.getWidth() < 1600);
			for (boolean smallFirst : new boolean[]{true, false}) {
				var cache = new BitmapCache();
				var a = cache.getBitmap(app, uri, true, smallFirst).get(5, TimeUnit.SECONDS);
				var b = cache.getBitmap(app, uri, true, !smallFirst).get(5, TimeUnit.SECONDS);
				assertEquals(1600, (smallFirst ? b : a).getWidth());
				assertEquals(first.getWidth(), (smallFirst ? a : b).getWidth());
				assertSame(smallFirst ? a : b, cache.getBitmap(app, uri, true, true).get(5, TimeUnit.SECONDS));
			}
		} finally {
			file.delete();
		}
	}

	@Test
	public void carTextInputPreservesQuotesAndBackslashes() {
		WebTestSupport.withActivity(scenario -> {
			WebTestSupport.await(scenario, a -> WebTestSupport.visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> WebTestSupport.shortcut(a, R.id.web_browser_fragment));
			WebTestSupport.await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() ==
					R.id.web_browser_fragment && WebTestSupport.visibleWebView(a) != null, "opens browser");
			scenario.onActivity(a -> {
				var web = WebTestSupport.visibleWebView(a);
				web.stopLoading();
				web.loadData("<input oninput='document.title=this.value'><script>" +
						"document.querySelector('input').focus();document.title='ready'</script>", "text/html", "utf-8");
			});
			WebTestSupport.await(scenario, a -> "ready".equals(WebTestSupport.visibleWebView(a).getTitle()),
					"focuses search field");
			String query = "Đà Lạt's \\radio";
			scenario.onActivity(a -> ((TextWatcher) WebTestSupport.visibleWebView(a))
					.afterTextChanged(new SpannableStringBuilder(query)));
			WebTestSupport.await(scenario, a -> query.equals(WebTestSupport.visibleWebView(a).getTitle()),
					"passes the original search text to the input event");
		});
	}

	@Test
	@androidx.test.filters.SdkSuppress(minSdkVersion = 33)
	public void carSpeechStreamsPcmAndReleasesRecorder() throws Exception {
		CarSpeechTestSupport.checkStream();
	}

	@Test
	public void youtubeVoicePanel() {
		WebTestSupport.withActivity(scenario -> {
			WebTestSupport.await(scenario, a -> WebTestSupport.visibleWebView(a) != null, "opens WebView");
			scenario.onActivity(a -> {
				var delegate = MainActivityDelegate.get(a);
				var web = WebTestSupport.visibleWebView(a);
				delegate.confirmWebVoice(web);
				assertTrue(a.findViewById(R.id.voice_action).isShown());
				delegate.onBackPressed();
				assertNull(a.findViewById(R.id.voice_action));
				delegate.confirmWebVoice(web);
				a.findViewById(R.id.voice_cancel).performClick();
				assertNull(a.findViewById(R.id.voice_action));
				VoicePanelTestSupport.checkListening(a.findViewById(R.id.main_activity));
			});
		});
	}

	@Test
	public void voiceControlsMainVideoWithMutedPreview() {
		WebTestSupport.withActivity(scenario -> {
			WebTestSupport.player(scenario);
			WebTestSupport.unmute(scenario);
			scenario.onActivity(a -> {
				WebTestSupport.visibleWebView(a).evaluateJavascript("""
						video.onpause = () => document.title = 'voice-paused';
						video.onplay = () => document.title = 'voice-resumed';
						""", null);
				VoicePanelTestSupport.command(MainActivityDelegate.get(a), "Tạm dừng");
			});
			WebTestSupport.await(scenario, a -> "voice-paused".equals(WebTestSupport.visibleWebView(a).getTitle()),
					"pauses main video");
			scenario.onActivity(a -> VoicePanelTestSupport.command(MainActivityDelegate.get(a), "Tiếp tục"));
			WebTestSupport.await(scenario, a -> "voice-resumed".equals(WebTestSupport.visibleWebView(a).getTitle()),
					"resumes main video");
			WebTestSupport.closePlayer(scenario);
		});
	}

	@Test
	public void sharedVoiceRoutesToWebTabs() {
		WebTestSupport.withActivity(scenario -> {
			WebTestSupport.await(scenario, a -> WebTestSupport.visibleWebView(a) != null, "opens WebView");
			String[][] cases = {
					{"Mở nhạc thiếu nhi", "www.youtube.com", "search_query", "nhạc thiếu nhi"},
					{"Tìm du lịch trên TikTok", "www.tiktok.com", "q", "du lịch"},
					{"Đà Lạt & C++ #1", "www.tiktok.com", "q", "đà lạt & c++ #1"},
					{"FPT Play bóng đá", "fptplay.vn", "k", "bóng đá"},
					{"Tìm thời tiết trên Google", "www.google.com", "q", "thời tiết"}
			};
			for (var test : cases) {
				scenario.onActivity(a -> VoicePanelTestSupport.command(MainActivityDelegate.get(a), test[0]));
				WebTestSupport.await(scenario, a -> {
					var web = WebTestSupport.visibleWebView(a);
					if (web == null || web.getUrl() == null) return false;
					Uri url = Uri.parse(web.getUrl());
					return test[1].equals(url.getHost()) && test[3].equals(url.getQueryParameter(test[2]));
				}, test[0]);
			}
		});
	}

	@Test
	public void youtubeVoiceQueryFromBrowser() {
		checkYoutubeVoiceQuery("Đà Lạt & C++ #1", true);
	}

	@Test
	public void youtubeVoiceQueryOnCurrentTab() {
		checkYoutubeVoiceQuery("Mở nhạc thiếu nhi", false);
	}

	private void checkYoutubeVoiceQuery(String query, boolean fromBrowser) {
		WebTestSupport.withActivity(scenario -> {
			WebTestSupport.await(scenario, a -> WebTestSupport.visibleWebView(a) != null, "opens WebView");
			if (fromBrowser) {
				scenario.onActivity(a -> WebTestSupport.shortcut(a, R.id.web_browser_fragment));
				WebTestSupport.await(scenario, a -> MainActivityDelegate.get(a).getActiveFragmentId() ==
						R.id.web_browser_fragment && WebTestSupport.visibleWebView(a) != null, "opens browser");
			}
			scenario.onActivity(a -> MainActivityDelegate.get(a).showFragment(R.id.youtube_fragment,
					new VoiceCommand(query, VoiceCommand.ACTION_FIND)));
			WebTestSupport.await(scenario, a -> {
				var web = WebTestSupport.visibleWebView(a);
				if (web == null || web.getUrl() == null) return false;
				Uri url = Uri.parse(web.getUrl());
				return "/results".equals(url.getPath()) && "www.youtube.com".equals(url.getHost()) &&
						query.equals(url.getQueryParameter("search_query"));
			}, "opens encoded YouTube search");
		});
	}

	@Test
	public void standaloneAutoOpensYouTube() {
		WebTestSupport.withActivity(scenario -> {
			long deadline = SystemClock.uptimeMillis() + 15_000;
			AtomicBoolean selected = new AtomicBoolean();
			do {
				scenario.onActivity(a -> {
					View tab = a.findViewById(R.id.youtube_fragment);
					selected.set(tab != null && tab.isSelected() &&
							MainActivityDelegate.get(a).getActiveFragmentId() == R.id.youtube_fragment);
				});
				if (selected.get()) {
					scenario.onActivity(a -> {
						assertTrue(!a.findViewById(R.id.nav_bar).isShown());
						a.findViewById(R.id.floating_button).performClick();
						View menu = a.findViewById(R.id.nav_menu_view);
						for (int id : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.tiktok_fragment, R.id.nav_fullscreen,
								R.id.web_browser_fragment, R.id.youtube_voice_search, R.id.settings_fragment, R.id.nav_exit})
							assertTrue(menu.findViewById(id).isShown());
						assertNull(menu.findViewById(R.id.folders_fragment));
						assertNull(menu.findViewById(R.id.bookmarks));
						assertNull(menu.findViewById(R.id.refresh));
					});
					return;
				}
				SystemClock.sleep(100);
			} while (SystemClock.uptimeMillis() < deadline);
			fail("Expected YouTube to be the active tab on Auto startup");
		});
	}
}
