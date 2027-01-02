package com.base13.sudasa.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Amounts of money, kept as whole hundredths so that sums are exact. */
public final class Money {

    private Money() { }

    /** Reads what the user typed, such as 1,25,000 or ₹ 99.50. Nothing typed gives null. */
    public static Long parse(String text) {
        String digits = text == null ? "" : text.replaceAll("[\\s,\\p{Sc}]|(?i)rs\\.?|inr|usd|eur|gbp", "");
        if (digits.isEmpty()) return null;
        if (!digits.matches("\\d{1,13}(\\.\\d{1,2})?")) throw new IllegalArgumentException("Please write an amount like 12500 or 12500.50.");
        return new BigDecimal(digits).movePointRight(2).longValueExact();
    }

    /** With the sign in front, and no decimals when they are zero. Rupees are grouped the Indian way, as in 1,25,000. */
    public static String format(Long hundredths, String sign) {
        if (hundredths == null) return "";
        BigDecimal value = BigDecimal.valueOf(Math.abs(hundredths), 2);
        String whole = value.setScale(0, RoundingMode.DOWN).toPlainString();
        boolean indian = sign.matches("(?i)₹|rs\\.?|inr");
        String grouped = whole.replaceAll(indian ? "(?<=\\d)(?=(\\d\\d)*\\d{3}$)" : "(?<=\\d)(?=(\\d{3})+$)", ",");
        long rest = Math.abs(hundredths) % 100;
        return (hundredths < 0 ? "-" : "") + sign + (sign.matches(".*\\p{L}") ? " " : "") + grouped + (rest == 0 ? "" : "." + (rest < 10 ? "0" : "") + rest);
    }
}
