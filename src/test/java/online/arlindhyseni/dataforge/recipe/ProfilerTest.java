package online.arlindhyseni.dataforge.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.stream.IntStream;
import online.arlindhyseni.dataforge.recipe.Advisor.ChangeKind;
import online.arlindhyseni.dataforge.recipe.Advisor.Known;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProfilerTest {
    private static RawFile file(String text) { return new RawFile(text.getBytes(StandardCharsets.UTF_8)); }
    private static Profiler.Finding find(Profiler.Profile profile, String kind) { return profile.findings().stream().filter(finding -> finding.kind().equals(kind)).findFirst().orElseThrow(() -> new AssertionError(kind + " is not in " + profile.findings())); }

    @Test
    void describesColumnsAndFindsMistakes() {
        var text = new StringBuilder("Id;City;Price;When;Empty\n");
        for (var row = 1; row <= 40; row++) text.append(row).append(row == 7 ? "; Prishtina" : row == 8 ? ";Prishtna" : row == 9 ? ";PEJA" : row % 2 == 0 ? ";Prishtina" : ";Peja").append(row == 11 ? ";9000" : row == 12 ? ";€ 11" : row == 13 ? ";N/A" : ";" + (10 + row % 5)).append(row == 14 ? ";03/04/2026" : ";2026-02-" + (10 + row % 9)).append(";\n");
        var profile = Profiler.of(file(text.toString()));
        assertThat(profile.rows()).isEqualTo(40);
        assertThat(profile.columns()).extracting(Profiler.Column::type).containsExactly(Type.NUMBER, Type.TEXT, Type.NUMBER, Type.DATE, Type.TEXT);
        var price = profile.columns().get(2);
        assertThat(price.filled()).isEqualTo(39);
        assertThat(price.most()).isEqualTo("9000");
        assertThat(price.middle()).isBetween(11.0, 13.0);
        assertThat(price.bars().stream().mapToInt(Profiler.Bar::count).sum()).isEqualTo(39);
        assertThat(find(profile, "NOTHING").step().kind()).isEqualTo(StepKind.BLANK);
        assertThat(find(profile, "SPACES").count()).isEqualTo(1);
        assertThat(find(profile, "CAPITALS").examples()).containsExactly("PEJA", "Peja");
        assertThat(find(profile, "SIMILAR").step()).isEqualTo(new Step(StepKind.SWAP, "City", "Prishtna", "Prishtina"));
        assertThat(find(profile, "FAR").examples()).containsExactly("9000");
        assertThat(find(profile, "FAR").rule().kind()).isEqualTo(RuleKind.RANGE);
        assertThat(find(profile, "UNCLEAR").count()).isEqualTo(1);
        assertThat(find(profile, "MIXED").count()).isEqualTo(1);
        assertThat(find(profile, "EMPTY_COLUMN").hide()).isTrue();
        assertThat(find(profile, "KEY").rule().kind()).isEqualTo(RuleKind.UNIQUE);
        Advisor.suggest(profile).check(file(text.toString()).headers());
    }

    @Test
    void theScoreFollowsItsFourParts() {
        var types = List.of(Type.TEXT, Type.NUMBER);
        var perfect = new Quality(types);
        perfect.add(new String[] {"Peja", "1"});
        perfect.add(new String[] {"Prizren", "2"});
        assertThat(perfect.score().score()).isEqualTo(100);
        var bad = new Quality(types);
        bad.add(new String[] {"Peja", "1"});
        bad.add(new String[] {"peja ", "1"});
        bad.add(new String[] {"Prizren", "soon"});
        bad.add(new String[] {"Prizren", "-"});
        var score = bad.score();
        // 7 of 8 cells are filled, 6 of 7 are right, 3 of 4 rows are new, and 5 of 6 are written as usual.
        assertThat(List.of(score.complete(), score.correct(), score.unique(), score.even())).containsExactly(7 / 8.0, 6 / 7.0, 3 / 4.0, 5 / 6.0);
        assertThat(score.score()).isEqualTo((int) (30 * 7 / 8.0 + 30 * 6 / 7.0 + 20 * 3 / 4.0 + 20 * 5 / 6.0));
    }

    @ParameterizedTest
    @CsvSource({"Contact,ana@example.com,EMAIL", "Tel,+383 44 000 101,PHONE", "Konto,GB82 WEST 1234 5698 7654 32,IBAN", "Karte,4111 1111 1111 1111,CARD", "From,192.168.0.7,IP", "Customer,Ana,NAME", "Customer Group,Private,", "Total,1250,", "Order Id,4111111111111112,", "Home address,Rruga 1,ADDRESS"})
    void knowsDataAboutPeople(String name, String value, Personal.Kind kind) {
        assertThat(Personal.find(name, List.of(value), Type.TEXT)).isEqualTo(kind);
    }

    @Test
    void hidesValues() {
        var salt = new byte[] {1, 2, 3};
        assertThat(Personal.mask("+383 44 000 101", "LAST", salt)).isEqualTo("•••• 0 101".replace("0 101", " 101"));
        assertThat(Personal.mask("ana maria krasniqi", "INITIALS", salt)).isEqualTo("A. M. K.");
        assertThat(Personal.mask("Ana@example.com ", "CODE", salt)).isEqualTo(Personal.mask("ana@example.com", "CODE", salt)).matches("#[0-9a-f]{12}").isNotEqualTo(Personal.mask("ana@example.com", "CODE", new byte[] {9}));
        assertThat(Personal.mask("secret", "HIDE", salt)).isEqualTo("••••");
    }

    @Test
    void seesWhatChangedInAFile() {
        var before = List.of(new Known("Id", Type.NUMBER, null), new Known("Customer", Type.TEXT, null), new Known("Total", Type.NUMBER, null), new Known("Note", Type.TEXT, null));
        var now = List.of(new Known("Id", Type.TEXT, null), new Known("customer_name", Type.TEXT, null), new Known("Total", Type.NUMBER, null), new Known("Paid", Type.YES_NO, null));
        assertThat(Advisor.compare(before, now)).extracting(Advisor.Change::kind).containsExactly(ChangeKind.RENAMED, ChangeKind.REMOVED, ChangeKind.ADDED, ChangeKind.TYPE);
        assertThat(Advisor.compare(before, before)).isEmpty();
    }

    @Test
    void aRecipeCanFollowNewNames() {
        var recipe = new Recipe(List.of(new Recipe.Column("a", "A", Type.NUMBER, true), new Recipe.Column("b", "B", Type.NUMBER, true), new Recipe.Column("c", "C", Type.TEXT, true), new Recipe.Column("sum", "Sum", Type.NUMBER, true, true)),
                List.of(new Step(StepKind.MATH, "sum", "a", "ADD", "b"), new Step(StepKind.CASE, "c", null, "UPPER")), List.of(new Recipe.Rule(RuleKind.REQUIRED, "a", null, null, null)));
        var renamed = recipe.adapt(new HashMap<>(java.util.Map.of("a", "first")));
        renamed.check(List.of("first", "b", "c"));
        assertThat(renamed.steps().getFirst().find()).isEqualTo("first");
        assertThat(renamed.columns().getFirst().label()).isEqualTo("A");
        var gone = new HashMap<String, String>();
        gone.put("b", null);
        var without = recipe.adapt(gone);
        without.check(List.of("a", "c"));
        assertThat(without.steps()).hasSize(1);
        assertThat(without.columns()).hasSize(2);
    }

    @Test
    void aBigFileIsStillFast() {
        var text = "id,name,when,price\n" + IntStream.range(0, 100_000).mapToObj(row -> row + ",Person " + row % 900 + ",2026-01-" + (10 + row % 20) + "," + row % 77 + ".50\n").collect(java.util.stream.Collectors.joining());
        var from = System.nanoTime();
        var profile = Profiler.of(file(text));
        assertThat(profile.rows()).isEqualTo(100_000);
        assertThat(profile.columns().getFirst().isMore()).isTrue();
        assertThat((System.nanoTime() - from) / 1_000_000_000.0).isLessThan(15);
    }
}
