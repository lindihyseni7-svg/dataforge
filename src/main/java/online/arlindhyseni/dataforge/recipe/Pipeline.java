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

    public Pipeline(Recipe recipe) {
        this.recipe = recipe;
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
            } else {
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
                return new Rejected(column.label() + ": \"" + cut(cells[index]) + "\" is not " + switch (column.type()) {
                    case NUMBER -> "a number"; case DATE -> "a date"; case TIME -> "a date with a time"; case YES_NO -> "yes or no"; case TEXT -> "a text";
                });
            }
        }

        for (var index = 0; index < recipe.rules().size(); index++) {
            var problem = breaks(recipe.rules().get(index), typed[ruleColumns[index]], seenByRules.get(index));
            if (problem != null) { rejectedByRules[index]++; return new Rejected(recipe.columns().get(ruleColumns[index]).label() + problem); }
        }

        var kept = new ArrayList<Object>();
        for (var index = 0; index < cells.length; index++) if (recipe.columns().get(index).keep()) kept.add(typed[index]);
        return new Loaded(kept.toArray());
    }

    private static boolean keeps(Step step, String cell) {
        var value = step.value() == null ? "" : step.value();
        return switch (step.find()) {
            case "EQUALS" -> cell.strip().equalsIgnoreCase(value.strip());
            case "NOT_EQUALS" -> !cell.strip().equalsIgnoreCase(value.strip());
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
            case KEEP, DEDUPE -> cell;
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
    private static String breaks(Rule rule, Object value, Set<Object> seen) {
        if (value == null) return rule.kind() == RuleKind.REQUIRED ? " is empty" : null;
        return switch (rule.kind()) {
            case REQUIRED -> null;
            case RANGE -> {
                var number = (BigDecimal) value;
                yield rule.min() != null && number.compareTo(rule.min()) < 0 ? ": " + number.toPlainString() + " is less than " + rule.min().toPlainString()
                        : rule.max() != null && number.compareTo(rule.max()) > 0 ? ": " + number.toPlainString() + " is more than " + rule.max().toPlainString() : null;
            }
            case ONE_OF -> rule.values().stream().anyMatch(allowed -> allowed.strip().equalsIgnoreCase(value.toString())) ? null : ": \"" + cut(value.toString()) + "\" is not allowed";
            // 1.0 and 1.00 are the same number.
            case UNIQUE -> seen.add(value instanceof BigDecimal number ? number.stripTrailingZeros() : value) ? null : ": \"" + cut(value.toString()) + "\" was there before";
        };
    }

    private static String cut(String text) {
        return text.length() > 60 ? text.substring(0, 60) + "…" : text;
    }

    public long[] changedBySteps() { return changedBySteps.clone(); }
    public long[] rejectedByRules() { return rejectedByRules.clone(); }
    public long rejectedByTypes() { return rejectedByTypes; }
}
