package online.arlindhyseni.dataforge.data;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import online.arlindhyseni.dataforge.read.Sheet;
import online.arlindhyseni.dataforge.recipe.Advisor;
import online.arlindhyseni.dataforge.recipe.Profiler;
import online.arlindhyseni.dataforge.recipe.RawFile;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** For people who only look: made-up orders and customers with many mistakes, both together, and real earthquakes. */
@Component
public class Demo {
    private final Datasets datasets;
    private final Runs runs;
    private final Source source;
    private final Samples samples;
    private final Fetcher fetcher;
    private final History history;
    private final JdbcClient db;
    private final Json json;
    private final Clock clock;
    private final String address;
    private byte[] quakes;
    private Instant quakesAt = Instant.EPOCH;

    Demo(Datasets datasets, Runs runs, Source source, Samples samples, Fetcher fetcher, History history, JdbcClient db, Json json, Clock clock, @Value("${dataforge.demo-url}") String address) {
        this.datasets = datasets;
        this.runs = runs;
        this.source = source;
        this.samples = samples;
        this.fetcher = fetcher;
        this.history = history;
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
            var id = datasets.create(user, "Earthquakes of the last week", Origin.address(address), null, null, null, Fetcher.Fetched.of(found, null));
            var recipe = datasets.get(id).recipe();
            var shown = List.of("time", "place", "mag", "depth", "type", "id");
            save(id, new Recipe(recipe.columns().stream().map(column -> switch (column.name()) {
                case "mag" -> new Column("mag", "Magnitude", Type.NUMBER, true);
                case "depth" -> new Column("depth", "Depth in km", Type.NUMBER, true);
                default -> new Column(column.name(), column.name().substring(0, 1).toUpperCase() + column.name().substring(1), column.type(), shown.contains(column.name()));
            }).toList(), List.of(new Step(StepKind.KEEP, "type", "EQUALS", "earthquake")), List.of(new Rule(RuleKind.UNIQUE, "id", null, null, null), new Rule(RuleKind.REQUIRED, "mag", null, null, null))));
            db.sql("update datasets set every_hours = 24, next_run_at = ? where id = ?").params(clock.instant().plus(Duration.ofHours(24)).atOffset(ZoneOffset.UTC), id).update();
            history.add(user, id, "Earthquakes of the last week", History.Kind.CREATED, "CSV");
            describe(id, "Real earthquakes with a magnitude of 2.5 or more, from the United States Geological Survey. It is loaded again every day.", List.of("nature", "real"), Map.of("mag", "On the scale that fits to the earthquake.", "depth", "Kilometers under the ground."));
            runs.start(id, "FIRST");
        }
    }

    /** The first file of the shop has fewer rows and no column "Paid". The second one shows what a change looks like. */
    private void addOrders(UUID user) {
        var sample = samples.get("orders");
        var content = samples.content(sample);
        var first = new Sheet();
        var file = new RawFile(content);
        var last = file.headers().size() - 1;
        first.add(file.headers().subList(0, last));
        file.forEachRow(200, (line, cells) -> first.add(List.of(cells).subList(0, last)));
        var id = datasets.create(user, sample.name(), Origin.of(Origin.Kind.SAMPLE, sample.file()), null, null, null, Fetcher.Fetched.of(first.bytes(), null));
        history.add(user, id, sample.name(), History.Kind.CREATED, "CSV");
        saveOrders(id);
        finish(id);

        var before = datasets.get(id).known();
        var now = Advisor.known(Profiler.of(file));
        datasets.noteChanges(id, Advisor.compare(before, now), now);
        datasets.replaceFile(id, Fetcher.Fetched.of(content, null), clock.instant().atOffset(ZoneOffset.UTC));
        db.sql("update datasets set known_columns = ?::jsonb where id = ?").params(json.write(now), id).update();
        history.add(user, id, sample.name(), History.Kind.NEW_FILE, sample.file());
        saveOrders(id);
        finish(id);
        describe(id, "Every order of the shop, one row for each product. It is an example with mistakes made on purpose.", List.of("sales", "example"),
                Map.of("Order No", "The number on the bill. No two orders have the same.", "Total", "In euros, with tax."));

        var customers = samples.get("customers");
        var people = datasets.create(user, customers.name(), Origin.of(Origin.Kind.SAMPLE, customers.file()), null, null, null, Fetcher.Fetched.of(samples.content(customers), null));
        history.add(user, people, customers.name(), History.Kind.CREATED, "EXCEL");
        var recipe = datasets.get(people).recipe();
        var steps = new ArrayList<>(recipe.steps());
        steps.add(new Step(StepKind.MASK, "Email", null, "CODE"));
        steps.add(new Step(StepKind.MASK, "Phone", null, "LAST"));
        steps.add(new Step(StepKind.MASK, "Bank account", null, "LAST"));
        save(people, new Recipe(recipe.columns(), steps, recipe.rules()));
        finish(people);
        describe(people, "Who buys from the shop. Emails, phones and bank accounts are hidden in the table.", List.of("people", "example"), Map.of("Customer since", "The day of the first order."));

        var origin = Origin.join("Customer", "Name", true);
        var name = "Orders with their customers";
        var both = datasets.create(user, name, origin, null, id, people, fetcher.fetch(user, origin, null, id, people, null));
        history.add(user, both, name, History.Kind.CREATED, "Joined");
        finish(both);
        describe(both, "Made from the two lists. When one of them changes, this one is made again.", List.of("sales", "example"), Map.of());
    }

    private void saveOrders(UUID id) {
        var recipe = Advisor.suggest(datasets.file(id));
        var steps = new ArrayList<>(recipe.steps());
        steps.add(steps.stream().map(Step::kind).toList().indexOf(StepKind.CASE), new Step(StepKind.SWAP, "City", "Pristina", "Prishtina"));
        save(id, new Recipe(recipe.columns(), steps, List.of(
                new Rule(RuleKind.UNIQUE, "Order No", null, null, null),
                new Rule(RuleKind.REQUIRED, "Customer", null, null, null),
                new Rule(RuleKind.RANGE, "Pieces", BigDecimal.ONE, BigDecimal.valueOf(100), null))));
    }

    /** Each step of the demo needs the table of the one before. */
    private void finish(UUID id) {
        runs.start(id, "FIRST");
        if (runs.doNext(id)) return;
        // The worker was faster and has it already.
        var end = clock.instant().plusSeconds(60);
        while (db.sql("select exists (select 1 from runs where dataset_id = ? and status in ('QUEUED', 'RUNNING'))").param(id).query(Boolean.class).single() && clock.instant().isBefore(end)) {
            try { Thread.sleep(100); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); return; }
        }
    }

    private void describe(UUID id, String text, List<String> tags, Map<String, String> notes) {
        db.sql("update datasets set description = ?, tags = ?::jsonb, notes = ?::jsonb where id = ?").params(text, json.write(tags), json.write(notes), id).update();
    }

    private void save(UUID id, Recipe recipe) {
        recipe.check(datasets.file(id).headers());
        datasets.saveRecipe(id, recipe);
    }

    /** Many demos in a short time need only one download. Without the file, the demo still has the orders. */
    private synchronized byte[] quakes() {
        if (address.isBlank() || Duration.between(quakesAt, clock.instant()).toMinutes() < 10) return quakes;
        quakesAt = clock.instant();
        try { quakes = source.download(address); } catch (RuntimeException problem) { LoggerFactory.getLogger(Demo.class).warn("No file for the demo: {}", problem.getMessage()); }
        return quakes;
    }
}
