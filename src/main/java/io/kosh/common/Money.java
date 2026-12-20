package io.kosh.common;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

/** Human-readable amounts for error messages: Money.format(42000, "INR") -> "INR 420.00". */
public final class Money {
    private Money() {}

    /** For people: 4250000, "INR" -> "₹42,500.00" (Indian digit grouping); 1999, "USD" -> "$19.99". */
    public static String display(long minor, String currency) {
        String sign = minor < 0 ? "-" : "";
        long abs = Math.abs(minor);
        String whole = Long.toString(abs / 100);
        String grouped;
        if ("INR".equals(currency) && whole.length() > 3) {
            String head = whole.substring(0, whole.length() - 3);
            StringBuilder sb = new StringBuilder();
            for (int i = head.length(); i > 0; i -= 2) {
                sb.insert(0, head, Math.max(0, i - 2), i);
                if (i - 2 > 0) sb.insert(0, ',');
            }
            grouped = sb + "," + whole.substring(whole.length() - 3);
        } else {
            grouped = String.format(Locale.ENGLISH, "%,d", abs / 100);
        }
        String symbol = switch (currency) { case "INR" -> "₹"; case "USD" -> "$"; default -> currency + " "; };
        return sign + symbol + grouped + String.format(Locale.ENGLISH, ".%02d", abs % 100);
    }

    public static String format(long minor, String currency) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.ENGLISH);
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return currency + " " + nf.format(BigDecimal.valueOf(minor).movePointLeft(2));
    }
}
