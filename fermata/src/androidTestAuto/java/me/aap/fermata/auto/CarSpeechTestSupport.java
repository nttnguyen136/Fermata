package me.aap.fermata.auto;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.media.AudioFormat;
import android.os.ParcelFileDescriptor;
import android.speech.RecognizerIntent;

import com.google.android.gms.car.CarAudioManager;
import com.google.android.gms.car.CarAudioRecord;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CarSpeechTestSupport {
	public static void checkStream() throws Exception {
		byte[] pcm = {1, 2, 3, 4};
		var stopped = new CountDownLatch(1);
		var released = new AtomicBoolean();
		var failed = new AtomicBoolean();
		var sent = new AtomicBoolean();
		var loader = CarAudioRecord.class.getClassLoader();
		var recorder = (CarAudioRecord) Proxy.newProxyInstance(loader, new Class[]{CarAudioRecord.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "getBufferSize" -> 1024;
					case "startRecording" -> null;
					case "read" -> {
						if (sent.getAndSet(true)) {
							stopped.await(3, TimeUnit.SECONDS);
							yield -1;
						}
						System.arraycopy(pcm, 0, args[0], 0, pcm.length);
						yield pcm.length;
					}
					case "stop" -> { stopped.countDown(); yield null; }
					case "release" -> released.getAndSet(true);
					default -> throw new AssertionError(method);
				});
		var manager = (CarAudioManager) Proxy.newProxyInstance(loader, new Class[]{CarAudioManager.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "isAudioRecordStreamSupported" -> true;
					case "getAudioRecordMinBufferSize" -> 1024;
					case "createCarAudioRecord" -> recorder;
					default -> throw new AssertionError(method);
				});
		try (var input = new CarSpeechInput(manager)) {
			var intent = new Intent();
			input.start(intent, () -> failed.set(true));
			assertEquals(16000, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 0));
			assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 0));
			assertEquals(AudioFormat.ENCODING_PCM_16BIT, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, 0));
			var fd = intent.getParcelableExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor.class);
			try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(fd.dup())) {
				byte[] received = new byte[pcm.length];
				var read = new FutureTask<>(() -> stream.read(received));
				new Thread(read).start();
				assertEquals(pcm.length, (int) read.get(3, TimeUnit.SECONDS));
				assertArrayEquals(pcm, received);
			}
		}
		assertEquals(0, stopped.getCount());
		assertTrue(released.get());
		assertFalse(failed.get());
	}
}
