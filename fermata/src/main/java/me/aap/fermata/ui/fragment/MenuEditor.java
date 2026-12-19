package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static me.aap.fermata.ui.fragment.FloatingMenu.surface;
import static me.aap.utils.ui.UiUtils.toIntPx;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.ui.fragment.FloatingMenu.Action;

/** Editor embedded in Settings. Header and footer are outside the draggable range. */
final class MenuEditor extends RecyclerView.Adapter<MenuEditor.Holder> {
	private final Context c;
	private final ItemTouchHelper drag;
	private SharedPreferences prefs;
	private List<Action> actions;
	private LinearLayout preview;
	private int divider;
	boolean car;

	MenuEditor(RecyclerView list, boolean car) {
		c = list.getContext();
		load(car);
		drag = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
			@Override public boolean isLongPressDragEnabled() { return false; }
			@Override public int getDragDirs(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder h) {
				return h.getItemViewType() == 1 ? super.getDragDirs(rv, h) : 0;
			}
			@Override public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
																		 @NonNull RecyclerView.ViewHolder to) {
				if (to.getItemViewType() != 1) return false;
				int i = index(from.getBindingAdapterPosition()), j = index(to.getBindingAdapterPosition());
				if (i < 0 || j < 0 || actions.get(i).primary() != actions.get(j).primary())
					return false;
				actions.add(j, actions.remove(i));
				notifyItemMoved(from.getBindingAdapterPosition(), to.getBindingAdapterPosition());
				prefs.edit().putString("order", android.text.TextUtils.join(",", actions)).apply();
				updatePreview();
				return true;
			}
			@Override public void onSwiped(@NonNull RecyclerView.ViewHolder h, int direction) {}
		});
		drag.attachToRecyclerView(list);
	}

	@Override public void onDetachedFromRecyclerView(@NonNull RecyclerView rv) {
		drag.attachToRecyclerView(null);
	}

	private void load(boolean car) {
		this.car = car;
		prefs = FloatingMenu.prefs(c, car);
		actions = FloatingMenu.order(prefs);
		divider = 1;
		for (Action action : actions) if (action.primary()) divider++;
	}

	private int dp(int n) { return toIntPx(c, n); }

	static final class Holder extends RecyclerView.ViewHolder {
		Holder(View v) { super(v); }
	}

	private int index(int pos) { return pos < divider ? pos - 1 : pos - 2; }

	@Override public int getItemCount() { return actions.size() + 3; }
	@Override public int getItemViewType(int pos) {
		if (pos == 0 || pos == divider || pos == getItemCount() - 1) return pos + 2;
		return 1;
	}

	@NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
		var box = new LinearLayout(c);
		box.setOrientation(LinearLayout.VERTICAL);
		box.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return new Holder(box);
	}

	private TextView text(String title, int size) {
		TextView t = new TextView(c);
		t.setText(title);
		t.setTextSize(size);
		t.setTextColor(size < 15 ? 0xffbcbcc0 : c.getColor(R.color.nav_selected));
		t.setPadding(dp(8), dp(10), dp(8), dp(10));
		return t;
	}

	private void choices(LinearLayout box, String key, int selected, int[] values, String... labels) {
		LinearLayout group = new LinearLayout(c);
		for (int i = 0; i < labels.length; i++) {
			int value = values[i];
			var t = text(labels[i], 15);
			t.setGravity(Gravity.CENTER);
			t.setMinHeight(dp(48));
			t.setSelected(selected == value);
			t.setBackground(surface(c, t.isSelected() ? R.color.nav_selected : R.color.nav_surface, 24));
			if (t.isSelected()) t.setTextColor(0xff171719);
			t.setOnClickListener(v -> {
				if (key == null) load(value == 1);
				else prefs.edit().putInt(key, value).apply();
				notifyDataSetChanged();
			});
			var lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
			lp.setMargins(dp(2), dp(4), dp(2), dp(4));
			group.addView(t, lp);
		}
		box.addView(group);
	}

	private void updatePreview() {
		if (preview == null) return;
		preview.removeAllViews();
		List<Action> main = new ArrayList<>();
		List<String> more = new ArrayList<>();
		for (var action : actions) {
			if (!FloatingMenu.enabled(prefs, action, car)) continue;
			if (action.primary()) main.add(action);
			else more.add(c.getString(action.label));
		}
		if (!main.isEmpty()) preview.addView(FloatingMenu.tiles(c, main, R.id.youtube_fragment, null));
		more.add(c.getString(R.string.settings));
		var labels = text(android.text.TextUtils.join("   ·   ", more), 14);
		labels.setGravity(Gravity.CENTER);
		preview.addView(labels);
	}

	@Override public void onBindViewHolder(@NonNull Holder h, int pos) {
		LinearLayout box = (LinearLayout) h.itemView;
		box.removeAllViews();
		if (pos == 0) {
			choices(box, null, car ? 1 : 0, new int[]{0, 1}, c.getString(R.string.floating_phone), c.getString(R.string.floating_car));
			box.addView(text(c.getString(R.string.floating_preview), 16));
			preview = new LinearLayout(c);
			preview.setOrientation(LinearLayout.VERTICAL);
			preview.setBackgroundResource(R.drawable.settings_popup);
			box.addView(preview);
			updatePreview();
			box.addView(text(c.getString(R.string.floating_help), 14));
			box.addView(text(c.getString(R.string.floating_primary), 16));
		} else if (pos == divider) {
			box.addView(text(c.getString(R.string.floating_other), 16));
		} else if (pos == getItemCount() - 1) {
			appearance(box);
		} else {
			Action action = actions.get(index(pos));
			var row = new LinearLayout(c);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setBackground(surface(c, R.color.nav_surface, 18));
			row.setPadding(dp(12), dp(4), dp(14), dp(4));
			var label = text(c.getString(action.label), 16);
			label.setCompoundDrawablesWithIntrinsicBounds(action.icon, 0, 0, 0);
			label.setCompoundDrawableTintList(c.getColorStateList(R.color.nav_selected));
			label.setCompoundDrawablePadding(dp(12));
			row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
			var toggle = new CheckBox(c);
			toggle.setButtonTintList(null);
			toggle.setButtonDrawable(R.drawable.settings_switch);
			toggle.setContentDescription(label.getText());
			toggle.setChecked(FloatingMenu.enabled(prefs, action, car));
			toggle.setOnCheckedChangeListener((v, checked) -> {
				prefs.edit().putBoolean(action.name(), checked).apply();
				updatePreview();
			});
			row.addView(toggle, dp(48), dp(48));
			row.setOnClickListener(v -> toggle.toggle());
			row.setOnLongClickListener(v -> {
				drag.startDrag(h);
				return true;
			});
			var lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			lp.topMargin = dp(4);
			box.addView(row, lp);
		}
	}

	private void appearance(LinearLayout box) {
		box.addView(text(c.getString(R.string.floating_position), 16));
		choices(box, "side", prefs.getInt("side", 1), new int[]{0,1,2}, c.getString(R.string.floating_left),
				c.getString(R.string.floating_right), c.getString(R.string.floating_free));
		box.addView(text(c.getString(R.string.floating_size), 16));
		choices(box, "size", prefs.getInt("size", 1), new int[]{0,1,2}, c.getString(R.string.floating_small),
				c.getString(R.string.floating_medium), c.getString(R.string.floating_large));
		var opacity = text("", 16);
		box.addView(opacity);
		var slider = new SeekBar(c);
		slider.setContentDescription(c.getString(R.string.floating_opacity));
		slider.setMax(70);
		slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
				int value = 30 + progress;
				opacity.setText(c.getString(R.string.floating_opacity) + "   " + value + "%");
				if (user) prefs.edit().putInt("opacity", value).apply();
			}
			@Override public void onStartTrackingTouch(SeekBar bar) {}
			@Override public void onStopTrackingTouch(SeekBar bar) {}
		});
		int value = prefs.getInt("opacity", 94);
		opacity.setText(c.getString(R.string.floating_opacity) + "   " + value + "%");
		slider.setProgress(value - 30);
		box.addView(slider, MATCH_PARENT, dp(48));
		box.addView(text(c.getString(R.string.floating_timer), 16));
		choices(box, "timeout", prefs.getInt("timeout", 0), new int[]{0,3,5,10}, c.getString(R.string.floating_never),
				c.getString(R.string.floating_seconds, 3), c.getString(R.string.floating_seconds, 5), c.getString(R.string.floating_seconds, 10));
		box.addView(text(c.getString(R.string.floating_gestures), 14));
		var reset = text(c.getString(R.string.floating_reset), 16);
		reset.setGravity(Gravity.CENTER);
		reset.setMinHeight(dp(48));
		reset.setBackground(surface(c, R.color.nav_surface, 24));
		reset.setOnClickListener(v -> {
			prefs.edit().clear().putInt("side", 1).putInt("size", 1).putInt("opacity", 94).putInt("timeout", 0).apply();
			load(car);
			notifyDataSetChanged();
		});
		box.addView(reset);
	}
}
