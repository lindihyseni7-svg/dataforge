package online.arlindhyseni.dataforge.recipe;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;

/**
 * Gives a table a mark from 0 to 100. It has four parts, and each one is a share that can be counted:
 * complete (30): cells with a value, of all cells. Correct (30): cells that fit the type of their column, of the filled ones.
 * Unique (20): rows that were not there before, of all rows. Even (20): cells written like the others of the column, of the filled ones.
 * The same table always gets the same mark.
 */
public final class Quality {
    /** Shares from 0 to 1. The score is rounded down, so 100 means that nothing at all was found. */
    public record Score(int score, double complete, double correct, double unique, double even) {}

    private static final java.time.format.DateTimeFormatter TIME = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'Z'");
    private static final int KNOWN = 2_000;

    private final List<Type> types;
    private long rows, cells, filled, right, uneven, twice;
    private final Set<Long> seen = new HashSet<>();
    /** For each column: how a value was written, and how often. */
    private final List<Map<String, Map<String, Integer>>> ways;

    public Quality(List<Type> types) {
        this.types = types;
        ways = types.stream().map(type -> (Map<String, Map<String, Integer>>) new HashMap<String, Map<String, Integer>>()).toList();
    }

    /** One row of texts, as it is in the file. */
    public void add(String[] row) {
        rows++;
        long first = 17, second = 31;
        for (var index = 0; index < row.length; index++) {
            var plain = row[index].strip().replaceAll("[\\s\\u00a0]+", " ");
            var hash = plain.toLowerCase(Locale.ROOT).hashCode();
            first = first * 1_000_003 + hash;
            second = second * 31 + hash * 7L + plain.length();
            cells++;
            if (plain.isEmpty() || Values.isNothing(plain)) continue;
            filled++;
            if (Values.read(plain, types.get(index)) == null) continue;
            right++;
            if (!plain.equals(row[index])) uneven++;
            else count(index, plain);
        }
        if (!seen.add(first ^ Long.rotateLeft(second, 32))) twice++;
    }

    private void count(int column, String text) {
        var type = types.get(column);
        var known = ways.get(column);
        switch (type) {
            case TEXT -> { if (known.size() < KNOWN) known.computeIfAbsent(text.toLowerCase(Locale.ROOT), key -> new HashMap<>()).merge(text, 1, Integer::sum); }
            // "€1,071.00" between "349.00" and "62.90" is right, but written differently.
            case NUMBER -> { if (!text.matches("-?\\d+(\\.\\d+)?")) uneven++; }
            case DATE, TIME -> known.computeIfAbsent("", key -> new HashMap<>()).merge(shape(text), 1, Integer::sum);
            case YES_NO -> known.computeIfAbsent("", key -> new HashMap<>()).merge(text.toLowerCase(Locale.ROOT).matches("yes|no") ? "yes" : text.toLowerCase(Locale.ROOT).matches("true|false") ? "true" : "other", 1, Integer::sum);
        }
    }

    static String shape(String text) { return text.replaceAll("\\d+", "9").replaceAll("\\p{L}+", "a"); }

    public Score score() {
        long others = uneven;
        // The most common way to write a value is the usual one.
        for (var column : ways) for (var spellings : column.values()) others += spellings.values().stream().mapToInt(Integer::intValue).sum() - spellings.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return score(share(filled, cells), share(right, filled), share(rows - twice, rows), share(right - others, right));
    }

    private static double share(long part, long all) { return all == 0 ? 1 : (double) part / all; }

    private static Score score(double complete, double correct, double unique, double even) {
        return new Score((int) Math.floor(30 * complete + 30 * correct + 20 * unique + 20 * even + 1e-9), complete, correct, unique, even);
    }

    /** The values of the clean table have their types already. */
    public static Score of(List<Type> types, List<Object[]> rows) {
        var quality = new Quality(types);
        for (var row : rows) {
            var texts = new String[row.length];
            for (var index = 0; index < texts.length; index++) texts[index] = switch (row[index]) { case null -> ""; case BigDecimal number -> number.toPlainString(); case Boolean yes -> yes ? "yes" : "no"; case java.time.OffsetDateTime time -> TIME.format(time); default -> row[index].toString(); };
            quality.add(texts);
        }
        return quality.score();
    }

    long duplicates() { return twice; }
}
