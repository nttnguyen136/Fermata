package me.aap.fermata.ui.activity;

import static org.junit.Assert.*;

import android.view.ViewGroup;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.R;

public final class VoicePanelTestSupport {
	public static void command(MainActivityDelegate activity, String text) {
		assertTrue(new VoiceCommandHandler(activity).handle(text));
	}

	public static void checkListening(ViewGroup root) {
		var submitted = new AtomicBoolean();
		var panel = new VoicePanel(root, () -> fail("Unexpected cancel"));
		panel.destination(WebVoice.TIKTOK);
		panel.prepare(null);
		panel.listen(() -> submitted.set(true));
		TextView button = root.findViewById(R.id.voice_action);
		assertFalse(button.isShown());
		panel.partial("Mở nhạc thiếu nhi");
		TextView transcript = root.findViewById(R.id.voice_transcript);
		assertEquals("Mở nhạc thiếu nhi", transcript.getText().toString());
		assertTrue(button.isShown());
		button.performClick();
		assertTrue(submitted.get());
		panel.searching();
		assertFalse(button.isShown());
		panel.close();
		assertNull(root.findViewById(R.id.voice_transcript));
		var error = new VoicePanel(root, () -> fail("Unexpected cancel"));
		submitted.set(false);
		error.error(R.string.speech_retry, () -> submitted.set(true));
		root.findViewById(R.id.voice_action).performClick();
		assertTrue(submitted.get());
		error.close();
	}
}
