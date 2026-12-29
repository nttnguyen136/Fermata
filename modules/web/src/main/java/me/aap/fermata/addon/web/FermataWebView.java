package me.aap.fermata.addon.web;

import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.content.res.Configuration.UI_MODE_NIGHT_YES;
import static android.os.Build.VERSION;
import static android.os.Build.VERSION_CODES;
import static androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING;
import static androidx.webkit.WebViewFeature.FORCE_DARK;
import static androidx.webkit.WebViewFeature.FORCE_DARK_STRATEGY;
import static java.util.Objects.requireNonNull;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.text.Editable;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewRenderProcess;
import androidx.webkit.WebViewRenderProcessClient;
import androidx.webkit.WebViewFeature;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.text.SharedTextBuilder;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.TextChangedListener;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class FermataWebView extends WebView
		implements TextChangedListener, TextView.OnEditorActionListener, PreferenceStore.Listener,
		MainActivityListener {
	private final boolean isCar;
	private WebBrowserAddon addon;
	private FermataWebClient webClient;
	private FermataChromeClient chrome;
	private boolean keyNavigation;
	private final Runnable checkInput = this::checkTextInput;
	private int inputRequest;
	private int reloadRequest;
	private String soundUrl;
	private org.json.JSONArray sound;
	WebRecovery recovery;
	String videoScript;
	ShortVideoSession shorts;
	boolean disposed;
	String recoveryUrl;

	public FermataWebView(Context context) {
		this(context, null);
	}

	public FermataWebView(Context context, AttributeSet attrs) {
		super(context, attrs);
		isCar = BuildConfig.AUTO && MainActivityDelegate.get(context).isCarActivityNotMirror();
	}

	public FermataWebView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		isCar = BuildConfig.AUTO && MainActivityDelegate.get(context).isCarActivityNotMirror();
	}

	@SuppressLint("SetJavaScriptEnabled")
	public void init(WebBrowserAddon addon, FermataWebClient webClient,
									 FermataChromeClient chromeClient) {
		this.addon = addon;
		recovery = new WebRecovery(this);
		if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)) {
			WebViewCompat.setWebViewRenderProcessClient(this, new WebViewRenderProcessClient() {
				private boolean stalled;

				@Override
				public void onRenderProcessUnresponsive(WebView view, WebViewRenderProcess renderer) {
					if (BuildConfig.D && !stalled) VideoDiagnostics.event("renderer_stall");
					stalled = true;
					recovery.responsive(false);
				}

				@Override
				public void onRenderProcessResponsive(WebView view, WebViewRenderProcess renderer) {
					stalled = false;
					recovery.responsive(true);
				}
			});
		}
		this.webClient = webClient;
		setWebViewClient(webClient);
		setWebChromeClient(chromeClient);
		WebSettings s = getSettings();
		s.setSupportZoom(true);
		s.setBuiltInZoomControls(true);
		s.setDisplayZoomControls(false);
		s.setDatabaseEnabled(true);
		s.setDomStorageEnabled(true);
		s.setAllowFileAccess(true);
		s.setLoadWithOverviewMode(true);
		s.setJavaScriptEnabled(true);
		s.setMediaPlaybackRequiresUserGesture(false);
		updateNavigation();

		addJavascriptInterface(createJsInterface(), FermataJsInterface.NAME);
		if (chromeClient.fixedNavigation) installVideoControls();
		CookieManager.getInstance().setAcceptThirdPartyCookies(this, true);

		addon.getPreferenceStore().addBroadcastListener(this);
		getActivity().onSuccess(a -> a.addBroadcastListener(this));

		setDesktopMode(addon, false);
		setForceDark(addon, false);
	}

	private void updateNavigation() {
		webClient.navigation = addon.blocking() ? addon.navigation() : null;
		getSettings().setJavaScriptCanOpenWindowsAutomatically(webClient.navigation == null);
	}

	@Override
	public void loadUrl(@NonNull String url) {
		if (!disposed && addon != null && addon.allowsUrl(url)) super.loadUrl(url);
	}

	// Internal playback scripts must never be accepted as navigation input.
	protected void runScript(String script) {
		if (!disposed) super.loadUrl(script);
	}

	private void installVideoControls() {
		if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
		try {
			StringBuilder script = new StringBuilder();
			for (int resource : new int[]{R.raw.web_video, R.raw.short_video}) {
				try (var reader = new InputStreamReader(getResources().openRawResource(resource),
						StandardCharsets.UTF_8)) {
					char[] buffer = new char[4096];
					for (int n; (n = reader.read(buffer)) != -1;) script.append(buffer, 0, n);
					script.append('\n');
				}
			}
			shorts = new ShortVideoSession(this);
			videoScript = script.toString();
		} catch (IOException e) {
			Log.e(e, "Could not load fullscreen controls");
			return;
		}

		var origins = Collections.singleton("*");
		WebViewCompat.addWebMessageListener(this, "SumicarVideoEvents", origins,
				(view, message, origin, mainFrame, reply) -> {
					if (!mainFrame || disposed || message.getType() != WebMessageCompat.TYPE_STRING) return;
					try {
						String data = message.getData();
						if (data != null && data.startsWith("short:")) shorts.event(data.substring(6));
						else chrome.videoChanged(Long.parseLong(data));
					} catch (NumberFormatException ignored) {
						// Web pages may post arbitrary messages.
					}
				});
		if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
			WebViewCompat.addDocumentStartJavaScript(this, videoScript, origins);
		}
	}

	protected String swipeAction(String direction) {
		return switch (direction) {
			case "left" -> "rewind";
			case "right" -> "forward";
			case "up" -> "settings";
			default -> "exit";
		};
	}

	public final boolean isShortVideo() {
		return shorts != null && shorts.active;
	}

	protected FermataWebView replacement(ViewGroup surface) {
		var next = new FermataWebView(getContext());
		next.init(addon, new FermataWebClient(), new FermataChromeClient(next, surface));
		return next;
	}

	protected String recoveryHome() {
		String url = addon.getLastUrl();
		return android.webkit.URLUtil.isNetworkUrl(url) ? url : "about:blank";
	}

	protected Consumer<FermataWebView> restoreSession(String url, boolean position) {
		return next -> next.loadUrl(url);
	}

	protected void releasePage() {
		addon.getPreferenceStore().removeBroadcastListener(this);
		getActivity().onSuccess(a -> a.removeBroadcastListener(this));
	}

	@Override
	public void onVisibilityAggregated(boolean visible) {
		super.onVisibilityAggregated(visible);
		if (shorts == null || disposed) return;
		if (visible) post(shorts.refresh);
		else shorts.hide();
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		if (isCar() && visibility != VISIBLE) cancelInputCheck();
		if (!BuildConfig.AUTO) super.onWindowVisibilityChanged(visibility);
		else if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE);
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		WebBrowserAddon a = getAddon();
		if (a == null) return;

		if (prefs.contains(WebBrowserAddon.BLOCK_EXTERNAL) || prefs.contains(WebBrowserAddon.EXCEPTIONS)) {
			updateNavigation();
			if (webClient.navigation != null && getUrl() != null && !webClient.navigation.allows(getUrl())) {
				loadUrl(a.getHomeUrl());
			}
		}
		if (prefs.contains(a.getDesktopVersionPref())) {
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getUserAgentPref())) {
			UserAgent.ua = null;
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getUserAgentDesktopPref())) {
			UserAgent.uaDesktop = null;
			setDesktopMode(a, true);
		} else if (prefs.contains(a.getForceDarkPref())) {
			setForceDark(addon, true);
		}
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (handleActivityDestroyEvent(a, e)) {
			cancelInputCheck();
			recovery.dispose();
			getAddon().getPreferenceStore().removeBroadcastListener(this);
		}
	}

	@Override
	protected void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		FermataChromeClient c = getWebChromeClient();
		if ((c != null) && c.isFullScreen()) getActivity().onSuccess(a -> c.setFullScreen(a, true));
	}

	private void setDesktopMode(WebBrowserAddon a, boolean reload) {
		if (getClass() != FermataWebView.class) return;

		WebSettings s = getSettings();
		boolean v = a.getPreferenceStore().getBooleanPref(a.getDesktopVersionPref());
		String ua = v ? UserAgent.getUaDesktop(s, a) : UserAgent.getUa(s, a);
		s.setUseWideViewPort(v);

		try {
			Log.d("Setting User-Agent to " + ua);
			s.setUserAgentString(ua);
		} catch (Exception ex) {
			Log.e(ex, "Invalid User-Agent: ", ua);
			String msg = ex.getLocalizedMessage();
			if (msg == null) msg = "Invalid User-Agent: " + ua;
			UiUtils.showAlert(getContext(), msg);
		}

		if (reload) reload();
	}

	@SuppressWarnings("deprecation")
	private void setForceDark(WebBrowserAddon a, boolean reload) {
		if ((VERSION.SDK_INT >= VERSION_CODES.TIRAMISU) &&
				(WebViewFeature.isFeatureSupported(ALGORITHMIC_DARKENING))) {
			boolean dark = a.isForceDark() || (isDarkPhoneTheme() && a.isAutoDark());
			WebSettingsCompat.setAlgorithmicDarkeningAllowed(getSettings(), dark);
			if (reload) reload();
		} else if (WebViewFeature.isFeatureSupported(FORCE_DARK)) {
			int force;
			int strategy;
			if (a.isForceDark() || (isDarkPhoneTheme() && a.isAutoDark())) {
				force = WebSettingsCompat.FORCE_DARK_ON;
				strategy = WebSettingsCompat.DARK_STRATEGY_PREFER_WEB_THEME_OVER_USER_AGENT_DARKENING;
			} else {
				force = WebSettingsCompat.FORCE_DARK_OFF;
				strategy = WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY;
			}
			WebSettingsCompat.setForceDark(getSettings(), force);
			if (WebViewFeature.isFeatureSupported(FORCE_DARK_STRATEGY))
				WebSettingsCompat.setForceDarkStrategy(getSettings(), strategy);
			if (reload) reload();
		}
	}

	private boolean isDarkPhoneTheme() {
		int mode = getResources().getConfiguration().uiMode;
		return (mode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES;
	}

	protected FermataJsInterface createJsInterface() {
		return new FermataJsInterface(this);
	}

	protected boolean isCar() {
		return BuildConfig.AUTO && isCar;
	}

	public WebBrowserAddon getAddon() {
		return addon;
	}

	@NonNull
	@Override
	public FermataWebClient getWebViewClient() {
		return webClient;
	}

	public void setWebChromeClient(FermataChromeClient chrome) {
		this.chrome = chrome;
		super.setWebChromeClient(chrome);
	}

	@Nullable
	@Override
	public FermataChromeClient getWebChromeClient() {
		return chrome;
	}

	@Override
	public void reload() {
		String url = getUrl();
		if (url == null || videoScript == null) {
			super.reload();
			return;
		}
		int request = ++reloadRequest;
		// A stalled renderer must not prevent a refresh.
		Runnable fallback = () -> finishReload(request, url, null);
		postDelayed(fallback, 500);
		evaluateJavascript("window.__sumicarVideo?.playingSound()", result -> {
			removeCallbacks(fallback);
			finishReload(request, url, result);
		});
	}

	private void finishReload(int request, String url, String result) {
		if (disposed || request != reloadRequest || !url.equals(getUrl())) return;
		reloadRequest++;
		soundUrl = null;
		sound = null;
		if (result != null && !"null".equals(result)) {
			try {
				var state = new org.json.JSONArray(result);
				double volume = state.getDouble(0);
				if (state.length() == 5 && volume > 0 && volume <= 1) {
					soundUrl = url;
					sound = state;
				}
			} catch (org.json.JSONException ignored) {
				// The page may have replaced the bridge.
			}
		}
		super.reload();
	}

	void restoreSound(String url) {
		if (soundUrl == null) return;
		boolean samePage = soundUrl.equals(url) && soundUrl.equals(getUrl());
		soundUrl = null;
		if (samePage) evaluateJavascript("window.__sumicarVideo?.restoreSound(..." + sound + ")", null);
		sound = null;
	}

	protected void urlChanged(String url) {
	}

	protected void pageLoaded(String uri) {
		addFocusHighlight();
		getAddon().setLastUrl(uri);
		getActivity().onSuccess(a -> {
			ActivityFragment f = a.getActiveFragment();
			if (f == null) return;

			ToolBarView.Mediator m = f.getToolBarMediator();

			if ((m instanceof WebToolBarMediator wm) &&
					(f instanceof WebBrowserFragment browser) && (browser.getWebView() == this)) {
				ToolBarView tb = a.getToolBar();
				wm.setAddress(tb, uri);
				wm.setButtonsVisibility(tb, canGoBack(), canGoForward());
			}

			flushCookies();
		});
	}

	protected static void flushCookies() {
		// flush() waits for persistent storage, including pending cookie writes.
		App.get().getExecutor().execute(CookieManager.getInstance()::flush);
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if ((event.getAction() == KeyEvent.ACTION_DOWN) && isNavigationKey(event.getKeyCode())) {
			onKeyNavigation();
		}
		return super.dispatchKeyEvent(event);
	}

	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		// Some rotary controllers turn as scroll events rather than keys
		if ((event.getAction() == MotionEvent.ACTION_SCROLL) &&
				event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
			onKeyNavigation();
		}
		return super.dispatchGenericMotionEvent(event);
	}

	private static boolean isNavigationKey(int code) {
		return switch (code) {
			case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
					KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_TAB,
					KeyEvent.KEYCODE_NAVIGATE_NEXT, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> true;
			default -> false;
		};
	}

	// The highlight is for key navigation (D-pad, rotary controller): add it on the first such input.
	// It then stays for this view's lifetime, as the same controller keeps being used.
	private void onKeyNavigation() {
		if (keyNavigation) return;
		keyNavigation = true;
		addFocusHighlight();
	}

	protected void addFocusHighlight() {
		if (!keyNavigation) return;
		evaluateJavascript("""
				(function() {
				  if (document.getElementById('fermata-focus')) return;
				  var style = document.createElement('style');
				  style.id = 'fermata-focus';
				  style.textContent = ':focus-visible {outline: 2px solid blue !important; border-radius: 5px;}';
				  (document.head || document.documentElement).appendChild(style);
				})()""", null);
	}

	protected void cancelFullScreenRequest() {
	}

	protected boolean requestFullScreen() {
		return false;
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if (shorts != null && event.getActionMasked() == MotionEvent.ACTION_DOWN) shorts.touched();
		if (isCar()) {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL -> cancelInputCheck();
				case MotionEvent.ACTION_UP -> {
					if (!isKeyboardActive()) postDelayed(checkInput, 500);
				}
			}
		}
		return super.onTouchEvent(event);
	}

	void swipeTouch(MotionEvent event) {
		super.onTouchEvent(event);
	}

	@Override
	protected void onDetachedFromWindow() {
		cancelInputCheck();
		super.onDetachedFromWindow();
	}

	void cancelInputCheck() {
		inputRequest++;
		removeCallbacks(checkInput);
	}

	private void checkTextInput() {
		if (disposed || !isShown() || isKeyboardActive()) return;
		int request = inputRequest;
		evaluateJavascript("""
				(() => {
				  const e = document.activeElement;
				  if (e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement) return e.value;
				  return e?.isContentEditable ? e.innerText : null;
				})()""", result -> {
			// A new tap, navigation or detachment invalidates a delayed renderer response.
			if (request != inputRequest || disposed || !isShown() || isKeyboardActive() ||
					result == null || "null".equals(result)) return;
			try {
				if (new JSONTokener(result).nextValue() instanceof String text) showKeyboard(text);
			} catch (JSONException ignored) {
				// No editable field in the current document.
			}
		});
	}

	private void setTextInput(CharSequence text) {
		if (!BuildConfig.AUTO || disposed) return;
		evaluateJavascript("""
				(text => {
				  const e = document.activeElement;
				  if (e?.isContentEditable) e.innerText = text;
				  else if (e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement) e.value = text;
				  else return;
				  e.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true }));
				  e.dispatchEvent(new KeyboardEvent('keypress', { bubbles: true }));
				  e.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: 'insertText' }));
				  e.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true }));
				  e.dispatchEvent(new Event('change', { bubbles: true }));
				})(""" + JSONObject.quote(text.toString()) + ")", null);
	}

	protected void submitForm() {
		if (!BuildConfig.AUTO) return;
		runScript("""
				javascript:
				var ae = document.activeElement;
				if (ae.form != null) {
				  ae.form.submit();
				} else {
				  var e = new KeyboardEvent('keydown',
				  { code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });
				  ae.dispatchEvent(e);
				  e = new KeyboardEvent('keyup',
				  { code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });
				  ae.dispatchEvent(e);
				}""");
	}

	private void showKeyboard(String text) {
		getActivity().onSuccess(a -> {
			EditText et = a.getAppActivity().startInput(this);
			if (et == null) return;

			et.setText(text);
			et.setSelection(et.getText().length());

			et.setOnEditorActionListener(this);
		});
	}

	public void hideKeyboard() {
		if (!isCar()) return;
		cancelInputCheck();
		getActivity().onSuccess(a -> a.getAppActivity().stopInput());
	}

	private boolean isKeyboardActive() {
		var delegate = getActivity().peek();
		return delegate != null && delegate.getAppActivity().isInputActive();
	}

	@Override
	public void afterTextChanged(Editable s) {
		if (BuildConfig.AUTO) setTextInput(s);
	}

	@Override
	public boolean onEditorAction(TextView v, int actionId, @Nullable KeyEvent event) {
		if (!BuildConfig.AUTO) return false;

		switch (actionId) {
			case EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
					EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE -> {
				submitForm();
				hideKeyboard();
			}
		}

		return false;
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent ev) {
		FermataChromeClient chrome = getWebChromeClient();

		if ((chrome != null) && chrome.isFullScreen()) {
			chrome.onTouchEvent(this, ev);
		} else if (isCar() && isKeyboardActive()) {
			hideKeyboard();
			return true;
		}

		return super.onInterceptTouchEvent(ev);
	}

	private FutureSupplier<MainActivityDelegate> getActivity() {
		return MainActivityDelegate.getActivityDelegate(getContext());
	}

	static final class UserAgent {
		private static final Pattern pattern =
				Pattern.compile(".+ AppleWebKit/(\\S+) .+ Chrome/(\\S+) .+");
		static String ua;
		static String uaDesktop;

		static String getUa(WebSettings s, WebBrowserAddon a) {
			if (ua != null) return ua;

			String ua = s.getUserAgentString();
			Matcher m = pattern.matcher(ua);

			if (m.matches()) {
				String av;
				if (VERSION.SDK_INT >= VERSION_CODES.R) av = VERSION.RELEASE_OR_CODENAME;
				else av = VERSION.RELEASE;
				String wv = m.group(1);
				String cv = m.group(2);
				UserAgent.ua = a.getUserAgent().replace("{ANDROID_VERSION}", av)
						.replace("{WEBKIT_VERSION}", requireNonNull(wv))
						.replace("{CHROME_VERSION}", requireNonNull(cv));
				UserAgent.ua = normalize(UserAgent.ua);
				if (UserAgent.ua.isEmpty()) UserAgent.ua = ua;
			} else {
				Log.w("User-Agent does not match the pattern ", pattern, ": " + ua);
				UserAgent.ua = ua;
			}

			return UserAgent.ua;
		}

		static String getUaDesktop(WebSettings s, WebBrowserAddon a) {
			if (uaDesktop != null) return uaDesktop;

			String ua = s.getUserAgentString();
			Matcher m = pattern.matcher(ua);

			if (m.matches()) {
				String wv = m.group(1);
				String cv = m.group(2);
				uaDesktop = a.getUserAgentDesktop().replace("{WEBKIT_VERSION}", requireNonNull(wv))
						.replace("{CHROME_VERSION}", requireNonNull(cv));
			} else {
				Log.w("User-Agent does not match the pattern ", pattern, ": " + ua);
				int i1 = ua.indexOf('(') + 1;
				int i2 = ua.indexOf(')', i1);
				uaDesktop = ua.substring(0, i1) + "X11; Linux x86_64" +
						ua.substring(i2).replace(" Mobile ", " ").replaceFirst(" Version/\\d+\\.\\d+ ", " ");
			}

			return uaDesktop = normalize(uaDesktop);
		}

		private static String normalize(String ua) {
			try (SharedTextBuilder b = SharedTextBuilder.get()) {
				int cut = 0;
				boolean changed = false;

				for (int i = 0, n = ua.length(); i < n; i++) {
					char c = ua.charAt(i);

					if (c <= ' ') {
						if ((b.length() == 0) || (ua.charAt(i - 1) == ' ')) {
							changed = true;
							continue;
						} else if (c != ' ') {
							b.append(' ');
							changed = true;
							continue;
						}
					}

					b.append(c);
				}

				for (int i = b.length() - 1; i >= 0; i--) {
					if (b.charAt(i) == ' ') cut++;
					else break;
				}

				if (cut != 0) {
					changed = true;
					b.setLength(b.length() - cut);
				}

				return changed ? b.toString() : ua;
			}
		}
	}
}
