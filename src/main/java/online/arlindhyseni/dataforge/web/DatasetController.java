package online.arlindhyseni.dataforge.web;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import online.arlindhyseni.dataforge.accounts.Accounts;
import online.arlindhyseni.dataforge.data.Datasets;
import online.arlindhyseni.dataforge.data.Datasets.Dataset;
import online.arlindhyseni.dataforge.data.Json;
import online.arlindhyseni.dataforge.data.Fetcher;
import online.arlindhyseni.dataforge.data.History;
import online.arlindhyseni.dataforge.data.Origin;
import online.arlindhyseni.dataforge.data.Warehouse;
import online.arlindhyseni.dataforge.recipe.Advisor;
import online.arlindhyseni.dataforge.recipe.Pipeline;
import online.arlindhyseni.dataforge.recipe.Profiler;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.runs.Runs;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class DatasetController {
    /** The preview runs with every change, so it looks only at the start of the file. */
    private static final int PREVIEW_ROWS = 5_000, PREVIEW_SHOWN = 60;
    private static final SecureRandom RANDOM = new SecureRandom();

    record Item(UUID id, String name, Origin.Kind kind, String format, Integer everyHours, int rows, int columns, Instant loadedAt, String status, String problem, Integer scoreBefore, Integer scoreAfter, String description, List<String> tags,
                List<String> columnNames, int personal, boolean isShared, List<UUID> madeFrom) {}
    record Detail(UUID id, String name, Origin origin, boolean canLoadAgain, Datasets.FileInfo file, Integer everyHours, Instant nextRunAt, Recipe recipe, List<Warehouse.Field> fields, int rows, Instant loadedAt, Warehouse.Chart chart, String shareCode,
                  String description, List<String> tags, Map<String, String> notes, List<Advisor.Known> known, Integer leastScore, List<Link> madeFrom, List<Link> usedBy) {}
    record Link(UUID id, String name) {}
    record Settings(@NotBlank @Size(max = 80) String name, Integer everyHours, @Size(max = 600) String description, @Size(max = 8) List<@NotBlank @Size(max = 30) String> tags, @Min(1) @Max(100) Integer leastScore) {}
    record Note(@NotBlank @Size(max = 120) String column, @NotNull @Size(max = 300) String text) {}
    record NewPart(@NotBlank @Size(max = 300) String part) {}
    record Names(@NotNull @Size(max = 60) Map<String, String> names) {}
    /** What a new file would change. Missing columns are used by the recipe, and need a decision first. */
    record Replaced(boolean isUsed, List<Advisor.Change> changes, List<String> missing, List<String> columns) {}
    record Share(boolean isShared) {}
    record ShowChart(@NotBlank String by, @NotNull Warehouse.Measure measure, String of) {
        Warehouse.Chart chart() { return new Warehouse.Chart(by, measure, measure == Warehouse.Measure.COUNT ? null : of); }
    }
    /** What a row was and what became of it. "After" is missing in rows that are not loaded. */
    record PreviewRow(int line, String state, String reason, String[] before, String[] after) {}
    record Preview(int read, int loaded, int removed, int rejected, long[] steps, long[] rules, long wrongTypes, List<PreviewRow> rows) {}
    record PublicPage(String name, String description, String sourceUrl, Map<String, String> notes, List<Warehouse.Field> fields, int rows, Instant loadedAt, Warehouse.Chart chart) {}

    private final Datasets datasets;
    private final Runs runs;
    private final Warehouse warehouse;
    private final History history;
    private final Accounts accounts;
    private final JdbcClient db;
    private final Json json;
    private final Clock clock;

    DatasetController(Datasets datasets, Runs runs, Warehouse warehouse, History history, Accounts accounts, JdbcClient db, Json json, Clock clock) {
        this.datasets = datasets;
        this.runs = runs;
        this.warehouse = warehouse;
        this.history = history;
        this.accounts = accounts;
        this.db = db;
        this.json = json;
        this.clock = clock;
    }

    @GetMapping("/api/datasets")
    List<Item> list(Authentication who) {
        record Last(String status, String problem, Integer before, Integer after) {}
        return datasets.of(Security.user(who)).stream().map(dataset -> {
            var last = db.sql("select status, problem, score_before, score_after from runs where dataset_id = ? order by created_at desc limit 1").param(dataset.id())
                    .query((row, number) -> new Last(row.getString(1), row.getString(2), (Integer) row.getObject(3), (Integer) row.getObject(4))).optional().orElse(new Last("NEW", null, null, null));
            // While a run works, or when it failed, the marks of the table that is there count.
            var good = last.after() != null ? last : db.sql("select score_before, score_after from runs where dataset_id = ? and status = 'DONE' order by created_at desc limit 1").param(dataset.id()).query((row, number) -> new Last(null, null, (Integer) row.getObject(1), (Integer) row.getObject(2))).optional().orElse(last);
            return new Item(dataset.id(), dataset.name(), dataset.origin().kind(), datasets.info(dataset.id()).format(), dataset.everyHours(), dataset.rows(), dataset.table() == null ? 0 : dataset.table().fields().size(), dataset.loadedAt(), last.status(), last.problem(), good.before(), good.after(),
                    dataset.description(), dataset.tags(), dataset.recipe().kept().stream().map(Recipe.Column::label).toList(), personal(dataset).size(), dataset.shareCode() != null, java.util.stream.Stream.of(dataset.leftId(), dataset.rightId()).filter(java.util.Objects::nonNull).distinct().toList());
        }).toList();
    }

    /** Columns about people that everybody with the table can read. */
    private static List<String> personal(Dataset dataset) {
        if (dataset.known() == null) return List.of();
        return dataset.recipe().kept().stream().filter(column -> !dataset.recipe().isMasked(column.name()) && dataset.known().stream().anyMatch(known -> known.name().equals(column.name()) && known.personal() != null)).map(Recipe.Column::label).toList();
    }

    @GetMapping("/api/datasets/{id}")
    Detail get(@PathVariable UUID id, Authentication who) {
        var user = Security.user(who);
        var dataset = datasets.get(user, id);
        return new Detail(dataset.id(), dataset.name(), dataset.origin(), canLoadAgain(dataset), datasets.info(id), dataset.everyHours(), dataset.nextRunAt(), dataset.recipe().withNew(datasets.file(id).headers()),
                dataset.table() == null ? null : dataset.table().fields(), dataset.rows(), dataset.loadedAt(), dataset.chart(), dataset.shareCode(), dataset.description(), dataset.tags(), dataset.notes(), dataset.known(), dataset.leastScore(),
                java.util.stream.Stream.of(dataset.leftId(), dataset.rightId()).filter(java.util.Objects::nonNull).distinct().map(other -> new Link(other, datasets.get(user, other).name())).toList(),
                datasets.usedBy(id).stream().map(other -> new Link(other, datasets.get(user, other).name())).toList());
    }

    /** A source with a password that the server could not keep works only once. */
    private static boolean canLoadAgain(Dataset dataset) {
        return switch (dataset.origin().kind()) {
            case ADDRESS -> true;
            case JOIN -> dataset.leftId() != null && dataset.rightId() != null;
            case DATABASE -> dataset.secret() != null;
            case API -> dataset.origin().header() == null || dataset.secret() != null;
            default -> false;
        };
    }

    @PutMapping("/api/datasets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@PathVariable UUID id, @Valid @RequestBody Settings body, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        if (body.everyHours() != null && !canLoadAgain(dataset)) throw Problem.badInput("Only an address, an API or a database can be loaded again by itself.");
        if (body.everyHours() != null && !Set.of(1, 6, 24, 168).contains(body.everyHours())) throw Problem.badInput("Choose an hour, 6 hours, a day or a week.");
        var next = body.everyHours() == null ? null : body.everyHours().equals(dataset.everyHours()) ? dataset.nextRunAt() : clock.instant().plusSeconds(body.everyHours() * 3600L);
        db.sql("update datasets set name = ?, every_hours = ?, next_run_at = ?, description = ?, tags = ?::jsonb, least_score = ? where id = ?").params(java.util.Arrays.asList(body.name().strip(), body.everyHours(), next == null ? null : next.atOffset(ZoneOffset.UTC),
                body.description() == null ? "" : body.description().strip(), json.write(body.tags() == null ? List.of() : body.tags().stream().map(tag -> tag.strip().toLowerCase()).distinct().toList()), body.leastScore(), id)).update();
        history.add(dataset.userId(), id, body.name().strip(), History.Kind.SETTINGS, body.name().strip().equals(dataset.name()) ? "" : "It was called \"" + dataset.name() + "\".");
    }

    @PutMapping("/api/datasets/{id}/notes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void note(@PathVariable UUID id, @Valid @RequestBody Note body, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        if (dataset.recipe().indexOf(body.column()) < 0) throw Problem.notFound();
        var notes = new java.util.TreeMap<>(dataset.notes());
        if (body.text().isBlank()) notes.remove(body.column()); else notes.put(body.column(), body.text().strip());
        db.sql("update datasets set notes = ?::jsonb where id = ?").params(json.write(notes), id).update();
    }

    /** Everything about the columns of the file, and what is wrong with them. */
    @GetMapping("/api/datasets/{id}/profile")
    Profiler.Profile profile(@PathVariable UUID id, Authentication who) {
        datasets.get(Security.user(who), id);
        return Profiler.of(datasets.file(id));
    }

    @GetMapping("/api/datasets/{id}/changes")
    List<Datasets.ChangeSet> changes(@PathVariable UUID id, Authentication who) {
        datasets.get(Security.user(who), id);
        return datasets.changes(id);
    }

    @GetMapping("/api/events")
    List<History.Event> events(@RequestParam(required = false) UUID dataset, Authentication who) { return history.of(Security.user(who), dataset); }

    /** Another sheet, list or file of the same source. It is another table, so it gets a new recipe. */
    @PutMapping("/api/datasets/{id}/part")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void part(@PathVariable UUID id, @Valid @RequestBody NewPart body, Authentication who) {
        datasets.get(Security.user(who), id);
        if (datasets.info(id).parts().stream().noneMatch(part -> part.name().equals(body.part()))) throw Problem.notFound();
        var fetched = Fetcher.Fetched.of(datasets.original(id), body.part());
        var profile = Profiler.of(new RawFile(fetched.found().table()));
        datasets.replaceFile(id, fetched, clock.instant().atOffset(ZoneOffset.UTC));
        db.sql("update datasets set recipe = ?::jsonb, known_columns = ?::jsonb, notes = '{}' where id = ?").params(json.write(Advisor.suggest(profile)), json.write(Advisor.known(profile)), id).update();
    }

    /** A new version of a file. When the recipe needs columns that are not there, nothing happens until "names" says what became of them. */
    @PostMapping("/api/datasets/{id}/file")
    Replaced replace(@PathVariable UUID id, @RequestParam MultipartFile file, @RequestParam(required = false) String names, Authentication who) throws IOException {
        var dataset = datasets.get(Security.user(who), id);
        if (dataset.origin().isLive()) throw Problem.badInput("This dataset gets its data from its source, not from a file.");
        var fetched = Fetcher.Fetched.of(file.getBytes(), datasets.info(id).part());
        var known = Advisor.known(Profiler.of(new RawFile(fetched.found().table())));
        var changes = Advisor.compare(dataset.known(), known);
        var headers = known.stream().map(Advisor.Known::name).toList();
        var recipe = names == null ? dataset.recipe() : dataset.recipe().adapt(json.read(names, new tools.jackson.core.type.TypeReference<Map<String, String>>() {}));
        var missing = recipe.needed().stream().filter(name -> !headers.contains(name)).toList();
        if (!missing.isEmpty()) return new Replaced(false, changes, missing, headers);
        recipe.check(headers);
        datasets.saveRecipe(id, recipe);
        datasets.noteChanges(id, changes, known);
        datasets.replaceFile(id, fetched, clock.instant().atOffset(ZoneOffset.UTC));
        db.sql("update datasets set known_columns = ?::jsonb, origin = ?::jsonb where id = ?").params(json.write(known), json.write(Origin.of(Origin.Kind.FILE, file.getOriginalFilename())), id).update();
        history.add(dataset.userId(), id, dataset.name(), History.Kind.NEW_FILE, file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        runs.start(id, "FIRST");
        return new Replaced(true, changes, List.of(), headers);
    }

    /** The source calls its columns differently now. */
    @PutMapping("/api/datasets/{id}/names")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void adapt(@PathVariable UUID id, @Valid @RequestBody Names body, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        var recipe = dataset.recipe().adapt(body.names());
        if (recipe.kept().isEmpty()) throw Problem.badInput("Keep at least one column.");
        datasets.saveRecipe(id, recipe);
        history.add(dataset.userId(), id, dataset.name(), History.Kind.COLUMNS, body.names().entrySet().stream().map(entry -> entry.getKey() + (entry.getValue() == null ? " is left out" : " is now " + entry.getValue())).collect(java.util.stream.Collectors.joining(", ")));
        runs.start(id, dataset.origin().isLive() ? "PERSON" : "FIRST");
    }

    @DeleteMapping("/api/datasets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, Authentication who) { accounts.deleteDataset(Security.user(who), id); }

    /** Shows what a recipe would do, without saving anything. */
    @PostMapping("/api/datasets/{id}/preview")
    Preview preview(@PathVariable UUID id, @Valid @RequestBody Recipe recipe, Authentication who) {
        var salt = datasets.get(Security.user(who), id).salt();
        var file = datasets.file(id);
        recipe.check(file.headers());
        var pipeline = new Pipeline(recipe, salt);
        var counts = new int[4];
        var shown = new ArrayList<PreviewRow>();
        var others = new ArrayList<PreviewRow>();
        recipe.read(file, PREVIEW_ROWS, (line, cells) -> {
            counts[0]++;
            var before = cells.clone();
            var row = switch (pipeline.clean(cells)) {
                case Pipeline.Loaded loaded -> {
                    counts[1]++;
                    var after = cells;
                    for (int index = 0, kept = 0; index < after.length; index++) if (recipe.columns().get(index).keep()) after[index] = text(loaded.values()[kept++]);
                    yield new PreviewRow(line, "LOADED", null, before, after);
                }
                case Pipeline.Removed removed -> { counts[2]++; yield new PreviewRow(line, "REMOVED", removed.reason(), before, null); }
                case Pipeline.Rejected wrong -> { counts[3]++; yield new PreviewRow(line, "REJECTED", wrong.reason(), before, null); }
            };
            if (shown.size() < PREVIEW_SHOWN) shown.add(row);
            // Problems far down in the file are shown too.
            else if (row.after() == null && others.size() < 20) others.add(row);
        });
        shown.addAll(others);
        return new Preview(counts[0], counts[1], counts[2], counts[3], pipeline.changedBySteps(), pipeline.rejectedByRules(), pipeline.rejectedByTypes(), shown);
    }

    private static String text(Object value) {
        return switch (value) { case null -> ""; case BigDecimal number -> number.toPlainString(); case Boolean yes -> yes ? "Yes" : "No"; default -> value.toString(); };
    }

    @PutMapping("/api/datasets/{id}/recipe")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void run(@PathVariable UUID id, @Valid @RequestBody Recipe recipe, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        recipe.check(datasets.file(id).headers());
        if (!recipe.equals(dataset.recipe())) {
            datasets.saveRecipe(id, recipe);
            history.add(dataset.userId(), id, dataset.name(), History.Kind.RECIPE, recipe.steps().size() + " steps, " + recipe.rules().size() + " rules");
        }
        // A new recipe works on the file that is there. "Load again" gets a new one.
        runs.start(id, "FIRST");
    }

    /** Keeps the recipe without a run, to go on later. */
    @PutMapping("/api/datasets/{id}/draft")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void draft(@PathVariable UUID id, @Valid @RequestBody Recipe recipe, Authentication who) {
        datasets.get(Security.user(who), id);
        recipe.check(datasets.file(id).headers());
        datasets.saveRecipe(id, recipe);
    }

    @PostMapping("/api/datasets/{id}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void again(@PathVariable UUID id, Authentication who) {
        if (!canLoadAgain(datasets.get(Security.user(who), id))) throw Problem.badInput("This source can't be loaded again. Give a new version of the file.");
        runs.start(id, "PERSON");
    }

    @GetMapping("/api/datasets/{id}/runs")
    List<Runs.Run> runs(@PathVariable UUID id, Authentication who) {
        datasets.get(Security.user(who), id);
        return runs.of(id);
    }

    @GetMapping("/api/datasets/{id}/runs/{run}/rejected")
    List<Runs.Rejected> rejected(@PathVariable UUID id, @PathVariable UUID run, Authentication who) {
        datasets.get(Security.user(who), id);
        return runs.rejected(id, run);
    }

    private static Warehouse.Table table(Dataset dataset) {
        if (dataset.table() == null) throw Problem.notFound();
        return dataset.table();
    }

    @GetMapping("/api/datasets/{id}/rows")
    @Transactional
    public Warehouse.Page rows(@PathVariable UUID id, Warehouse.Query query, @RequestParam(defaultValue = "0") int page, Authentication who) {
        return warehouse.rows(table(datasets.hold(Security.user(who), id)), query, Math.clamp(page, 0, 100_000), 50);
    }

    @GetMapping("/api/datasets/{id}/export")
    @Transactional
    public void export(@PathVariable UUID id, Warehouse.Query query, Authentication who, HttpServletResponse response) throws IOException {
        var dataset = datasets.hold(Security.user(who), id);
        history.add(dataset.userId(), id, dataset.name(), History.Kind.EXPORTED, dataset.rows() + " rows in the table");
        send(dataset, query, response);
    }

    @GetMapping("/api/datasets/{id}/chart")
    @Transactional
    public Warehouse.ChartData chart(@PathVariable UUID id, @Valid ShowChart chart, Authentication who) {
        return warehouse.chart(table(datasets.hold(Security.user(who), id)), chart.chart());
    }

    /** Keeps this chart as the one that is shown first, also on the public page. */
    @PutMapping("/api/datasets/{id}/chart")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void keepChart(@PathVariable UUID id, @Valid @RequestBody ShowChart chart, Authentication who) {
        warehouse.chart(table(datasets.hold(Security.user(who), id)), chart.chart());
        db.sql("update datasets set chart = ?::jsonb where id = ?").params(json.write(chart.chart()), id).update();
    }

    @PutMapping("/api/datasets/{id}/share")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void share(@PathVariable UUID id, @RequestBody Share body, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        if (body.isShared() == (dataset.shareCode() != null)) return;
        history.add(dataset.userId(), id, dataset.name(), body.isShared() ? History.Kind.SHARED : History.Kind.UNSHARED, body.isShared() && !personal(dataset).isEmpty() ? "With readable data about people: " + String.join(", ", personal(dataset)) : "");
        var code = new byte[12];
        RANDOM.nextBytes(code);
        if (body.isShared()) db.sql("update datasets set share_code = coalesce(share_code, ?) where id = ?").params(Base64.getUrlEncoder().withoutPadding().encodeToString(code), id).update();
        else db.sql("update datasets set share_code = null where id = ?").param(id).update();
    }

    // Everything below is for people with the public link. They see the clean data, but no rejected rows and no recipe.

    @GetMapping("/api/public/{code}")
    @Transactional
    public PublicPage page(@PathVariable String code) {
        var dataset = datasets.holdShared(code);
        return new PublicPage(dataset.name(), dataset.description(), dataset.origin().kind() == Origin.Kind.ADDRESS ? dataset.origin().address() : null, notes(dataset), dataset.table().fields(), dataset.rows(), dataset.loadedAt(), dataset.chart());
    }

    /** With the names that people see, not with those of the file. */
    private static Map<String, String> notes(Dataset dataset) {
        var notes = new java.util.LinkedHashMap<String, String>();
        dataset.recipe().kept().forEach(column -> { if (dataset.notes().containsKey(column.name())) notes.put(column.label(), dataset.notes().get(column.name())); });
        return notes;
    }

    @GetMapping("/api/public/{code}/rows")
    @Transactional
    public Warehouse.Page publicRows(@PathVariable String code, Warehouse.Query query, @RequestParam(defaultValue = "0") int page) {
        return warehouse.rows(datasets.holdShared(code).table(), query, Math.clamp(page, 0, 100_000), 50);
    }

    @GetMapping("/api/public/{code}/chart")
    @Transactional
    public Warehouse.ChartData publicChart(@PathVariable String code, @Valid ShowChart chart) {
        return warehouse.chart(datasets.holdShared(code).table(), chart.chart());
    }

    @GetMapping("/api/public/{code}/export")
    @Transactional
    public void publicExport(@PathVariable String code, Warehouse.Query query, HttpServletResponse response) throws IOException {
        send(datasets.holdShared(code), query, response);
    }

    private void send(Dataset dataset, Warehouse.Query query, HttpServletResponse response) throws IOException {
        var table = table(dataset);
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + URLEncoder.encode(dataset.name(), StandardCharsets.UTF_8).replace("+", "%20") + ".csv");
        // The mark at the start tells Excel that the letters are in UTF-8.
        response.getWriter().write('\ufeff');
        warehouse.export(table, query, response.getWriter());
    }
}
