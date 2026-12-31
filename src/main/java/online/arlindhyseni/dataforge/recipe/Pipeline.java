package online.arlindhyseni.dataforge.recipe;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import online.arlindhyseni.dataforge.recipe.Recipe.Rule;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;

/** Cleans one row after the other and counts what each step and each rule did. One pipeline is for one run. */
public final class Pipeline {
    public sealed interface Outcome {}
    /** The values in the order of the kept columns. */
    public record Loaded(Object[] values) implements Outcome {}
    /** A step took the row out, for example because it is a duplicate. */
    public record Removed(String reason) implements Outcome {}
    public record Rejected(String reason) implements Outcome {}

    private final Recipe recipe;
    private final long[] changedBySteps;
    private final long[] rejectedByRules;
    private long rejectedByTypes;
    private final List<Set<String>> seenBySteps = new ArrayList<>();
    private final List<Set<Object>> seenByRules = new ArrayList<>();
    private final int[] stepColumns, ruleColumns;
    /** How each column is hidden at the end, or null. */
    private final String[] masks;
    private final byte[] salt;

    public Pipeline(Recipe recipe) { this(recipe, new byte[0]); }

    /** The salt makes the codes of this dataset different from those of all others. */
    public Pipeline(Recipe recipe, byte[] salt) {
        this.recipe = recipe;
        this.salt = salt;
        masks = new String[recipe.columns().size()];
        recipe.steps().stream().filter(step -> step.kind() == StepKind.MASK).forEach(step -> masks[recipe.indexOf(step.column())] = step.value());
        changedBySteps = new long[recipe.steps().size()];
        rejectedByRules = new long[recipe.rules().size()];
        stepColumns = recipe.steps().stream().mapToInt(step -> step.column() == null ? -1 : recipe.indexOf(step.column())).toArray();
        ruleColumns = recipe.rules().stream().mapToInt(rule -> recipe.indexOf(rule.column())).toArray();
        recipe.steps().forEach(step -> seenBySteps.add(step.kind() == StepKind.DEDUPE ? new HashSet<>() : null));
        recipe.rules().forEach(rule -> seenByRules.add(rule.kind() == RuleKind.UNIQUE ? new HashSet<>() : null));
    }

    /** Changes the cells of the array on the way, so the caller can show them. */
    public Outcome clean(String[] cells) {
        for (var index = 0; index < recipe.steps().size(); index++) {
            var step = recipe.steps().get(index);
            if (step.kind() == StepKind.KEEP) {
                if (!keeps(step, cells[stepColumns[index]])) { changedBySteps[index]++; return new Removed("Filtered out"); }
            } else if (step.kind() == StepKind.DEDUPE) {
                var key = stepColumns[index] < 0 ? String.join("\u001f", cells) : cells[stepColumns[index]];
                // Two empty cells don't say that two rows are the same.
                if (!key.isEmpty() && !seenBySteps.get(index).add(key)) { changedBySteps[index]++; return new Removed("Duplicate"); }
            } else if (step.makes()) {
                var made = step.kind() == StepKind.MATH ? math(cells[recipe.indexOf(step.find())], step.value(), cells[recipe.indexOf(step.other())]) : part(cells[recipe.indexOf(step.find())], step.value());
                if (!made.equals(cells[stepColumns[index]])) { cells[stepColumns[index]] = made; changedBySteps[index]++; }
            } else if (step.kind() != StepKind.MASK) {
                var from = stepColumns[index] < 0 ? 0 : stepColumns[index];
                var to = stepColumns[index] < 0 ? cells.length : from + 1;
                for (var cell = from; cell < to; cell++) {
                    var changed = change(step, cells[cell]);
                    if (!changed.equals(cells[cell])) { cells[cell] = changed; changedBySteps[index]++; }
                }
            }
        }

        var typed = new Object[cells.length];
        for (var index = 0; index < cells.length; index++) {
            var column = recipe.columns().get(index);
            if (cells[index].isBlank()) continue;
            typed[index] = Values.read(cells[index], column.type());
            if (typed[index] == null && column.keep()) {
                rejectedByTypes++;
                return new Rejected(column.label() + ": " + say(index, cells[index]) + " is not " + switch (column.type()) {
                    case NUMBER -> "a number"; case DATE -> "a date"; case TIME -> "a date with a time"; case YES_NO -> "yes or no"; case TEXT -> "a text";
                });
            }
        }

        for (var index = 0; index < recipe.rules().size(); index++) {
            var problem = breaks(recipe.rules().get(index), typed[ruleColumns[index]], seenByRules.get(index), ruleColumns[index]);
            if (problem != null) { rejectedByRules[index]++; return new Rejected(recipe.columns().get(ruleColumns[index]).label() + problem); }
        }

        // Last, because the rules have to see the real values.
        for (var index = 0; index < recipe.steps().size(); index++) {
            var step = recipe.steps().get(index);
            if (step.kind() != StepKind.MASK || typed[stepColumns[index]] == null) continue;
            cells[stepColumns[index]] = Personal.mask(typed[stepColumns[index]].toString(), step.value(), salt);
            typed[stepColumns[index]] = cells[stepColumns[index]];
            changedBySteps[index]++;
        }

        var kept = new ArrayList<Object>();
        for (var index = 0; index < cells.length; index++) if (recipe.columns().get(index).keep()) kept.add(typed[index]);
        return new Loaded(kept.toArray());
    }

    /** A row for the list of problems. What is hidden in the table is hidden there too. */
    public String[] masked(String[] cells) {
        var result = cells.clone();
        for (var index = 0; index < result.length; index++) if (masks[index] != null && !result[index].isBlank()) result[index] = Personal.mask(result[index], masks[index], salt);
        return result;
    }

    private String say(int column, String text) { return masks[column] == null ? "\"" + cut(text) + "\"" : "the value"; }

    private static String math(String left, String how, String right) {
        BigDecimal a = left.isBlank() ? null : Values.number(left), b = right.isBlank() ? null : Values.number(right);
        if (a == null || b == null || how.equals("DIVIDE") && b.signum() == 0) return "";
        var result = switch (how) { case "ADD" -> a.add(b); case "SUBTRACT" -> a.subtract(b); case "MULTIPLY" -> a.multiply(b); default -> a.divide(b, 6, java.math.RoundingMode.HALF_UP); };
        return result.signum() == 0 ? "0" : result.stripTrailingZeros().toPlainString();
    }

    private static String part(String cell, String which) {
        var text = cell.strip();
        if (text.isEmpty()) return "";
        return switch (which) {
            case "FIRST" -> text.split("\\s+")[0];
            case "LAST" -> { var words = text.split("\\s+"); yield words[words.length - 1]; }
            case "DOMAIN" -> { var place = text.lastIndexOf('@'); yield place > 0 ? text.substring(place + 1).toLowerCase(Locale.ROOT) : text.replaceFirst("(?i)^https?://", "").replaceFirst("(?i)^www\\.", "").replaceFirst("[/:?#].*$", "").toLowerCase(Locale.ROOT); }
            default -> {
                var date = Values.date(text);
                yield date == null ? "" : which.equals("YEAR") ? "" + date.getYear() : which.equals("MONTH") ? "%d-%02d".formatted(date.getYear(), date.getMonthValue()) : date.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH);
            }
        };
    }

    private static boolean keeps(Step step, String cell) {
        var value = step.value() == null ? "" : step.value();
        return switch (step.find()) {
            case "EQUALS" -> cell.strip().equalsIgnoreCase(value.strip());
            case "NOT_EQUALS" -> !cell.strip().equalsIgnoreCase(value.strip());
            case "MORE", "LESS" -> {
                var number = cell.isBlank() ? null : Values.number(cell);
                yield number != null && (step.find().equals("MORE") ? number.compareTo(Values.number(value)) > 0 : number.compareTo(Values.number(value)) < 0);
            }
            case "CONTAINS" -> cell.toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT));
            default -> !cell.isBlank();
        };
    }

    private static final Pattern MANY_SPACES = Pattern.compile("[\\s\\u00a0]+");

    private static String change(Step step, String cell) {
        return switch (step.kind()) {
            case TRIM -> MANY_SPACES.matcher(cell).replaceAll(" ").strip();
            case CASE -> switch (step.value()) {
                case "UPPER" -> cell.toUpperCase(Locale.ROOT);
                case "LOWER" -> cell.toLowerCase(Locale.ROOT);
                default -> title(cell);
            };
            case REPLACE -> cell.replace(step.find(), step.value() == null ? "" : step.value());
            case FILL -> cell.isBlank() ? step.value() : cell;
            case SWAP -> cell.strip().equalsIgnoreCase(step.find().strip()) ? step.value() : cell;
            case BLANK -> Values.isNothing(cell) ? "" : cell;
            case ROUND -> {
                var number = cell.isBlank() ? null : Values.number(cell);
                yield number == null ? cell : number.setScale(Integer.parseInt(step.value()), java.math.RoundingMode.HALF_UP).toPlainString();
            }
            case KEEP, DEDUPE, MATH, PART, MASK -> cell;
        };
    }

    private static String title(String text) {
        var result = new StringBuilder(text.length());
        var starts = true;
        for (var letter : text.toCharArray()) {
            result.append(starts ? Character.toUpperCase(letter) : Character.toLowerCase(letter));
            starts = !Character.isLetterOrDigit(letter) && letter != '\'' && letter != '’';
        }
        return result.toString();
    }

    /** The rest of the sentence that says what is wrong, or null. Only "required" cares about empty cells. */
    private String breaks(Rule rule, Object value, Set<Object> seen, int column) {
        if (value == null) return rule.kind() == RuleKind.REQUIRED ? " is empty" : null;
        return switch (rule.kind()) {
            case REQUIRED -> null;
            case RANGE -> {
                var number = (BigDecimal) value;
                var said = masks[column] == null ? number.toPlainString() : "the value";
                yield rule.min() != null && number.compareTo(rule.min()) < 0 ? ": " + said + " is less than " + rule.min().toPlainString()
                        : rule.max() != null && number.compareTo(rule.max()) > 0 ? ": " + said + " is more than " + rule.max().toPlainString() : null;
            }
            case ONE_OF -> rule.values().stream().anyMatch(allowed -> allowed.strip().equalsIgnoreCase(value.toString())) ? null : ": " + say(column, value.toString()) + " is not allowed";
            // 1.0 and 1.00 are the same number.
            case UNIQUE -> seen.add(value instanceof BigDecimal number ? number.stripTrailingZeros() : value) ? null : ": " + say(column, value.toString()) + " was there before";
        };
    }

    private static String cut(String text) {
        return text.length() > 60 ? text.substring(0, 60) + "…" : text;
    }

    public long[] changedBySteps() { return changedBySteps.clone(); }
    public long[] rejectedByRules() { return rejectedByRules.clone(); }
    public long rejectedByTypes() { return rejectedByTypes; }
}
