package com.maraberto.shared.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes text for accent-insensitive and typo-tolerant matching (ADR-014).
 */
public final class TextNormalizer {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private TextNormalizer() {
    }

    /**
     * Applies NFKC normalization, strips diacritics, lowercases in ROOT locale,
     * and collapses whitespace.
     */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String compat = Normalizer.normalize(value, Normalizer.Form.NFKC);
        String decomposed = Normalizer.normalize(compat, Normalizer.Form.NFD);
        String withoutAccents = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        return MULTI_SPACE.matcher(withoutAccents.toLowerCase(Locale.ROOT).trim()).replaceAll(" ");
    }
}
