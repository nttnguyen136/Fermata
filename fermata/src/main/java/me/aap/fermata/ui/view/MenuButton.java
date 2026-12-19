package me.aap.fermata.ui.view;

import static me.aap.utils.ui.UiUtils.toIntPx;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ViewGroup;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.FloatingMenu;
import me.aap.utils.ui.view.FloatingButton;

public class MenuButton extends FloatingButton implements SharedPreferences.OnSharedPreferenceChangeListener {
	private SharedPreferences prefs;
	private MainActivityDelegate activity;
	private final GestureDetector gestures;
	private boolean dragging;
	private float startX, startY;
	private final Runnable hide = () -> {
		if (!dragging && !hasFocus() && getVisibility() == VISIBLE)
			setVisibility(INVISIBLE);
	};

	public MenuButton(Context c, AttributeSet attrs) {
		super(c, attrs);
		gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
			@Override public boolean onDown(MotionEvent e) {
				startX = getX();
				startY = getY();
				return true;
			}

			@Override public boolean onSingleTapConfirmed(MotionEvent e) {
				return isShown() && performClick();
			}

			@Override public boolean onDoubleTap(MotionEvent e) {
				int id = activity.getActiveFragmentId() == R.id.youtube_fragment ?
						R.id.fpt_play_fragment : R.id.youtube_fragment;
				if (AddonManager.get().hasAddon(id)) activity.showFragment(id);
				return true;
			}

			@Override public void onLongPress(MotionEvent e) {
				dragging = true;
				performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
			}

			@Override public boolean onFling(MotionEvent down, MotionEvent up, float vx, float vy) {
				return down != null && down.getRawY() - up.getRawY() > dp(24) &&
						Math.abs(vy) > Math.abs(vx) && performClick();
			}
		});
	}

	public void configure(MainActivityDelegate a) {
		activity = a;
		prefs = FloatingMenu.prefs(getContext(), FloatingMenu.car(a));
		if (isAttachedToWindow()) prefs.registerOnSharedPreferenceChangeListener(this);
		onSharedPreferenceChanged(prefs, null);
	}

	@Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
		setScale(1);
		setCustomSize(dp(48 + p.getInt("size", 1) * 8));
		setAlpha(p.getInt("opacity", 94) / 100f);
		requestLayout();
		wake();
	}

	@Override protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if (prefs != null) prefs.registerOnSharedPreferenceChangeListener(this);
	}

	@Override protected void onVisibilityChanged(android.view.View view, int visibility) {
		super.onVisibilityChanged(view, visibility);
		if (view == this && visibility == VISIBLE && prefs != null) wake();
	}

	@Override protected void onDetachedFromWindow() {
		removeCallbacks(hide);
		if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
		super.onDetachedFromWindow();
	}

	public void wake() {
		if (prefs == null || getVisibility() == GONE) return;
		removeCallbacks(hide);
		if (getVisibility() == INVISIBLE) {
			setVisibility(VISIBLE);
			return;
		}
		int seconds = prefs.getInt("timeout", 0);
		if (seconds > 0) postDelayed(hide, seconds * 1000L);
	}

	private int dp(int n) { return toIntPx(getContext(), n); }

	private float bound(boolean horizontal, boolean end) {
		ViewGroup p = (ViewGroup) getParent();
		if (horizontal) return end ? p.getWidth() - p.getPaddingRight() - getWidth() - dp(12) :
				p.getPaddingLeft() + dp(12);
		return end ? p.getHeight() - p.getPaddingBottom() - getHeight() - dp(12) :
				p.getPaddingTop() + dp(12);
	}

	private float clamp(float value, boolean horizontal) {
		return Math.max(bound(horizontal, false), Math.min(value, bound(horizontal, true)));
	}

	@Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
		super.onLayout(changed, l, t, r, b);
		if (prefs == null || dragging) return;
		int side = prefs.getInt("side", 1);
		float x = side == 2 ? prefs.getFloat("x", 1) : side;
		setX(clamp(bound(true, false) + x * (bound(true, true) - bound(true, false)), true));
		setY(clamp(side == 2 ? bound(false, false) + prefs.getFloat("y", 1) *
				(bound(false, true) - bound(false, false)) : t, false));
	}

	@Override public boolean onTouchEvent(MotionEvent e) {
		gestures.onTouchEvent(e);
		if (!dragging) return true;
		switch (e.getActionMasked()) {
			case MotionEvent.ACTION_MOVE -> {
				setX(clamp(e.getRawX() - getWidth() / 2f, true));
				setY(clamp(e.getRawY() - getHeight() / 2f, false));
			}
			case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				dragging = false;
				if (e.getActionMasked() == MotionEvent.ACTION_UP &&
						(Math.abs(startX - getX()) > dp(3) || Math.abs(startY - getY()) > dp(3))) {
					prefs.edit().putInt("side", 2)
							.putFloat("x", (getX() - bound(true, false)) / Math.max(1, bound(true, true) - bound(true, false)))
							.putFloat("y", (getY() - bound(false, false)) / Math.max(1, bound(false, true) - bound(false, false)))
							.apply();
				} else requestLayout();
				wake();
			}
		}
		return true;
	}
}
