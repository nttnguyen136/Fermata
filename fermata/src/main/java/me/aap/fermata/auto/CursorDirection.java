package me.aap.fermata.auto;

import android.view.KeyEvent;

/** Press and release must recognize the same set of D-pad keys. */
enum CursorDirection {
	UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0),
	UP_LEFT(-1, -1), UP_RIGHT(1, -1), DOWN_LEFT(-1, 1), DOWN_RIGHT(1, 1);

	final int dx, dy;

	CursorDirection(int dx, int dy) {
		this.dx = dx;
		this.dy = dy;
	}

	static CursorDirection of(int keyCode) {
		return switch (keyCode) {
			case KeyEvent.KEYCODE_DPAD_UP -> UP;
			case KeyEvent.KEYCODE_DPAD_DOWN -> DOWN;
			case KeyEvent.KEYCODE_DPAD_LEFT -> LEFT;
			case KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT;
			case KeyEvent.KEYCODE_DPAD_UP_LEFT -> UP_LEFT;
			case KeyEvent.KEYCODE_DPAD_UP_RIGHT -> UP_RIGHT;
			case KeyEvent.KEYCODE_DPAD_DOWN_LEFT -> DOWN_LEFT;
			case KeyEvent.KEYCODE_DPAD_DOWN_RIGHT -> DOWN_RIGHT;
			default -> null;
		};
	}
}
