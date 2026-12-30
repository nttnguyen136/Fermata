package me.aap.fermata.ui.fragment;

import static me.aap.utils.ui.UiUtils.toIntPx;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.ui.menu.OverlayMenu;

/** Stable keys keep user order independent of generated resource ids. */
public final class FloatingMenu {
	public static final Object OPEN_HOME = new Object();

	public enum Action {
		YOUTUBE(R.id.youtube_fragment, R.drawable.youtube, R.string.addon_name_youtube),
		FPT(R.id.fpt_play_fragment, R.drawable.tv, R.string.addon_name_fpt_play),
		TIKTOK(R.id.tiktok_fragment, R.drawable.tiktok, R.string.addon_name_tiktok),
		BROWSER(R.id.web_browser_fragment, R.drawable.web, R.string.addon_name_web_browser),
		BACK(R.id.nav_back, me.aap.utils.R.drawable.back, R.string.nav_back),
		YOUTUBE_VOICE_SEARCH(R.id.youtube_voice_search, R.drawable.record_voice, R.string.youtube_voice_search),
		FULLSCREEN(R.id.nav_fullscreen, R.drawable.fullscreen, R.string.nav_fullscreen),
		SHORT_VIDEO(R.id.nav_short_video, R.drawable.short_video, R.string.short_video),
		FOLDERS(R.id.folders_fragment, me.aap.utils.R.drawable.folder, R.string.folders),
		FAVORITES(R.id.favorites_fragment, R.drawable.favorite_filled, R.string.favorites),
		PLAYLISTS(R.id.playlists_fragment, R.drawable.playlist, R.string.playlists),
		BOOKMARKS(R.id.bookmarks, R.drawable.bookmark_filled, R.string.bookmarks),
		REFRESH(R.id.refresh, R.drawable.refresh, R.string.refresh),
		CURRENT(R.id.nav_got_to_current, R.drawable.go_to_current, R.string.got_to_current),
		EFFECTS(R.id.audio_effects_fragment, R.drawable.equalizer, R.string.audio_effects),
		ABOUT(R.id.nav_about, R.drawable.about, R.string.about),
		EXIT(R.id.nav_exit, R.drawable.exit, R.string.exit);

		final int id, icon, label;
		Action(int id, int icon, int label) {
			this.id = id;
			this.icon = icon;
			this.label = label;
		}

		boolean primary() {
			return this == YOUTUBE || this == FPT || this == TIKTOK || this == BROWSER;
		}
	}

	public static boolean car(MainActivityDelegate a) {
		return a.isCarActivity() || BuildConfig.STANDALONE_AUTO;
	}

	public static SharedPreferences prefs(Context context, boolean car) {
		return context.getSharedPreferences(car ? "floating_car" : "floating_phone", Context.MODE_PRIVATE);
	}

	static boolean enabled(SharedPreferences p, Action action, boolean car) {
		return p.getBoolean(action.name(), action.primary() || (car && action == Action.YOUTUBE_VOICE_SEARCH) || action == Action.BACK || action == Action.FULLSCREEN ||
				action == Action.SHORT_VIDEO || action == Action.EXIT ||
				(!car && (action == Action.BOOKMARKS || action == Action.REFRESH)));
	}

	static List<Action> order(SharedPreferences p) {
		List<Action> result = new ArrayList<>();
		for (String key : p.getString("order", "").split(",")) {
			for (Action action : Action.values())
				if (action.name().equals(key) && !result.contains(action)) result.add(action);
		}
		for (Action action : Action.values()) {
			if (result.contains(action)) continue;
			if (action == Action.SHORT_VIDEO) result.add(result.indexOf(Action.FULLSCREEN) + 1, action);
			else result.add(action);
		}
		// Older saved orders can place Full screen between primary shortcuts.
		result.sort((a, b) -> Boolean.compare(b.primary(), a.primary()));
		return result;
	}

	static GradientDrawable surface(Context c, int color, int radius) {
		GradientDrawable d = new GradientDrawable();
		d.setColor(c.getColor(color));
		d.setCornerRadius(toIntPx(c, radius));
		return d;
	}

	static LinearLayout tiles(Context c, List<Action> actions, int selected, View.OnClickListener click) {
		LinearLayout row = new LinearLayout(c);
		int gap = toIntPx(c, 3);
		row.setPadding(0, gap, 0, gap);
		for (Action action : actions) {
			boolean active = action.id == selected;
			int color = c.getColor(active ? android.R.color.black : R.color.nav_selected);
			LinearLayout tile = new LinearLayout(c);
			tile.setOrientation(LinearLayout.VERTICAL);
			tile.setId(click == null ? View.NO_ID : action.id);
			tile.setSelected(active);
			tile.setBackground(surface(c, active ? R.color.nav_selected : R.color.nav_surface, 20));
			tile.setGravity(Gravity.CENTER_HORIZONTAL);
			tile.setPadding(gap, toIntPx(c, 13), gap, toIntPx(c, 7));
			ImageView icon = new ImageView(c);
			icon.setImageResource(action.icon);
			icon.setColorFilter(color);
			int size = toIntPx(c, 24);
			tile.addView(icon, size, size);
			TextView label = new TextView(c);
			label.setGravity(Gravity.CENTER);
			label.setText(action.label);
			label.setTextColor(color);
			label.setTextSize(13);
			label.setMaxLines(2);
			label.setIncludeFontPadding(false);
			label.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
			tile.addView(label, new LinearLayout.LayoutParams(-1, 0, 1));
			if (click != null) {
				tile.setOnClickListener(click);
				tile.setFocusable(true);
				tile.setOnFocusChangeListener((v, focus) -> ((GradientDrawable) v.getBackground())
						.setStroke(focus ? gap : 0, c.getColor(R.color.nav_accent)));
			}
			var lp = new LinearLayout.LayoutParams(0, toIntPx(c, 86), 1);
			lp.leftMargin = lp.rightMargin = gap;
			row.addView(tile, lp);
		}
		return row;
	}

	static void build(MainActivityDelegate a, OverlayMenu.Builder b) {
		Context c = b.getMenu().getContext();
		boolean car = car(a);
		var p = prefs(c, car);
		var list = order(p);
		var fragment = a.getActiveMainActivityFragment();
		boolean web = fragment != null && fragment.supportsWebMenu();
		list.removeIf(action -> !enabled(p, action, car));
		List<Action> shortcuts = new ArrayList<>();
		for (Action action : list) {
			if (!action.primary()) continue;
			if (AddonManager.get().hasAddon(action.id))
				shortcuts.add(action);
		}
		if (!shortcuts.isEmpty()) {
			var row = tiles(c, shortcuts, a.getActiveFragmentId(), v -> {
				b.getMenu().hide();
				int id = v.getId();
				a.showFragment(id, id == R.id.web_browser_fragment ? null : OPEN_HOME);
			});
			int available = ((View) b.getMenu()).getRootView().getWidth() - toIntPx(c, 56);
			row.setMinimumWidth(Math.max(0, Math.min(toIntPx(c, 360), available)));
			b.setView(row);
		}
		for (Action action : list) {
			if (action.primary()) continue;
			switch (action) {
				case BACK -> {
					if (web && !fragment.isRootPage()) b.addItem(action.id, action.icon, action.label)
							.setHandler(i -> fragment.onBackPressed());
				}
				case YOUTUBE_VOICE_SEARCH -> {
					if (AddonManager.get().hasAddon(R.id.youtube_fragment))
						b.addItem(action.id, action.icon, action.label).setHandler(i -> {
							a.post(a::startYoutubeVoiceSearch);
							return true;
						});
				}
				case FULLSCREEN -> {
					if (web) b.addItem(action.id, action.icon, action.label).setHandler(i -> {
						fragment.toggleFullScreen();
						return true;
					});
				}
				case SHORT_VIDEO -> {
					if (web) ShortVideoPrefs.addMenuItem(a, b);
				}
				case BOOKMARKS, REFRESH -> {
					if (web) fragment.addWebAction(b, action.id);
				}
				case CURRENT -> {
					if (a.hasCurrent()) b.addItem(action.id, action.icon, action.label);
				}
				case ABOUT -> b.addItem(action.id, action.icon, action.label);
				case EXIT -> b.addItem(action.id, action.icon, a.isCarActivityNotMirror() ? R.string.restart : action.label);
				default -> {
					if (action == Action.EFFECTS) {
						var engine = a.getMediaSessionCallback().getEngine();
						if (engine == null || engine.getAudioEffects() == null) continue;
					}
					b.addItem(action.id, action.icon, action.label).setHandler(i -> a.showFragment(action.id) != null);
				}
			}
		}
		if (fragment != null && !web) fragment.contributeToNavBarMenu(b);
		b.addItem(R.id.settings_fragment, R.drawable.settings, R.string.settings);
	}
}
