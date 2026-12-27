package me.aap.fermata.media.service;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

public class PlaybackEventTest {
	@After
	public void disable() {
		PlaybackEvent.setEnabled(false);
	}

	@Test
	public void optInAndDisableNeverRetainOldEvents() {
		assertFalse(PlaybackEvent.isEnabled());
		PlaybackEvent.SESSION_NEXT.record();
		PlaybackEvent.setEnabled(true);
		assertEquals("", PlaybackEvent.snapshot());
		PlaybackEvent.FOCUS_LOSS.record();
		assertEquals("0 ms  FOCUS_LOSS", PlaybackEvent.snapshot());
		PlaybackEvent.setEnabled(false);
		assertEquals("", PlaybackEvent.snapshot());
		PlaybackEvent.setEnabled(true);
		assertEquals("", PlaybackEvent.snapshot());
	}

	@Test
	public void oldestEventIsEvictedAndClearKeepsRecording() {
		PlaybackEvent.setEnabled(true);
		PlaybackEvent.SESSION_PREVIOUS.record();
		for (int i = 0; i < PlaybackEvent.LIMIT; i++) PlaybackEvent.SESSION_NEXT.record();
		String history = PlaybackEvent.snapshot();
		assertEquals(PlaybackEvent.LIMIT, history.split("\n").length);
		assertFalse(history.contains("PREVIOUS"));
		PlaybackEvent.clear();
		PlaybackEvent.CAR_PROJECTED.record();
		assertEquals("0 ms  CAR_PROJECTED", PlaybackEvent.snapshot());
	}
}
