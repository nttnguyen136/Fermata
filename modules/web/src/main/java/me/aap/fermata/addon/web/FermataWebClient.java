package me.aap.fermata.addon.web;

import static me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED;

import android.graphics.Bitmap;
import android.net.Uri;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import androidx.annotation.NonNull;
import androidx.webkit.WebResourceErrorCompat;
import androidx.webkit.WebViewClientCompat;
import androidx.webkit.WebViewFeature;

import me.aap.fermata.addon.web.yt.YoutubeFragment;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.BooleanConsumer;
import me.aap.utils.log.Log;

/**
 * @author Andrey Pavlenko
 */
public class FermataWebClient extends WebViewClientCompat {
	BooleanConsumer loading;
	volatile WebNavigation navigation;

	@Override
	public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
		// WebView skips shouldOverrideUrlLoading for form POSTs. A 204 leaves the document intact.
		WebNavigation policy = navigation;
		if (policy == null || !request.isForMainFrame()) return null;
		String url = request.getUrl().toString();
		// loadDataWithBaseURL uses an internal data: request before committing the base URL.
		if (URLUtil.isNetworkUrl(url) && !policy.allowsRequest(url)) {
			return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content", null, null);
		}
		return null;
	}

	@Override
	public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
		Log.w("Web renderer lost, crashed: ", detail.didCrash());
		((FermataWebView) view).recovery.replace(true);
		return true;
	}

	@Override
	public void onPageStarted(WebView view, String url, Bitmap favicon) {
		var web = (FermataWebView) view;
		if (navigation != null && !navigation.allowsRequest(url)) {
			view.stopLoading();
			return;
		}
		if (navigation != null) navigation.pageStarted(url);
		web.cancelInputCheck();
		if (web.shorts != null) web.shorts.reset();
		var chrome = web.getWebChromeClient();
		if (chrome != null) chrome.pageStarted();
		if (loading != null) {
			loading.accept(true);
		} else {
			MainActivityDelegate.getActivityDelegate(view.getContext())
					.onSuccess(a -> a.setContentLoading(new Promise<>()));
		}
		super.onPageStarted(view, url, favicon);
	}

	@Override
	public void onPageFinished(WebView view, String url) {
		FermataWebView v = (FermataWebView) view;
		if (v.disposed || (navigation != null && !navigation.allowsRequest(url))) return;
		if (URLUtil.isNetworkUrl(url) && (navigation == null || navigation.allows(url))) v.recoveryUrl = url;
		FutureSupplier<MainActivityDelegate> f =
				MainActivityDelegate.getActivityDelegate(v.getContext());
		f.onSuccess(a -> a.setContentLoading(Completed.completedVoid()));

		if (loading != null) {
			loading.accept(false);
			loading = null;
		}

		super.onPageFinished(view, url);
		((FermataWebView) view).hideKeyboard();
		if (v.videoScript != null && !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
			v.evaluateJavascript(v.videoScript, null);
		}
		if (v.shorts != null) v.shorts.refresh.run();
		v.pageLoaded(url);
		v.restoreSound(url);
		f.onSuccess(a -> a.fireBroadcastEvent(FRAGMENT_CONTENT_CHANGED));
	}

	@Override
	public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
		super.doUpdateVisitedHistory(view, url, isReload);
		FermataWebView web = (FermataWebView) view;
		if (web.disposed || (navigation != null && !navigation.allowsRequest(url))) return;
		if (URLUtil.isNetworkUrl(url) && (navigation == null || navigation.allows(url))) web.recoveryUrl = url;
		web.urlChanged(url);
		if (web.shorts != null) web.shorts.refresh.run();
	}

	@Override
	public final boolean shouldOverrideUrlLoading(@NonNull WebView view,
																					@NonNull WebResourceRequest request) {
		if (!request.isForMainFrame()) return false;
		if (navigation != null) {
			return !navigation.navigate(view.getUrl(), request.getUrl().toString(),
					request.hasGesture() || request.isRedirect());
		}
		return routeLink(view, request);
	}

	protected boolean routeLink(WebView view, WebResourceRequest request) {
		// Keep TikTok's app-launch links out of the system intent resolver.
		if (((FermataWebView) view).getAddon() instanceof TikTokAddon &&
				!URLUtil.isNetworkUrl(request.getUrl().toString())) return true;
		if (isYoutubeUri(request.getUrl())) {
			try {
				MainActivityDelegate a =
						MainActivityDelegate.getActivityDelegate(view.getContext()).peek();
				if (a == null) return false;
				if (!(a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f))
					return false;
				f.loadUrl(request.getUrl().toString());
				return true;
			} catch (IllegalArgumentException ex) {
				Log.d(ex);
			}
		}

		return false;
	}

	public static boolean isYoutubeUri(Uri uri) {
		String host = uri.getHost();
		if (host == null) return false;
		host = WebNavigation.normalize(host);
		return WebNavigation.matches(host, "youtube.com", "youtu.be") &&
				!WebNavigation.matches(host, "tv.youtube.com");
	}

	@Override
	public void onReceivedError(@NonNull WebView view, @NonNull WebResourceRequest request,
															@NonNull WebResourceErrorCompat error) {
		if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_RESOURCE_ERROR_GET_DESCRIPTION)) {
			Log.e("Web error received: " + error.getDescription());
		} else {
			Log.e("Web error received");
		}

		super.onReceivedError(view, request, error);
	}
}
