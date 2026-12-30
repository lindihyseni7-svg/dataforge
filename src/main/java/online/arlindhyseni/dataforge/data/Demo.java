package online.arlindhyseni.dataforge.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.recipe.Recipe.Column;
import online.arlindhyseni.dataforge.recipe.Recipe.Rule;
import online.arlindhyseni.dataforge.recipe.Recipe.RuleKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Step;
import online.arlindhyseni.dataforge.recipe.Recipe.StepKind;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;
import online.arlindhyseni.dataforge.runs.Runs;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Two datasets for people who only look: a list of orders with many mistakes, which is made up, and real earthquakes. */
@Component
public class Demo {
    private final Datasets datasets;
    private final Runs runs;
    private final Source source;
    private final JdbcClient db;
    private final Json json;
    private final Clock clock;
    private final String address;
    private byte[] quakes;
    private Instant quakesAt = Instant.EPOCH;

    Demo(Datasets datasets, Runs runs, Source source, JdbcClient db, Json json, Clock clock, @Value("${dataforge.demo-url}") String address) {
        this.datasets = datasets;
        this.runs = runs;
        this.source = source;
        this.db = db;
        this.json = json;
        this.clock = clock;
        this.address = address;
    }

    public void fill(UUID user) {
        try {
            addQuakes(user);
        } catch (RuntimeException problem) {
            // The file belongs to somebody else and can change. The orders are enough for a demo.
            LoggerFactory.getLogger(Demo.class).warn("The demo has no earthquakes: {}", problem.getMessage());
        }
        addOrders(user);
    }

    private void addQuakes(UUID user) {
        var found = quakes();
        if (found != null) {
            var id = datasets.create(user, "Earthquakes of the last week", address, found);
            var recipe = datasets.get(id).recipe();
            var shown = List.of("time", "place", "mag", "depth", "type", "id");
            save(id, new Recipe(recipe.columns().stream().map(column -> switch (column.name()) {
                case "mag" -> new Column("mag", "Magnitude", Type.NUMBER, true);
                case "depth" -> new Column("depth", "Depth in km", Type.NUMBER, true);
                default -> new Column(column.name(), column.name().substring(0, 1).toUpperCase() + column.name().substring(1), column.type(), shown.contains(column.name()));
            }).toList(), List.of(new Step(StepKind.KEEP, "type", "EQUALS", "earthquake")), List.of(new Rule(RuleKind.UNIQUE, "id", null, null, null), new Rule(RuleKind.REQUIRED, "mag", null, null, null))));
            db.sql("update datasets set every_hours = 24, next_run_at = ? where id = ?").params(clock.instant().plus(Duration.ofHours(24)).atOffset(java.time.ZoneOffset.UTC), id).update();
            runs.start(id, "FIRST");
        }
    }

    private void addOrders(UUID user) {
        var id = datasets.create(user, "Shop orders (made up)", null, orders());
        var recipe = datasets.get(id).recipe();
        var steps = new ArrayList<>(recipe.steps());
        steps.add(new Step(StepKind.REPLACE, "City", "Pristina", "Prishtina"));
        save(id, new Recipe(recipe.columns(), steps, List.of(
                new Rule(RuleKind.UNIQUE, "Order No", null, null, null),
                new Rule(RuleKind.REQUIRED, "Customer", null, null, null),
                new Rule(RuleKind.RANGE, "Pieces", BigDecimal.ONE, BigDecimal.valueOf(100), null))));
        runs.start(id, "FIRST");
    }

    private void save(UUID id, Recipe recipe) {
        recipe.check(datasets.file(id).headers());
        db.sql("update datasets set recipe = ?::jsonb where id = ?").params(json.write(recipe), id).update();
    }

    private static byte[] orders() {
        try { return new ClassPathResource("demo/shop-orders.csv").getContentAsByteArray(); } catch (IOException problem) { throw new UncheckedIOException(problem); }
    }

    /** Many demos in a short time need only one download. Without the file, the demo still has the orders. */
    private synchronized byte[] quakes() {
        if (address.isBlank() || Duration.between(quakesAt, clock.instant()).toMinutes() < 10) return quakes;
        quakesAt = clock.instant();
        try { quakes = source.download(address); } catch (RuntimeException problem) { LoggerFactory.getLogger(Demo.class).warn("No file for the demo: {}", problem.getMessage()); }
        return quakes;
    }
}
