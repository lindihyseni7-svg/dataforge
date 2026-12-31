package online.arlindhyseni.dataforge.recipe;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import online.arlindhyseni.dataforge.web.Problem;

/** Everything that turns a raw file into clean data. The steps work on text, then each cell gets its type, and the rules look at the result. */
public record Recipe(
        @NotNull @Size(min = 1, max = 60) List<@Valid Column> columns,
        @NotNull @Size(max = 30) List<@Valid Step> steps,
        @NotNull @Size(max = 30) List<@Valid Rule> rules) {

    public enum Type { TEXT, NUMBER, DATE, TIME, YES_NO }

    /** The name is the one in the file. The label is what people read. A made column is not in the file: a step fills it. */
    public record Column(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 80) String label, @NotNull Type type, boolean keep, Boolean made) {
        public Column(String name, String label, Type type, boolean keep) { this(name, label, type, keep, null); }
        public boolean calculated() { return Boolean.TRUE.equals(made); }
    }

    public enum StepKind { BLANK, TRIM, CASE, SWAP, REPLACE, FILL, ROUND, MATH, PART, KEEP, DEDUPE, MASK }

    /**
     * One change. Without a column it applies to all of them.
     * BLANK: words such as "N/A" become empty. CASE: value is UPPER, LOWER or TITLE. SWAP: the whole cell "find" becomes value.
     * REPLACE: the text "find" becomes value. FILL: empty cells get value. ROUND: value is the number of decimals.
     * MATH: the made column gets "find" ADD, SUBTRACT, MULTIPLY or DIVIDE (value) "other", which are two columns.
     * PART: the made column gets a part of the column "find": YEAR, MONTH, WEEKDAY, FIRST, LAST or DOMAIN.
     * KEEP: only rows stay whose cell compares with value, and find says how. MASK: value is HIDE, LAST, INITIALS or CODE.
     */
    public record Step(@NotNull StepKind kind, @Size(max = 120) String column, @Size(max = 200) String find, @Size(max = 200) String value, @Size(max = 120) String other) {
        public Step(StepKind kind, String column, String find, String value) { this(kind, column, find, value, null); }
        @JsonIgnore
        public boolean makes() { return kind == StepKind.MATH || kind == StepKind.PART; }
    }
    private static final List<String> COMPARE = List.of("EQUALS", "NOT_EQUALS", "CONTAINS", "NOT_EMPTY", "MORE", "LESS");

    public enum RuleKind { REQUIRED, RANGE, ONE_OF, UNIQUE }

    /** A row that breaks a rule is not loaded, but kept with the reason. */
    public record Rule(@NotNull RuleKind kind, @NotBlank @Size(max = 120) String column, BigDecimal min, BigDecimal max, @Size(max = 50) List<@NotNull @Size(max = 200) String> values) {}

    public int indexOf(String name) {
        for (var index = 0; index < columns.size(); index++) if (columns.get(index).name().equals(name)) return index;
        return -1;
    }

    /** Finds what the annotations can't: names that don't exist, and steps that miss something. */
    public void check(List<String> headers) {
        var names = new HashSet<String>();
        for (var column : columns) if (column.calculated() == headers.contains(column.name()) || !names.add(column.name())) throw Problem.badInput("The columns don't fit to the file. Reload the page.");
        if (columns.stream().noneMatch(Column::keep)) throw Problem.badInput("Keep at least one column.");
        var labels = new HashSet<String>();
        for (var column : columns) if (column.keep() && !labels.add(column.label().toLowerCase())) throw Problem.badInput("Two columns are called \"" + column.label() + "\".");
        for (var step : steps) {
            var needsColumn = switch (step.kind()) { case BLANK, TRIM, REPLACE, DEDUPE -> false; default -> true; };
            if (step.column() == null ? needsColumn : indexOf(step.column()) < 0) throw Problem.badInput("A cleaning step needs a column.");
            var isRight = switch (step.kind()) {
                case CASE -> step.value() != null && List.of("UPPER", "LOWER", "TITLE").contains(step.value());
                case REPLACE -> step.find() != null && !step.find().isEmpty();
                case FILL -> step.value() != null && !step.value().isBlank();
                case KEEP -> step.find() != null && COMPARE.contains(step.find()) && (!step.find().equals("MORE") && !step.find().equals("LESS") || step.value() != null && Values.number(step.value()) != null);
                case SWAP -> step.find() != null && !step.find().isBlank() && step.value() != null;
                case ROUND -> step.value() != null && step.value().matches("[0-6]");
                case MATH -> step.value() != null && List.of("ADD", "SUBTRACT", "MULTIPLY", "DIVIDE").contains(step.value()) && indexOf(step.find()) >= 0 && indexOf(step.other()) >= 0;
                case PART -> step.value() != null && List.of("YEAR", "MONTH", "WEEKDAY", "FIRST", "LAST", "DOMAIN").contains(step.value()) && indexOf(step.find()) >= 0;
                case MASK -> step.value() != null && List.of("HIDE", "LAST", "INITIALS", "CODE").contains(step.value());
                case BLANK, TRIM, DEDUPE -> true;
            };
            if (isRight && step.makes() && !columns.get(indexOf(step.column())).calculated()) throw Problem.badInput("A result needs a new column, so nothing in the file is lost.");
            if (!isRight) throw Problem.badInput("A cleaning step is not complete.");
        }
        for (var rule : rules) {
            var index = indexOf(rule.column());
            if (index < 0) throw Problem.badInput("A rule needs a column.");
            if (rule.kind() == RuleKind.RANGE && (columns.get(index).type() != Type.NUMBER || rule.min() == null && rule.max() == null)) throw Problem.badInput("A range needs a column with numbers and at least one limit.");
            if (rule.kind() == RuleKind.ONE_OF && (rule.values() == null || rule.values().isEmpty())) throw Problem.badInput("Write the values that are allowed.");
        }
    }

    /** A file can get more columns later. They are offered, but not kept until somebody wants them. */
    public Recipe withNew(List<String> headers) {
        var all = new ArrayList<>(columns);
        headers.stream().filter(name -> indexOf(name) < 0).forEach(name -> all.add(new Column(name, name, Type.TEXT, false)));
        return new Recipe(all, steps, rules);
    }

    /** The file calls its columns differently now. A column without a new name is left out, with everything that needs it. */
    public Recipe adapt(java.util.Map<String, String> names) {
        java.util.function.UnaryOperator<String> now = name -> name != null && names.containsKey(name) ? names.get(name) : name;
        java.util.function.Predicate<String> isGone = name -> name != null && names.containsKey(name) && names.get(name) == null;
        // A result that can't be calculated any more is gone too.
        var lost = new HashSet<String>();
        for (var step : steps) if (step.makes() && (isGone.test(step.find()) || isGone.test(step.other()) || lost.contains(step.find()) || lost.contains(step.other()))) lost.add(step.column());
        java.util.function.Predicate<String> isLost = name -> isGone.test(name) || lost.contains(name);
        var taken = new HashSet<>(names.values());
        return new Recipe(
                columns.stream().filter(column -> !isLost.test(column.name()) && (names.containsKey(column.name()) || !taken.contains(column.name())))
                        .map(column -> new Column(now.apply(column.name()), column.label(), column.type(), column.keep(), column.made())).toList(),
                steps.stream().filter(step -> !isLost.test(step.column()) && !(step.makes() && (isLost.test(step.find()) || isLost.test(step.other()))))
                        .map(step -> step.makes() ? new Step(step.kind(), step.column(), now.apply(step.find()), step.value(), now.apply(step.other())) : new Step(step.kind(), now.apply(step.column()), step.find(), step.value())).toList(),
                rules.stream().filter(rule -> !isLost.test(rule.column())).map(rule -> new Rule(rule.kind(), now.apply(rule.column()), rule.min(), rule.max(), rule.values())).toList());
    }

    /** The names that the file has to have. */
    public List<String> needed() { return columns.stream().filter(column -> !column.calculated()).map(Column::name).toList(); }

    /** Gives each row with its cells in the order of the columns here. Made columns are still empty. */
    public void read(RawFile file, int most, java.util.function.BiConsumer<Integer, String[]> use) {
        var places = columns.stream().mapToInt(column -> column.calculated() ? -1 : file.headers().indexOf(column.name())).toArray();
        for (var index = 0; index < places.length; index++) if (places[index] < 0 && !columns.get(index).calculated()) throw Problem.badInput("The file has no column \"" + columns.get(index).name() + "\" any more.");
        file.forEachRow(most, (line, cells) -> {
            var row = new String[places.length];
            for (var index = 0; index < row.length; index++) row[index] = places[index] < 0 ? "" : cells[places[index]];
            use.accept(line, row);
        });
    }

    public boolean isMasked(String name) { return steps.stream().anyMatch(step -> step.kind() == StepKind.MASK && name.equals(step.column())); }

    @JsonIgnore
    public List<Column> kept() {
        return columns.stream().filter(Column::keep).toList();
    }
}
