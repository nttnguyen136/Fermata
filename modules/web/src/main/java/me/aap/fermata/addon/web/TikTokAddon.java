package me.aap.fermata.addon.web;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.ToolBarView;

@Keep
public class TikTokAddon extends WebBrowserAddon {
	private static final String HOME = "https://www.tiktok.com/";
	private static final int FRAGMENT_ID = me.aap.fermata.R.id.tiktok_fragment;
	private static final AddonInfo INFO = FermataAddon.findAddonInfo(TikTokAddon.class.getName());

	public TikTokAddon() {
		super("tiktok", HOME, "tiktok.com");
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
		return new TikTokFragment();
	}

	@Keep
	public static class TikTokFragment extends WebBrowserFragment {
		@Override
		public int getFragmentId() {
			return FRAGMENT_ID;
		}

		@Override
		protected WebBrowserAddon getAddon() {
			return AddonManager.get().getAddon(TikTokAddon.class);
		}

		@Override
		public ToolBarView.Mediator getToolBarMediator() {
			return ToolBarView.Mediator.Invisible.instance;
		}
	}
}
