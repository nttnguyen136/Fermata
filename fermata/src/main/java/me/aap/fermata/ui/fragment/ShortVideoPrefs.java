package me.aap.fermata.ui.fragment;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.widget.TextView;

import androidx.core.widget.TextViewCompat;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.WeakHashMap;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.pref.PreferenceSet;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.pref.SharedPreferenceStore;
import me.aap.utils.ui.menu.OverlayMenu;

public final class ShortVideoPrefs {
	private static final String SITE = "site.";
	private static final Map<MainActivityDelegate, Page> pages = new WeakHashMap<>();
	private record Page(String host, boolean active, WeakReference<Runnable> refresh) {}

	private static SharedPreferences prefs(MainActivityDelegate a) {
		return a.getContext().getSharedPreferences(FloatingMenu.car(a) ? "short_car" : "short_phone",
				Context.MODE_PRIVATE);
	}

	public static void update(MainActivityDelegate a, String host, boolean active, Runnable refresh) {
		pages.put(a, new Page(host == null ? "" : host, active, new WeakReference<>(refresh)));
	}

	public static JSONObject config(MainActivityDelegate a, String host) {
		var p = prefs(a);
		int mode = p.getInt(SITE + host, 0);
		if (mode == 0) mode = p.getInt("mode", 1);
		Map<String, Object> values = new HashMap<>();
		values.put("mode", mode == 2 ? "on" : mode == 3 ? "off" : "auto");
		for (String key : new String[]{"autoSwipe", "skipLive", "fullscreen", "media"})
			values.put(key, p.getBoolean(key, true));
		values.put("buttons", p.getBoolean("buttons", FloatingMenu.car(a)));
		values.put("delayMs", p.getInt("delayMs", 500));
		values.put("plays", p.getInt("plays", 1));
		values.put("liveMs", p.getInt("liveMs", 5000));
		return new JSONObject(values);
	}

	static void addMenuItem(MainActivityDelegate a, OverlayMenu.Builder b) {
		var page = pages.get(a);
		boolean active = page != null && page.active;
		var item = b.addItem(R.id.nav_short_video, R.drawable.short_video, R.string.short_video);
		item.setChecked(active).setHandler(i -> {
			if (i.isLongClick() || page == null || page.host.isEmpty()) {
				a.showFragment(R.id.settings_fragment, ShortVideoPrefs.class);
			} else if (pages.get(a) != null && page.host.equals(pages.get(a).host)) {
				prefs(a).edit().putInt(SITE + page.host, active ? 3 : 2).apply();
				var refresh = pages.get(a).refresh.get();
				if (refresh != null) refresh.run();
			}
			return true;
		});
		if (active && item instanceof TextView v) {
			TextViewCompat.setCompoundDrawableTintList(v,
					ColorStateList.valueOf(v.getContext().getColor(R.color.nav_accent)));
		}
	}

	static void populate(MainActivityDelegate a, PreferenceSet set) {
		var p = prefs(a);
		var store = SharedPreferenceStore.create(p);
		var current = pages.get(a);
		mode(set, store, null);
		if (current != null && !current.host.isEmpty()) mode(set, store, current.host);
		toggle(set, store, "autoSwipe", true, R.string.short_swipe);
		number(set, store, "delayMs", R.string.short_delay, 500, new int[]{0, 250, 500, 1000, 2000, 3000});
		number(set, store, "plays", R.string.short_plays, 1, new int[]{1, 2, 3, 4, 5});
		toggle(set, store, "skipLive", true, R.string.short_skip_live);
		number(set, store, "liveMs", R.string.short_live_delay, 5000, new int[]{1000, 3000, 5000, 10000, 15000, 30000});
		toggle(set, store, "fullscreen", true, R.string.short_fullscreen);
		toggle(set, store, "buttons", FloatingMenu.car(a), R.string.short_buttons);
		toggle(set, store, "media", true, R.string.short_media);
		var sites = new TreeSet<String>();
		for (String key : p.getAll().keySet()) {
			if (key.startsWith(SITE) && p.getInt(key, 0) != 0) sites.add(key.substring(SITE.length()));
		}
		if (current != null) sites.remove(current.host);
		if (!sites.isEmpty()) {
			var other = set.subSet(o -> o.title = R.string.short_sites);
			for (String site : sites) mode(other, store, site);
		}
		set.addButton(o -> {
			o.title = R.string.floating_reset;
			o.onClick = () -> {
				p.edit().clear().apply();
				set.configure(s -> populate(a, s));
			};
		});
	}

	private static void mode(PreferenceSet set, SharedPreferenceStore store, String host) {
		set.addListPref(o -> {
			o.store = store;
			o.pref = Pref.i(host == null ? "mode" : SITE + host, host == null ? 1 : 0);
			o.title = R.string.short_mode;
			o.ctitle = host;
			o.subtitle = R.string.string_format;
			o.formatSubtitle = true;
			o.values = new int[]{R.string.short_default, R.string.short_auto, R.string.short_on, R.string.short_off};
			o.valuesFilter = i -> host != null || i != 0;
		});
	}

	private static void toggle(PreferenceSet set, SharedPreferenceStore store, String key, boolean def, int title) {
		set.addBooleanPref(o -> {
			o.store = store;
			o.pref = Pref.b(key, def);
			o.title = title;
		});
	}

	private static void number(PreferenceSet set, SharedPreferenceStore store, String key, int title,
														 int def, int[] values) {
		set.addListPref(o -> {
			o.store = store;
			o.pref = Pref.i(key, def);
			o.title = title;
			o.subtitle = R.string.string_format;
			o.formatSubtitle = true;
			o.valuesMap = values;
			o.stringValues = new String[values.length];
			for (int i = 0; i < values.length; i++) o.stringValues[i] = Integer.toString(values[i]);
		});
	}
}
