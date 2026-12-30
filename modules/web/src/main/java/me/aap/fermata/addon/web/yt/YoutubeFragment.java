package me.aap.fermata.addon.web.yt;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.addon.web.R;
import me.aap.fermata.addon.web.WebBrowserAddon;
import me.aap.fermata.addon.web.WebBrowserFragment;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.PlaybackEvent;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.function.LongSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.pref.SharedPreferenceStore;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
@Keep
@SuppressWarnings("unused")
public class YoutubeFragment extends WebBrowserFragment implements FermataServiceUiBinder.Listener {
	private static final String DEFAULT_URL = YoutubeUrls.HOME;
	private static final Set<String> DEFAULT_URLS = new HashSet<>(Arrays.asList(DEFAULT_URL, DEFAULT_URL + '/'));
	private static final Pref<LongSupplier> RESUME_POS = Pref.l("YT_RESUME_POS", 0L);
	private boolean playOnResume;
	private boolean skipResumeSync;

	@Override
	public int getFragmentId() {
		return me.aap.fermata.R.id.youtube_fragment;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.youtube, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
		YoutubeAddon addon = AddonManager.get().getAddon(YoutubeAddon.class);
		if (addon == null) return;

		String url = (state != null) ? state.getString("url", DEFAULT_URL) : DEFAULT_URL;
		boolean pause = (state != null) && state.getBoolean("pause", false);
		PreferenceStore ps = addon.getPreferenceStore();
		long pos = ps.getLongPref(RESUME_POS);
		ps.removePref(RESUME_POS);
		MainActivityDelegate.getActivityDelegate(view.getContext()).onSuccess(a -> {
			if (view != getView()) return;
			YoutubeWebView webView = view.findViewById(R.id.ytWebView);
			// Only legacy navigation needs the native video controls and gesture handlers.
			FrameLayout videoView = a.usesFixedNavigation() ? new FrameLayout(view.getContext()) :
					new YoutubeVideoView(view.getContext(), null);
			videoView.setVisibility(View.GONE);
			((FrameLayout) view).addView(videoView);
			YoutubeWebClient webClient = new YoutubeWebClient();
			YoutubeChromeClient chromeClient = new YoutubeChromeClient(webView, videoView);
			webView.init(addon, webClient, chromeClient);
			registerListeners(a);
			if (openRequestedPage(webView)) {
				skipResumeSync = !isResumed();
				return;
			}
			YoutubeWebView.Video v = YoutubeWebView.takeOverVideo(a.getMediaSessionCallback(), webView);
			if ((v == null) && (state != null)) v = new YoutubeWebView.Video(url, pos, !pause);
			if ((v == null) && (state == null)) {
				// Fresh start, e.g. the process was killed after Android Auto disconnected
				v = addon.getLastVideo(a.isCarActivity());
				if (v != null) {
					Log.i("Resuming the last video");
					// A car screen opening shouldn't start playing by itself: it's ready to resume
					if (a.isCarActivity()) v = new YoutubeWebView.Video(v.url(), v.position(), false, v.left());
				}
			}
			YoutubeWebView.Video video = v;
			webView.loadUrl(DEFAULT_URL);
			if ((video != null) && !DEFAULT_URL.equals(video.url())) a.post(() -> {
				if (getWebView() != webView) return;
				if (!YoutubeUrls.isVideoUrl(video.url()) || !webView.follows(video)) webView.reopen(video);
			});
		});
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		String url = getUrl();
		WebBrowserAddon addon = getAddon();
		if (addon == null) return;
		if (url != null && addon.allowsUrl(url)) state.putString("url", url);
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if (a == null) return;

		SharedPreferenceStore ps = addon.getPreferenceStore();
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();

		if (eng instanceof YoutubeMediaEngine yt && yt.getWebView() == getWebView()) {
			state.putBoolean("pause", !cb.isPlaying());
			eng.getPosition().onSuccess(pos -> ps.applyLongPref(RESUME_POS, pos));
		} else {
			ps.removePref(RESUME_POS);
		}
	}

	@Override
	public void onDestroyView() {
		unregisterListeners(MainActivityDelegate.get(requireContext()));
		super.onDestroyView();
	}

	@Override
	protected void registerListeners(MainActivityDelegate a) {
		super.registerListeners(a);
		a.getMediaServiceBinder().addBroadcastListener(this);
	}

	protected void unregisterListeners(MainActivityDelegate a) {
		super.unregisterListeners(a);
		a.getMediaServiceBinder().removeBroadcastListener(this);
	}

	@Override
	public void onPause() {
		if ((getAddon() instanceof YoutubeAddon addon) && addon.pauseOnLeave()) {
			MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
				FermataServiceUiBinder b = a.getMediaServiceBinder();
				if (ownsPlayback(b.getMediaSessionCallback()) && b.isPlaying()) {
					b.getMediaSessionCallback().pause(PlaybackEvent.YOUTUBE_LEAVE_PAUSE);
					playOnResume = true;
				} else {
					playOnResume = false;
				}
			});
		}
		super.onPause();
	}

	@Override
	public void onResume() {
		super.onResume();
		if (!skipResumeSync) syncPlayback();
		skipResumeSync = false;
		if (!playOnResume) return;
		playOnResume = false;
		MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
			FermataServiceUiBinder b = a.getMediaServiceBinder();
			if (ownsPlayback(b.getMediaSessionCallback())) {
				b.getMediaSessionCallback().onPlay();
			}
		});
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		// A shortcut takes precedence over transferring a video from another display.
		boolean openingPage = pendingNavigation != null;
		super.onHiddenChanged(hidden);
		if (!hidden && !openingPage) syncPlayback();
	}

	private boolean ownsPlayback(MediaSessionCallback cb) {
		YoutubeWebView web = getWebView();
		return web != null && web.ownsPlayback(cb);
	}

	private void syncPlayback() {
		YoutubeWebView web = getWebView();
		if (web == null || isHidden() || !isResumed() || web.getWebChromeClient() == null) return;
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		MediaSessionCallback cb = a.getMediaSessionCallback();
		YoutubeWebView.Video video = YoutubeWebView.takeOverVideo(cb, web);
		if (video == null || (!a.isCarActivity() && web.follows(video))) return;
		web.reopen(video);
	}

	public void loadUrl(String url) {
		FermataWebView v = getWebView();
		if (v != null) v.loadUrl(url);
	}

	@Override
	public void onPlayableChanged(MediaLib.PlayableItem oldItem, MediaLib.PlayableItem newItem) {
		if (isHidden()) return;

		if (YoutubeMediaEngine.isYoutubeItem(newItem)) {
			FermataWebView v = getWebView();
			MainActivityDelegate a = MainActivityDelegate.get(getContext());
			if (v == null) return;
			if (!ownsPlayback(a.getMediaSessionCallback())) {
				// Let the session finish broadcasting the change before transferring playback.
				a.post(this::syncPlayback);
				return;
			}

			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome == null) return;

			// Only while on screen: off screen, full screen would hide the page and pause the video
			if (isResumed() && !DEFAULT_URLS.contains(getUrl())) chrome.enterFullScreen();
		} else if (YoutubeMediaEngine.isYoutubeItem(oldItem)) {
			FermataWebView v = getWebView();
			if (v == null) return;
			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome != null) chrome.exitFullScreen();
		}
	}

	@Override
	public ToolBarView.Mediator getToolBarMediator() {
		return ToolBarView.Mediator.Invisible.instance;
	}

	@Override
	public boolean canScrollUp() {
		FermataWebView v = getWebView();
		if (v == null) return false;
		FermataChromeClient chrome = v.getWebChromeClient();
		return (chrome != null) && (chrome.isFullScreen() || (v.getScrollY() > 0));
	}

	@Nullable
	protected WebBrowserAddon getAddon() {
		return AddonManager.get().getAddon(YoutubeAddon.class);
	}

	@Nullable
	protected YoutubeWebView getWebView() {
		View v = getView();
		return (v != null) ? v.findViewById(R.id.ytWebView) : null;
	}

	protected boolean isDesktopVersionSupported() {
		return false;
	}

	@Override
	protected String getSearchUrl() {
		return "https://www.youtube.com/results?search_query=";
	}
}
