package com.chatbal;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plain-string parsing, kept free of Minecraft classes. */
final class ChatText {
	/** Where a sender's name sits in a line. {@code end} is the index just after it. */
	record Name(String name, int end) {}

	/** A balance reported by /bal. {@code name} is null for your own ("You have $ ..."). */
	record Balance(String name, String amount) {}

	// Java names are 3-16 characters; Bedrock players carry a leading dot.
	private static final Pattern NAME = Pattern.compile("(?<![A-Za-z0-9_.])\\.?[A-Za-z0-9_]{2,16}(?![A-Za-z0-9_])");

	private static final String AMOUNT = "\\$ ?([0-9](?:[0-9,.]*[0-9])?(?: ?[KMBTQ])?)\\.?";

	// "Steve sent you a teleport request" has no ':' but still starts with a name.
	private static final Pattern REQUEST = Pattern.compile(
			"^[^A-Za-z0-9_.:]*(\\.?[A-Za-z0-9_]{2,16}) sent you an? [A-Za-z ]*request");

	// Change these two if DonutSMP words its /bal reply differently.
	private static final Pattern OTHER_BALANCE =
			Pattern.compile("^[^A-Za-z0-9_.:]*(\\.?[A-Za-z0-9_]{2,16}) has " + AMOUNT + "$");
	private static final Pattern OWN_BALANCE = Pattern.compile("^[^A-Za-z0-9_.:]*You have " + AMOUNT + "$");

	private ChatText() {}

	/** Removes old-style colour codes (the section sign plus one character). */
	static String strip(String raw) {
		return raw.replaceAll("\u00a7.", "");
	}

	/** Finds the name in a teleport request, or the one closest to the first ':' or '\u00bb'; else null. */
	static Name findSender(String plain, Predicate<String> isPlayer) {
		Matcher request = REQUEST.matcher(plain);
		if (request.find()) return new Name(request.group(1), request.end(1));

		int colon = plain.indexOf(':');
		int arrow = plain.indexOf('\u00bb');
		int separator = colon < 0 ? arrow : arrow < 0 ? colon : Math.min(colon, arrow);
		if (separator < 0 || separator > 64) return null;

		Name found = null;
		Matcher matcher = NAME.matcher(plain.substring(0, separator));
		while (matcher.find()) {
			if (isPlayer.test(matcher.group())) found = new Name(matcher.group(), matcher.end());
		}
		return found;
	}

	static Balance parseBalance(String plain) {
		String line = plain.strip();
		Matcher own = OWN_BALANCE.matcher(line);
		if (own.matches()) return new Balance(null, own.group(1));
		Matcher other = OTHER_BALANCE.matcher(line);
		if (other.matches()) return new Balance(other.group(1), other.group(2));
		return null;
	}

	/** Converts a position in the stripped text to a position in the raw text. */
	static int rawIndex(String raw, int plainIndex) {
		int i = 0;
		int seen = 0;
		while (i < raw.length() && seen < plainIndex) {
			if (raw.charAt(i) == '\u00a7' && i + 1 < raw.length()) {
				i += 2;
			} else {
				i++;
				seen++;
			}
		}
		return i;
	}

	/** The colour codes still in effect at the end of {@code raw}, so split text keeps its colour. */
	static String activeCodes(String raw) {
		StringBuilder codes = new StringBuilder();
		for (int i = 0; i + 1 < raw.length(); i++) {
			if (raw.charAt(i) != '\u00a7') continue;
			char code = Character.toLowerCase(raw.charAt(i + 1));
			// A colour or reset clears earlier formatting.
			if ("0123456789abcdefr".indexOf(code) >= 0) codes.setLength(0);
			codes.append('\u00a7').append(code);
			i++;
		}
		return codes.toString();
	}
}
