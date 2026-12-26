package me.aap.fermata.media.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.database.Cursor;

import org.junit.Test;

import java.lang.reflect.Proxy;

public class CarConnectionStateTest {
	@Test
	public void missingResultDoesNotPauseOrHideNextDisconnect() {
		var car = new CarConnectionState();
		assertFalse(car.updateAndCheckDisconnect(row(2)));
		assertTrue(car.isProjected());
		assertFalse(car.updateAndCheckDisconnect(null));
		assertTrue(car.needsConfirmation());
		assertFalse(car.isProjected());
		assertFalse(car.updateAndCheckDisconnect(row(null)));
		assertFalse(car.updateAndCheckDisconnect(row(-1)));
		assertTrue(car.updateAndCheckDisconnect(row(0)));
		assertFalse(car.needsConfirmation());
		assertFalse(car.updateAndCheckDisconnect(row(0)));
	}

	@Test
	public void connectionCanRecoverWithoutPausing() {
		var car = new CarConnectionState();
		assertFalse(car.updateAndCheckDisconnect(row(0)));
		assertFalse(car.updateAndCheckDisconnect(row(2)));
		assertFalse(car.updateAndCheckDisconnect(row(null)));
		assertFalse(car.updateAndCheckDisconnect(row(2)));
		assertTrue(car.isProjected());
		assertFalse(car.updateAndCheckDisconnect(row(1)));
		assertFalse(car.isProjected());
		assertTrue(car.updateAndCheckDisconnect(row(0)));
		assertFalse(car.needsConfirmation());
	}

	private static Cursor row(Integer value) {
		return (Cursor) Proxy.newProxyInstance(Cursor.class.getClassLoader(), new Class<?>[]{Cursor.class},
				(cursor, method, args) -> switch (method.getName()) {
					case "moveToNext" -> true;
					case "getColumnIndex" -> "CarConnectionState".equals(args[0]) ? 0 : -1;
					case "isNull" -> value == null;
					case "getInt" -> value == null ? 0 : value;
					case "close" -> null;
					default -> throw new AssertionError(method.getName());
				});
	}
}
