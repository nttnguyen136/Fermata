package me.aap.fermata.ui.activity;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;

public class SpeechFallbackTest {
	private final ArrayDeque<Runnable> timers = new ArrayDeque<>();
	private final ArrayList<String> queries = new ArrayList<>();
	private int stops;
	private final SpeechFallback speech = new SpeechFallback(
			(task, delay) -> timers.add(task), () -> stops++, queries::add);

	@Test
	public void stablePartialSearchesOnceEvenWithoutFinalResult() {
		speech.partial("Mở nhạc");
		speech.partial("Mở nhạc thiếu nhi");
		speech.partial("Mở nhạc thiếu nhi ");
		timers.remove().run();
		assertEquals(0, stops);
		timers.remove().run();
		assertEquals(1, stops);
		assertTrue(queries.isEmpty());
		timers.remove().run();
		assertEquals(1, queries.size());
		assertEquals("Mở nhạc thiếu nhi", queries.get(0));
		assertFalse(speech.submitPartial());
	}

	@Test
	public void finalResultDuringGracePeriodCancelsFallback() {
		speech.partial("nhạc");
		speech.finish();
		speech.cancel();
		while (!timers.isEmpty()) timers.remove().run();
		assertEquals(1, stops);
		assertTrue(queries.isEmpty());
	}

	@Test
	public void cancellationBeforeStopDoesNotSearch() {
		speech.partial("nhạc");
		speech.cancel();
		timers.remove().run();
		assertEquals(0, stops);
		assertFalse(speech.submitPartial());
	}

	@Test
	public void timeoutUsesLatestNonBlankText() {
		speech.partial(" ");
		assertFalse(speech.submitPartial());
		speech.partial("nhạc");
		speech.finish();
		speech.partial("nhạc thiếu nhi");
		assertTrue(speech.submitPartial());
		while (!timers.isEmpty()) timers.remove().run();
		assertEquals(1, queries.size());
		assertEquals("nhạc thiếu nhi", queries.get(0));
	}

	@Test
	public void onlyUseAudioErrorAfterExplicitStop() {
		speech.partial("nhạc");
		assertFalse(speech.stoppedWithError());
		speech.finish();
		assertTrue(speech.stoppedWithError());
		while (!timers.isEmpty()) timers.remove().run();
		assertEquals(1, queries.size());
	}
}
