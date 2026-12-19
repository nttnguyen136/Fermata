package me.aap.fermata.ui.fragment;

import static android.view.View.FOCUS_LEFT;
import static android.view.View.FOCUS_RIGHT;
import static android.view.View.FOCUS_UP;
import static me.aap.utils.ui.UiUtils.isVisible;

import android.content.Context;
import android.view.View;

import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.FloatingButton;
import me.aap.utils.ui.view.FloatingButton.Mediator.BackMenu;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class FloatingButtonMediator implements BackMenu {
	public static final FloatingButton.Mediator hidden = new FloatingButton.Mediator() {
		@Override
		public void enable(FloatingButton button, ActivityFragment fragment) {
			button.setVisibility(View.GONE);
		}

		@Override
		public void disable(FloatingButton button) {
			button.setVisibility(View.VISIBLE);
		}
	};

	public static final FloatingButtonMediator instance = new FloatingButtonMediator();

	@Override
	public int getIcon(FloatingButton fb) {
		MainActivityDelegate a = MainActivityDelegate.get(fb.getContext());
		if (a.usesFixedNavigation()) {
			fb.setContentDescription(fb.getContext().getText(R.string.menu));
			return getMenuIcon();
		}
		if (showBack(a)) {
			fb.setContentDescription(fb.getContext().getText(androidx.appcompat.R.string.abc_action_bar_up_description));
			return getBackIcon();
		}
		if (isAddFolderEnabled(a.getActiveFragment())) {
			fb.setContentDescription(fb.getContext().getText(R.string.add_folder));
			return R.drawable.add_folder;
		}
		fb.setContentDescription(fb.getContext().getText(R.string.menu));
		return getMenuIcon();
	}

	@Override
	public void onClick(View v) {
		MainActivityDelegate a = MainActivityDelegate.get(v.getContext());
		if (a.usesFixedNavigation()) {
			showMenu((FloatingButton) v);
			return;
		}

		if (showBack(a)) {
			a.onBackPressed();
		} else {
			ActivityFragment f = a.getActiveFragment();
			if (isAddFolderEnabled(f)) ((FoldersFragment) f).addFolder();
			else showMenu((FloatingButton) v);
		}
	}

	@Override
	public boolean onLongClick(View v) {
		MainActivityDelegate a = MainActivityDelegate.get(v.getContext());
		if (a.getPrefs().getVoiceControlFBPref()) {
			a.startVoiceAssistant();
			return true;
		}
		ActivityFragment f = a.getActiveFragment();
		if (isAddFolderEnabled(f)) ((FoldersFragment) f).addFolderPicker();
		else showMenu((FloatingButton) v);
		return true;
	}

	@Nullable
	@Override
	public View focusSearch(FloatingButton fb, int direction) {
		if (direction == FOCUS_RIGHT) {
			Context ctx = fb.getContext();
			NavBarView n = MainActivityDelegate.get(ctx).getNavBar();
			return (isVisible(n) && n.isRight()) ? n.focusSearch() :
					MediaItemListView.focusSearchLast(ctx, fb);
		} else if (direction == FOCUS_LEFT) {
			return MediaItemListView.focusSearchActive(fb.getContext(), fb);
		} else if (direction == FOCUS_UP) {
			var a = MainActivityDelegate.get(fb.getContext());
			if (a.getActiveMenu() instanceof View v) return v.findFocus();
			var tb = a.getToolBar();
			if (isVisible(tb)) return tb.focusSearch();
		}

		return null;
	}

	private boolean showBack(MainActivityDelegate a) {
		if (a.isVideoMode()) return true;
		if (isAddFolderEnabled(a.getActiveFragment())) return false;
		int id = a.getActiveFragmentId();
		if (a.usesFixedNavigation() && (id == R.id.youtube_fragment || id == R.id.fpt_play_fragment))
			return false;
		return !a.isRootPage();
	}

	private boolean isAddFolderEnabled(ActivityFragment f) {
		return ((f instanceof FoldersFragment) && f.isRootPage());
	}
}
