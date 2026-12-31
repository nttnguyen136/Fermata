package me.aap.fermata.addon.web;

import static me.aap.fermata.addon.web.FermataWebClient.isYoutubeUri;
import static me.aap.fermata.util.Utils.dynCtx;

import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import java.util.Map;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.web.yt.YoutubeFragment;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.fermata.ui.activity.VoiceCommand;
import me.aap.fermata.ui.activity.WebVoice;
import me.aap.fermata.ui.fragment.FloatingMenu;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.utils.function.BooleanConsumer;
import me.aap.utils.function.Supplier;
import me.aap.utils.pref.BasicPreferenceStore;
import me.aap.utils.pref.PreferenceSet;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
@Keep
@SuppressWarnings("unused")
public class WebBrowserFragment extends MainActivityFragment
		implements OverlayMenu.SelectionHandler, MainActivityListener {
	protected Object pendingNavigation;

	@Override
	public int getFragmentId() {
		return me.aap.fermata.R.id.web_browser_fragment;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		dynCtx(requireContext());
		return inflater.inflate(R.layout.browser, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		WebBrowserAddon addon = getAddon();
		if (addon == null) return;

		Context ctx = view.getContext();
		FermataWebView webView = view.findViewById(R.id.browserWebView);
		ViewGroup fullScreenView = view.findViewById(R.id.browserFullScreenView);
		FermataWebClient webClient = new FermataWebClient();
		FermataChromeClient chromeClient = new FermataChromeClient(webView, fullScreenView);
		webView.init(addon, webClient, chromeClient);
		Bundle history = savedInstanceState == null ? null : savedInstanceState.getBundle("webHistory");
		if (!openRequestedPage(webView)) {
			// WebView can restore a page without calling shouldOverrideUrlLoading.
			if (history != null && !addon.allowsUrl(savedInstanceState.getString("webHistoryUrl"))) {
				webView.loadUrl(addon.getHomeUrl());
			} else if (history == null || webView.restoreState(history) == null) {
				webView.loadUrl(addon.getLastUrl());
			}
		}
		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(this::registerListeners);
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		FermataWebView web = getWebView();
		if (!(this instanceof YoutubeFragment) && (web != null) &&
				getActivityDelegate().usesPhoneNavigation()) {
			Bundle history = new Bundle();
			var pages = web.saveState(history);
			if (pages != null && pages.getCurrentItem() != null) {
				String url = pages.getCurrentItem().getUrl();
				if (web.getAddon().allowsUrl(url)) {
					state.putString("webHistoryUrl", url);
					state.putBundle("webHistory", history);
				}
			}
		}
	}

	@Override
	public void onDestroyView() {
		var web = getWebView();
		if (web != null && web.recovery != null) {
			web.getWebChromeClient().releaseFullScreen(false);
			web.recovery.dispose();
		}
		MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(this::unregisterListeners);
		super.onDestroyView();
	}

	@Override
	public void onRefresh(BooleanConsumer refreshing) {
		FermataWebView v = getWebView();
		if (v != null) {
			FermataWebClient c = v.getWebViewClient();
			if (c != null) {
				c.loading = refreshing;
				v.reload();
			}
		}
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		if (!hidden) {
			openRequestedPage(getWebView());
			return;
		}
		FermataWebView web = getWebView();
		if (web != null && web.getWebChromeClient() != null) {
			if (web.shorts != null) web.shorts.hide();
			web.getWebChromeClient().exitFullScreen();
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		if (!BuildConfig.AUTO) return;
		FermataWebView v = getWebView();
		if (v != null && v.getWebChromeClient() != null) v.getWebChromeClient().pauseFullScreen();
	}

	@Override
	public void onResume() {
		super.onResume();
		if (!BuildConfig.AUTO) return;
		FermataWebView v = getWebView();
		if (v != null && v.getWebChromeClient() != null) v.getWebChromeClient().resumeFullScreen();
	}

	protected void registerListeners(MainActivityDelegate a) {
		a.addBroadcastListener(this, MainActivityListener.ACTIVITY_DESTROY);
	}

	protected void unregisterListeners(MainActivityDelegate a) {
		FermataWebView v = getWebView();
		WebBrowserAddon addon = getAddon();
		a.removeBroadcastListener(this);
		if ((addon != null) && (v != null)) addon.getPreferenceStore().removeBroadcastListener(v);
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (e == ACTIVITY_DESTROY) unregisterListeners(a);
	}

	@Override
	public void setInput(Object input) {
		if (input == FloatingMenu.OPEN_HOME || input instanceof VoiceCommand) {
			// showFragment supplies input before creating or showing the target view.
			pendingNavigation = input;
			if (!isHidden()) openRequestedPage(getWebView());
		} else {
			loadUrl(input.toString());
		}
	}

	protected boolean openRequestedPage(FermataWebView web) {
		if (pendingNavigation == null || web == null || web.getWebChromeClient() == null) return false;
		Object request = pendingNavigation;
		pendingNavigation = null;
		if (request instanceof VoiceCommand cmd) {
			web.getWebChromeClient().exitFullScreen();
			voiceCommand(cmd);
		} else {
			web.loadUrl(web.getAddon().getHomeUrl());
		}
		return true;
	}

	void openAddress(String text) {
		String input = text.trim();
		if (input.isEmpty()) return;

		Uri address = Uri.parse(input);
		String scheme = address.getScheme();
		if (("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) &&
				(address.getHost() != null)) {
			loadUrl(address.normalizeScheme().toString());
		} else if (Patterns.WEB_URL.matcher(input).matches() && !input.contains("://")) {
			loadUrl("https://" + input);
		} else {
			loadUrl(getSearchUrl() + Uri.encode(input));
		}
	}

	public void loadUrl(String url) {
		if (Uri.parse(url).getScheme() == null) {
			url = getSearchUrl() + url;
		}

		FermataWebView v = getWebView();

		if (v != null) {
			if (!v.getAddon().blocking() && !(this instanceof YoutubeFragment) && isYoutubeUri(Uri.parse(url)) &&
					AddonManager.get().hasAddon(me.aap.fermata.R.id.youtube_fragment)) {
				String u = url;
				MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(a -> {
					if (a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f)
						f.loadUrl(u);
				});
			} else {
				v.loadUrl(url);
			}
		} else {
			WebBrowserAddon addon = getAddon();
			if (addon != null) addon.setLastUrl(url);
		}
	}

	@Nullable
	public String getUrl() {
		WebView v = getWebView();
		return (v == null) ? null : v.getUrl();
	}

	@Override
	public boolean isRootPage() {
		FermataWebView v = getWebView();
		if ((v == null) || (v.getWebChromeClient() == null)) return true;
		return !v.getWebChromeClient().isFullScreen() && !v.canGoBack();
	}

	@Override
	public void toggleFullScreen() {
		FermataWebView web = getWebView();
		FermataChromeClient chrome = (web == null) ? null : web.getWebChromeClient();
		if (chrome != null) chrome.toggleFullScreen();
	}

	@Override
	public boolean onBackPressed() {
		FermataWebView v = getWebView();
		if (v == null) return false;
		FermataChromeClient chrome = v.getWebChromeClient();

		if ((chrome != null) && chrome.isFullScreen()) {
			chrome.exitFullScreen();
			return true;
		}

		if (v.canGoBack()) {
			v.goBack();
			return true;
		}

		MainActivityDelegate activity = getActivityDelegate();
		if (activity.usesPhoneNavigation()) {
			int id = getFragmentId();
			if (((id == me.aap.fermata.R.id.web_browser_fragment) ||
					(id == me.aap.fermata.R.id.fpt_play_fragment) ||
					(id == me.aap.fermata.R.id.tiktok_fragment)) &&
					AddonManager.get().hasAddon(me.aap.fermata.R.id.youtube_fragment)) {
				return activity.showFragment(me.aap.fermata.R.id.youtube_fragment) != null;
			}
			if (id == me.aap.fermata.R.id.youtube_fragment) {
				if (!requireActivity().moveTaskToBack(false)) activity.finish();
				return true;
			}
		}
		return false;
	}

	@Override
	public ToolBarView.Mediator getToolBarMediator() {
		return WebToolBarMediator.getInstance();
	}

	@Nullable
	protected WebBrowserAddon getAddon() {
		return AddonManager.get().getAddon(WebBrowserAddon.class);
	}

	@Nullable
	protected FermataWebView getWebView() {
		View v = getView();
		return (v != null) ? v.findViewById(R.id.browserWebView) : null;
	}

	@Override
	public boolean supportsWebMenu() { return true; }

	@Override
	public void addWebAction(OverlayMenu.Builder b, int id) {
		if (id == me.aap.fermata.R.id.refresh)
			b.addItem(id, me.aap.fermata.R.drawable.refresh, me.aap.fermata.R.string.refresh).setHandler(this);
		else if (id == me.aap.fermata.R.id.bookmarks)
			b.addItem(id, me.aap.fermata.R.drawable.bookmark_filled, me.aap.fermata.R.string.bookmarks)
					.setSubmenu(this::bookmarksMenu);
	}

	@Override
	public void contributeToNavBarMenu(OverlayMenu.Builder b) {
		WebBrowserAddon a = getAddon();
		FermataWebView v = getWebView();
		if ((a == null) || (v == null)) return;

		Context ctx = dynCtx(requireContext());
		Resources res = ctx.getResources();
		Resources.Theme theme = ctx.getTheme();
		b.addItem(me.aap.fermata.R.id.refresh,
				ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.refresh, theme),
				res.getString(me.aap.fermata.R.string.refresh)).setHandler(this);

		if (isDesktopVersionSupported()) {
			b.addItem(R.id.desktop_version,
							ResourcesCompat.getDrawable(res, R.drawable.desktop, theme),
							res.getString(R.string.desktop_version)).setChecked(a.isDesktopVersion())
					.setHandler(this);
		}

		FermataChromeClient chrome = v.getWebChromeClient();
		if (chrome == null) return;

		if (!chrome.isFullScreen()) {
			if (chrome.canEnterFullScreen()) {
				b.addItem(R.id.fullscreen,
						ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.fullscreen, theme),
						res.getString(R.string.full_screen)).setHandler(this);
			}
		} else {
			b.addItem(R.id.fullscreen_exit,
					ResourcesCompat.getDrawable(res, R.drawable.fullscreen_exit, theme),
					res.getString(R.string.full_screen_exit)).setHandler(this);
		}

		b.addItem(me.aap.fermata.R.id.bookmarks,
				ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.bookmark_filled, theme),
				res.getText(me.aap.fermata.R.string.bookmarks)).setSubmenu(this::bookmarksMenu);
	}

	protected boolean isDesktopVersionSupported() {
		return true;
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		FermataWebView v = getWebView();
		if (v == null) return false;

		int id = item.getItemId();

		if (id == me.aap.fermata.R.id.refresh) {
			v.reload();
			return true;
		} else if (id == R.id.desktop_version) {
			WebBrowserAddon addon = getAddon();
			if (addon != null) addon.setDesktopVersion(!addon.isDesktopVersion());
			return true;
		} else if (id == R.id.fullscreen || id == R.id.fullscreen_exit) {
			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome == null) return false;
			if (id == R.id.fullscreen) chrome.enterFullScreen();
			else chrome.exitFullScreen();
			return true;
		}

		return false;
	}

	public void bookmarksMenu(OverlayMenu.Builder b) {
		WebBrowserAddon a = getAddon();
		if (a == null) return;

		b.addItem(me.aap.fermata.R.id.bookmark_create, me.aap.fermata.R.string.create_bookmark)
				.setSubmenu(this::createBookmark);
		int i = 0;

		for (Map.Entry<String, String> e : a.getBookmarks().entrySet()) {
			b.addItem(UiUtils.getArrayItemId(i++), e.getValue()).setData(e.getKey())
					.setHandler(this::bookmarkSelected);
		}
	}

	private void createBookmark(OverlayMenu.Builder b) {
		FermataWebView v = getWebView();
		if (v == null) return;
		PreferenceStore store = new BasicPreferenceStore();
		PreferenceStore.Pref<Supplier<String>> name = PreferenceStore.Pref.s("name", v.getTitle());
		PreferenceStore.Pref<Supplier<String>> url = PreferenceStore.Pref.s("url", v.getUrl());

		PreferenceSet set = new PreferenceSet();
		set.addStringPref(o -> {
			o.store = store;
			o.pref = name;
			o.title = me.aap.fermata.R.string.bookmark_name;
		});
		set.addStringPref(o -> {
			o.store = store;
			o.pref = url;
			o.title = R.string.url;
		});

		set.addToMenu(b, true);
		b.setCloseHandlerHandler(m -> {
			WebBrowserAddon a = getAddon();
			if (a != null) a.addBookmark(store.getStringPref(name), store.getStringPref(url));
		});
	}

	private boolean bookmarkSelected(OverlayMenuItem item) {
		if (item.isLongClick()) {
			String url = item.getData();
			item.getMenu().show(b ->
					b.addItem(me.aap.fermata.R.id.bookmark_remove, me.aap.fermata.R.string.remove_bookmark)
							.setHandler(i -> {
								WebBrowserAddon a = getAddon();
								if (a != null) a.removeBookmark(url);
								return true;
							})
			);
		} else {
			loadUrl(item.getData());
		}

		return true;
	}

	@Override
	public boolean isVoiceCommandsSupported() {
		return true;
	}

	@Override
	public void voiceCommand(VoiceCommand cmd) {
		String q = cmd.getQuery();

		if (cmd.isOpen()) {
			WebBrowserAddon a = getAddon();
			if (a != null) {
				for (Map.Entry<String, String> e : a.getBookmarks().entrySet()) {
					if (q.equalsIgnoreCase(e.getValue())) {
						loadUrl(e.getKey());
						return;
					}
				}
			}
		}

		loadUrl(getSearchUrl() + Uri.encode(q));
	}

	protected String getSearchUrl() {
		var site = WebVoice.forTab(getFragmentId());
		return (site == null ? WebVoice.BROWSER : site).searchUrl;
	}

	@Override
	public boolean controlWebMedia(boolean play) {
		var web = getWebView();
		if (web == null) return false;
		if (getActivityDelegate().getMediaSessionCallback().routeWebCommand(play ? "play" : "pause")) return true;
		web.evaluateJavascript("window.__sumicarVideo?.voicePlayback(" + play + ")", result -> {
			if (web.isShown() && !"true".equals(result))
				UiUtils.showAlert(web.getContext(), me.aap.fermata.R.string.voice_no_video);
		});
		return true;
	}
}
