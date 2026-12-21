package me.aap.fermata.ui;

import static org.junit.Assert.fail;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import android.os.SystemClock;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;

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
	public void autoFullscreenAndBack() {
		WebTestSupport.checkFullscreen();
	}

	@Test
	public void standaloneAutoOpensYouTube() {
		try (var scenario = ActivityScenario.launch(MainActivity.class)) {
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
						for (int id : new int[]{R.id.youtube_fragment, R.id.fpt_play_fragment, R.id.nav_fullscreen,
								R.id.web_browser_fragment, R.id.settings_fragment, R.id.nav_exit})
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
		}
	}
}
