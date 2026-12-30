package me.aap.fermata.addon.web.yt;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.PermissionRequest;

import java.util.Arrays;

import me.aap.fermata.R;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataWebClient;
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
	public void onPermissionRequest(PermissionRequest request) {
		var web = getWebView();
		var a = MainActivityDelegate.get(web.getContext());
		if (!a.getAppActivity().isCarActivity() ||
				!Arrays.asList(request.getResources()).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
			super.onPermissionRequest(request);
			return;
		}

		// WebView capture would use the phone. A site request alone must never start recording.
		var origin = request.getOrigin();
		request.deny();
		if (!web.isShown() || !"https".equals(origin.getScheme()) || !FermataWebClient.isYoutubeUri(origin)) return;
		// Dismiss only YouTube's own voice dialog, never an unrelated page prompt.
		web.evaluateJavascript("""
				document.querySelector(
					'ytd-voice-search-dialog-renderer #exit-button button, ' +
					'ytm-voice-search-dialog-renderer .close-button, ' +
					'.ytVoiceSearchDialogViewModelCloseButton button')?.click()
				""", null);
		if (a.getActiveFragmentId() == R.id.youtube_fragment) a.confirmYoutubeVoiceSearch(web);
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
