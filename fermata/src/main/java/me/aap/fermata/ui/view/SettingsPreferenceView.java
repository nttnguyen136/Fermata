package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static me.aap.utils.ui.UiUtils.toIntPx;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import me.aap.fermata.R;
import me.aap.utils.function.Supplier;
import me.aap.utils.pref.PreferenceView;
import me.aap.utils.pref.PreferenceViewAdapter;

/** Shared preference appearance, including rows rebuilt when a dependent option changes. */
public final class SettingsPreferenceView extends PreferenceView {
	private final GradientDrawable surface = new GradientDrawable();
	private final boolean groupCategories;

	public SettingsPreferenceView(Context ctx) {
		this(ctx, true);
	}

	public SettingsPreferenceView(Context ctx, boolean groupCategories) {
		super(ctx);
		this.groupCategories = groupCategories;
		setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		setFocusable(true);
		surface.setColor(ctx.getColor(R.color.nav_surface));
		setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), surface, null));
	}

	@Override
	public void setPreference(PreferenceViewAdapter adapter, @Nullable Supplier<? extends Opts> supplier) {
		super.setPreference(adapter, supplier);
		if (supplier == null) return;
		Context ctx = getContext();
		boolean root = groupCategories && adapter.getPreferenceSet().getParent() == null;
		int title = getOpts().title;
		boolean first = root && (title == R.string.interface_prefs ||
				title == R.string.playback_settings || title == R.string.addons);
		boolean last = root && (title == R.string.key_bindings ||
				title == R.string.subtitles || title == R.string.other);
		float top = toIntPx(ctx, first || !root ? 24 : 5);
		float bottom = toIntPx(ctx, last || !root ? 24 : 5);
		surface.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
		var params = (RecyclerView.LayoutParams) getLayoutParams();
		params.topMargin = getVisibility() == GONE ? 0 : toIntPx(ctx, first ? 12 : root ? 2 : 6);
		int horizontal = toIntPx(ctx, 18);
		int vertical = toIntPx(ctx, root ? 12 : 14);
		setPadding(horizontal, vertical, horizontal, vertical);
		setMinimumHeight(toIntPx(ctx, root ? 64 : 56));

		ImageView icon = findViewById(me.aap.utils.R.id.pref_icon);
		if (icon.getVisibility() == VISIBLE) {
			icon.setImageTintList(ctx.getColorStateList(R.color.nav_selected));
			int size = toIntPx(ctx, 24);
			var lp = (LayoutParams) icon.getLayoutParams();
			int gap = toIntPx(ctx, 16);
			lp.width = size + gap;
			lp.height = size;
			icon.setPaddingRelative(0, 0, gap, 0);
		}
		styleText();
		View value = findViewById(me.aap.utils.R.id.pref_value);
		if (value.getVisibility() == VISIBLE) {
			((LayoutParams) value.getLayoutParams()).setMarginStart(toIntPx(ctx, 8));
		}
		if (value instanceof EditText number && getOpts() instanceof FloatOpts) {
			number.setEms(3);
		} else if (value instanceof CheckBox toggle) {
			toggle.setButtonTintList(null);
			toggle.setButtonDrawable(R.drawable.settings_switch);
			toggle.setMinWidth(toIntPx(ctx, 46));
			toggle.setMinHeight(toIntPx(ctx, 32));
			toggle.setContentDescription(((TextView) findViewById(me.aap.utils.R.id.pref_title)).getText());
		} else if (value instanceof ImageView arrow) {
			arrow.setImageTintList(ColorStateList.valueOf(0xFFAAAAAE));
		}
		View footer = findViewById(me.aap.utils.R.id.pref_footer);
		if (footer instanceof EditText field && !groupCategories) {
			field.setBackgroundTintList(null);
			field.setBackgroundResource(R.drawable.toolbar_field);
			if (field.getMaxLines() == 1) field.setSingleLine(true);
			field.setMinHeight(toIntPx(ctx, 44));
		}
		if (footer instanceof SeekBar slider) {
			slider.setProgressTintList(ctx.getColorStateList(R.color.nav_accent));
			slider.setThumbTintList(ctx.getColorStateList(R.color.nav_selected));
			slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF535356));
		}
	}

	public void styleText() {
		TextView title = findViewById(me.aap.utils.R.id.pref_title);
		TextView subtitle = findViewById(me.aap.utils.R.id.pref_subtitle);
		title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
		title.setTextColor(getContext().getColor(R.color.nav_selected));
		subtitle.setTextColor(0xFFB6B6BA);
		for (int i = 0; i < getChildCount(); i++) {
			if (getChildAt(i) instanceof EditText edit) {
				edit.setTextColor(getContext().getColor(R.color.nav_selected));
				edit.setBackgroundTintList(ColorStateList.valueOf(0xFF76767A));
			}
		}
	}
}
