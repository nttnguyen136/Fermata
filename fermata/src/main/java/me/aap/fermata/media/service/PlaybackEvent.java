package me.aap.fermata.media.service;

import java.util.ArrayDeque;

/**
 * Opt-in, process-local playback history. Only fixed event names and elapsed time are accepted.
 * A web pause is an observation and can follow a command from any of the other sources.
 */
public enum PlaybackEvent {
	SESSION_PLAY, SESSION_PAUSE, SESSION_NEXT, SESSION_PREVIOUS, NOTIFICATION_PAUSE,
	KEY_PAUSE, BUTTON_PAUSE, SPEECH_INPUT_PAUSE, VOICE_COMMAND_PAUSE,
	CONTROL_PLAY, CONTROL_PAUSE, CONTROL_NEXT, CONTROL_PREVIOUS,
	FOCUS_GAIN, FOCUS_LOSS, FOCUS_TRANSIENT, FOCUS_DUCK, FOCUS_PAUSE, NOISY_OUTPUT_PAUSE,
	CAR_UNKNOWN, CAR_DISCONNECTED, CAR_PROJECTED, CAR_NATIVE, CAR_DISCONNECT_PAUSE,
	CAR_SERVICE_PAUSE, YOUTUBE_LEAVE_PAUSE, YOUTUBE_WEB_PAUSE, STALE_PAUSE_IGNORED,
	YOUTUBE_PHONE_PLAYING, YOUTUBE_CAR_PLAYING, YOUTUBE_VIDEO_NAVIGATION, YOUTUBE_ENDED,
	PHONE_TO_CAR, CAR_TO_PHONE, PHONE_MIRROR_PAUSED;

	static final int LIMIT = 100;
	private static final ArrayDeque<String> history = new ArrayDeque<>();
	private static volatile boolean enabled;
	private static long start;

	public static boolean isEnabled() {
		return enabled;
	}

	public static synchronized void setEnabled(boolean value) {
		enabled = value;
		if (!value) clear();
	}

	public static synchronized void clear() {
		history.clear();
	}

	public static synchronized String snapshot() {
		return String.join("\n", history);
	}

	public void record() {
		if (!enabled) return;
		synchronized (PlaybackEvent.class) {
			if (!enabled) return;
			long now = System.nanoTime();
			if (history.isEmpty()) start = now;
			if (history.size() == LIMIT) history.removeFirst();
			history.addLast((now - start) / 1_000_000 + " ms  " + name());
		}
	}
}
