package me.aap.fermata.ui.activity;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import me.aap.fermata.R;

final class YoutubeVoicePanel {
	private final View panel;
	private final TextView transcript, status, action;
	private boolean searching;

	YoutubeVoicePanel(ViewGroup root, Runnable cancel) {
		panel = LayoutInflater.from(root.getContext()).inflate(R.layout.youtube_voice_panel, root, false);
		transcript = panel.findViewById(R.id.voice_transcript);
		status = panel.findViewById(R.id.voice_status);
		action = panel.findViewById(R.id.voice_action);
		panel.findViewById(R.id.voice_cancel).setOnClickListener(v -> cancel.run());
		root.addView(panel);
	}

	void confirm(Runnable start) {
		action.setOnClickListener(v -> start.run());
		action.requestFocus();
	}

	void listen(Runnable finish) {
		panel.findViewById(R.id.voice_mic).setBackgroundTintList(
				ColorStateList.valueOf(panel.getContext().getColor(R.color.nav_accent)));
		transcript.setText(R.string.voice_prompt);
		status.setText(R.string.voice_listening);
		status.setVisibility(View.VISIBLE);
		action.setText(R.string.search);
		action.setVisibility(View.GONE);
		action.setOnClickListener(v -> finish.run());
	}

	void partial(String query) {
		transcript.setText(query);
		if (searching) return;
		action.setVisibility(View.VISIBLE);
		status.setText(R.string.voice_listening);
	}

	void searching() {
		searching = true;
		action.setVisibility(View.GONE);
		status.setText(R.string.voice_searching);
		panel.findViewById(R.id.voice_mic).setBackgroundTintList(
				ColorStateList.valueOf(panel.getContext().getColor(R.color.nav_surface)));
	}

	void close() {
		if (panel.getParent() instanceof ViewGroup parent) parent.removeView(panel);
	}
}
