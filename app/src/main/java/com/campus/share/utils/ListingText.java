package com.campus.share.utils;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Text and price normalization shared by listing search screens. */
public final class ListingText {
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_DIGITS = Pattern.compile("[^0-9]+");
    private static final Pattern PARENTHETICAL = Pattern.compile("\\s*\\([^)]*\\)");
    private static final Pattern PARENTHESES = Pattern.compile("[()]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi");
    private static final String[] EMPTY_PARTS = new String[0];

    private ListingText() {}

    public static String normalize(String value) {
        if (value == null || value.isEmpty()) return "";
        if (isAscii(value)) {
            return value.toLowerCase(Locale.ROOT).trim();
        }
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(decomposed).replaceAll("")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).trim();
    }

    public static Long priceValue(String value) {
        String normalized = normalize(value);
        if (normalized.contains("mien phi")) return 0L;
        String digits = NON_DIGITS.matcher(normalized).replaceAll("");
        if (digits.isEmpty()) return null;
        try { return Long.parseLong(digits); }
        catch (NumberFormatException ignored) { return null; }
    }

    /**
     * Returns 1-2 uppercase initials from a display name, ignoring trailing parenthetical notes
     * such as "(Chủ nhà)".
     */
    public static String initials(String name) {
        if (name == null || name.isEmpty()) return "";
        String cleaned = name.indexOf('(') >= 0
                ? PARENTHETICAL.matcher(name).replaceAll(" ").trim()
                : name.trim();
        if (cleaned.isEmpty()) {
            cleaned = PARENTHESES.matcher(name).replaceAll(" ").trim();
        }
        String[] parts = cleaned.isEmpty() ? EMPTY_PARTS : WHITESPACE.split(cleaned);
        String first = "";
        String last = "";
        for (String part : parts) {
            String ch = firstAlphaNumeric(part);
            if (!ch.isEmpty()) {
                if (first.isEmpty()) first = ch;
                else last = ch;
            }
        }
        if (first.isEmpty()) return "";
        return (first + last).toUpperCase(VIETNAMESE);
    }

    private static boolean isAscii(String value) {
        for (int i = 0, len = value.length(); i < len; i++) {
            if (value.charAt(i) >= 128) return false;
        }
        return true;
    }

    private static String firstAlphaNumeric(String word) {
        for (int i = 0; i < word.length(); ) {
            int cp = word.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) {
                return new String(Character.toChars(cp));
            }
            i += Character.charCount(cp);
        }
        return "";
    }
}
