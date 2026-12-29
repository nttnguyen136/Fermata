package me.aap.fermata.addon.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.web.yt.YoutubeAddon;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = FermataApplication.class)
public class WebNavigationPrefsTest {
	@Test
	public void exceptionsAndSwitchArePerAppAndBrowserStaysFree() {
		WebBrowserAddon youtube = new YoutubeAddon();
		var tiktok = new TikTokAddon();
		var browser = new WebBrowserAddon();
		String url = "https://video.example.org/watch";
		assertTrue(browser.allowsUrl(url));
		assertFalse(youtube.allowsUrl(url));
		youtube.applyStringArrayPref(WebBrowserAddon.EXCEPTIONS, new String[]{"example.org"});
		assertTrue(youtube.allowsUrl(url));
		assertFalse(tiktok.allowsUrl(url));
		youtube.applyBooleanPref(WebBrowserAddon.BLOCK_EXTERNAL, false);
		assertTrue(youtube.allowsUrl("https://example.net"));
		youtube.applyBooleanPref(WebBrowserAddon.BLOCK_EXTERNAL, true);
		assertFalse(youtube.allowsUrl("https://example.net"));
		assertTrue(youtube.allowsUrl(url));
		youtube.removePref(WebBrowserAddon.EXCEPTIONS);
		assertFalse(youtube.allowsUrl(url));
		assertTrue(browser.allowsUrl(url));
	}

	@Test
	public void invalidSavedPageFallsBackToHome() {
		var fpt = new FptPlayAddon();
		fpt.applyBooleanPref(WebBrowserAddon.BLOCK_EXTERNAL, false);
		fpt.setLastUrl("https://example.org/");
		fpt.applyBooleanPref(WebBrowserAddon.BLOCK_EXTERNAL, true);
		assertEquals(fpt.getHomeUrl(), fpt.getLastUrl());
		fpt.setLastUrl("https://fptplay.vn/watch");
		fpt.setLastUrl("https://example.org/");
		assertEquals("https://fptplay.vn/watch", fpt.getLastUrl());
	}
}
