package me.aap.fermata.addon.web;

import static android.view.KeyEvent.KEYCODE_DPAD_CENTER;
import static android.view.KeyEvent.KEYCODE_ENTER;
import static android.view.KeyEvent.KEYCODE_NUMPAD_ENTER;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.LEFT;
import static java.util.Objects.requireNonNull;
import static me.aap.fermata.util.Utils.dynCtx;

import android.content.Context;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;

import androidx.constraintlayout.widget.ConstraintLayout;

import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class WebToolBarMediator implements ToolBarView.Mediator {
	private static final WebToolBarMediator instance = new WebToolBarMediator();

	public static WebToolBarMediator getInstance() {
		return instance;
	}

	@Override
	public void enable(ToolBarView tb, ActivityFragment f) {
		dynCtx(f.requireContext());
		WebBrowserFragment b = (WebBrowserFragment) f;
		boolean phone = b.getActivityDelegate().usesPhoneNavigation();
		EditText t = createAddress(tb, b, phone);
		String url = b.getUrl();
		if (url != null) t.setText(url);
		addView(tb, t, R.id.browser_addr, LEFT);
		ImageButton forward = addButton(tb, R.drawable.forward, v ->
				requireNonNull(b.getWebView()).goForward(), R.id.browser_forward, LEFT);
		ImageButton back = addButton(tb, me.aap.utils.R.drawable.back, v ->
				requireNonNull(b.getWebView()).goBack(), me.aap.utils.R.id.tool_bar_back_button, LEFT);
		if (phone) {
			ImageButton reload = addButton(tb, me.aap.fermata.R.drawable.refresh,
					v -> {
						FermataWebView web = b.getWebView();
						if (web != null) web.reload();
					}, R.id.browser_reload);
			configurePhoneButton(reload, me.aap.fermata.R.string.refresh);
		} else {
			addButton(tb, R.drawable.clear, v -> t.setText(""), R.id.browser_addr_clear);
		}
		ImageButton bookmarks = addButton(tb, me.aap.fermata.R.drawable.bookmark_filled, v ->
				onBookmarksButtonClick(b), me.aap.fermata.R.id.bookmarks);
		if (phone) {
			configurePhoneButton(back, R.string.browser_back);
			configurePhoneButton(forward, R.string.browser_next);
			configurePhoneButton(bookmarks, me.aap.fermata.R.string.bookmarks);
		}
		FermataWebView wv = b.getWebView();
		setButtonsVisibility(tb, (wv != null) && wv.canGoBack(), (wv != null) && wv.canGoForward());
		ToolBarView.Mediator.super.enable(tb, f);
	}

	private void configurePhoneButton(ImageButton button, int label) {
		Context context = button.getContext();
		ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) button.getLayoutParams();
		lp.width = UiUtils.toIntPx(context, 48);
		lp.dimensionRatio = null;
		button.setLayoutParams(lp);
		button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		button.setContentDescription(context.getText(label));
	}

	private void onBookmarksButtonClick(WebBrowserFragment f) {
		f.getActivityDelegate().getToolBarMenu().show(f::bookmarksMenu);
	}

	public void setAddress(ToolBarView tb, String addr) {
		EditText et = tb.findViewById(R.id.browser_addr);
		if ((et != null) && (!et.hasFocus() || !MainActivityDelegate.get(tb.getContext()).usesPhoneNavigation()))
			et.setText(addr);
	}

	public void setButtonsVisibility(ToolBarView tb, boolean back, boolean forward) {
		View backButton = tb.findViewById(me.aap.utils.R.id.tool_bar_back_button);
		View forwardButton = tb.findViewById(R.id.browser_forward);
		if (backButton != null) backButton.setVisibility(back ? VISIBLE : GONE);
		if (forwardButton != null) forwardButton.setVisibility(forward ? VISIBLE : GONE);
	}

	private EditText createAddress(ToolBarView tb, WebBrowserFragment f, boolean phone) {
		EditText t = createEditText(tb);
		ConstraintLayout.LayoutParams lp = setLayoutParams(t, 0, WRAP_CONTENT);
		lp.horizontalWeight = 2;
		lp.setMarginStart(UiUtils.toIntPx(tb.getContext(), 8));
		t.setBackgroundResource(me.aap.fermata.R.drawable.toolbar_field);
		t.setOnKeyListener((v, keyCode, event) -> onKey(f, t, keyCode, event));
		t.setMaxLines(1);
		t.setSingleLine(true);
		if (phone) {
			int padding = UiUtils.toIntPx(tb.getContext(), 12);
			t.setPaddingRelative(padding, t.getPaddingTop(), padding, t.getPaddingBottom());
			t.setMinHeight(UiUtils.toIntPx(tb.getContext(), 44));
			t.setHint(R.string.browser_address_hint);
			t.setSelectAllOnFocus(true);
			t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
			t.setImeOptions(EditorInfo.IME_ACTION_GO);
			t.setOnEditorActionListener((v, id, event) -> {
				if ((id != EditorInfo.IME_ACTION_GO) || (event != null)) return false;
				submitAddress(f, t);
				return true;
			});
		}
		return t;
	}

	private boolean onKey(WebBrowserFragment f, EditText text, int keyCode, KeyEvent event) {
		if (event.getAction() != KeyEvent.ACTION_DOWN) return false;

		switch (keyCode) {
			case KEYCODE_DPAD_CENTER:
			case KEYCODE_ENTER:
			case KEYCODE_NUMPAD_ENTER:
				if (f.getActivityDelegate().usesPhoneNavigation()) submitAddress(f, text);
				else f.loadUrl(text.getText().toString());
				return true;
			default:
				return UiUtils.dpadFocusHelper(text, keyCode, event);
		}
	}

	private void submitAddress(WebBrowserFragment fragment, EditText text) {
		String address = text.getText().toString();
		if (address.trim().isEmpty()) return;
		InputMethodManager keyboard = (InputMethodManager) text.getContext()
				.getSystemService(Context.INPUT_METHOD_SERVICE);
		if (keyboard != null) keyboard.hideSoftInputFromWindow(text.getWindowToken(), 0);
		text.clearFocus();
		fragment.openAddress(address);
	}
}
