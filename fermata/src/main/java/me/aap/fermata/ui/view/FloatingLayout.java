package me.aap.fermata.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.constraintlayout.widget.ConstraintLayout;

import me.aap.fermata.R;

/** Reveal the menu button without consuming the touch intended for the content. */
public class FloatingLayout extends ConstraintLayout {
	public FloatingLayout(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
			MenuButton button = findViewById(R.id.floating_button);
			button.wake();
		}
		return super.dispatchTouchEvent(event);
	}
}
