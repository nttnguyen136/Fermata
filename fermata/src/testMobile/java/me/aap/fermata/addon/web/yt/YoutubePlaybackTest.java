package me.aap.fermata.addon.web.yt;

import static me.aap.utils.async.Completed.completed;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.auto.MainCarActivity;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.PlaybackEvent;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.Function;
import me.aap.utils.ui.activity.ActivityDelegate;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = FermataApplication.class)
public class YoutubePlaybackTest {
	private static final String SECOND = "https://m.youtube.com/watch?v=bbbbbbbbbbb";
	private static final String MIRROR = "blob:https://m.youtube.com/phone";
	private Function<Context, ActivityDelegate> previousDelegate;
	private ServiceController<FermataMediaService> service;
	private ActivityController<Activity> host;
	private MediaSessionCallback session;
	private Page car, phone;
	private YoutubeMediaEngine active, follower;

	@Before
	public void startCarPlayback() {
		service = Robolectric.buildService(FermataMediaService.class).create();
		session = service.get().new ServiceBinder().getMediaSessionCallback();
		host = Robolectric.buildActivity(Activity.class).setup();
		var delegate = new MainActivityDelegate(new MainCarActivity(), null) {
			@Override public MediaSessionCallback getMediaSessionCallback() { return session; }
			@Override public MediaLib getLib() { return session.getMediaLib(); }
		};
		previousDelegate = ActivityDelegate.getContextToDelegate();
		ActivityDelegate.setContextToDelegate(c -> delegate);
		car = new Page(host.get(), true);
		phone = new Page(host.get(), false);
		active = new YoutubeMediaEngine(car, delegate);
		follower = new YoutubeMediaEngine(phone, delegate);
		active.playing("blob:https://m.youtube.com/car");
		assertCarPlaying();
	}

	@After
	public void tearDown() {
		PlaybackEvent.setEnabled(false);
		ActivityDelegate.setContextToDelegate(previousDelegate);
		host.pause().stop().destroy();
		service.destroy();
	}

	private void assertCarPlaying() {
		assertSame(active, session.getEngine());
		assertTrue(session.isPlaying());
		assertFalse(car.pauseRequested);
	}

	@Test
	public void diagnosticsOnlyExposeFixedEventsForSkipAndFocusLoss() {
		PlaybackEvent.setEnabled(true);
		session.onSkipToNext();
		active.playing("blob:https://m.youtube.com/private-id");
		session.onAudioFocusChange(android.media.AudioManager.AUDIOFOCUS_LOSS);
		String history = PlaybackEvent.snapshot();
		assertTrue(history.contains("SESSION_NEXT"));
		assertTrue(history.contains("YOUTUBE_CAR_PLAYING"));
		assertTrue(history.contains("FOCUS_LOSS"));
		assertTrue(history.contains("FOCUS_PAUSE"));
		for (String line : history.split("\n")) {
			assertTrue(line.matches("[0-9]+ ms  [A-Z_]+"));
		}
	}

	private void mirrorOnPhone() {
		var video = YoutubeWebView.takeOverVideo(session, phone);
		assertNotNull(video);
		phone.reopen(video);
		follower.playing(MIRROR);
		assertTrue(phone.pauseRequested);
		assertCarPlaying();
		follower.paused();
		phone.pauseRequested = false;
	}

	@Test
	public void repeatedPhoneAutoplayDoesNotStealCarSession() {
		mirrorOnPhone();
		follower.playing(MIRROR);
		assertTrue(phone.pauseRequested);
		assertCarPlaying();
	}

	@Test
	public void nextKeepsCarEngineUntilPlaybackStarts() {
		session.onSkipToNext();
		shadowOf(Looper.getMainLooper()).idle();
		assertSame(active, session.getEngine());
		assertEquals(1, car.nextCount);
		assertFalse(car.pauseRequested);
	}

	@Test
	public void newPhoneSelectionCanTakeOver() {
		mirrorOnPhone();
		phone.url = SECOND;
		phone.urlChanged(SECOND);
		follower.playing("blob:https://m.youtube.com/phone2");
		assertSame(follower, session.getEngine());
		assertTrue(session.isPlaying());
	}

	@Test
	public void latePausePositionDoesNotOverrideNewClip() {
		var pending = car.pending = new Promise<>();
		active.paused();
		car.pending = null;
		active.playing("blob:https://m.youtube.com/second");
		pending.complete(12345L);
		assertCarPlaying();
	}

	@Test
	public void phoneOnOldClipCannotInterruptNewCarClip() {
		mirrorOnPhone();
		car.url = SECOND;
		active.playing("blob:https://m.youtube.com/next");
		follower.playing(MIRROR);
		assertCarPlaying();
	}

	@Test
	public void consecutiveSkipsAreDeliveredExactlyOnce() {
		for (int i = 0; i < 100; i++) {
			if (i % 2 == 0) session.onSkipToNext();
			else session.onSkipToPrevious();
			assertSame(active, session.getEngine());
			assertEquals(i / 2 + 1, car.nextCount);
			assertEquals((i + 1) / 2, car.previousCount);
			active.playing("blob:https://m.youtube.com/car" + i);
			assertCarPlaying();
		}
	}

	@Test
	public void mirroredAutoplayRespectsPausedCar() {
		mirrorOnPhone();
		active.paused();
		assertFalse(session.isPlaying());
		follower.playing(MIRROR);
		assertSame(active, session.getEngine());
		assertFalse(session.isPlaying());
	}

	@Test
	public void stalePhoneEndCannotStopCar() {
		mirrorOnPhone();
		follower.ended();
		assertCarPlaying();
	}

	// Only the page and asynchronous JS responses are simulated. Both engines share the real service.
	private static final class Page extends YoutubeWebView {
		final YoutubeAddon addon = new YoutubeAddon();
		final boolean car;
		boolean pauseRequested;
		int nextCount, previousCount;
		String url = "https://m.youtube.com/watch?v=abcdefghijk";
		Promise<Long> pending;

		Page(Activity host, boolean car) {
			super(host);
			this.car = car;
		}

		@Override public YoutubeAddon getAddon() { return addon; }
		@Override protected boolean isCar() { return car; }
		@Override public String getUrl() { return url; }
		@Override void next() { nextCount++; }
		@Override void prev() { previousCount++; }
		@Override FutureSupplier<Long> getPosition() { return pending == null ? completed(12345L) : pending; }
		@Override FutureSupplier<Float> getSpeed() { return completed(1f); }
		@Override FutureSupplier<Long> getDuration() { return completed(100000L); }
		@Override FutureSupplier<String> getVideoTitle() { return completed("movie"); }

		@Override
		public void loadUrl(String value) {
			url = value;
		}

		@Override
		protected void runScript(String value) {
			if (value.contains("v.pause()")) pauseRequested = true;
		}
	}
}
