package me.aap.fermata.auto;

import static android.view.KeyEvent.KEYCODE_BACK;
import static android.view.KeyEvent.KEYCODE_DPAD_CENTER;
import static android.view.KeyEvent.KEYCODE_DPAD_DOWN;
import static android.view.KeyEvent.KEYCODE_DPAD_UP;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.failed;
import static me.aap.utils.ui.UiUtils.showAlert;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.TextView.OnEditorActionListener;

import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.apps.auto.sdk.CarActivity;
import com.google.android.apps.auto.sdk.CarUiController;

import java.util.concurrent.CancellationException;

import me.aap.fermata.R;
import me.aap.fermata.media.service.FermataMediaServiceConnection;
import me.aap.fermata.ui.activity.FermataActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.ui.view.VideoView;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.Function;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.ui.activity.ActivityDelegate;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.menu.OverlayMenu;

/**
 * @author Andrey Pavlenko
 */
public class MainCarActivity extends CarActivity implements FermataActivity {
	static FermataMediaServiceConnection service;
	@SuppressWarnings("unchecked")
	@NonNull
	private FutureSupplier<MainActivityDelegate> delegate =
			(FutureSupplier<MainActivityDelegate>) NO_DELEGATE;
	private Function<Context, ActivityDelegate> contextDelegate;
	private boolean destroyed;
	private CarEditText editText;
	private TextWatcher textWatcher;
	private int inputRequest;

	@NonNull
	@Override
	public FutureSupplier<MainActivityDelegate> getActivityDelegate() {
		return delegate;
	}

	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(MainActivityDelegate.attachBaseContext(base));
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		MainActivityDelegate.setTheme(this, true);
		super.onCreate(savedInstanceState);
		initCarActivity(this);
		FermataMediaServiceConnection s = service;

		if ((s != null) && s.isConnected()) {
			onCreate(savedInstanceState, s);
		} else {
			delegate = FermataMediaServiceConnection.connect(this).main()
					.onFailure(err -> {
						if (!destroyed) showAlert(getContext(), String.valueOf(err));
					}).map(c -> {
						if (destroyed) {
							c.disconnect();
							throw new CancellationException();
						}
						service = c;
						return onCreate(savedInstanceState, c);
					});
		}
	}

	static void initCarActivity(CarActivity a) {
		a.setIgnoreConfigChanges(0xFFFFFFFF);
		CarUiController ctrl = a.getCarUiController();
		ctrl.getStatusBarController().hideAppHeader();
		ctrl.getMenuController().hideMenuButton();
	}

	private MainActivityDelegate onCreate(Bundle state, FermataMediaServiceConnection s) {
		MainActivityDelegate d = new MainActivityDelegate(this, s.createBinder());
		contextDelegate = ctx -> d;
		ActivityDelegate.setContextToDelegate(contextDelegate);
		delegate = completed(d);
		d.onActivityCreate(state);
		return d;
	}

	@Override
	public void onResume() {
		super.onResume();
		getActivityDelegate().onSuccess(MainActivityDelegate::onActivityResume);
	}

	@Override
	public void onStop() {
		if (findViewById(R.id.cursor) instanceof Cursor cursor) cursor.stop();
		super.onStop();
		getActivityDelegate().onSuccess(d -> {
			d.cancelSpeechRecognition();
			d.getMediaSessionCallback().onCarScreenLeft();
		});
	}

	@Override
	@SuppressWarnings("unchecked")
	public void onDestroy() {
		destroyed = true;
		super.onDestroy();
		try {
			getActivityDelegate().onSuccess(MainActivityDelegate::onActivityDestroy);
		} finally {
			if (ActivityDelegate.getContextToDelegate() == contextDelegate) {
				ActivityDelegate.setContextToDelegate(null);
			}
			contextDelegate = null;
			delegate = (FutureSupplier<MainActivityDelegate>) NO_DELEGATE;
		}
	}

	@Override
	public void onConfigurationChanged(Configuration configuration) {
		Log.i("Configuration changed: ", configuration);
		super.onConfigurationChanged(configuration);
	}

	@Override
	@SuppressWarnings("unchecked")
	public View findViewById(int i) {
		return super.findViewById(i);
	}

	@NonNull
	@Override
	public FragmentManager getSupportFragmentManager() {
		return super.getSupportFragmentManager();
	}

	@Override
	public View getCurrentFocus() {
		return null;
	}

	public boolean isCarActivity() {
		return true;
	}

	@Override
	public void setRequestedOrientation(int requestedOrientation) {
	}

	public void recreate() {
	}

	public void finish() {
		getActivityDelegate().onSuccess(MainActivityDelegate::onActivityFinish);
	}

	@Override
	public FutureSupplier<Intent> startActivityForResult(Supplier<Intent> intent) {
		return failed(new UnsupportedOperationException());
	}

	public FutureSupplier<int[]> checkPermissions(String... perms) {
		return failed(new UnsupportedOperationException());
	}

	@Override
	public Window getWindow() {
		return c();
	}

	@Override
	public EditText startInput(TextWatcher w) {
		if (editText == null) editText = new CarEditText(this);
		if (textWatcher != null) editText.removeTextChangedListener(textWatcher);
		editText.addTextChangedListener(w);
		textWatcher = w;
		int request = ++inputRequest;
		getActivityDelegate().onSuccess(a -> {
			if (destroyed || request != inputRequest) return;
			if (a.getPrefs().getVoiceControlEnabledPref()) {
				a.startSpeechRecognizer(null, true).onCompletion((q, err) -> {
					// Starting a new recognition can cancel an older request on this same field.
					if (destroyed || request != inputRequest) return;
					stopInput();
					if (err != null && !(err instanceof CancellationException)) {
						textWatcher = w;
						editText.addTextChangedListener(w);
						if (w instanceof OnEditorActionListener)
							editText.setOnEditorActionListener((OnEditorActionListener) w);
						a().startInput(editText);
					} else if ((q != null) && !q.isEmpty()) {
						editText.setText(q.get(0));
						w.afterTextChanged(editText.getText());
					}
				});
			} else {
				a().startInput(editText);
			}
		});
		return editText;
	}

	public void stopInput() {
		inputRequest++;
		if (editText != null) {
			if (textWatcher != null) editText.removeTextChangedListener(textWatcher);
			textWatcher = null;
			editText.setOnEditorActionListener(null);
		}

		a().stopInput();
	}

	public boolean isInputActive() {
		return a().isInputActive();
	}

	public EditText createEditText(Context ctx) {
		CarEditText et = new CarEditText(ctx);
		et.setOnClickListener(v -> {
			if (!a().isInputActive()) a().startInput(et);
		});
		return et;
	}

	@Override
	public boolean setTextInput(String text) {
		if ((editText == null) || !isInputActive()) return false;
		editText.setText(text);
		stopInput();
		return true;
	}

	@Override
	public boolean onKeyUp(int keyCode, KeyEvent keyEvent) {
		MainActivityDelegate d = delegate.peek();
		if (d == null) return super.onKeyUp(keyCode, keyEvent);

		if (d.getPrefs().useDpadCursor(d)) {
			if (CursorDirection.of(keyCode) != null) {
				Cursor c = (Cursor) findViewById(R.id.cursor);
				if (c != null) c.delayedHide();
				return true;
			}
			switch (keyCode) {
				case KEYCODE_BACK -> {
					Cursor c = (Cursor) findViewById(R.id.cursor);
					if ((c != null) && c.ignoreBack) {
						c.ignoreBack = false;
						return true;
					}
				}
				case KEYCODE_DPAD_CENTER -> {
					Cursor c = (Cursor) findViewById(R.id.cursor);
					if ((c != null) && c.isFocused()) return c.click();
				}
			}
		}

		return d.onKeyUp(keyCode, keyEvent, super::onKeyUp);
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent keyEvent) {
		MainActivityDelegate d = delegate.peek();
		if (d == null) return super.onKeyDown(keyCode, keyEvent);
		if (!d.getPrefs().useDpadCursor(d)) return d.onKeyDown(keyCode, keyEvent, super::onKeyDown);

		CursorDirection direction = CursorDirection.of(keyCode);
		if (direction == null && keyCode != KEYCODE_BACK && keyCode != KEYCODE_DPAD_CENTER)
			return d.onKeyDown(keyCode, keyEvent, super::onKeyDown);

		if ((keyCode == KEYCODE_DPAD_UP || keyCode == KEYCODE_DPAD_DOWN) &&
				d.getActiveMenu() instanceof View menu) {
			View target = menu.focusSearch(keyCode == KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN);
			if (target != null) {
				target.requestFocus();
				return true;
			}
		}

		if (!(findViewById(R.id.main_activity) instanceof ViewGroup screen))
			return d.onKeyDown(keyCode, keyEvent, super::onKeyDown);
		Cursor cursor = screen.findViewById(R.id.cursor);
		if (direction == null) {
			if (cursor == null || (keyCode == KEYCODE_BACK && cursor.isFocused()))
				return d.onKeyDown(keyCode, keyEvent, super::onKeyDown);
			if (keyCode == KEYCODE_BACK) cursor.ignoreBack = true;
		}

		int w = screen.getWidth();
		int h = screen.getHeight();

		if (cursor == null) {
			cursor = new Cursor(d, (int) (Math.min(w, h) * 0.05f));
			screen.addView(cursor);
			cursor.show(w / 2f, h / 2f);
		} else if (!cursor.isVisible()) {
			cursor.show(cursor.getX(), cursor.getY());
		} else if (direction != null) {
			cursor.move(direction);
		} else {
			cursor.focusAt(screen, cursor.getX(), cursor.getY());
		}

		return true;
	}

	@Override
	public boolean onKeyLongPress(int keyCode, KeyEvent keyEvent) {
		MainActivityDelegate d = delegate.peek();
		return (d != null) ? d.onKeyLongPress(keyCode, keyEvent, super::onKeyLongPress) :
				super.onKeyLongPress(keyCode, keyEvent);
	}

	private static final class Cursor extends AppCompatImageView
			implements View.OnClickListener, View.OnLongClickListener {
		private final MainActivityDelegate activity;
		private final Runnable repeat = this::step;
		private final Runnable hide = () -> {
			stop();
			MediaItemListView.focusActive(getContext(), null);
		};
		private CursorDirection direction;
		private boolean ignoreBack;
		private int accel;
		private long lastMove;

		Cursor(MainActivityDelegate d, int size) {
			super(d.getContext());
			activity = d;
			setId(R.id.cursor);
			setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
			setLayoutParams(new ConstraintLayout.LayoutParams(size, size));
			setImageDrawable(AppCompatResources.getDrawable(d.getContext(), R.drawable.cursor));
			setOnClickListener(this);
			setOnLongClickListener(this);

			Drawable transparent = new ColorDrawable(Color.TRANSPARENT);
			StateListDrawable bg = new StateListDrawable();
			bg.addState(new int[]{android.R.attr.state_focused}, transparent);
			bg.addState(new int[]{}, transparent);
			setBackground(bg);
		}

		boolean isVisible() {
			return getVisibility() == VISIBLE;
		}

		@Override
		public void onClick(View v) {
			click();
		}

		boolean click() {
			delayedHide();
			float x = getX();
			float y = getY();
			OverlayMenu m = activity.getActiveMenu();
			if ((m instanceof ViewGroup v) && click(v, x - v.getX(), y - v.getY())) return true;
			click(screen(), x, y);
			return true;
		}

		private boolean click(ViewGroup parent, float cursorX, float cursorY) {
			for (int i = 0, n = parent.getChildCount(); i < n; i++) {
				View v = parent.getChildAt(i);
				if (v.getVisibility() != VISIBLE) continue;
				float x = cursorX - v.getX();
				if ((x > 0) && (x < v.getWidth())) {
					float y = cursorY - v.getY();
					if ((y >= 0) && (y < v.getHeight())) {
						if (v instanceof WebView) {
							touch(v, x, y, true);
							return true;
						}
						if (v instanceof VideoView) {
							touch(v, x, y, false);
							return true;
						}
						if (v.isClickable()) {
							v.performClick();
							v.requestFocus();
							activity.post(this::requestFocus);
							return true;
						}

						if ((v instanceof ViewGroup vg) && click(vg, x, y)) return true;
						touch(v, x, y, false);
						return true;
					}
				}
			}
			return false;
		}

		private void touch(View v, float x, float y, boolean clearFocus) {
			long time = SystemClock.uptimeMillis();
			MotionEvent down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0);
			if (clearFocus) {
				clearFocus();
				setVisibility(GONE);
			}
			v.dispatchTouchEvent(down);
			down.recycle();
			activity.postDelayed(() -> {
				if (!isAttachedToWindow() || !v.isAttachedToWindow()) return;
				MotionEvent up = MotionEvent.obtain(time, time + 100, MotionEvent.ACTION_UP, x, y, 0);
				v.dispatchTouchEvent(up);
				up.recycle();
				if (!clearFocus) activity.post(this::requestFocus);
			}, 100);
		}

		@Override
		public boolean onLongClick(View v) {
			delayedHide();
			longClick(screen(), getX(), getY());
			return true;
		}

		private void longClick(ViewGroup parent, float cursorX, float cursorY) {
			for (int i = 0, n = parent.getChildCount(); i < n; i++) {
				View v = parent.getChildAt(i);
				if (v.getVisibility() != VISIBLE) continue;
				float x = cursorX - v.getX();
				if ((x > 0) && (x < v.getWidth())) {
					float y = cursorY - v.getY();
					if ((y >= 0) && (y < v.getHeight())) {
						if (v.isLongClickable()) {
							v.performLongClick();
							activity.post(this::requestFocus);
							return;
						}
						if (v instanceof ViewGroup vg) longClick(vg, x, y);
						return;
					}
				}
			}
		}

		void delayedHide() {
			removeCallbacks(repeat);
			removeCallbacks(hide);
			postDelayed(hide, 5000);
		}

		void stop() {
			removeCallbacks(repeat);
			removeCallbacks(hide);
			ignoreBack = false;
			lastMove = 0;
			clearFocus();
			setVisibility(GONE);
		}

		@Override
		protected void onDetachedFromWindow() {
			stop();
			super.onDetachedFromWindow();
		}

		void show(float cursorX, float cursorY) {
			removeCallbacks(hide);
			setVisibility(VISIBLE);
			setX(cursorX);
			setY(cursorY);
		}

		void move(CursorDirection direction) {
			removeCallbacks(hide);
			removeCallbacks(repeat);
			this.direction = direction;
			step();
		}

		private void step() {
			ViewGroup parent = screen();
			if (parent == null || !isVisible() || !isAttachedToWindow()) return;
			long now = SystemClock.uptimeMillis();
			accel = lastMove != 0 && now - lastMove < 200 ? accel + 1 : 1;
			lastMove = now;
			int w = parent.getWidth(), h = parent.getHeight();
			float step = (int) (Math.min(w, h) * 0.05f) / 3f;
			float x = Math.max(0, Math.min(w - step, getX() + step * direction.dx * accel));
			float y = Math.max(0, Math.min(h - step, getY() + step * direction.dy * accel));
			if (direction == CursorDirection.UP && getY() == 0) scroll(true);
			else if (direction == CursorDirection.DOWN && getY() >= h - getHeight()) scroll(false);
			focusAt(parent, x, y);
			setX(x);
			setY(y);
			postDelayed(repeat, 50);
		}

		private void focusAt(ViewGroup screen, float x, float y) {
			View fb = screen.findViewById(R.id.floating_button);
			if (fb != null && fb.isShown() && x >= fb.getX() && x < fb.getX() + fb.getWidth() &&
					y >= fb.getY() && y < fb.getY() + fb.getHeight() && fb.requestFocus()) return;
			requestFocus();
		}

		private void scroll(boolean up) {
			ActivityFragment f = activity.getActiveFragment();
			if (f == null) return;
			View root = f.getView();
			if (root instanceof ViewGroup vg) scroll(up, vg);
		}

		private boolean scroll(boolean up, View v) {
			if (v instanceof RecyclerView rv) {
				if (!(rv.getLayoutManager() instanceof LinearLayoutManager lm)) return false;
				int pos = lm.findFirstVisibleItemPosition();
				if (up) {
					if (pos > 0) lm.scrollToPositionWithOffset(pos - 1, 0);
				} else {
					if (pos < lm.getItemCount() - 1) lm.scrollToPositionWithOffset(pos + 1, 0);
				}
				return true;
			} else if (v instanceof WebView wv) {
				if (up) wv.pageUp(false);
				else wv.pageDown(false);
				return true;
			} else if (v instanceof ViewGroup vg) {
				for (int i = 0, n = vg.getChildCount(); i < n; i++) {
					if (scroll(up, vg.getChildAt(i))) return true;
				}
			}
			return false;
		}

		private ViewGroup screen() {
			return (ViewGroup) getParent();
		}
	}
}
