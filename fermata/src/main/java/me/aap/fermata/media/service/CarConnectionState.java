package me.aap.fermata.media.service;

import android.database.Cursor;

import androidx.annotation.Nullable;

import me.aap.utils.log.Log;

final class CarConnectionState {
	static final String COLUMN = "CarConnectionState";
	private static final int UNKNOWN = -1, DISCONNECTED = 0, NATIVE = 1, PROJECTED = 2;
	private int state = UNKNOWN;
	private boolean connected;

	boolean isProjected() {
		return state == PROJECTED;
	}

	boolean needsConfirmation() {
		return connected && state == UNKNOWN;
	}

	// A failed query rules out handing playback to another app, but doesn't prove the car left.
	boolean updateAndCheckDisconnect(@Nullable Cursor cursor) {
		state = read(cursor);
		switch (state) {
			case PROJECTED -> PlaybackEvent.CAR_PROJECTED.record();
			case NATIVE -> PlaybackEvent.CAR_NATIVE.record();
			case DISCONNECTED -> PlaybackEvent.CAR_DISCONNECTED.record();
			default -> PlaybackEvent.CAR_UNKNOWN.record();
		}
		if (state == UNKNOWN) return false;
		boolean wasConnected = connected;
		connected = state != DISCONNECTED;
		return wasConnected && !connected;
	}

	private static int read(@Nullable Cursor c) {
		if (c == null) return UNKNOWN;
		try (c) {
			if (!c.moveToNext()) return UNKNOWN;
			int column = c.getColumnIndex(COLUMN);
			if (column < 0 || c.isNull(column)) return UNKNOWN;
			int value = c.getInt(column);
			return switch (value) {
				case DISCONNECTED, NATIVE, PROJECTED -> value;
				default -> UNKNOWN;
			};
		} catch (Exception ex) {
			Log.d(ex, "Failed to read the car connection");
			return UNKNOWN;
		}
	}
}
