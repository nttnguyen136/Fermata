package me.aap.fermata.media.engine;

import static me.aap.fermata.media.pref.MediaPrefs.MEDIA_ENG_MP;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.media.engine.MediaEngine.Listener;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;

/**
 * @author Andrey Pavlenko
 */
public class MediaEngineManager {
	final MediaLib lib;
	final MediaPlayerEngineProvider mediaPlayer;
	@Nullable
	private MediaEngineProvider engineProvider;

	public MediaEngineManager(MediaLib lib) {
		this.lib = lib;
		mediaPlayer = new MediaPlayerEngineProvider();
		mediaPlayer.init(lib.getContext());
	}

	public boolean hasCustomEngineProvider() {
		return engineProvider != null;
	}

	public void setCustomEngineProvider(@NonNull MediaEngineProvider engineProvider) {
		this.engineProvider = engineProvider;
	}

	public boolean removeCustomEngineProvider(MediaEngineProvider engineProvider) {
		if (this.engineProvider != engineProvider) return false;
		this.engineProvider = null;
		return true;
	}

	public MediaEngine createEngine(MediaEngine current, PlayableItem i, Listener listener) {
		var newEng = i.getMediaEngine(current, listener);
		if (newEng != null) {
			if ((current != null) && (current != newEng)) current.close();
			return newEng;
		}

		if (engineProvider != null) return engineProvider.createEngine(listener);
		if (current != null) {
			if (current.getId() == MEDIA_ENG_MP) return create(mediaPlayer, current, i, listener);
			current.close();
		}

		return create(mediaPlayer, null, i, listener);
	}

	public MediaEngine createAnotherEngine(@NonNull MediaEngine current, Listener listener) {
		if (engineProvider != null) return engineProvider.createEngine(listener);
		int id = current.getId();
		PlayableItem i = current.getSource();
		current.close();
		return (id != MEDIA_ENG_MP) ? create(mediaPlayer, null, i, listener) : null;
	}

	private MediaEngine create(MediaEngineProvider p, MediaEngine c, PlayableItem i, Listener l) {
		if (c != null) {
			if (isStream(i)) {
				if (c instanceof StreamEngine) return c;
				c.close();
				return new StreamEngine(p, l);
			} else if (c instanceof StreamEngine) {
				c.close();
				return p.createEngine(l);
			} else {
				return c;
			}
		} else if (isStream(i)) {
			return new StreamEngine(p, l);
		} else {
			return p.createEngine(l);
		}
	}

	private static boolean isStream(PlayableItem i) {
		return i.isStream() && i.isSeekable();
	}
}
