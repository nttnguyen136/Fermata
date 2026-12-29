package me.aap.fermata.addon.web;

import static me.aap.fermata.addon.web.WebBrowserAddon.EXCEPTIONS;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.Arrays;

final class DomainExceptions {
	static void show(Context context, WebBrowserAddon addon) {
		var names = new ArrayList<>(Arrays.asList(addon.getStringArrayPref(EXCEPTIONS)));
		String[] rows = new String[names.size()];
		for (int i = 0; i < rows.length; i++) {
			rows[i] = context.getString(R.string.remove_domain, names.get(i));
		}
		new AlertDialog.Builder(context).setTitle(R.string.domain_exceptions)
				.setItems(rows, (dialog, index) -> {
					names.remove(index);
					addon.applyStringArrayPref(EXCEPTIONS, names.toArray(new String[0]));
					show(context, addon);
				})
				.setPositiveButton(R.string.add_domain, (dialog, which) -> add(context, addon))
				.setNegativeButton(android.R.string.cancel, null).show();
	}

	private static void add(Context context, WebBrowserAddon addon) {
		EditText input = new EditText(context);
		input.setHint("example.com");
		input.setSingleLine();
		input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
		AlertDialog dialog = new AlertDialog.Builder(context).setTitle(R.string.add_domain)
				.setMessage(R.string.domain_hint).setView(input)
				.setPositiveButton(android.R.string.ok, null)
				.setNegativeButton(android.R.string.cancel, null).show();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
			String name = WebNavigation.normalize(input.getText().toString());
			if (name == null || addon.navigation().allows("https://" + name)) {
				input.setError(context.getString(name == null ? R.string.invalid_domain : R.string.domain_exists));
				return;
			}
			var names = new ArrayList<>(Arrays.asList(addon.getStringArrayPref(EXCEPTIONS)));
			names.add(name);
			addon.applyStringArrayPref(EXCEPTIONS, names.toArray(new String[0]));
			dialog.dismiss();
			show(context, addon);
		});
	}
}
