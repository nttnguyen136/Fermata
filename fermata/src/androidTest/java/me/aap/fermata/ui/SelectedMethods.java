package me.aap.fermata.ui;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.runner.Description;
import org.junit.runner.manipulation.Filter;

import java.util.Arrays;
import java.util.List;

// Keep the selection in a single Gradle argument without comma-separated runner classes.
public final class SelectedMethods extends Filter {
	private final List<String> methods = Arrays.asList(InstrumentationRegistry.getArguments()
			.getString("sumicarMethods", "").split(":"));

	@Override
	public boolean shouldRun(Description test) {
		if (test.isTest()) return methods.contains(test.getMethodName());
		for (Description child : test.getChildren()) if (shouldRun(child)) return true;
		return false;
	}

	@Override
	public String describe() {
		return methods.toString();
	}
}
