package me.aap.fermata.ui.activity;

import static org.junit.Assert.*;

import org.junit.Test;

public class WebVoiceTest {
	@Test
	public void explicitDestination() {
		assertEquals(new WebVoice.Request(WebVoice.TIKTOK, "du lịch"),
				WebVoice.parse("tìm kiếm du lịch trên tik tok"));
		assertEquals(new WebVoice.Request(WebVoice.YOUTUBE, "nhạc thiếu nhi"),
				WebVoice.parse("mở you tube nhạc thiếu nhi"));
		assertEquals(new WebVoice.Request(WebVoice.FPT, "bóng đá"),
				WebVoice.parse("fpt play tìm bóng đá"));
		assertEquals(new WebVoice.Request(WebVoice.BROWSER, "a & b"),
				WebVoice.parse("search for a & b on google"));
		assertEquals(new WebVoice.Request(WebVoice.FPT, ""), WebVoice.parse("mở fpt play"));
	}

	@Test
	public void keepCurrentTabAndLiteralText() {
		assertNull(WebVoice.parse("nhạc youtube remix"));
		assertEquals("nhạc thiếu nhi", WebVoice.stripVerb("mở nhạc thiếu nhi"));
		assertEquals("playlist", WebVoice.stripVerb("playlist"));
	}
}
