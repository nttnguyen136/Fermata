package me.aap.fermata.addon.web;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** One policy per WebView. Only the main frame may start a temporary sign-in session. */
final class WebNavigation {
	private static final Pattern DOMAIN = Pattern.compile(
			"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]");
	private final String[] domains;
	private final String[] exceptions;
	private volatile String signInHost;

	WebNavigation(String[] domains, String[] exceptions) {
		this.domains = domains;
		this.exceptions = exceptions;
	}

	static String normalize(String input) {
		try {
			String name = IDN.toASCII(input.trim(), IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
			if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
			return name.length() <= 253 && DOMAIN.matcher(name).matches() ? name : null;
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static String host(String url) {
		if (url == null) return null;
		try {
			// Parse only the authority. WebView also accepts unescaped characters in paths.
			int start = url.indexOf("://");
			if (start < 0) return null;
			int end = start + 3;
			while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
			URI uri = URI.create(url.substring(0, end));
			if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
					|| uri.getRawUserInfo() != null || uri.getHost() == null || uri.getPort() > 65535) return null;
			return normalize(uri.getHost());
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}

	static boolean matches(String host, String... domains) {
		if (host == null) return false;
		for (String domain : domains) {
			if (host.equals(domain) || host.endsWith("." + domain)) return true;
		}
		return false;
	}

	boolean allows(String url) {
		String host = host(url);
		return matches(host, domains) || matches(host, exceptions);
	}

	boolean allowsRequest(String url) {
		String login = signInHost;
		return allows(url) || (login != null && url.startsWith("https://") && login.equals(host(url)));
	}

	void pageStarted(String url) {
		if (allows(url)) signInHost = null;
	}

	boolean navigate(String from, String url, boolean gestureOrRedirect) {
		if (allows(url)) {
			signInHost = null;
			return true;
		}
		if (allowsRequest(url)) return true;
		if (!gestureOrRedirect || from == null || !from.startsWith("https://") ||
				!matches(host(from), domains) || !url.startsWith("https://")) return false;
		String target = host(url);
		if (target == null) return false;
		String path;
		try {
			path = URI.create(url).normalize().getPath();
		} catch (IllegalArgumentException ex) {
			return false;
		}
		boolean login = switch (target) {
			case "accounts.google.com" -> path.equals("/ServiceLogin") || path.startsWith("/signin/") ||
					path.startsWith("/v3/signin/") || path.startsWith("/o/oauth2/");
			case "www.facebook.com" -> (matches("tiktok.com", domains) || matches("fptplay.vn", domains)) &&
					path.matches("/(v[0-9.]+/)?dialog/oauth/?");
			case "id.fpt.vn" -> matches("fptplay.vn", domains) &&
					(path.equals("/login") || path.startsWith("/login/"));
			default -> false;
		};
		if (login) signInHost = target;
		return login;
	}
}
