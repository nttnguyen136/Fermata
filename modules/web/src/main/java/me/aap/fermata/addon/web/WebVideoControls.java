package me.aap.fermata.addon.web;

import static android.view.ViewConfiguration.getDoubleTapTimeout;
import static android.view.ViewConfiguration.getLongPressTimeout;

import android.os.SystemClock;
import android.text.format.DateUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;

import java.text.NumberFormat;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.R;
import me.aap.fermata.media.service.PlaybackEvent;

/** Android owns the gestures. Only completed media commands are sent to the current video. */
final class WebVideoControls extends FrameLayout implements SeekBar.OnSeekBarChangeListener {
	final long id;
	private final FermataWebView web;
	private final LinearLayout transport;
	private final View panel, options, timeline, previous, rewind, forward, next;
	private final ImageButton toggle;
	private final TextView position, duration, speed, feedback;
	private final SeekBar seek;
	private final NumberFormat format = NumberFormat.getNumberInstance();
	private final float density;
	private final int slop, doubleTapSlop;
	private final Runnable poll = () -> command("state", 0);
	private final Runnable hide = () -> showPanel(false);
	private final Runnable clearFeedback = this::clearFeedback;
	private final Runnable hold = this::hold;
	private boolean stopped, paused = true, dragging, holding, cancelled, moved;
	private double min, max, time, rate;
	private double shownRate = Double.NaN;
	private long shownTime = -1, shownDuration = -2;
	private float startX, startY;
	private long lastTap;
	private int lastSide, skipped;

	WebVideoControls(FermataWebView web, long id) {
		super(web.getContext());
		this.web = web;
		this.id = id;
		density = getResources().getDisplayMetrics().density;
		var config = ViewConfiguration.get(getContext());
		slop = config.getScaledTouchSlop();
		doubleTapSlop = config.getScaledDoubleTapSlop();
		setId(R.id.web_controls);
		inflate(getContext(), me.aap.fermata.addon.web.R.layout.web_video_controls, this);
		transport = findViewById(me.aap.fermata.addon.web.R.id.video_transport);
		previous = findViewById(R.id.web_previous);
		next = findViewById(R.id.web_next);
		panel = findViewById(R.id.web_panel);
		options = findViewById(R.id.web_rate_options);
		timeline = findViewById(me.aap.fermata.addon.web.R.id.video_timeline);
		toggle = findViewById(R.id.web_toggle);
		rewind = findViewById(R.id.web_rewind);
		forward = findViewById(R.id.web_forward);
		speed = findViewById(R.id.web_speed);
		seek = findViewById(R.id.web_seek);
		position = findViewById(me.aap.fermata.addon.web.R.id.video_position);
		duration = findViewById(me.aap.fermata.addon.web.R.id.video_duration);
		feedback = findViewById(me.aap.fermata.addon.web.R.id.video_feedback);
		previous.setOnClickListener(v -> action("previous"));
		next.setOnClickListener(v -> action("next"));
		toggle.setOnClickListener(v -> action("toggle"));
		rewind.setOnClickListener(v -> skip(-10));
		forward.setOnClickListener(v -> skip(10));
		speed.setOnClickListener(v -> toggleSpeed());
		findViewById(me.aap.fermata.addon.web.R.id.video_slower).setOnClickListener(v -> action("slower"));
		findViewById(me.aap.fermata.addon.web.R.id.video_faster).setOnClickListener(v -> action("faster"));
		findViewById(R.id.web_exit).setOnClickListener(v -> action("exit"));
		seek.setOnSeekBarChangeListener(this);
		setOnClickListener(v -> showPanel(panel.getVisibility() != VISIBLE));
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int w = MeasureSpec.getSize(widthSpec);
		int gap = Math.max(0, Math.min(Math.round(16 * density), (w - Math.round(272 * density)) / 4));
		for (int i = 1; i < transport.getChildCount(); i++) {
			((LinearLayout.LayoutParams) transport.getChildAt(i).getLayoutParams()).leftMargin = gap;
		}
		// Keep a usable seek track on small displays and at large font scales.
		float labels = position.getPaint().measureText(position.getText().toString()) +
				duration.getPaint().measureText(duration.getText().toString());
		float rate = Math.max(48 * density, speed.getPaint().measureText(speed.getText().toString()) +
				speed.getPaddingLeft() + speed.getPaddingRight());
		duration.setVisibility(w - labels - rate < 144 * density ? GONE : VISIBLE);
		super.onMeasure(widthSpec, heightSpec);
	}

	void start() {
		poll.run();
	}

	void stop() {
		stopped = true;
		removeCallbacks(poll);
		removeCallbacks(hold);
		removeCallbacks(hide);
		removeCallbacks(clearFeedback);
		if (!web.disposed) close(web, id);
	}

	static void close(FermataWebView web, long id) {
		web.evaluateJavascript("window.__sumicarVideo?.command(" + id + ",'exit')", null);
	}

	private void command(String action, double value) {
		if (stopped || web.disposed) return;
		removeCallbacks(poll);
		long start = BuildConfig.D && !action.equals("state") ? SystemClock.uptimeMillis() : 0;
		web.evaluateJavascript("window.__sumicarVideo?.command(" + id + ",'" + action + "'," + value + ")",
				result -> {
					if (stopped || web.disposed) return;
					if (BuildConfig.D && start != 0) VideoDiagnostics.elapsed("js_" + action, start);
					try {
						update(new JSONArray(result == null ? "null" : result));
						if ("settings".equals(action) && getVisibility() == VISIBLE) toggleSpeed();
					} catch (JSONException e) {
						// The document or the video disappeared.
						web.getWebChromeClient().exitFullScreen();
						return;
					}
					removeCallbacks(poll);
					postDelayed(poll, getVisibility() != VISIBLE ? 150 : panel.getVisibility() == VISIBLE ? 500 : 1000);
				});
	}

	private void update(JSONArray state) throws JSONException {
		// Pass touches through to the site's settings until its last sheet closes.
		if (state.optBoolean(7)) {
			if (getVisibility() == VISIBLE) {
				showPanel(false);
				setVisibility(INVISIBLE);
			}
			return;
		}
		if (getVisibility() != VISIBLE) {
			setVisibility(VISIBLE);
			showPanel(true);
		}
		boolean wasPaused = paused;
		paused = state.getBoolean(0);
		if (wasPaused != paused) {
			toggle.setImageResource(paused ? R.drawable.play : R.drawable.pause);
			toggle.setContentDescription(getContext().getText(paused ? R.string.play : R.string.pause));
			showPanel(true);
		}
		previous.setVisibility(state.getBoolean(5) ? VISIBLE : INVISIBLE);
		next.setVisibility(state.getBoolean(6) ? VISIBLE : INVISIBLE);
		rate = state.getDouble(4);
		if (dragging) return;
		min = state.getDouble(2);
		max = state.getDouble(3);
		time = state.getDouble(1);
		if (panel.getVisibility() == VISIBLE) renderTimeline();
	}

	// Keep the seek range current for gestures, even while the timeline is hidden.
	private void renderTimeline() {
		if (rate != shownRate) {
			shownRate = rate;
			speed.setText(format.format(rate) + "×");
		}
		boolean canSeek = max > min;
		seek.setEnabled(canSeek);
		rewind.setEnabled(canSeek);
		forward.setEnabled(canSeek);
		rewind.setAlpha(canSeek ? 1 : 0.35f);
		forward.setAlpha(canSeek ? 1 : 0.35f);
		seek.setProgress(canSeek ? (int) ((time - min) * seek.getMax() / (max - min)) : 0);
		showPosition(time - min);
		long seconds = canSeek ? (long) (max - min) : -1;
		if (seconds != shownDuration) {
			shownDuration = seconds;
			duration.setText(canSeek ? elapsed(seconds) : "—");
		}
	}

	private void showPosition(double offset) {
		long seconds = Math.max(0, (long) offset);
		if (seconds == shownTime) return;
		shownTime = seconds;
		position.setText(elapsed(seconds));
	}

	private static String elapsed(double time) {
		return DateUtils.formatElapsedTime(Math.max(0, (long) time));
	}

	@Override
	public void onProgressChanged(SeekBar bar, int progress, boolean user) {
		if (!user) return;
		double offset = (max - min) * progress / bar.getMax();
		showPosition(offset);
		if (!dragging) command("seek", min + offset);
	}

	@Override
	public void onStartTrackingTouch(SeekBar bar) {
		dragging = true;
		removeCallbacks(hide);
	}

	@Override
	public void onStopTrackingTouch(SeekBar bar) {
		dragging = false;
		command("seek", min + (max - min) * bar.getProgress() / bar.getMax());
		showPanel(true);
	}

	private void showPanel(boolean show) {
		removeCallbacks(hide);
		if (show && panel.getVisibility() != VISIBLE && !dragging) renderTimeline();
		transport.setVisibility(show ? VISIBLE : GONE);
		panel.setVisibility(show ? VISIBLE : GONE);
		if (!show) showSpeed(false);
		else if (!paused && !dragging) postDelayed(hide, 3000);
	}

	private void showSpeed(boolean show) {
		options.setVisibility(show ? VISIBLE : GONE);
		timeline.setVisibility(show ? GONE : VISIBLE);
	}

	private void toggleSpeed() {
		showSpeed(options.getVisibility() != VISIBLE);
		showPanel(true);
	}

	private void action(String action) {
		switch (action) {
			case "exit" -> web.getWebChromeClient().exitFullScreen();
			case "settings" -> command(action, 0);
			case "toggle", "previous", "next" -> {
				switch (action) {
					case "previous" -> PlaybackEvent.CONTROL_PREVIOUS.record();
					case "next" -> PlaybackEvent.CONTROL_NEXT.record();
					default -> (paused ? PlaybackEvent.CONTROL_PLAY : PlaybackEvent.CONTROL_PAUSE).record();
				}
				showPanel(true);
				command(action, 0);
			}
			case "rewind" -> skip(-10);
			case "forward" -> skip(10);
			case "faster", "slower" -> {
				showPanel(true);
				command("rate", action.equals("faster") ? 0.25 : -0.25);
			}
		}
	}

	private void skip(int seconds) {
		if (max <= min) return;
		skipped = skipped * seconds > 0 ? skipped + seconds : seconds;
		feedback.setText((skipped > 0 ? "+" : "−") + elapsed(Math.abs(skipped)));
		feedback.setVisibility(VISIBLE);
		removeCallbacks(clearFeedback);
		postDelayed(clearFeedback, 800);
		if (panel.getVisibility() == VISIBLE) showPanel(true);
		command("skip", seconds);
	}

	private void clearFeedback() {
		skipped = 0;
		feedback.setVisibility(GONE);
	}

	private void hold() {
		holding = true;
		lastTap = 0;
		removeCallbacks(clearFeedback);
		feedback.setText("2×");
		feedback.setVisibility(VISIBLE);
		command("hold", 0);
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent event) {
		if (event.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
		// A first tap can reveal a button directly under the second tap.
		if (lastTap != 0 && max > min && event.getEventTime() - lastTap <= getDoubleTapTimeout() &&
				Math.hypot(event.getX() - startX, event.getY() - startY) <= doubleTapSlop &&
				(event.getX() < getWidth() / 2f ? -1 : 1) == lastSide) return true;
		lastTap = 0;
		return false;
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		float dx = event.getX() - startX, dy = event.getY() - startY;
		float x = Math.abs(dx), y = Math.abs(dy);
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN -> {
				startX = event.getX();
				startY = event.getY();
				cancelled = moved = false;
				getParent().requestDisallowInterceptTouchEvent(true);
				postDelayed(hold, getLongPressTimeout());
			}
			case MotionEvent.ACTION_MOVE -> {
				if (Math.max(x, y) > slop) {
					moved = true;
					removeCallbacks(hold);
				}
			}
			case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
				removeCallbacks(hold);
				if (event.getActionMasked() != MotionEvent.ACTION_UP) cancelled = true;
				if (holding) {
					holding = false;
					clearFeedback();
					command("release", 0);
				} else if (cancelled) {
					lastTap = 0;
				} else if (!moved && Math.max(x, y) <= slop) {
					int side = startX < getWidth() / 2f ? -1 : 1;
					if (max > min && side == lastSide && event.getEventTime() - lastTap <= getDoubleTapTimeout()) {
						skip(side * 10);
					} else {
						performClick();
						if (BuildConfig.D && panel.isShown()) {
							VideoDiagnostics.panelShown(panel, event.getEventTime());
						}
					}
					lastSide = side;
					lastTap = event.getEventTime();
				} else {
					lastTap = 0;
					if (Math.max(x, y) >= 60 * density) {
						if (x > 1.5f * y) action(web.swipeAction(dx > 0 ? "right" : "left"));
						else if (y > 1.5f * x) action(web.swipeAction(dy > 0 ? "down" : "up"));
					}
				}
			}
		}
		return true;
	}
}
