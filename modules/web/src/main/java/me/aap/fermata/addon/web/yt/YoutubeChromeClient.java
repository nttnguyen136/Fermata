package me.aap.fermata.addon.web.yt;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.VideoView;

import static android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeChromeClient extends FermataChromeClient {

	public YoutubeChromeClient(FermataWebView web, ViewGroup videoView) {
		super(web, videoView);
	}

	@Override
	protected ViewGroup playerContainer() {
		ViewGroup host = getFullScreenView();
		return host instanceof YoutubeVideoView ? (ViewGroup) host.getChildAt(0) : host;
	}

	@Override
	protected void setFullScreen(MainActivityDelegate a, boolean fullScreen) {
		if (fixedNavigation || !fullScreen || isPageFullScreen()) super.setFullScreen(a, fullScreen);
		else a.setVideoMode(true, (VideoView) getFullScreenView());
	}

	@Override
	public boolean canEnterFullScreen() {
		MainActivityDelegate a = MainActivityDelegate.get(getWebView().getContext());
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (!((cb.getEngine() instanceof YoutubeMediaEngine))) return false;
		int st = cb.getPlaybackState().getState();
		return (st == STATE_PLAYING) || (st == STATE_PAUSED);
	}

	protected boolean onTouchEvent(View v, MotionEvent event) {
		if (fixedNavigation) return false;
		if (isPageFullScreen()) return super.onTouchEvent(v, event);
		if (!isFullScreen()) return false;
		YoutubeWebView w = (YoutubeWebView) getWebView();
		// Leave the touches to YouTube's controls, only show the floating button
		if (w.getAddon().youtubePlayerControls() && !w.videoFullScreen) return super.onTouchEvent(v, event);
		return getFullScreenView().onTouchEvent(event);
	}
}
