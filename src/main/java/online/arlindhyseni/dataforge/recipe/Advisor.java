package online.arlindhyseni.dataforge.recipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import online.arlindhyseni.dataforge.recipe.Recipe.Column;
import online.arlindhyseni.dataforge.recipe.Recipe.Rule;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;

/** Looks at a new file and suggests a recipe, so people start with something that already works. */
public final class Advisor {
    private Advisor() {}

    private static final int SAMPLE = 5_000;
    /** A type fits when nearly all cells have it. The others are probably mistakes. */
    private static final double ENOUGH = 0.9;

    private static final class Seen {
        int filled;
        final int[] types = new int[Type.values().length];
        final HashMap<String, HashSet<String>> spellings = new HashMap<>();
        final HashSet<String> values = new HashSet<>();
    }

    public static Recipe suggest(RawFile file) {
        var headers = file.headers();
        var seen = headers.stream().map(name -> new Seen()).toList();
        var rows = new HashSet<String>();
        var state = new int[3]; // Rows, cells with extra spaces, duplicates.
        file.forEachRow(SAMPLE, (line, cells) -> {
            state[0]++;
            for (var index = 0; index < cells.length; index++) {
                var clean = cells[index].strip().replaceAll("\\s+", " ");
                if (!clean.equals(cells[index])) state[1]++;
                cells[index] = clean;
                if (clean.isEmpty()) continue;
                var column = seen.get(index);
                column.filled++;
                for (var type : Type.values()) if (Values.read(clean, type) != null) column.types[type.ordinal()]++;
                column.values.add(clean);
                if (column.spellings.size() < 200) column.spellings.computeIfAbsent(clean.toLowerCase(Locale.ROOT), key -> new HashSet<>()).add(clean);
            }
            if (!rows.add(String.join("\u001f", cells))) state[2]++;
        });

        var columns = new ArrayList<Column>();
        var steps = new ArrayList<Step>();
        var rules = new ArrayList<Rule>();
        if (state[1] > 0) steps.add(new Step(StepKind.TRIM, null, null, null));
        for (var index = 0; index < headers.size(); index++) {
            var column = seen.get(index);
            var type = typeOf(column);
            columns.add(new Column(headers.get(index), headers.get(index), type, column.filled > 0));
            // "Prishtina", "PRISHTINA" and "prishtina" are the same place.
            if (type == Type.TEXT && column.spellings.size() < 200 && column.spellings.values().stream().anyMatch(ways -> ways.size() > 1)) steps.add(new Step(StepKind.CASE, headers.get(index), null, "TITLE"));
        }
        if (state[2] > 0) steps.add(new Step(StepKind.DEDUPE, null, null, null));
        // The first column is often the number of the row.
        var first = seen.getFirst();
        if (state[0] > 1 && first.filled == state[0] && first.values.size() >= state[0] - state[2] && headers.getFirst().toLowerCase(Locale.ROOT).matches(".*\\b(id|no|nr|number|code|order)\\b.*")) rules.add(new Rule(RuleKind.UNIQUE, headers.getFirst(), null, null, null));
        return new Recipe(List.copyOf(columns), List.copyOf(steps), List.copyOf(rules));
    }

    private static Type typeOf(Seen column) {
        if (column.filled == 0) return Type.TEXT;
        // Columns with only 0 and 1 are more often counts than answers.
        for (var type : Arrays.asList(Type.NUMBER, Type.TIME, Type.DATE, Type.YES_NO)) if (column.types[type.ordinal()] >= column.filled * ENOUGH) return type;
        return Type.TEXT;
    }
}
