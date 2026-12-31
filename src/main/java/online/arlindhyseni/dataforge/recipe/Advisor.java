package online.arlindhyseni.dataforge.recipe;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import online.arlindhyseni.dataforge.recipe.Profiler.Finding;
import online.arlindhyseni.dataforge.recipe.Recipe.Column;

/** Makes the first recipe from what the profiler found, so people start with something that already works. */
public final class Advisor {
    private Advisor() {}

    public static Recipe suggest(RawFile file) { return suggest(Profiler.of(file)); }

    public static Recipe suggest(Profiler.Profile profile) {
        var chosen = profile.findings().stream().filter(Finding::suggested).toList();
        return new Recipe(
                profile.columns().stream().map(column -> new Column(column.name(), column.name(), column.type(), chosen.stream().noneMatch(finding -> finding.hide() && finding.column().equals(column.name())))).toList(),
                // In the order in which the kinds are written down: first spaces, then words, then whole rows.
                chosen.stream().map(Finding::step).filter(Objects::nonNull).sorted(Comparator.comparing(Recipe.Step::kind)).toList(),
                chosen.stream().map(Finding::rule).filter(Objects::nonNull).toList());
    }

    /** What is new, gone or different between two versions of a file. */
    public enum ChangeKind { ADDED, REMOVED, RENAMED, TYPE }
    public record Change(ChangeKind kind, String column, String to, Recipe.Type was, Recipe.Type is) {}
    public record Known(String name, Recipe.Type type, Personal.Kind personal) {}

    public static List<Known> known(Profiler.Profile profile) { return profile.columns().stream().map(column -> new Known(column.name(), column.type(), column.personal())).toList(); }

    public static List<Change> compare(List<Known> before, List<Known> now) {
        var changes = new java.util.ArrayList<Change>();
        var gone = new java.util.ArrayList<>(before.stream().filter(old -> now.stream().noneMatch(column -> column.name().equals(old.name()))).toList());
        var added = new java.util.ArrayList<>(now.stream().filter(column -> before.stream().noneMatch(old -> old.name().equals(column.name()))).toList());
        for (var old : List.copyOf(gone)) {
            var same = added.stream().filter(column -> isSame(old.name(), column.name())).findFirst()
                    // One is gone and one is new, with the same type at the same place: that is probably the same column.
                    .or(() -> gone.size() == 1 && added.size() == 1 && added.getFirst().type() == old.type() && before.indexOf(old) == now.indexOf(added.getFirst()) ? java.util.Optional.of(added.getFirst()) : java.util.Optional.empty());
            if (same.isEmpty()) continue;
            changes.add(new Change(ChangeKind.RENAMED, old.name(), same.get().name(), old.type(), same.get().type()));
            gone.remove(old);
            added.remove(same.get());
        }
        gone.forEach(old -> changes.add(new Change(ChangeKind.REMOVED, old.name(), null, old.type(), null)));
        added.forEach(column -> changes.add(new Change(ChangeKind.ADDED, column.name(), null, null, column.type())));
        for (var column : now) before.stream().filter(old -> old.name().equals(column.name()) && old.type() != column.type()).findFirst().ifPresent(old -> changes.add(new Change(ChangeKind.TYPE, column.name(), null, old.type(), column.type())));
        return changes;
    }

    private static boolean isSame(String a, String b) {
        String one = a.toLowerCase().replaceAll("[^\\p{L}\\d]", ""), two = b.toLowerCase().replaceAll("[^\\p{L}\\d]", "");
        return one.equals(two) || Math.min(one.length(), two.length()) >= 4 && (Profiler.isNear(one, two) || one.startsWith(two) || two.startsWith(one));
    }
}
