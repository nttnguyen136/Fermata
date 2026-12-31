package me.aap.fermata.ui.activity;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Main-thread fallback for recognizers that keep waiting for the external audio stream to end. */
final class SpeechFallback {
	private final BiConsumer<Runnable, Integer> schedule;
	private final Runnable stop;
	private final Consumer<String> submit;
	private String query;
	private int revision;
	private boolean finishing;

	SpeechFallback(BiConsumer<Runnable, Integer> schedule, Runnable stop, Consumer<String> submit) {
		this.schedule = schedule;
		this.stop = stop;
		this.submit = submit;
	}

	void partial(String value) {
		value = value.trim();
		if (value.isEmpty() || value.equals(query)) return;
		query = value;
		if (finishing) return;
		int current = ++revision;
		schedule.accept(() -> {
			if (current == revision) finish();
		}, 2000);
	}

	void finish() {
		if (finishing || query == null) return;
		finishing = true;
		stop.run();
		// Prefer the final transcript when the service responds to stopListening.
		schedule.accept(this::submitPartial, 1000);
	}

	boolean stoppedWithError() {
		return finishing && submitPartial();
	}

	boolean submitPartial() {
		if (query == null) return false;
		String result = query;
		cancel();
		submit.accept(result);
		return true;
	}

	void cancel() {
		++revision;
		query = null;
	}
}
