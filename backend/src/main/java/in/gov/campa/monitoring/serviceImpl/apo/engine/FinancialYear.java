package in.gov.campa.monitoring.serviceImpl.apo.engine;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Indian financial year "YYYY-YYYY" (April to March). Activity age is pure financial-year arithmetic on the original
 * (YEAR 0) and the selected reference year; it never depends on insertion, sync or server calendar dates.
 */
public record FinancialYear(int startYear) implements Comparable<FinancialYear> {
    private static final Pattern FY = Pattern.compile("^\\s*(\\d{4})\\s*-\\s*(\\d{2}|\\d{4})\\s*$");

    public FinancialYear {
        if (startYear < 1900 || startYear > 2999) throw new IllegalArgumentException("Financial year out of range: " + startYear);
    }

    /** Parses "2025-2026" (also accepts "2025-26"); the end year must be start + 1. */
    public static FinancialYear parse(String value) {
        if (value == null) throw new IllegalArgumentException("Financial year is required");
        Matcher m = FY.matcher(value);
        if (!m.matches()) throw new IllegalArgumentException("Financial year must look like 2025-2026: " + value);
        int start = Integer.parseInt(m.group(1));
        String endText = m.group(2);
        int end = endText.length() == 2 ? (start / 100) * 100 + Integer.parseInt(endText) : Integer.parseInt(endText);
        if (endText.length() == 2 && end <= start) end += 100;
        if (end != start + 1) throw new IllegalArgumentException("Financial year end must follow its start: " + value);
        return new FinancialYear(start);
    }

    /** Null-safe parse for source data: malformed values yield null (the record is skipped and counted). */
    public static FinancialYear tryParse(String value) {
        try {
            return value == null || value.isBlank() ? null : parse(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Activity Age = Reference FY start year - Original FY start year (YEAR 0 = original year; negative = future). */
    public static int age(FinancialYear original, FinancialYear reference) {
        return reference.startYear - original.startYear;
    }

    public FinancialYear plusYears(int years) {
        return new FinancialYear(startYear + years);
    }

    @Override
    public int compareTo(FinancialYear o) {
        return Integer.compare(startYear, o.startYear);
    }

    @Override
    public String toString() {
        return startYear + "-" + (startYear + 1);
    }
}
