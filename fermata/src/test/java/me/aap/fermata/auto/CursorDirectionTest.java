package me.aap.fermata.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.KeyEvent;

import org.junit.Test;

public class CursorDirectionTest {
	@Test
	public void allDirectionalKeysHaveMatchingPressAndReleaseDirections() {
		assertEquals(CursorDirection.UP_LEFT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_UP_LEFT));
		assertEquals(CursorDirection.UP_RIGHT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_UP_RIGHT));
		assertEquals(CursorDirection.DOWN_LEFT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_DOWN_LEFT));
		assertEquals(CursorDirection.DOWN_RIGHT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_DOWN_RIGHT));
		assertEquals(CursorDirection.UP, CursorDirection.of(KeyEvent.KEYCODE_DPAD_UP));
		assertEquals(CursorDirection.DOWN, CursorDirection.of(KeyEvent.KEYCODE_DPAD_DOWN));
		assertEquals(CursorDirection.LEFT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_LEFT));
		assertEquals(CursorDirection.RIGHT, CursorDirection.of(KeyEvent.KEYCODE_DPAD_RIGHT));
		assertNull(CursorDirection.of(KeyEvent.KEYCODE_DPAD_CENTER));
		assertNull(CursorDirection.of(KeyEvent.KEYCODE_BACK));
	}
}
