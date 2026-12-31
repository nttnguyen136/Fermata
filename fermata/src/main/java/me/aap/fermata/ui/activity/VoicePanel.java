package me.aap.fermata.ui.activity;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import me.aap.fermata.R;

final class VoicePanel {
	private final View panel;
	private final TextView transcript, status, action;
	private boolean searching;
	private Runnable finish;
	private WebVoice destination;

	VoicePanel(ViewGroup root, Runnable cancel) {
		panel = LayoutInflater.from(root.getContext()).inflate(R.layout.voice_panel, root, false);
		transcript = panel.findViewById(R.id.voice_transcript);
		status = panel.findViewById(R.id.voice_status);
		action = panel.findViewById(R.id.voice_action);
		panel.findViewById(R.id.voice_cancel).setOnClickListener(v -> cancel.run());
		root.addView(panel);
	}

	void destination(WebVoice site) {
		destination = site;
		TextView title = panel.findViewById(R.id.voice_title);
		var ctx = panel.getContext();
		if (site != null) title.setText(ctx.getString(R.string.voice_title, ctx.getString(site.label)));
	}

	void error(int message, Runnable retry) {
		transcript.setText(message);
		action.setText(R.string.voice_retry);
		confirm(retry);
	}

	void confirm(Runnable start) {
		action.setOnClickListener(v -> start.run());
		action.requestFocus();
	}

	void prepare(Runnable keyboard) {
		int prompt = destination == null ? R.string.voice_prompt : R.string.voice_example;
		transcript.setText(keyboard == null ? prompt : R.string.voice_dictate);
		status.setText(R.string.voice_ready);
		status.setVisibility(View.VISIBLE);
		if (keyboard == null) action.setVisibility(View.GONE);
		else {
			action.setText(R.string.voice_keyboard);
			action.setOnClickListener(v -> keyboard.run());
		}
	}

	void listen(Runnable finish) {
		if (searching) return;
		panel.findViewById(R.id.voice_mic).setBackgroundTintList(
				ColorStateList.valueOf(panel.getContext().getColor(R.color.nav_accent)));
		status.setText(R.string.voice_listening);
		status.setVisibility(View.VISIBLE);
		this.finish = finish;
	}

	void partial(String query) {
		transcript.setText(query);
		if (searching) return;
		action.setText(R.string.voice_submit);
		action.setOnClickListener(v -> finish.run());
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
