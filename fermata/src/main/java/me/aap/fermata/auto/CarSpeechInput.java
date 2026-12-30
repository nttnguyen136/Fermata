package me.aap.fermata.auto;

import android.content.Intent;
import android.media.AudioFormat;
import android.os.ParcelFileDescriptor;
import android.speech.RecognizerIntent;

import androidx.annotation.RequiresApi;

import com.google.android.gms.car.CarAudioManager;
import com.google.android.gms.car.CarAudioRecord;

import java.io.Closeable;
import java.io.IOException;

import me.aap.utils.log.Log;

/** Streams the projection host's microphone directly to the recognition service. */
@RequiresApi(33)
public final class CarSpeechInput implements Closeable {
	private final CarAudioRecord recorder;
	private final ParcelFileDescriptor[] pipe;
	private volatile boolean closed;

	public CarSpeechInput(MainCarActivity activity) throws Exception {
		// CarActivity.a(String) delegates to CarActivityHost.getCarManager in aauto.aar.
		this((CarAudioManager) activity.a("audio"));
	}

	CarSpeechInput(CarAudioManager audio) throws Exception {
		if (audio == null || !audio.isAudioRecordStreamSupported(0)) {
			throw new IOException("No projection microphone");
		}
		// Stream 0, configuration 0 is the SDK voice input (16 kHz mono PCM16).
		int size = audio.getAudioRecordMinBufferSize(0, 0);
		if (size <= 0) throw new IOException("Invalid microphone buffer size");
		pipe = ParcelFileDescriptor.createPipe();
		try {
			recorder = audio.createCarAudioRecord(0, 0, size);
			if (recorder == null) throw new IOException("No car recorder");
		} catch (Exception e) {
			pipe[0].close();
			pipe[1].close();
			throw e;
		}
	}

	public void start(Intent intent, Runnable failure) throws Exception {
		intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]);
		intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
		intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
		intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000);
		recorder.startRecording();
		new Thread(() -> {
			try (var out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
				byte[] buffer = new byte[Math.min(3200, recorder.getBufferSize())];
				while (!closed) {
					int n = recorder.read(buffer, 0, buffer.length);
					if (n <= 0) throw new IOException("Car microphone read failed: " + n);
					out.write(buffer, 0, n);
				}
			} catch (Exception e) {
				if (!closed) {
					Log.e(e, "Car microphone disconnected");
					failure.run();
				}
			}
		}, "CarSpeechInput").start();
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		for (var fd : pipe) {
			try {
				fd.close();
			} catch (IOException e) {
				Log.w(e);
			}
		}
		try {
			recorder.stop();
		} catch (RuntimeException e) {
			Log.w(e);
		}
		try {
			recorder.release();
		} catch (RuntimeException e) {
			Log.w(e);
		}
	}
}
