package me.aap.fermata.addon.web;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.ToolBarView;

@Keep
public class FptPlayAddon extends WebBrowserAddon {
	private static final String HOME = "https://fptplay.vn/";
	private static final int FRAGMENT_ID = me.aap.fermata.R.id.fpt_play_fragment;
	private static final AddonInfo INFO = FermataAddon.findAddonInfo(FptPlayAddon.class.getName());

	public FptPlayAddon() {
		super("fpt_play", HOME, "fptplay.vn");
	}

	@Override
	public int getAddonId() {
		return FRAGMENT_ID;
	}

	@NonNull
	@Override
	public AddonInfo getInfo() {
		return INFO;
	}

	@NonNull
	@Override
	public ActivityFragment createFragment() {
		return new FptPlayFragment();
	}

	@Keep
	public static class FptPlayFragment extends WebBrowserFragment {
		@Override
		public int getFragmentId() {
			return FRAGMENT_ID;
		}

		@Override
		protected WebBrowserAddon getAddon() {
			return AddonManager.get().getAddon(FptPlayAddon.class);
		}

		@Override
		public boolean isRootPage() {
			String url = getUrl();
			return super.isRootPage() && (url == null || HOME.equals(url) || "about:blank".equals(url));
		}

		@Override
		public boolean onBackPressed() {
			// A redirect can replace the only entry in WebView history.
			if (super.isRootPage() && !isRootPage()) {
				getWebView().evaluateJavascript("location.replace('" + HOME + "')", null);
				return true;
			}
			return super.onBackPressed();
		}

		@Override
		public ToolBarView.Mediator getToolBarMediator() {
			return ToolBarView.Mediator.Invisible.instance;
		}
	}
}
