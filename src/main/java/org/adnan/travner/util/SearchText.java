package org.adnan.travner.util;

import java.util.regex.Pattern;

/**
 * Turns user search input into a safe literal for MongoDB {@code $regex}
 * ("contains", case-insensitive via the query's {@code $options: 'i'}).
 * Without escaping, input like {@code (a+)+$} runs as a pattern: it changes
 * what matches and can burn database CPU through catastrophic backtracking.
 */
public final class SearchText {

    /** Longer queries are truncated; nobody searches with more than this. */
    public static final int MAX_LENGTH = 100;

    private static final Pattern REGEX_METACHARACTERS = Pattern.compile("[\\\\.^$|?*+()\\[\\]{}\\-/#&~<>=!:,]");

    private SearchText() {
    }

    public static String literal(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.strip();
        if (trimmed.length() > MAX_LENGTH) {
            trimmed = trimmed.substring(0, MAX_LENGTH);
        }
        return REGEX_METACHARACTERS.matcher(trimmed).replaceAll("\\\\$0");
    }
}
