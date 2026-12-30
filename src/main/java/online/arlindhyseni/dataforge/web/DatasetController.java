package online.arlindhyseni.dataforge.web;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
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
import java.util.Set;
import java.util.UUID;
import online.arlindhyseni.dataforge.accounts.Accounts;
import online.arlindhyseni.dataforge.data.Datasets;
import online.arlindhyseni.dataforge.data.Datasets.Dataset;
import online.arlindhyseni.dataforge.data.Json;
import online.arlindhyseni.dataforge.data.Source;
import online.arlindhyseni.dataforge.data.Warehouse;
import online.arlindhyseni.dataforge.recipe.Pipeline;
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

    record Item(UUID id, String name, boolean fromAddress, Integer everyHours, int rows, int columns, Instant loadedAt, String status, String problem) {}
    record Detail(UUID id, String name, String sourceUrl, Integer everyHours, Instant nextRunAt, Recipe recipe, List<Warehouse.Field> fields, int rows, Instant loadedAt, Warehouse.Chart chart, String shareCode) {}
    record Created(UUID id) {}
    record NewFromAddress(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 2000) String address) {}
    record Settings(@NotBlank @Size(max = 80) String name, Integer everyHours) {}
    record Share(boolean isShared) {}
    record ShowChart(@NotBlank String by, @NotNull Warehouse.Measure measure, String of) {
        Warehouse.Chart chart() { return new Warehouse.Chart(by, measure, measure == Warehouse.Measure.COUNT ? null : of); }
    }
    /** What a row was and what became of it. "After" is missing in rows that are not loaded. */
    record PreviewRow(int line, String state, String reason, String[] before, String[] after) {}
    record Preview(int read, int loaded, int removed, int rejected, long[] steps, long[] rules, long wrongTypes, List<PreviewRow> rows) {}
    record PublicPage(String name, String sourceUrl, List<Warehouse.Field> fields, int rows, Instant loadedAt, Warehouse.Chart chart) {}

    private final Datasets datasets;
    private final Runs runs;
    private final Warehouse warehouse;
    private final Source source;
    private final Accounts accounts;
    private final JdbcClient db;
    private final Json json;
    private final Clock clock;

    DatasetController(Datasets datasets, Runs runs, Warehouse warehouse, Source source, Accounts accounts, JdbcClient db, Json json, Clock clock) {
        this.datasets = datasets;
        this.runs = runs;
        this.warehouse = warehouse;
        this.source = source;
        this.accounts = accounts;
        this.db = db;
        this.json = json;
        this.clock = clock;
    }

    @GetMapping("/api/datasets")
    List<Item> list(Authentication who) {
        return datasets.of(Security.user(who)).stream().map(dataset -> {
            var last = db.sql("select status, problem from runs where dataset_id = ? order by created_at desc limit 1").param(dataset.id()).query((row, number) -> new String[] {row.getString(1), row.getString(2)}).optional().orElse(new String[] {"NEW", null});
            return new Item(dataset.id(), dataset.name(), dataset.sourceUrl() != null, dataset.everyHours(), dataset.rows(), dataset.table() == null ? 0 : dataset.table().fields().size(), dataset.loadedAt(), last[0], last[1]);
        }).toList();
    }

    @PostMapping("/api/datasets/file")
    Created upload(@RequestParam String name, @RequestParam MultipartFile file, Authentication who) throws IOException {
        var title = name.strip();
        if (title.isEmpty() || title.length() > 80) throw Problem.badInput("Give it a name with at most 80 letters.");
        return new Created(datasets.create(Security.user(who), title, null, file.getBytes()));
    }

    @PostMapping("/api/datasets/address")
    Created fromAddress(@Valid @RequestBody NewFromAddress body, Authentication who) {
        return new Created(datasets.create(Security.user(who), body.name().strip(), body.address().strip(), source.download(body.address())));
    }

    @GetMapping("/api/datasets/{id}")
    Detail get(@PathVariable UUID id, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        return new Detail(dataset.id(), dataset.name(), dataset.sourceUrl(), dataset.everyHours(), dataset.nextRunAt(), dataset.recipe().withNew(datasets.file(id).headers()),
                dataset.table() == null ? null : dataset.table().fields(), dataset.rows(), dataset.loadedAt(), dataset.chart(), dataset.shareCode());
    }

    @PutMapping("/api/datasets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@PathVariable UUID id, @Valid @RequestBody Settings body, Authentication who) {
        var dataset = datasets.get(Security.user(who), id);
        if (body.everyHours() != null && dataset.sourceUrl() == null) throw Problem.badInput("Only a file from an address can be loaded again by itself.");
        if (body.everyHours() != null && !Set.of(6, 24, 168).contains(body.everyHours())) throw Problem.badInput("Choose 6 hours, a day or a week.");
        var next = body.everyHours() == null ? null : body.everyHours().equals(dataset.everyHours()) ? dataset.nextRunAt() : clock.instant().plusSeconds(body.everyHours() * 3600L);
        db.sql("update datasets set name = ?, every_hours = ?, next_run_at = ? where id = ?").params(java.util.Arrays.asList(body.name().strip(), body.everyHours(), next == null ? null : next.atOffset(ZoneOffset.UTC), id)).update();
    }

    @DeleteMapping("/api/datasets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, Authentication who) { accounts.deleteDataset(Security.user(who), id); }

    /** Shows what a recipe would do, without saving anything. */
    @PostMapping("/api/datasets/{id}/preview")
    Preview preview(@PathVariable UUID id, @Valid @RequestBody Recipe recipe, Authentication who) {
        datasets.get(Security.user(who), id);
        var file = datasets.file(id);
        recipe.check(file.headers());
        var pipeline = new Pipeline(recipe);
        var counts = new int[4];
        var shown = new ArrayList<PreviewRow>();
        var others = new ArrayList<PreviewRow>();
        file.forEachRow(PREVIEW_ROWS, recipe.columns().stream().map(Recipe.Column::name).toList(), (line, cells) -> {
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
        datasets.get(Security.user(who), id);
        recipe.check(datasets.file(id).headers());
        db.sql("update datasets set recipe = ?::jsonb where id = ?").params(json.write(recipe), id).update();
        // A new recipe works on the file that is there. "Load again" gets a new one.
        runs.start(id, "FIRST");
    }

    @PostMapping("/api/datasets/{id}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void again(@PathVariable UUID id, Authentication who) {
        datasets.get(Security.user(who), id);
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
        send(datasets.hold(Security.user(who), id), query, response);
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
        datasets.get(Security.user(who), id);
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
        return new PublicPage(dataset.name(), dataset.sourceUrl(), dataset.table().fields(), dataset.rows(), dataset.loadedAt(), dataset.chart());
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
