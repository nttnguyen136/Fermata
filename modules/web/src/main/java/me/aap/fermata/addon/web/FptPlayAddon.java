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
	private static final int FRAGMENT_ID = me.aap.fermata.R.id.fpt_play_fragment;
	private static final AddonInfo INFO = FermataAddon.findAddonInfo(FptPlayAddon.class.getName());

	public FptPlayAddon() {
		super("fpt_play", "https://fptplay.vn/");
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
		public ToolBarView.Mediator getToolBarMediator() {
			return ToolBarView.Mediator.Invisible.instance;
		}
	}
}
