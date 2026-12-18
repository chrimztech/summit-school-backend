package com.summitschool.hub.security;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Phone numbers are stored however staff typed them ("0977 123 456", "+260977123456", ...).
 * For sign-in we compare digits only, and treat the Zambian local form (0XXXXXXXXX) and the
 * international form (260XXXXXXXXX / +260 / 00260) as the same number.
 */
public final class PhoneNumbers {
    private PhoneNumbers() {}

    /** True when the sign-in identifier should be treated as a phone number rather than an email. */
    public static boolean looksLikePhone(String identifier) {
        return identifier != null && !identifier.contains("@") && identifier.matches("[+0-9 ()\\-.]{6,25}");
    }

    /** Digit-only spellings of the number to match against the digit-only stored phone. */
    public static Set<String> lookupKeys(String raw) {
        Set<String> keys = new LinkedHashSet<>();
        if (raw == null) return keys;
        String digits = raw.replaceAll("\\D", "");
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (digits.length() < 6) return keys;
        keys.add(digits);
        if (digits.startsWith("260") && digits.length() == 12) keys.add("0" + digits.substring(3));
        if (digits.startsWith("0") && digits.length() == 10) keys.add("260" + digits.substring(1));
        return keys;
    }
}
