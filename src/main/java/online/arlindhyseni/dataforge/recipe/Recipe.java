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

    /** The name is the one in the file and never changes. The label is what people read. */
    public record Column(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 80) String label, @NotNull Type type, boolean keep) {}

    public enum StepKind { TRIM, CASE, REPLACE, FILL, KEEP, DEDUPE }

    /**
     * One change. Without a column it applies to all of them.
     * CASE: value is UPPER, LOWER or TITLE. REPLACE: find becomes value. FILL: empty cells get value.
     * KEEP: only rows stay whose cell compares with value, and find is EQUALS, NOT_EQUALS, CONTAINS or NOT_EMPTY.
     */
    public record Step(@NotNull StepKind kind, @Size(max = 120) String column, @Size(max = 200) String find, @Size(max = 200) String value) {}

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
        for (var column : columns) if (!headers.contains(column.name()) || !names.add(column.name())) throw Problem.badInput("The columns don't fit to the file. Reload the page.");
        if (columns.stream().noneMatch(Column::keep)) throw Problem.badInput("Keep at least one column.");
        var labels = new HashSet<String>();
        for (var column : columns) if (column.keep() && !labels.add(column.label().toLowerCase())) throw Problem.badInput("Two columns are called \"" + column.label() + "\".");
        for (var step : steps) {
            var needsColumn = step.kind() == StepKind.FILL || step.kind() == StepKind.KEEP || step.kind() == StepKind.CASE;
            if (step.column() == null ? needsColumn : indexOf(step.column()) < 0) throw Problem.badInput("A cleaning step needs a column.");
            var isRight = switch (step.kind()) {
                case CASE -> step.value() != null && List.of("UPPER", "LOWER", "TITLE").contains(step.value());
                case REPLACE -> step.find() != null && !step.find().isEmpty();
                case FILL -> step.value() != null && !step.value().isBlank();
                case KEEP -> step.find() != null && List.of("EQUALS", "NOT_EQUALS", "CONTAINS", "NOT_EMPTY").contains(step.find());
                case TRIM, DEDUPE -> true;
            };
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

    @JsonIgnore
    public List<Column> kept() {
        return columns.stream().filter(Column::keep).toList();
    }
}
