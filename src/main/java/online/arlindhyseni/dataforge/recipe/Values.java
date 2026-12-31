package online.arlindhyseni.dataforge.recipe;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;

/** Reads values the way people write them: "1.234,50 €", "3/2/2027" or "Yes". */
public final class Values {
    private Values() {}

    private static final Pattern CURRENCY = Pattern.compile("^(?:[€$£]|EUR|USD|GBP|CHF|ALL)|(?:[€$£%]|EUR|USD|GBP|CHF|ALL)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00a0\\u202f]+");
    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d{1,2})?");
    private static final Pattern MAYBE_DATE = Pattern.compile("(\\d{1,4}[-./ ].*\\d.*|[A-Za-z]{3,9} \\d{1,2}, \\d{4})");
    /** Words that people write into a cell when they mean that there is nothing. */
    private static final Set<String> NOTHING = Set.of("n/a", "na", "null", "none", "nil", "-", "--", "—", "?", "unknown", "#n/a", "nan", "not available", "s'ka", "ska");
    public static boolean isNothing(String text) { return text.length() < 16 && NOTHING.contains(text.strip().toLowerCase(Locale.ROOT)); }
    private static final Set<String> YES = Set.of("yes", "true", "1", "y", "po"), NO = Set.of("no", "false", "0", "n", "jo");

    /** The day comes before the month, as in most of Europe. "uuuu" with the strict style refuses days like 31 February. */
    private static final List<DateTimeFormatter> DATES = java.util.stream.Stream.of("uuuu-MM-dd", "d.M.uuuu", "d/M/uuuu", "d-M-uuuu", "uuuu/M/d", "d MMM uuuu", "d MMMM uuuu", "MMM d, uuuu")
            .map(pattern -> new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)).toList();

    /** Null when the text is not such a value. */
    public static Object read(String text, Type type) {
        return switch (type) {
            case TEXT -> text;
            case NUMBER -> number(text);
            case DATE -> date(text);
            case TIME -> time(text);
            case YES_NO -> YES.contains(text.toLowerCase(Locale.ROOT)) ? Boolean.TRUE : NO.contains(text.toLowerCase(Locale.ROOT)) ? Boolean.FALSE : null;
        };
    }

    static BigDecimal number(String text) {
        var plain = SPACES.matcher(CURRENCY.matcher(text.strip()).replaceAll("")).replaceAll("").replace("'", "");
        int dot = plain.lastIndexOf('.'), comma = plain.lastIndexOf(',');
        if (dot >= 0 && comma >= 0) {
            // The later one separates the cents: 1,234.50 or 1.234,50.
            plain = dot > comma ? plain.replace(",", "") : plain.replace(".", "").replace(',', '.');
        } else if (comma >= 0) {
            // "1,234" and "1,234,567" are thousands. "12,5" and "0,125" are not.
            plain = plain.matches("[+-]?[1-9]\\d{0,2}(,\\d{3})+") ? plain.replace(",", "") : plain.replace(',', '.');
        } else if (plain.matches("[+-]?\\d{1,3}(\\.\\d{3}){2,}")) {
            plain = plain.replace(".", "");
        }
        return plain.length() <= 40 && NUMBER.matcher(plain).matches() ? new BigDecimal(plain) : null;
    }

    static LocalDate date(String text) {
        var plain = text.strip();
        // Most texts are no dates, and trying all ways costs time.
        if (!MAYBE_DATE.matcher(plain).matches()) return null;
        if (plain.length() < 6 || plain.length() > 40) return null;
        for (var format : DATES) {
            try { return LocalDate.parse(plain, format); } catch (DateTimeParseException ignored) { /* The next way to write it. */ }
        }
        var time = time(plain);
        return time == null ? null : time.toLocalDate();
    }

    static OffsetDateTime time(String text) {
        var plain = text.strip().replaceFirst("^(\\d{4}-\\d{2}-\\d{2}) ", "$1T");
        if (plain.length() < 16 || plain.charAt(10) != 'T') return null;
        try { return OffsetDateTime.parse(plain).withOffsetSameInstant(ZoneOffset.UTC); } catch (DateTimeParseException ignored) { /* Perhaps it has no time zone. */ }
        try { return LocalDateTime.parse(plain).atOffset(ZoneOffset.UTC); } catch (DateTimeParseException ignored) { return null; }
    }
}
