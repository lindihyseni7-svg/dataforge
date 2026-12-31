package online.arlindhyseni.dataforge.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import online.arlindhyseni.dataforge.recipe.Recipe.Column;
import online.arlindhyseni.dataforge.recipe.Recipe.Rule;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;
import online.arlindhyseni.dataforge.web.Problem;
import org.junit.jupiter.api.Test;

class PipelineTest {
    private static final List<Column> COLUMNS = List.of(new Column("id", "Id", Type.NUMBER, true), new Column("city", "City", Type.TEXT, true), new Column("price", "Price", Type.NUMBER, true));

    private static Pipeline with(List<Step> steps, Rule... rules) { return new Pipeline(new Recipe(COLUMNS, steps, List.of(rules))); }
    private static Object result(Pipeline pipeline, String... cells) {
        return switch (pipeline.clean(cells)) { case Pipeline.Loaded loaded -> List.of(cells); case Pipeline.Removed removed -> removed.reason(); case Pipeline.Rejected rejected -> rejected.reason(); };
    }
    private static RawFile file(String text) { return new RawFile(text.getBytes(StandardCharsets.UTF_8)); }

    @Test
    void stepsWorkInTheirOrder() {
        var pipeline = with(List.of(new Step(StepKind.TRIM, null, null, null), new Step(StepKind.CASE, "city", null, "TITLE"), new Step(StepKind.REPLACE, "city", "Pristina", "Prishtina"), new Step(StepKind.FILL, "price", null, "0")));
        assertThat(result(pipeline, "1", "  PRISTINA ", "")).isEqualTo(List.of("1", "Prishtina", "0"));
        assertThat(pipeline.changedBySteps()).containsExactly(1, 1, 1, 1);
    }

    @Test
    void duplicatesAndOtherRowsAreRemoved() {
        var pipeline = with(List.of(new Step(StepKind.DEDUPE, "id", null, null), new Step(StepKind.KEEP, "city", "NOT_EQUALS", "Peja")));
        assertThat(result(pipeline, "1", "Prizren", "5")).isInstanceOf(List.class);
        assertThat(result(pipeline, "1", "Prizren", "5")).isEqualTo("Duplicate");
        assertThat(result(pipeline, "2", "peja", "5")).isEqualTo("Filtered out");
        assertThat(result(pipeline, "", "Prizren", "5")).isInstanceOf(List.class);
        assertThat(result(pipeline, "", "Prizren", "5")).isInstanceOf(List.class);
    }

    @Test
    void aBrokenRuleSaysWhy() {
        var pipeline = with(List.of(), new Rule(RuleKind.REQUIRED, "city", null, null, null), new Rule(RuleKind.RANGE, "price", BigDecimal.ONE, BigDecimal.TEN, null), new Rule(RuleKind.UNIQUE, "id", null, null, null), new Rule(RuleKind.ONE_OF, "city", null, null, List.of("Prizren", "Peja")));
        assertThat(result(pipeline, "1", "", "5")).isEqualTo("City is empty");
        assertThat(result(pipeline, "1", "Peja", "0")).isEqualTo("Price: 0 is less than 1");
        assertThat(result(pipeline, "1", "Peja", "11")).isEqualTo("Price: 11 is more than 10");
        assertThat(result(pipeline, "1", "Peja", "soon")).isEqualTo("Price: \"soon\" is not a number");
        assertThat(result(pipeline, "1", "Peja", "")).isInstanceOf(List.class);
        assertThat(result(pipeline, "1.0", "Peja", "5")).isEqualTo("Id: \"1.0\" was there before");
        assertThat(result(pipeline, "2", "Tirana", "5")).isEqualTo("City: \"Tirana\" is not allowed");
        assertThat(pipeline.rejectedByRules()).containsExactly(1, 2, 1, 1);
        assertThat(pipeline.rejectedByTypes()).isEqualTo(1);
    }

    @Test
    void readsFilesInDifferentShapes() {
        var windows = new RawFile("Emri;Qyteti\nÇlirim;\"Pejë; qendër\"\n\nBlerta\n".getBytes(Charset.forName("windows-1252")));
        assertThat(windows.headers()).containsExactly("Emri", "Qyteti");
        var rows = new ArrayList<List<String>>();
        windows.forEachRow(10, (line, cells) -> rows.add(List.of(cells)));
        assertThat(rows).containsExactly(List.of("Çlirim", "Pejë; qendër"), List.of("Blerta", ""));
        assertThat(file("\ufeffa\tA\t\n1\t2\t3").headers()).containsExactly("a", "A 2", "column 3");
        assertThatThrownBy(() -> file(" \n")).isInstanceOf(Problem.class).hasMessage("The file is empty.");
        assertThatThrownBy(() -> file("PK\0\0")).hasMessageContaining("not a table");
    }

    @Test
    void columnsAreFoundByNameAndNotByPlace() {
        var recipe = new Recipe(List.of(new Column("a", "A", Type.TEXT, true), new Column("b", "B", Type.TEXT, true)), List.of(), List.of());
        var rows = new ArrayList<List<String>>();
        recipe.read(file("new,b,a\n9,2,1"), 10, (line, cells) -> rows.add(List.of(cells)));
        assertThat(rows).containsExactly(List.of("1", "2"));
        assertThatThrownBy(() -> recipe.read(file("a\n1"), 10, (line, cells) -> {})).hasMessage("The file has no column \"b\" any more.");
    }

    @Test
    void newColumnsAreCalculated() {
        var recipe = new Recipe(List.of(new Column("total", "Total", Type.NUMBER, true), new Column("pieces", "Pieces", Type.NUMBER, true), new Column("when", "When", Type.DATE, true), new Column("mail", "Mail", Type.TEXT, true), new Column("one", "One", Type.NUMBER, true, true), new Column("day", "Day", Type.TEXT, true, true), new Column("from", "From", Type.TEXT, true, true)),
                List.of(new Step(StepKind.MATH, "one", "total", "DIVIDE", "pieces"), new Step(StepKind.ROUND, "one", null, "2"), new Step(StepKind.PART, "day", "when", "WEEKDAY"), new Step(StepKind.PART, "from", "mail", "DOMAIN"), new Step(StepKind.MASK, "mail", null, "LAST")), List.of());
        recipe.check(List.of("total", "pieces", "when", "mail"));
        var pipeline = new Pipeline(recipe);
        assertThat(((Pipeline.Loaded) pipeline.clean(new String[] {"1.000,00 €", "3", "31.12.2026", "ana@Example.com", "", "", ""})).values()).containsExactly(new BigDecimal("1000.00"), new BigDecimal("3"), java.time.LocalDate.of(2026, 12, 31), "•••• .com", new BigDecimal("333.33"), "Thursday", "example.com");
        assertThat(((Pipeline.Loaded) pipeline.clean(new String[] {"5", "0", "", "", "", "", ""})).values()[4]).isNull();
        assertThatThrownBy(() -> recipe.check(List.of("total", "pieces", "when", "mail", "one"))).isInstanceOf(Problem.class);
    }

    @Test
    void hiddenValuesAreNotInTheReasons() {
        var recipe = new Recipe(List.of(new Column("mail", "Mail", Type.TEXT, true)), List.of(new Step(StepKind.MASK, "mail", null, "HIDE")), List.of(new Rule(RuleKind.UNIQUE, "mail", null, null, null)));
        var pipeline = new Pipeline(recipe);
        pipeline.clean(new String[] {"ana@example.com"});
        assertThat(((Pipeline.Rejected) pipeline.clean(new String[] {"ana@example.com"})).reason()).isEqualTo("Mail: the value was there before");
        assertThat(pipeline.masked(new String[] {"ana@example.com"})).containsExactly("••••");
    }

    @Test
    void wordsForNothingAndNumbersToCompare() {
        var pipeline = with(List.of(new Step(StepKind.BLANK, null, null, null), new Step(StepKind.SWAP, "city", "pristina", "Prishtina"), new Step(StepKind.KEEP, "price", "MORE", "10")));
        assertThat(result(pipeline, "1", "PRISTINA", "11")).isEqualTo(List.of("1", "Prishtina", "11"));
        assertThat(result(pipeline, "1", "n/a", "12")).isEqualTo(List.of("1", "", "12"));
        assertThat(result(pipeline, "1", "Peja", "-")).isEqualTo("Filtered out");
    }

    @Test
    void suggestsARecipeThatFits() {
        var recipe = Advisor.suggest(file("Order No,When,City,Paid,Note\n1,2026-01-01,Peja,yes,\n2,02/01/2026, PEJA,no,\n3,2026-01-03,Prizren,yes,\n3,2026-01-03,Prizren,yes,\n"));
        assertThat(recipe.columns()).extracting(Column::type).containsExactly(Type.NUMBER, Type.DATE, Type.TEXT, Type.YES_NO, Type.TEXT);
        assertThat(recipe.columns().getLast().keep()).isFalse();
        assertThat(recipe.steps()).extracting(Step::kind).containsExactly(StepKind.TRIM, StepKind.CASE, StepKind.DEDUPE);
        assertThat(recipe.rules()).extracting(Rule::kind).containsExactly(RuleKind.UNIQUE);
        recipe.check(List.of("Order No", "When", "City", "Paid", "Note"));
    }

    @Test
    void recipesWithMistakesAreRefused() {
        var headers = List.of("id", "city", "price");
        assertThatThrownBy(() -> new Recipe(COLUMNS, List.of(new Step(StepKind.FILL, null, null, "x")), List.of()).check(headers)).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> new Recipe(COLUMNS, List.of(new Step(StepKind.REPLACE, null, "", "x")), List.of()).check(headers)).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> new Recipe(COLUMNS, List.of(), List.of(new Rule(RuleKind.RANGE, "city", BigDecimal.ONE, null, null))).check(headers)).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> new Recipe(COLUMNS, List.of(), List.of()).check(List.of("id", "city"))).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> new Recipe(List.of(COLUMNS.getFirst(), new Column("city", "ID", Type.TEXT, true)), List.of(), List.of()).check(headers)).hasMessageContaining("Two columns");
    }
}
