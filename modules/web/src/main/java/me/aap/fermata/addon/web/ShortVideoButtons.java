package me.aap.fermata.addon.web;

import android.annotation.SuppressLint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.function.Consumer;

import me.aap.fermata.R;

@SuppressLint("ViewConstructor")
final class ShortVideoButtons extends LinearLayout {
	private final Runnable hide = () -> setVisibility(INVISIBLE);
	private float startX, startY, offsetX, offsetY;
	private boolean dragging;

	ShortVideoButtons(FrameLayout parent, Consumer<String> send) {
		super(parent.getContext());
		setOrientation(VERTICAL);
		int size = Math.round(48 * getResources().getDisplayMetrics().density);
		var background = new GradientDrawable();
		background.setColor(getContext().getColor(R.color.nav_surface));
		background.setCornerRadius(size / 2f);
		setBackground(background);
		setAlpha(.88f);
		addButton(size, R.drawable.pg_up, R.string.prev, () -> send.accept("previous"));
		addButton(size, R.drawable.pg_down, R.string.next, () -> send.accept("next"));
		var params = new FrameLayout.LayoutParams(size, size * 2, Gravity.CENTER_VERTICAL | Gravity.END);
		params.setMarginEnd(size / 3);
		parent.addView(this, params);
		show();
	}

	@SuppressLint("ClickableViewAccessibility")
	private void addButton(int size, int image, int label, Runnable click) {
		var button = new ImageButton(getContext());
		button.setImageResource(image);
		button.setColorFilter(getContext().getColor(R.color.nav_selected));
		button.setBackgroundColor(0);
		button.setContentDescription(getContext().getString(label));
		button.setOnClickListener(v -> {
			show();
			click.run();
		});
		int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
		button.setOnTouchListener((v, event) -> {
			float x = event.getRawX(), y = event.getRawY();
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN -> {
					removeCallbacks(hide);
					dragging = false;
					startX = x;
					startY = y;
					offsetX = getX() - x;
					offsetY = getY() - y;
				}
				case MotionEvent.ACTION_MOVE -> {
					if (Math.hypot(x - startX, y - startY) > slop) dragging = true;
					if (dragging && getParent() instanceof FrameLayout parent) {
						setX(Math.max(0, Math.min(parent.getWidth() - getWidth(), x + offsetX)));
						setY(Math.max(0, Math.min(parent.getHeight() - getHeight(), y + offsetY)));
					}
				}
				case MotionEvent.ACTION_UP -> {
					if (!dragging) v.performClick();
					show();
				}
				case MotionEvent.ACTION_CANCEL -> show();
			}
			return true;
		});
		addView(button, size, size);
	}

	void show() {
		removeCallbacks(hide);
		setVisibility(VISIBLE);
		postDelayed(hide, 3000);
	}

	void remove() {
		removeCallbacks(hide);
		if (getParent() instanceof FrameLayout parent) parent.removeView(this);
	}
}
