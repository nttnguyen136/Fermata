package me.aap.fermata.addon.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WebNavigationTest {
	private static final String HOME = "https://m.youtube.com/";
	private static final String LOGIN = "https://accounts.google.com/ServiceLogin?service=youtube";
	private final WebNavigation policy = new WebNavigation(new String[]{"youtube.com", "youtu.be"},
			new String[]{"example.org"});

	@Test
	public void allowsAppAndExceptionSubdomains() {
		for (String url : new String[]{HOME, "https://YOUTUBE.COM.:443/watch?v=a",
				"https://youtu.be/123", "http://music.youtube.com/q?q=a b",
				"https://example.org", "https://media.example.org/embed"}) {
			assertTrue(url, policy.allows(url));
		}
	}

	@Test
	public void blocksLookalikesAndNonWebLinks() {
		for (String url : new String[]{"https://notyoutube.com", "https://youtube.com.evil.test",
				"https://youtube.com@evil.test", "https://evil.test\\@youtube.com",
				"https://evil.test?next=https://youtube.com/", "https://fakeexample.org",
				"intent://youtube.com", "javascript:alert(1)", "data:text/html,hi", "file:///abc",
				"https:///youtube.com", "https://youtube.com:99999", "", null}) {
			assertFalse(url, policy.allows(url));
		}
	}

	@Test
	public void validatesExceptionInput() {
		assertEquals("example.org", WebNavigation.normalize(" Example.ORG. "));
		assertEquals("xn--bcher-kva.de", WebNavigation.normalize("bücher.de"));
		for (String value : new String[]{"", "com", "*.example.org", "example.org/path", "-bad.org",
				"example..org", "https://example.org", "127.0.0.1", "name@example.org"}) {
			assertNull(value, WebNavigation.normalize(value));
		}
	}

	@Test
	public void loginOnlyFromAppUntilReturnAndNeverRestorable() {
		assertFalse(policy.allowsRequest(LOGIN));
		assertFalse(policy.navigate("https://example.org", LOGIN, true));
		assertFalse(policy.navigate(HOME, LOGIN, false));
		assertFalse(policy.navigate(HOME, "https://accounts.google.com/profile", true));
		assertTrue(policy.navigate(HOME, LOGIN, true));
		assertFalse(policy.allows(LOGIN));
		assertTrue(policy.allowsRequest("https://accounts.google.com/challenge"));
		assertFalse(policy.allowsRequest("http://accounts.google.com/challenge"));
		assertFalse(policy.allowsRequest("https://accounts.google.com.evil.test/"));
		assertTrue(policy.navigate(LOGIN, HOME, true));
		assertFalse(policy.allowsRequest(LOGIN));
	}
}
