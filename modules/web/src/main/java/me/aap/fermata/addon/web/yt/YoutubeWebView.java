package me.aap.fermata.addon.web.yt;

import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_ERR;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_EVENT;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_FULL_SCREEN;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_ENDED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_FOUND;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PAUSED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PLAYING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PROGRESS;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_QUALITIES;

import android.content.Context;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.AttributeSet;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONTokener;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataJsInterface;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.PlaybackEvent;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeWebView extends FermataWebView {
	static final String VIDEO_JS = "(window.__fermataActiveVideo?.isConnected ? " +
			"window.__fermataActiveVideo : document.querySelector('video'))";
	private static final String CLEAR_HIGHEST_VIDEO_QUALITY_JS =
			"function clearFermataQ() {\n" +
					"  if (!window.__fermataQ) return;\n" +
					"  if (window.__fermataQ.timeout) clearTimeout(window.__fermataQ.timeout);\n" +
					"  if (window.__fermataQ.player && window.__fermataQ.handler) {\n" +
					"    try { window.__fermataQ.player.removeEventListener('onStateChange', window.__fermataQ.handler); } catch(e) {}\n" +
					"  }\n" +
					"  window.__fermataQ = null;\n" +
					"}\n";
	private YoutubeJsInterface js;
	YoutubeUrls.Progress progress;

	@Override
	protected FermataWebView replacement(ViewGroup surface) {
		var next = new YoutubeWebView(getContext());
		next.init(getAddon(), new YoutubeWebClient(), new YoutubeChromeClient(next, surface));
		return next;
	}

	@Override
	protected String recoveryHome() {
		return YoutubeUrls.HOME;
	}

	@Override
	protected Consumer<FermataWebView> restoreSession(String url, boolean position) {
		if (!position || !YoutubeUrls.isVideoUrl(url)) return super.restoreSession(url, position);
		long pos = progress != null && YoutubeUrls.videoId(url).equals(YoutubeUrls.videoId(progress.url()))
				? progress.sec() * 1000L : 0;
		var cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();
		var video = new Video(url, pos, ownsPlayback(cb) && cb.isPlaying());
		return next -> ((YoutubeWebView) next).reopen(video);
	}

	@Override
	protected void releasePage() {
		super.releasePage();
		js.pageRemoved();
	}
	// Reported by the page: the bare video, which has no YouTube controls, is what's in full screen
	boolean videoFullScreen;
	// Going back from a page without history loads the home: clear the page left from its history
	private boolean homeAsFirstPage;
	// The video this page is reopening, set as it was once it starts playing
	@Nullable
	private Video reopening;
	// The phone may still be on the last mirrored clip when the car has already advanced.
	@Nullable
	private String mirroredId;

	// left: when it stopped playing, as SystemClock.elapsedRealtime(), or now if it's playing
	record Video(String url, long position, boolean playing, long left) {
		Video(String url, long position, boolean playing) {
			this(url, position, playing, SystemClock.elapsedRealtime());
		}
	}

	public YoutubeWebView(Context context) {
		super(context);
	}

	public YoutubeWebView(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public YoutubeWebView(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
	}

	@Override
	protected FermataJsInterface createJsInterface() {
		MainActivityDelegate a = MainActivityDelegate.get(getContext());
		return js = new YoutubeJsInterface(this, new YoutubeMediaEngine(this, a));
	}

	@Override
	public YoutubeAddon getAddon() {
		return (YoutubeAddon) super.getAddon();
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		super.onPreferenceChanged(store, prefs);

		if (getAddon().autoHighestQualityChanged(prefs)) {
			if (getAddon().autoHighestQuality()) setHighestVideoQuality();
			else clearHighestVideoQuality();
		}

		if (isCar() && YoutubeSwipes.changed(prefs)) {
			evaluateJavascript(YoutubeSwipes.configuration(getAddon().getPreferenceStore()), null);
		}
		if (YoutubeSponsorBlock.isPreferenceChanged(prefs)) injectSponsorBlock();
	}

	@Override
	protected String swipeAction(String direction) {
		return isCar() ? YoutubeSwipes.action(getAddon().getPreferenceStore(), direction) :
				super.swipeAction(direction);
	}

	// A page opened directly, e.g. a resumed video, has no history to go back to: going back still
	// leads to YouTube's home, as from any page reached from it
	@Override
	public boolean canGoBack() {
		if (super.canGoBack()) return true;
		String url = getUrl();
		return (url != null) && !YoutubeUrls.isHomeUrl(url);
	}

	@Override
	public void goBack() {
		MediaSessionCallback cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();
		if (ownsPlayback(cb)) cb.onStop();

		if (super.canGoBack()) {
			super.goBack();
		} else {
			// The home becomes the first page once loaded, as if the page had been reached from it
			homeAsFirstPage = true;
			loadUrl(YoutubeUrls.HOME);
		}
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		// The page is gone with its activity (e.g. Fermata Auto exited from Android Auto), and nothing
		// can continue its playback. Switching to another section only detaches it until it's shown again.
		if ((e == ACTIVITY_DESTROY) && (js != null)) js.pageRemoved();
		super.onActivityEvent(a, e);
	}

	// The car plays the active selection. The phone follows it without starting a second audio stream.
	// Only recovery from an older car page depends on the saved-history preference.
	@Nullable
	static Video takeOverVideo(MediaSessionCallback cb, YoutubeWebView page) {
		if (!(cb.getEngine() instanceof YoutubeMediaEngine eng)) return null;
		YoutubeWebView source = eng.getWebView();
		if (source == page) return null;
		Video v = source.getVideo(cb);
		if (v == null) return null;
		if (!page.isCar()) {
			return source.isCar() ? new Video(v.url(), v.position(), false, v.left()) : null;
		}
		if (!source.isCar()) {
			PlaybackEvent.PHONE_TO_CAR.record();
			source.mirroredId = YoutubeUrls.videoId(v.url());
		}
		cb.onStop();
		return !source.isCar() || page.getAddon().isRecentInCar(v.left()) ? v : null;
	}

	void recordPlayback(@Nullable YoutubeWebView previous) {
		if (previous != null && isCar() != previous.isCar()) {
			(isCar() ? PlaybackEvent.PHONE_TO_CAR : PlaybackEvent.CAR_TO_PHONE).record();
		}
		(isCar() ? PlaybackEvent.YOUTUBE_CAR_PLAYING : PlaybackEvent.YOUTUBE_PHONE_PLAYING).record();
	}

	public boolean ownsPlayback(MediaSessionCallback cb) {
		return cb.getEngine() instanceof YoutubeMediaEngine eng && eng.getWebView() == this;
	}

	boolean mirrors(YoutubeWebView source) {
		if (isCar() || !source.isCar()) return false;
		String url = getUrl();
		if (!YoutubeUrls.isVideoUrl(url)) return false;
		String id = YoutubeUrls.videoId(url);
		return !id.isEmpty() && (id.equals(mirroredId) || id.equals(YoutubeUrls.videoId(source.getUrl())));
	}

	boolean follows(Video video) {
		String id = YoutubeUrls.videoId(video.url());
		return id.equals(YoutubeUrls.videoId(getUrl())) ||
				(reopening != null && id.equals(YoutubeUrls.videoId(reopening.url())));
	}

	// The video playing or paused on this page
	@Nullable
	private Video getVideo(MediaSessionCallback cb) {
		if (!ownsPlayback(cb)) return null;
		String url = getUrl();
		if (!YoutubeUrls.isVideoUrl(url)) return null;
		PlaybackStateCompat st = cb.getPlaybackState();
		int state = st.getState();
		boolean playing = (state == PlaybackStateCompat.STATE_PLAYING);
		if (!playing && (state != PlaybackStateCompat.STATE_PAUSED)) return null;
		long now = SystemClock.elapsedRealtime();
		long pos = st.getPosition();
		if (!playing) return new Video(url, pos, false, st.getLastPositionUpdateTime());
		pos += (long) ((now - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
		return new Video(url, pos, true, now);
	}

	/**
	 * Open a video at its position, playing or paused. It's set as it was when it starts playing rather
	 * than after a delay, as the page may take a while to load, e.g. in a car that's just been started.
	 */
	void reopen(Video v) {
		String url = v.url();
		if (!getAddon().allowsUrl(url)) {
			loadUrl(YoutubeUrls.HOME);
			return;
		}
		if (YoutubeUrls.isVideoUrl(url)) {
			reopening = v;
			url = YoutubeUrls.withStartTime(url, v.position());
		}
		loadUrl(url);
	}

	// Called when this page's video starts playing
	boolean isReopeningPaused() {
		return (reopening != null) && !reopening.playing();
	}

	void videoPlaying() {
		Video v = reopening;
		if (v == null) return;
		reopening = null;
		if (!isCar() && !v.playing()) mirroredId = YoutubeUrls.videoId(v.url());
		// Pausing from the page, its pause event then updates the session as any other pause does.
		// Through YouTube's player when it's there, not only its video: the player's own controls (e.g.
		// its play button in full screen) would otherwise still take the video for playing.
		// YouTube may also start a video that the page opens by itself muted, in its muted autoplay mode:
		// unmute it through the player too, or it would play muted, without taking the audio focus, as
		// soon as it's resumed, and the player's first tap would only unmute it.
		runScript("javascript:var v = " + VIDEO_JS + ";\n" +
				"var p = document.querySelector('#movie_player') ||\n" +
				"  document.querySelector('.html5-video-player');\n" +
				(v.playing() ? "" : "try { if ((p != null) && p.pauseVideo) p.pauseVideo(); } catch (e) {}\n" +
						"if ((v != null) && !v.paused) v.pause();\n") +
				"try { if ((p != null) && p.unMute) p.unMute(); } catch (e) {}\n" +
				"if (v != null) v.muted = false;");
	}

	@Override
	protected void urlChanged(String url) {
		if (mirroredId != null && !mirroredId.equals(YoutubeUrls.videoId(url))) mirroredId = null;
		if (YoutubeUrls.isVideoUrl(url)) {
			PlaybackEvent.YOUTUBE_VIDEO_NAVIGATION.record();
			// Another video opened before the reopened one started
			if ((reopening != null) &&
					!YoutubeUrls.videoId(url).equals(YoutubeUrls.videoId(reopening.url()))) reopening = null;
			return;
		}
		// Leaving the video within the page (e.g. YouTube's own back button) leaves it like goBack(),
		// even though YouTube keeps playing it as a muted preview
		MainActivityDelegate activity = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if (activity == null) return;
		MediaSessionCallback cb = activity.getMediaSessionCallback();
		if (ownsPlayback(cb)) cb.onStop();
	}

	@Override
	protected void pageLoaded(String uri) {
		if (homeAsFirstPage && YoutubeUrls.isHomeUrl(uri)) {
			homeAsFirstPage = false;
			clearHistory();
		}
		attachListeners();
		injectSponsorBlock();
		addFocusHighlight();
		flushCookies();
	}

	protected void submitForm() {
		if (!me.aap.fermata.BuildConfig.AUTO) return;
		runScript("javascript:\n" +
				"var e = new KeyboardEvent('keydown',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);\n" +
				"e = new KeyboardEvent('keyup',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);");
	}

	private void attachListeners() {
		String debug = BuildConfig.D ? JS_EVENT + "(" + JS_VIDEO_FOUND + ", null);\n" : "";
		String scale = getAddon().getScale().objectFit();
		// YouTube can keep inline pixel dimensions after the player enters fullscreen on projection.
		// Scope the override to fullscreen so leaving it restores the site's layout and controls.
		String fullscreen = isCar() ? YoutubeSwipes.configuration(getAddon().getPreferenceStore()) + String.format(Locale.ROOT, """
				if (!document.getElementById('fermata-car-fullscreen')) {
				  const style = document.createElement('style');
				  style.id = 'fermata-car-fullscreen';
				  style.textContent = `
				    :fullscreen :is(#movie_player, .html5-video-player, .html5-video-container, video) {
				      width: 100vw !important;
				      height: 100vh !important;
				      max-width: none !important;
				      max-height: none !important;
				      inset: 0 !important;
				    }
				    :fullscreen video {
				      position: absolute !important;
				      transform: none !important;
				    }`;
				  document.head.appendChild(style);

				  // Only the player uses the DOM Fullscreen API. Page fullscreen stays scrollable.
				  const options = {capture: true, passive: true};
				  let start;
				  const reset = () => { start = null; };
				  window.addEventListener('touchstart', event => {
				    reset();
				    const player = document.fullscreenElement;
				    if (!player || event.touches.length !== 1 || !player.contains(event.target)) return;
				    if (!player.matches('video') && !player.querySelector('video')) return;
				    if (event.target.closest('button, a, input, select, [role="button"], [role="slider"], ' +
				        '[role="dialog"], .ytp-progress-bar-container, .ytm-progress-bar-container')) return;
				    const touch = event.touches[0];
				    const dp = %s / (window.devicePixelRatio * (window.visualViewport?.scale || 1));
				    // Native video controls are inside WebView's closed shadow tree.
				    if (player.matches('video[controls]') &&
				        touch.clientY >= player.getBoundingClientRect().bottom - 56 * dp) return;
				    start = {x: touch.clientX, y: touch.clientY, dp, player};
				  }, options);
				  const direction = (dx, dy) => {
				    if (Math.abs(dy) > 1.5 * Math.abs(dx)) return dy > 0 ? 'down' : 'up';
				    if (Math.abs(dx) > 1.5 * Math.abs(dy)) return dx > 0 ? 'right' : 'left';
				  };
				  window.addEventListener('touchmove', event => {
				    if (!start) return;
				    const touch = event.touches[0];
				    const dx = touch.clientX - start.x, dy = touch.clientY - start.y;
				    const dir = direction(dx, dy);
				    if (Math.max(Math.abs(dx), Math.abs(dy)) < 12 * start.dp) return;
				    if (start.dir && dir && dir !== start.dir) reset();
				    else if (dir) start.dir = dir;
				  }, options);
				  window.addEventListener('touchend', event => {
				    const origin = start;
				    reset();
				    if (!origin || event.touches.length || document.fullscreenElement !== origin.player) return;
				    const touch = event.changedTouches[0];
				    const dx = touch.clientX - origin.x, dy = touch.clientY - origin.y;
				    if (Math.max(Math.abs(dx), Math.abs(dy)) < 60 * origin.dp) return;
				    const dir = direction(dx, dy);
				    if (!dir || (origin.dir && dir !== origin.dir)) return;
				    const player = origin.player;
				    const video = player.matches('video') ? player : player.querySelector('video');
				    if (!video) return;
				    const action = window.__fermataSwipes[dir];
				    switch (action) {
				      case 'exit':
				        document.exitFullscreen().catch(() => {});
				        break;
				      case 'settings': {
				        const icon = player.querySelector('.player-settings-icon, .ytp-settings-button, ' +
				            'button[aria-label="Settings"], button[aria-label="Cài đặt"]');
				        (icon?.closest('button, [role="button"]') || icon)?.click();
				        break;
				      }
				      case 'rewind':
				      case 'forward': {
				        const ranges = video.seekable;
				        const min = ranges.length ? ranges.start(0) : 0;
				        const max = ranges.length ? ranges.end(ranges.length - 1) : video.duration;
				        if (!Number.isFinite(max)) break;
				        const target = Math.max(min, Math.min(max,
				            video.currentTime + (action === 'forward' ? 10 : -10)));
				        const api = video.closest('#movie_player, .html5-video-player');
				        if (typeof api?.seekTo === 'function') api.seekTo(target, true);
				        else video.currentTime = target;
				        break;
				      }
				      case 'faster':
				      case 'slower':
				        video.playbackRate = Math.max(0.25, Math.min(2,
				            video.playbackRate + (action === 'faster' ? 0.25 : -0.25)));
				        break;
				      case 'toggle':
				        if (video.paused) video.play().catch(() => {});
				        else video.pause();
				        break;
				    }
				  }, options);
				  window.addEventListener('touchcancel', reset, options);
				  document.addEventListener('fullscreenchange', reset);
				}
				""", getResources().getDisplayMetrics().density) : "";
		// A javascript: URL can strip newlines, extending a line comment over the rest of the script.
		evaluateJavascript(fullscreen +
				"document.documentElement.style.setProperty('--sumicar-fit', '" + scale + "');\n" +
				// Muted autoplay previews in the feeds reuse the player, they are not user playback.
				// The video pages are the same as in isVideoUrl(): keep the two in sync.
				"function isPreview(v) {\n" +
				"  return v.muted && !/^\\/(watch|shorts|live|embed)/.test(location.pathname);\n" +
				"}\n" +
				"function videoEvent(v, e) {\n" +
				"  if (isPreview(v)) {\n" +
				"    if (!v.fermataPlaying) return;\n" +
				"    e = " + JS_VIDEO_PAUSED + ";\n" +
				"  }\n" +
				// The old player can pause or end after Next has started a different video.
				"  const active = window.__fermataActiveVideo;\n" +
				"  if (e === " + JS_VIDEO_PLAYING + ") {\n" +
				"    if (!v.isConnected || v.paused || v.ended) return;\n" +
				"    if (v.muted && active?.isConnected && !active.paused && !active.ended && !active.muted) return;\n" +
				"    window.__fermataActiveVideo = v;\n" +
				"  } else if (v !== active) return;\n" +
				"  v.fermataPlaying = (e === " + JS_VIDEO_PLAYING + ");\n" +
				"  " + JS_EVENT + "(e, (e === " + JS_VIDEO_ENDED + ") ? fermataVideoUrl() : v.currentSrc);\n" +
				"}\n" +
				"function attachVideoListeners(v) {\n" +
				"  if (v.getAttribute('FermataAttached') === 'true') return;\n" +
				"  v.setAttribute('FermataAttached', 'true');\n" +
				"  v.style.setProperty('object-fit', 'var(--sumicar-fit, contain)', 'important');\n" + debug +
				"  if ((v.currentTime > 0) && !v.paused && !v.ended) videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  v.addEventListener('playing', function(e) {\n" +
				"    v.fermataStopped = false;\n" +
				"    videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  });\n" +
				// Stopping resets the position: not one to resume from. A muted video on a video page is still
				// playback (only a muted one elsewhere is a feed preview), so its progress is saved too.
				"  v.addEventListener('pause', function(e) {\n" +
				"    if (v !== window.__fermataActiveVideo || !v.paused) return;\n" +
				"    if (!isPreview(v) && !v.fermataStopped) " + JS_EVENT + "(" + JS_VIDEO_PROGRESS +
				", Math.floor(v.currentTime) + '|' + fermataVideoUrl());\n" +
				"    videoEvent(v, " + JS_VIDEO_PAUSED + ");\n" +
				"  });\n" +
				"  v.addEventListener('timeupdate', function(e) {\n" +
				"    if (v !== window.__fermataActiveVideo || isPreview(v) || v.fermataStopped) return;\n" +
				"    var t = Math.floor(v.currentTime);\n" +
				"    if ((t % 5 != 0) || (t === v.fermataProgress)) return;\n" +
				"    v.fermataProgress = t;\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_PROGRESS + ", t + '|' + fermataVideoUrl());\n" +
				"  });\n" +
				"  v.addEventListener('ended', function(e) { if (v.ended) videoEvent(v, " + JS_VIDEO_ENDED + "); });\n" +
				// A muted preview unmuted in place becomes the user's playback
				"  v.addEventListener('volumechange', function(e) {\n" +
				"    if (!v.paused && !v.fermataPlaying && !isPreview(v)) videoEvent(v, " + JS_VIDEO_PLAYING + ");\n" +
				"  });\n" +
				"}\n" +
				// Search results and the home feed play videos inline, so the page URL is not
				// always the video URL. The player element knows the video id.
				"function fermataVideoUrl() {\n" +
				"  var h = location.href;\n" +
				"  if ((h.indexOf('/watch?') >= 0) || (h.indexOf('/shorts/') >= 0)) return h;\n" +
				"  var p = document.getElementById('movie_player') ||" +
				" document.querySelector('.html5-video-player');\n" +
				"  try {\n" +
				"    var d = p && p.getVideoData && p.getVideoData();\n" +
				"    if (d && d.video_id) return location.origin + '/watch?v=' + d.video_id;\n" +
				"  } catch (e) {}\n" +
				"  try {\n" +
				"    var u = p && p.getVideoUrl && p.getVideoUrl();\n" +
				"    if (u) return u;\n" +
				"  } catch (e) {}\n" +
				"  return '';\n" +
				"}\n" +
				"function findVideo() {\n" +
				"  var video = document.querySelectorAll('video');" +
				"  video.forEach(attachVideoListeners);\n" +
				"   window.__fermataVideoTimer = setTimeout(findVideo, 1000);\n" +
				"}\n" +
				"if (!window.__fermataFullScreen) {\n" +
				"  window.__fermataFullScreen = true;\n" +
				"  document.addEventListener('fullscreenchange', function() {\n" +
				"    var e = document.fullscreenElement;\n" +
				"    " + JS_EVENT + "(" + JS_FULL_SCREEN + ", e ? e.tagName : null);\n" +
				"  });\n" +
				"}\n" +
				// WebView may finish the same document more than once.
				"clearTimeout(window.__fermataVideoTimer);\n" +
				"findVideo();", null);
	}

	private void injectSponsorBlock() {
		String script = YoutubeSponsorBlock.getScript(getContext(), getAddon().getPreferenceStore());
		if (!script.isEmpty()) evaluateJavascript(script, result -> configureSponsorBlock());
		else configureSponsorBlock();
	}

	private void configureSponsorBlock() {
		evaluateJavascript("if (window.FermataSponsorBlock) window.FermataSponsorBlock.configure(" +
				YoutubeSponsorBlock.getConfigJson(getAddon().getPreferenceStore()) + ");", null);
	}

	@Override
	protected void cancelFullScreenRequest() {
		evaluateJavascript("clearTimeout(window.__fermataFullscreenTimer)", null);
	}

	@Override
	protected boolean requestFullScreen() {
		// With YouTube's controls, its own button lets YouTube switch to its full screen layout. Without the
		// button (e.g. Shorts) the player goes full screen, and without the player the bare video, as without
		// the option. A refused request falls back to the next one. Only the click can't tell, so whether
		// full screen started is checked after a while.
		// Ignore hidden previews inserted before the current player after a fullscreen exit.
		runScript("javascript:(function() {\n" +
				"  clearTimeout(window.__fermataFullscreenTimer);\n" +
				"  if (window.SumicarShort?.active || document.fullscreenElement) return;\n" +
				"  function visible(v) {\n" +
				"    var r = v.getBoundingClientRect();\n" +
				"    return r.width > 0 && r.height > 0 && getComputedStyle(v).visibility === 'visible';\n" +
				"  }\n" +
				"  var videos = Array.from(document.querySelectorAll('video')).filter(visible);\n" +
				"  var v = videos.find(v => !v.paused && !v.ended && !v.muted) ||\n" +
				"          videos.find(v => v.closest('#player-container-id')) ||\n" +
				"          videos.find(v => !v.paused && !v.ended) || videos[0];\n" +
				"  if (!v) return;\n" +
				"  var p = " + getAddon().youtubePlayerControls() + " && v.closest('#player-container-id');\n" +
				"  var b = p && p.querySelector('button.fullscreen-icon');\n" +
				"  function fs(e) {\n" +
				"    if ('requestFullscreen' in e) return e.requestFullscreen();\n" +
				"    if ('webkitRequestFullscreen' in e) return Promise.resolve(e.webkitRequestFullscreen());\n" +
				"    return Promise.reject('Method requestFullscreen not found in ' + e);\n" +
				"  }\n" +
				"  function video() {\n" +
				"    v.controls = true;\n" +
				"    fs(v).catch(function(err) { " + JS_EVENT + "(" + JS_ERR + ", '' + err); });\n" +
				"  }\n" +
				"  function player() { fs(p).catch(video); }\n" +
				"  if (!p) video();\n" +
				"  else if (!b) player();\n" +
				"  else {\n" +
				"    var timer = window.__fermataFullscreenTimer = setTimeout(function() {\n" +
				"      if (!document.fullscreenElement && p.contains(v) && visible(v)) player();\n" +
				"    }, 1500);\n" +
				"    document.addEventListener('fullscreenchange', () => clearTimeout(timer), {once:true});\n" +
				"    b.click();\n" +
				"  }\n" +
				"})();");
		return true;
	}

	void play() {
		runScript("javascript:var v = " + VIDEO_JS + "; if (v != null) v.play();");
	}

	void skipVideoAd() {
		runScript("javascript:if (document.querySelectorAll('.ad-showing').length > 0) {" +
				"var video = " + VIDEO_JS + "; if (video != null) video.currentTime = video.duration; }");
	}

	void pause() {
		runScript("javascript:var v = " + VIDEO_JS + "; if (v != null) v.pause();");
	}

	void stop() {
		// Not a position to save for "Resume last video": the listeners skip the progress of this reset
		runScript("javascript:var v = " + VIDEO_JS + ";\n" +
				"if (v != null) { v.fermataStopped = true; v.currentTime = 0; v.pause(); }");
	}

	void prev() {
		prevNext(false);
	}

	void next() {
		prevNext(true);
	}

	private void prevNext(boolean next) {
		evaluateJavascript(String.format(Locale.ROOT, """
				(function() {
				  const p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  const fn = '%s';
				  if (!p || (typeof p[fn] !== 'function')) return false;
				  p[fn]();
				  return true;
				})();
				""", next ? "nextVideo" : "previousVideo"), r -> {
			if ("true".equals(r)) return;
			// Player API not available, fall back to the page's prev/next buttons
			FermataChromeClient chrome = getWebChromeClient();
			if (chrome == null) return;
			chrome.exitFullScreen().thenRun(() -> evaluateJavascript(String.format(Locale.ROOT, """
					setTimeout(() => {
					  const buttons = document.querySelectorAll('button.player-middle-controls-prev-next-button');
					  if (buttons.length > %1$d) buttons[%1$d].click();
					}, 600);
					""", next ? 1 : 0), null));
		});
	}

	FutureSupplier<Long> getDuration() {
		return getMilliseconds("duration");
	}

	FutureSupplier<Long> getPosition() {
		return getMilliseconds("currentTime");
	}

	FutureSupplier<String> getVideoQualities() {
		Promise<String> p = js.getResultPromise();
		runScript("javascript:\n" +
				"function retryGetVideoQualities(attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(getVideoQualities, 100, attempt + 1, openMenu);\n" +
				"  else " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", null);\n" +
				"  return null;\n" +
				"}\n" +
				"function getVideoQualities(attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retryGetVideoQualities(attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var result = '';\n" +
				"  for (let i = 0; i < options.length; i++) {\n" +
				"    if (i != 0) result += ';';\n" +
				"    if (i == select.selectedIndex) result += '*';\n" +
				"    result += options[i].innerText;\n" +
				"  }\n" +
				"  " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", result);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return result;\n" +
				"}\n" +
				"getVideoQualities(0, true);");
		return p;
	}

	void setVideoQuality(int idx) {
		runScript("javascript:\n" +
				"function retrySetVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(setVideoQuality, 100, idx, attempt + 1, openMenu);\n" +
				"  return false;\n" +
				"}\n" +
				"function setVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retrySetVideoQuality(idx, attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var evt = document.createEvent(\"HTMLEvents\");\n" +
				"  evt.initEvent(\"change\", true, true);\n" +
				"  select.selectedIndex = idx;\n" +
				"  options[idx].selected = true;\n" +
				"  select.dispatchEvent(evt);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return true;\n" +
				"}\n" +
				"setVideoQuality(" + idx + ", 0, true);");
	}

	void setHighestVideoQuality() {
		runScript("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS +
				"  clearFermataQ();\n" +
				"  var state = window.__fermataQ = { player: null, handler: null, timeout: null, attempts: 0 };\n" +
				"  function getPlayer() {\n" +
				"    return document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  }\n" +
				"  function applyHighest(p) {\n" +
				"    if (!p || typeof p.getAvailableQualityLevels !== 'function') return false;\n" +
				"    var levels = p.getAvailableQualityLevels();\n" +
				"    if (!levels || levels.length === 0) return false;\n" +
				"    var best = null;\n" +
				"    for (var i = 0; i < levels.length; i++) {\n" +
				"      if (levels[i] !== 'auto') { best = levels[i]; break; }\n" +
				"    }\n" +
				"    if (!best) return false;\n" +
				"    if (p.getPlaybackQuality && p.getPlaybackQuality() === best) return true;\n" +
				"    if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(best, best);\n" +
				"    else if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(best);\n" +
				"    else return false;\n" +
				"    return true;\n" +
				"  }\n" +
				"  function install() {\n" +
				"    var p = getPlayer();\n" +
				"    if (!p || typeof p.addEventListener !== 'function') {\n" +
				"      if (++state.attempts < 50) state.timeout = setTimeout(install, 200);\n" +
				"      return;\n" +
				"    }\n" +
				"    state.player = p;\n" +
				"    state.handler = function(s) {\n" +
				"      if ((s === 1) || (s === 3)) applyHighest(getPlayer() || p);\n" +
				"    };\n" +
				"    p.addEventListener('onStateChange', state.handler);\n" +
				"    applyHighest(p);\n" +
				"  }\n" +
				"  install();\n" +
				"})();");
	}

	void clearHighestVideoQuality() {
		runScript("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS +
				"  clearFermataQ();\n" +
				"})();");
	}

	private FutureSupplier<Long> getMilliseconds(String value) {
		Promise<Long> p = new Promise<>();
		evaluateJavascript(
				"(function(){var v = " + VIDEO_JS + "; return (v != null) ? v." + value +
						" : 0})();",
				v -> {
					try {
						p.complete((long) (Double.parseDouble(v) * 1000));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(0L);
					}
				});
		return p;
	}

	void setPosition(long position) {
		double pos = position / 1000d;
		// Seek through YouTube's player API when available: setting currentTime on the media
		// element directly may be ignored or reverted by the player.
		evaluateJavascript(String.format(Locale.ROOT, """
				(function() {
				  const s = %s;
				  const p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  if (p && (typeof p.seekTo === 'function')) { p.seekTo(s, true); return; }
				  const v = %s;
				  if (v != null) v.currentTime = s;
				})();
				""", Double.toString(pos), VIDEO_JS), null);
	}

	FutureSupplier<Float> getSpeed() {
		Promise<Float> p = new Promise<>();
		evaluateJavascript(
				"(function(){var v = " + VIDEO_JS + "; return (v != null) ? v" +
						".playbackRate" +
						" " +
						": 0})();",
				v -> {
					try {
						p.complete(Float.parseFloat(v));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(1f);
					}
				});
		return p;
	}

	void setSpeed(float speed) {
		runScript("javascript:var v = " + VIDEO_JS + "; if (v != null) v.playbackRate =" +
				" " +
				speed + ";");
	}

	FutureSupplier<String> getVideoTitle() {
		Promise<String> p = new Promise<>();
		// The page title is updated only some time after a video is opened, the player knows it already
		evaluateJavascript(String.format(Locale.ROOT, """
				(function() {
				  var v = %s;
				  var p = v && v.closest('#movie_player');
				  var d = p && p.getVideoData && p.getVideoData();
				  return (d && d.title) || document.title;
				})()""", VIDEO_JS), json -> {
			// evaluateJavascript() returns its result as JSON, so a string comes quoted and escaped
			try {
				Object v = new JSONTokener(json).nextValue();
				p.complete((v instanceof String) ? (String) v : null);
			} catch (JSONException ex) {
				p.complete(json);
			}
		});
		return p;
	}

	void setScale(YoutubeAddon.VideoScale scale) {
		getAddon().setScale(scale);
		String p = scale.objectFit();
		evaluateJavascript("document.documentElement.style.setProperty('--sumicar-fit', '" + p + "')", null);
	}
}
