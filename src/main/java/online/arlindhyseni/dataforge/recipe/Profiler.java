package online.arlindhyseni.dataforge.recipe;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import online.arlindhyseni.dataforge.recipe.Recipe.Rule;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;

/** Reads a whole file, describes each column and lists what is wrong, with a step or a rule that would solve it. */
public final class Profiler {
    private static final int SAMPLE = 5_000, KNOWN = 20_000, BARS = 12;
    /** A type fits when nearly all cells have it. The others are probably mistakes. */
    private static final double ENOUGH = 0.9;

    public record Value(String text, int count) {}
    public record Bar(String from, String to, int count) {}
    /** "Different" stops at 20,000, and then "isMore" is true. */
    public record Column(String name, Type type, int filled, int different, boolean isMore, List<Value> top, String least, String most, Double average, Double middle, List<Bar> bars, int wrong, List<String> wrongExamples, Personal.Kind personal) {}
    public enum Level { PROBLEM, PERSONAL, HINT }
    /** What was found. At most one of step, rule and hide solves it. Suggested ones are chosen from the start. */
    public record Finding(String kind, Level level, String column, long count, List<String> examples, Step step, Rule rule, boolean hide, boolean suggested) {}
    public record Profile(int rows, List<Column> columns, List<Finding> findings, Quality.Score score) {}

    private static final class Seen {
        Type type;
        int filled, wrong, spaces, nothing, unclear;
        final Map<String, int[]> values = new HashMap<>();
        boolean isMore;
        final List<String> wrongExamples = new ArrayList<>(), spaceExamples = new ArrayList<>();
        final Map<String, Integer> shapes = new HashMap<>();
        double[] numbers = new double[64];
        int numberCount;

        void number(double value) {
            if (numberCount == numbers.length) numbers = Arrays.copyOf(numbers, numberCount * 2);
            numbers[numberCount++] = value;
        }
    }

    private Profiler() {}

    public static Profile of(RawFile file) {
        var headers = file.headers();
        var types = types(file);
        var seen = types.stream().map(type -> { var column = new Seen(); column.type = type; return column; }).toList();
        var quality = new Quality(types);
        var rows = new int[1];
        file.forEachRow(RawFile.MOST_ROWS, (line, cells) -> {
            rows[0]++;
            quality.add(cells);
            for (var index = 0; index < cells.length; index++) look(seen.get(index), cells[index]);
        });
        var columns = new ArrayList<Column>();
        for (var index = 0; index < headers.size(); index++) columns.add(describe(headers.get(index), seen.get(index)));
        return new Profile(rows[0], columns, findings(rows[0], quality.duplicates(), columns, seen), score(file, types, seen, quality));
    }

    /** Empty columns are left out from the start, so they don't count. */
    private static Quality.Score score(RawFile file, List<Type> types, List<Seen> seen, Quality all) {
        if (seen.stream().noneMatch(column -> column.filled == 0)) return all.score();
        var used = java.util.stream.IntStream.range(0, types.size()).filter(index -> seen.get(index).filled > 0).toArray();
        var quality = new Quality(Arrays.stream(used).mapToObj(types::get).toList());
        file.forEachRow(RawFile.MOST_ROWS, (line, cells) -> quality.add(Arrays.stream(used).mapToObj(index -> cells[index]).toArray(String[]::new)));
        return quality.score();
    }

    private static String clean(String cell) { return cell.strip().replaceAll("[\\s\\u00a0]+", " "); }

    static List<Type> types(RawFile file) {
        var fits = file.headers().stream().map(name -> new int[Type.values().length + 1]).toList();
        file.forEachRow(SAMPLE, (line, cells) -> {
            for (var index = 0; index < cells.length; index++) {
                var text = clean(cells[index]);
                if (text.isEmpty() || Values.isNothing(text)) continue;
                var counts = fits.get(index);
                counts[Type.values().length]++;
                for (var type : Type.values()) if (Values.read(text, type) != null) counts[type.ordinal()]++;
            }
        });
        return fits.stream().map(counts -> {
            var filled = counts[Type.values().length];
            // Columns with only 0 and 1 are more often counts than answers.
            if (filled > 0) for (var type : List.of(Type.NUMBER, Type.TIME, Type.DATE, Type.YES_NO)) if (counts[type.ordinal()] >= filled * ENOUGH) return type;
            return Type.TEXT;
        }).toList();
    }

    private static void look(Seen column, String cell) {
        var text = clean(cell);
        if (!text.equals(cell)) { column.spaces++; if (!text.isEmpty() && column.spaceExamples.size() < 3) column.spaceExamples.add(cell); }
        if (text.isEmpty()) return;
        if (Values.isNothing(text)) { column.nothing++; return; }
        column.filled++;
        var count = column.values.get(text);
        if (count != null) count[0]++;
        else if (column.values.size() < KNOWN) column.values.put(text, new int[] {1});
        else column.isMore = true;
        var value = Values.read(text, column.type);
        if (value == null) {
            column.wrong++;
            if (column.wrongExamples.size() < 5 && !column.wrongExamples.contains(text)) column.wrongExamples.add(text.length() > 60 ? text.substring(0, 60) + "…" : text);
            return;
        }
        switch (value) {
            case BigDecimal number -> { column.number(number.doubleValue()); column.shapes.merge(text.matches("-?\\d+(\\.\\d+)?") ? "349.00" : text.matches("-?[\\d.,' ]+") ? "1,234.50" : "€ 349", 1, Integer::sum); }
            case LocalDate day -> {
                column.number(day.toEpochDay());
                column.shapes.merge(Quality.shape(text), 1, Integer::sum);
                if (text.matches("\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{4}") && day.getDayOfMonth() <= 12 && day.getDayOfMonth() != day.getMonthValue()) column.unclear++;
            }
            case OffsetDateTime time -> column.number(time.toEpochSecond());
            default -> { }
        }
    }

    private static Column describe(String name, Seen column) {
        var top = column.values.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<String, int[]> entry) -> -entry.getValue()[0]).thenComparing(Map.Entry::getKey)).limit(6)
                .map(entry -> new Value(entry.getKey(), entry.getValue()[0])).toList();
        var numbers = Arrays.copyOf(column.numbers, column.numberCount);
        Arrays.sort(numbers);
        column.numbers = numbers;
        var isNumber = column.type == Type.NUMBER && numbers.length > 0;
        var sample = column.values.keySet().stream().limit(500).toList();
        return new Column(name, column.type, column.filled, column.values.size(), column.isMore, top,
                numbers.length == 0 ? null : text(numbers[0], column.type), numbers.length == 0 ? null : text(numbers[numbers.length - 1], column.type),
                isNumber ? Arrays.stream(numbers).average().orElseThrow() : null, isNumber ? at(numbers, 0.5) : null,
                bars(numbers, column.type), column.wrong, column.wrongExamples, Personal.find(name, sample, column.type));
    }

    private static double at(double[] sorted, double share) {
        var place = share * (sorted.length - 1);
        var low = (int) place;
        return sorted[low] + (place - low) * (sorted[Math.min(low + 1, sorted.length - 1)] - sorted[low]);
    }

    private static String text(double value, Type type) {
        return switch (type) {
            case DATE -> LocalDate.ofEpochDay((long) Math.floor(value)).toString();
            case TIME -> OffsetDateTime.ofInstant(java.time.Instant.ofEpochSecond((long) Math.floor(value)), ZoneOffset.UTC).toLocalDate().toString();
            default -> new BigDecimal(value).round(new MathContext(12)).stripTrailingZeros().toPlainString();
        };
    }

    private static List<Bar> bars(double[] sorted, Type type) {
        if (sorted.length == 0 || sorted[0] == sorted[sorted.length - 1]) return List.of();
        double least = sorted[0], wide = (sorted[sorted.length - 1] - least) / BARS;
        var counts = new int[BARS];
        for (var value : sorted) counts[Math.min(BARS - 1, (int) ((value - least) / wide))]++;
        var bars = new ArrayList<Bar>();
        for (var index = 0; index < BARS; index++) bars.add(new Bar(limit(least + index * wide, wide, type), limit(least + (index + 1) * wide, wide, type), counts[index]));
        return bars;
    }

    private static String limit(double value, double wide, Type type) {
        return type == Type.NUMBER ? new BigDecimal(value).setScale(Math.clamp(2 - (long) Math.floor(Math.log10(wide)), 0, 6), RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() : text(value, type);
    }

    private static Finding found(String kind, Level level, String column, long count, List<String> examples, Step step, Rule rule, boolean hide, boolean suggested) {
        return new Finding(kind, level, column, count, examples, step, rule, hide, suggested);
    }

    private static List<Finding> findings(int rows, long duplicates, List<Column> columns, List<Seen> seen) {
        var all = new ArrayList<Finding>();
        var nothing = seen.stream().mapToInt(column -> column.nothing).sum();
        if (nothing > 0) all.add(found("NOTHING", Level.PROBLEM, null, nothing, List.of(), new Step(StepKind.BLANK, null, null, null), null, false, true));
        var spaces = seen.stream().mapToInt(column -> column.spaces).sum();
        if (spaces > 0) all.add(found("SPACES", Level.PROBLEM, null, spaces, seen.stream().flatMap(column -> column.spaceExamples.stream()).limit(3).toList(), new Step(StepKind.TRIM, null, null, null), null, false, true));
        if (duplicates > 0) all.add(found("DUPLICATES", Level.PROBLEM, null, duplicates, List.of(), new Step(StepKind.DEDUPE, null, null, null), null, false, true));
        for (var index = 0; index < columns.size(); index++) {
            var column = columns.get(index);
            var details = seen.get(index);
            var name = column.name();
            if (column.filled() == 0) { all.add(found("EMPTY_COLUMN", Level.HINT, name, rows, List.of(), null, null, true, true)); continue; }
            if (column.type() == Type.TEXT) spellings(all, column, details);
            if (column.wrong() > 0) all.add(found("WRONG", Level.PROBLEM, name, column.wrong(), column.wrongExamples(), null, null, false, false));
            if (details.shapes.size() > 1) {
                var others = details.shapes.values().stream().mapToInt(Integer::intValue).sum() - details.shapes.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
                all.add(found("MIXED", Level.PROBLEM, name, others, details.values.keySet().stream().collect(java.util.stream.Collectors.toMap(text -> column.type() == Type.NUMBER ? text.matches("-?\\d+(\\.\\d+)?") ? "a" : text.matches("-?[\\d.,' ]+") ? "b" : "c" : Quality.shape(text), text -> text, (a, b) -> a)).values().stream().filter(text -> Values.read(text, column.type()) != null).sorted().limit(3).toList(), null, null, false, false));
            }
            if (details.unclear > 0) all.add(found("UNCLEAR", Level.HINT, name, details.unclear, List.of(), null, null, false, false));
            var empty = rows - column.filled();
            if (empty > 0 && empty <= rows * 0.05) all.add(found("GAPS", Level.HINT, name, empty, List.of(), null, new Rule(RuleKind.REQUIRED, name, null, null, null), false, false));
            var isKey = rows > 1 && column.filled() == rows && !column.isMore() && column.different() >= rows - duplicates - Math.max(1, rows / 50) && name.toLowerCase(Locale.ROOT).matches(".*\\b(id|no|nr|number|code|order)\\b.*");
            if (isKey) all.add(found("KEY", Level.HINT, name, rows - column.different(), List.of(), null, new Rule(RuleKind.UNIQUE, name, null, null, null), false, true));
            else if (column.type() == Type.NUMBER) outliers(all, name, details.numbers);
            if (column.personal() != null) all.add(found(column.personal().name(), Level.PERSONAL, name, column.filled(), List.of(), new Step(StepKind.MASK, name, null, switch (column.personal()) {
                case EMAIL, IP -> "CODE"; case PHONE, IBAN, CARD -> "LAST"; case NAME -> "INITIALS"; default -> "HIDE";
            }), null, false, false));
            if (rows > 5 && column.filled() == rows && column.different() == 1) all.add(found("CONSTANT", Level.HINT, name, rows, List.of(column.top().getFirst().text()), null, null, true, false));
        }
        all.sort(Comparator.comparing(Finding::level));
        return all;
    }

    /** "Prishtina", "PRISHTINA" and "prishtina" are the same place, and "Prishtna" is probably a mistake. */
    private static void spellings(List<Finding> all, Column column, Seen seen) {
        var ways = new HashMap<String, List<Value>>();
        seen.values.forEach((text, count) -> ways.computeIfAbsent(text.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(new Value(text, count[0])));
        if (ways.size() >= 200 || seen.isMore) return;
        var mixed = ways.values().stream().filter(spellings -> spellings.size() > 1).toList();
        if (!mixed.isEmpty()) {
            var others = mixed.stream().mapToInt(spellings -> spellings.stream().mapToInt(Value::count).sum() - spellings.stream().mapToInt(Value::count).max().orElseThrow()).sum();
            var usual = seen.values.entrySet().stream().max(Comparator.comparingInt(entry -> entry.getValue()[0])).orElseThrow().getKey();
            var style = usual.length() > 1 && usual.equals(usual.toUpperCase(Locale.ROOT)) && !usual.equals(usual.toLowerCase(Locale.ROOT)) ? "UPPER" : usual.equals(usual.toLowerCase(Locale.ROOT)) ? "LOWER" : "TITLE";
            all.add(found("CAPITALS", Level.PROBLEM, column.name(), others, mixed.stream().max(Comparator.comparingInt(List::size)).orElseThrow().stream().map(Value::text).sorted().limit(4).toList(), new Step(StepKind.CASE, column.name(), null, style), null, false, true));
        }
        var totals = ways.entrySet().stream().filter(entry -> entry.getKey().length() >= 5 && !entry.getKey().matches(".*\\d.*"))
                .map(entry -> new Value(entry.getValue().stream().max(Comparator.comparingInt(Value::count)).orElseThrow().text(), entry.getValue().stream().mapToInt(Value::count).sum())).sorted(Comparator.comparingInt(Value::count).thenComparing(Value::text)).toList();
        var number = 0;
        for (var rare : totals) {
            for (var index = totals.size() - 1; index >= 0 && number < 8; index--) {
                var common = totals.get(index);
                if (common.count() < rare.count() * 3 || !isNear(rare.text().toLowerCase(Locale.ROOT), common.text().toLowerCase(Locale.ROOT))) continue;
                all.add(found("SIMILAR", Level.PROBLEM, column.name(), rare.count(), List.of(rare.text(), common.text()), new Step(StepKind.SWAP, column.name(), rare.text(), common.text()), null, false, false));
                number++;
                break;
            }
        }
    }

    /** One letter is different, missing or too much. In long words it can be two. */
    static boolean isNear(String a, String b) { return !a.equals(b) && distance(a, b) <= (Math.min(a.length(), b.length()) >= 8 ? 2 : 1); }

    /** How many letters have to change, after Levenshtein. */
    public static int distance(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 3) return 9;
        var above = new int[b.length() + 1];
        for (var index = 0; index < above.length; index++) above[index] = index;
        for (var row = 1; row <= a.length(); row++) {
            var current = new int[b.length() + 1];
            current[0] = row;
            for (var index = 1; index <= b.length(); index++) current[index] = Math.min(Math.min(current[index - 1], above[index]) + 1, above[index - 1] + (a.charAt(row - 1) == b.charAt(index - 1) ? 0 : 1));
            above = current;
        }
        return above[b.length()];
    }

    /** Far away from the middle half: more than three times its width. */
    private static void outliers(List<Finding> all, String name, double[] sorted) {
        if (sorted.length < 20) return;
        double low = at(sorted, 0.25), high = at(sorted, 0.75), width = high - low;
        if (width <= 0) return;
        double least = low - 3 * width, most = high + 3 * width;
        var far = Arrays.stream(sorted).filter(value -> value < least || value > most).toArray();
        if (far.length == 0 || far.length > sorted.length * 0.02 + 1) return;
        var min = far[0] < least ? round(least, RoundingMode.FLOOR) : null;
        var max = far[far.length - 1] > most ? round(most, RoundingMode.CEILING) : null;
        all.add(found("FAR", Level.PROBLEM, name, far.length, Arrays.stream(far).mapToObj(value -> text(value, Type.NUMBER)).distinct().limit(3).toList(), null, new Rule(RuleKind.RANGE, name, min, max, null), false, false));
    }

    private static BigDecimal round(double value, RoundingMode way) { return new BigDecimal(new BigDecimal(value).round(new MathContext(2, way)).stripTrailingZeros().toPlainString()); }
}
