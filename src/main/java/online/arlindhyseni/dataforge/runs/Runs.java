package online.arlindhyseni.dataforge.runs;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.data.Datasets;
import online.arlindhyseni.dataforge.data.Fetcher;
import online.arlindhyseni.dataforge.data.History;
import online.arlindhyseni.dataforge.data.Json;
import online.arlindhyseni.dataforge.data.Secrets;
import online.arlindhyseni.dataforge.data.Warehouse;
import online.arlindhyseni.dataforge.recipe.Advisor;
import online.arlindhyseni.dataforge.recipe.Pipeline;
import online.arlindhyseni.dataforge.recipe.Profiler;
import online.arlindhyseni.dataforge.recipe.Quality;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.web.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Extract, transform, load. A run that fails changes nothing: the data of the last good run stays. */
@Component
public class Runs {
    /** More rejected rows are counted, but not kept one by one. */
    static final int KEPT_REJECTED = 1_000;
    static final Duration LOST_AFTER = Duration.ofMinutes(10);
    private static final Logger log = LoggerFactory.getLogger(Runs.class);

    public record StepResult(Recipe.Step step, long count) {}
    public record RuleResult(Recipe.Rule rule, long count) {}
    public record Report(List<StepResult> steps, List<RuleResult> rules, long wrongTypes, List<Warehouse.Profile> profile, Quality.Score before, Quality.Score after) {}
    public record Run(UUID id, String status, String startedBy, int read, int loaded, int removed, int rejected, Integer scoreBefore, Integer scoreAfter, Report report, String problem, Instant createdAt, Instant startedAt, Instant endedAt) {}
    public record Rejected(int line, String reason, String[] cells) {}

    private final JdbcClient db;
    private final Json json;
    private final Datasets datasets;
    private final Warehouse warehouse;
    private final Fetcher fetcher;
    private final Secrets secrets;
    private final History history;
    private final TransactionTemplate transaction;
    private final Clock clock;

    Runs(JdbcClient db, Json json, Datasets datasets, Warehouse warehouse, Fetcher fetcher, Secrets secrets, History history, TransactionTemplate transaction, Clock clock) {
        this.db = db;
        this.json = json;
        this.datasets = datasets;
        this.warehouse = warehouse;
        this.fetcher = fetcher;
        this.secrets = secrets;
        this.history = history;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Puts a run in the queue. When one waits already, that one is enough. */
    public void start(UUID dataset, String by) {
        db.sql("insert into runs (id, dataset_id, started_by, created_at) values (?, ?, ?, ?) on conflict do nothing").params(UUID.randomUUID(), dataset, by, now()).update();
    }

    private java.time.OffsetDateTime now() { return clock.instant().atOffset(ZoneOffset.UTC); }

    /** Datasets whose time has come get a run. */
    public void startScheduled() {
        transaction.executeWithoutResult(status -> {
            var due = db.sql("select id, every_hours from datasets where next_run_at <= ? for update skip locked limit 20").param(now()).query((row, number) -> java.util.Map.entry(row.getObject(1, UUID.class), row.getInt(2))).list();
            for (var dataset : due) {
                start(dataset.getKey(), "SCHEDULE");
                db.sql("update datasets set next_run_at = ? where id = ?").params(now().plusHours(dataset.getValue()), dataset.getKey()).update();
            }
        });
    }

    /** Runs that a stopped server left behind would block their dataset for ever. */
    public void endLost() {
        db.sql("update runs set status = 'FAILED', ended_at = ?, problem = 'The server stopped during this run. Start it again.' where status = 'RUNNING' and started_at < ?").params(now(), now().minus(LOST_AFTER)).update();
    }

    private record Job(UUID run, UUID dataset, String by) {}

    /** Does the next run in the queue. "Skip locked" lets several servers share the queue. */
    public boolean doNext() { return doNext(null); }

    /** Only the run of this dataset, for somebody who waits for it. */
    public boolean doNext(UUID dataset) {
        var job = db.sql("""
                update runs set status = 'RUNNING', started_at = :now where id =
                (select id from runs where status = 'QUEUED' and (cast(:dataset as uuid) is null or dataset_id = :dataset) order by created_at limit 1 for update skip locked) returning id, dataset_id, started_by
                """).param("now", now()).param("dataset", dataset, java.sql.Types.OTHER).query((row, number) -> new Job(row.getObject(1, UUID.class), row.getObject(2, UUID.class), row.getString(3))).optional().orElse(null);
        if (job == null) return false;
        try {
            run(job);
        } catch (Exception problem) {
            if (!(problem instanceof Problem)) log.error("Run {} failed", job.run(), problem);
            db.sql("update runs set status = 'FAILED', ended_at = ?, problem = ? where id = ? and status = 'RUNNING'")
                    .params(now(), problem instanceof Problem ? problem.getMessage() : "Something went wrong here. Your last data is still there.", job.run()).update();
        }
        return true;
    }

    private void run(Job job) {
        var dataset = datasets.get(job.dataset());
        // The first run uses the file that was just read.
        var fetched = !dataset.origin().isLive() || job.by().equals("FIRST") ? null : fetcher.fetch(dataset.userId(), dataset.origin(), secrets.open(dataset.secret()), dataset.leftId(), dataset.rightId(), datasets.info(dataset.id()).part());
        var file = fetched == null ? datasets.file(dataset.id()) : new RawFile(fetched.found().table());
        var known = fetched == null ? null : Advisor.known(Profiler.of(file));
        // Before the run, so people can see what is different also when it fails because of that.
        if (known != null && dataset.known() != null) datasets.noteChanges(dataset.id(), Advisor.compare(dataset.known(), known), known);
        var recipe = dataset.recipe();
        var pipeline = new Pipeline(recipe, dataset.salt());
        var measured = java.util.stream.IntStream.range(0, recipe.columns().size()).filter(index -> recipe.columns().get(index).keep() && !recipe.columns().get(index).calculated()).toArray();
        var quality = new Quality(java.util.Arrays.stream(measured).mapToObj(index -> recipe.columns().get(index).type()).toList());
        var rows = new ArrayList<Object[]>();
        var rejected = new ArrayList<Rejected>();
        var counts = new int[3]; // Read, removed, rejected.
        recipe.read(file, RawFile.MOST_ROWS + 1, (line, cells) -> {
            if (++counts[0] > RawFile.MOST_ROWS) throw Problem.badInput("The file has more than 100,000 rows.");
            quality.add(java.util.Arrays.stream(measured).mapToObj(index -> cells[index]).toArray(String[]::new));
            var original = cells.clone();
            switch (pipeline.clean(cells)) {
                case Pipeline.Loaded loaded -> rows.add(loaded.values());
                case Pipeline.Removed removed -> counts[1]++;
                case Pipeline.Rejected wrong -> {
                    counts[2]++;
                    if (rejected.size() < KEPT_REJECTED) rejected.add(new Rejected(line, cut(wrong.reason(), 300), pipeline.masked(original)));
                }
            }
        });
        var before = quality.score();
        if (dataset.leastScore() != null && before.score() < dataset.leastScore()) {
            history.add(dataset.userId(), dataset.id(), dataset.name(), History.Kind.STOPPED, "The file got " + before.score() + ", and " + dataset.leastScore() + " is the least.");
            throw Problem.badInput("The quality of the file is " + before.score() + ", and you asked for at least " + dataset.leastScore() + ".");
        }
        if (rows.isEmpty()) throw Problem.badInput(counts[0] == 0 ? "The file has no rows." : "No row was left after the cleaning steps and the rules.");

        var after = Quality.of(Warehouse.fieldsOf(recipe).stream().map(Warehouse.Field::type).toList(), rows);
        transaction.executeWithoutResult(status -> {
            var table = warehouse.create(job.run(), Warehouse.fieldsOf(recipe), rows);
            var steps = new ArrayList<StepResult>();
            for (var index = 0; index < recipe.steps().size(); index++) steps.add(new StepResult(recipe.steps().get(index), pipeline.changedBySteps()[index]));
            var rules = new ArrayList<RuleResult>();
            for (var index = 0; index < recipe.rules().size(); index++) rules.add(new RuleResult(recipe.rules().get(index), pipeline.rejectedByRules()[index]));
            var report = new Report(steps, rules, pipeline.rejectedByTypes(), warehouse.profile(table), before, after);

            // Another server could have given this run up. Then its result doesn't count.
            var isMine = db.sql("update runs set status = 'DONE', ended_at = ?, rows_read = ?, rows_loaded = ?, rows_removed = ?, rows_rejected = ?, score_before = ?, score_after = ?, report = ?::jsonb where id = ? and status = 'RUNNING'")
                    .params(now(), counts[0], rows.size(), counts[1], counts[2], before.score(), after.score(), json.write(report), job.run()).update();
            if (isMine == 0) { status.setRollbackOnly(); return; }
            for (var from = 0; from < rejected.size(); from += 200) {
                var part = rejected.subList(from, Math.min(from + 200, rejected.size()));
                db.sql("insert into rejected_rows (run_id, line, reason, data) select ?, * from unnest(?::int[], ?::text[], ?::jsonb[])").params(job.run(),
                        part.stream().map(Rejected::line).toArray(Integer[]::new), part.stream().map(Rejected::reason).toArray(String[]::new), part.stream().map(row -> json.write(row.cells())).toArray(String[]::new)).update();
            }
            if (fetched != null) {
                datasets.replaceFile(dataset.id(), fetched, now());
                db.sql("update datasets set known_columns = ?::jsonb where id = ?").params(json.write(known), dataset.id()).update();
            }

            // The new table takes the place of the old one in one moment. Readers wait only for these lines.
            var old = db.sql("select table_name from datasets where id = ? for update").param(dataset.id()).query((row, number) -> java.util.Optional.ofNullable(row.getString(1))).single();
            var chartFits = dataset.table() != null && dataset.table().fields().equals(table.fields());
            db.sql("update datasets set table_name = ?, loaded_columns = ?::jsonb, loaded_rows = ?, loaded_at = ?" + (chartFits ? "" : ", chart = null") + " where id = ?")
                    .params(table.name(), json.write(table.fields()), rows.size(), now(), dataset.id()).update();
            warehouse.drop(old.orElse(null));
            // The rejected rows and the reports of old runs are not interesting any more.
            db.sql("delete from runs where dataset_id = ? and id not in (select id from runs where dataset_id = ? order by created_at desc limit 30)").params(dataset.id(), dataset.id()).update();
        });
        // What is made from this one is old now.
        datasets.usedBy(dataset.id()).forEach(next -> start(next, "CHAIN"));
    }

    private static String cut(String text, int most) { return text.length() > most ? text.substring(0, most) : text; }

    private Run read(ResultSet row, int number) throws SQLException {
        return new Run(row.getObject("id", UUID.class), row.getString("status"), row.getString("started_by"), row.getInt("rows_read"), row.getInt("rows_loaded"), row.getInt("rows_removed"), row.getInt("rows_rejected"), (Integer) row.getObject("score_before"), (Integer) row.getObject("score_after"),
                json.read(row.getString("report"), Report.class), row.getString("problem"), Datasets.time(row, "created_at"), Datasets.time(row, "started_at"), Datasets.time(row, "ended_at"));
    }

    public List<Run> of(UUID dataset) {
        return db.sql("select * from runs where dataset_id = ? order by created_at desc limit 30").param(dataset).query(this::read).list();
    }

    public List<Rejected> rejected(UUID dataset, UUID run) {
        return db.sql("select line, reason, data from rejected_rows join runs on runs.id = run_id where run_id = ? and dataset_id = ? order by line limit 200").params(run, dataset)
                .query((row, number) -> new Rejected(row.getInt(1), row.getString(2), json.read(row.getString(3), String[].class))).list();
    }
}
