package me.aap.fermata.ui.activity;

import java.util.regex.Pattern;

import me.aap.fermata.R;

/** Explicit destinations take precedence over the current web tab. */
public enum WebVoice {
	YOUTUBE(R.id.youtube_fragment, R.string.addon_name_youtube, "https://www.youtube.com/results?search_query="),
	TIKTOK(R.id.tiktok_fragment, R.string.addon_name_tiktok, "https://www.tiktok.com/search?q="),
	FPT(R.id.fpt_play_fragment, R.string.addon_name_fpt_play, "https://fptplay.vn/tim-kiem?k="),
	BROWSER(R.id.web_browser_fragment, R.string.voice_google, "https://www.google.com/search?q=");

	final int id, label;
	public final String searchUrl;

	WebVoice(int id, int label, String searchUrl) {
		this.id = id;
		this.label = label;
		this.searchUrl = searchUrl;
	}

	public static WebVoice forTab(int id) {
		for (WebVoice site : values()) if (site.id == id) return site;
		return null;
	}

	private static final String SITE = "(you ?tube|tik ?tok|fpt ?play|google|trình duyệt|browser)";
	private static final Pattern PREFIX = Pattern.compile(
			"^(?:(?:tìm kiếm|tìm|mở|phát|search|open|play) )?(?:(?:trên|on|in) )?" + SITE + "(?: (.+))?$");
	private static final Pattern SUFFIX = Pattern.compile("^(.+) (?:trên|on|in) " + SITE + "$");
	private static final Pattern VERB = Pattern.compile("^(?:tìm kiếm|tìm|mở|phát|search for|search|open|play) +");

	record Request(WebVoice site, String query) {}

	// The command handler has already normalized whitespace and case.
	static Request parse(String text) {
		var suffix = SUFFIX.matcher(text);
		if (suffix.matches()) return new Request(site(suffix.group(2)), stripVerb(suffix.group(1)));
		var prefix = PREFIX.matcher(text);
		if (!prefix.matches()) return null;
		return new Request(site(prefix.group(1)), prefix.group(2) == null ? "" : stripVerb(prefix.group(2)));
	}

	static String stripVerb(String text) {
		return VERB.matcher(text).replaceFirst("");
	}

	private static WebVoice site(String name) {
		return switch (name.replace(" ", "")) {
			case "youtube" -> YOUTUBE;
			case "tiktok" -> TIKTOK;
			case "fptplay" -> FPT;
			default -> BROWSER;
		};
	}
}
