package me.aap.fermata.addon.web.yt;

import java.util.List;

import me.aap.fermata.addon.web.R;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.misc.ChangeableCondition;
import me.aap.utils.pref.PreferenceSet;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

final class YoutubeSwipes {
	// Positions are persisted in the YouTube preferences. Append new actions at the end.
	private static final Action[] ACTIONS = {
			new Action("off", R.string.yt_swipe_off),
			new Action("exit", R.string.full_screen_exit),
			new Action("settings", R.string.yt_swipe_settings),
			new Action("rewind", R.string.yt_swipe_rewind),
			new Action("forward", R.string.yt_swipe_forward),
			new Action("faster", R.string.yt_swipe_faster),
			new Action("slower", R.string.yt_swipe_slower),
			new Action("toggle", R.string.yt_swipe_toggle)
	};
	private static final Direction[] DIRECTIONS = {
			new Direction("down", R.string.yt_swipe_down, Pref.i("YT_SWIPE_DOWN", 1)),
			new Direction("up", R.string.yt_swipe_up, Pref.i("YT_SWIPE_UP", 2)),
			new Direction("left", R.string.yt_swipe_left, Pref.i("YT_SWIPE_LEFT", 3)),
			new Direction("right", R.string.yt_swipe_right, Pref.i("YT_SWIPE_RIGHT", 4))
	};

	private record Action(String name, int label) {}
	private record Direction(String name, int label, Pref<IntSupplier> pref) {}

	static void contributeSettings(PreferenceStore store, PreferenceSet set, ChangeableCondition visible) {
		var gestures = set.subSet(o -> {
			o.title = R.string.yt_swipe_title;
			o.subtitle = R.string.yt_swipe_sub;
			o.visibility = visible.copy();
		});
		int[] labels = new int[ACTIONS.length];
		for (int i = 0; i < labels.length; i++) labels[i] = ACTIONS[i].label;
		for (var direction : DIRECTIONS) {
			gestures.addListPref(o -> {
				o.store = store;
				o.pref = direction.pref;
				o.title = direction.label;
				o.subtitle = me.aap.fermata.R.string.string_format;
				o.formatSubtitle = true;
				o.values = labels;
			});
		}
	}

	static boolean changed(List<Pref<?>> prefs) {
		for (var direction : DIRECTIONS) {
			if (prefs.contains(direction.pref)) return true;
		}
		return false;
	}

	static String action(PreferenceStore store, String name) {
		for (var direction : DIRECTIONS) {
			if (!direction.name.equals(name)) continue;
			int index = store.getIntPref(direction.pref);
			return ACTIONS[index >= 0 && index < ACTIONS.length ? index : 0].name;
		}
		return "off";
	}

	static String configuration(PreferenceStore store) {
		StringBuilder js = new StringBuilder("window.__fermataSwipes = {");
		for (var direction : DIRECTIONS) {
			js.append(direction.name).append(":'").append(action(store, direction.name)).append("',");
		}
		return js.append("};\n").toString();
	}
}
