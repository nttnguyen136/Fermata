package me.aap.fermata.ui.view;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.circularreveal.CircularRevealFrameLayout;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * @author Andrey Pavlenko
 */
public class FrameView extends CircularRevealFrameLayout {
	public FrameView(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent e) {
		var activity = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if (activity == null) return false;
		// The settings popup lives inside this frame, so let it handle taps and scrolling.
		if (e.getActionMasked() == MotionEvent.ACTION_DOWN &&
				activity.getActiveMenu() instanceof View menu && menu == findViewById(R.id.settings_popup)) {
			Rect bounds = new Rect();
			menu.getDrawingRect(bounds);
			offsetDescendantRectToMyCoords(menu, bounds);
			if (bounds.contains((int) e.getX(), (int) e.getY())) return false;
		}
		return activity.interceptTouchEvent(e, super::onTouchEvent);
	}
}
