package online.arlindhyseni.dataforge.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import online.arlindhyseni.dataforge.read.Reader;
import online.arlindhyseni.dataforge.recipe.Advisor;
import online.arlindhyseni.dataforge.recipe.Profiler;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

@Component
public class Datasets {
    public static final int MOST = 15, MOST_IN_DEMO = 8;

    public record Dataset(UUID id, UUID userId, String name, Origin origin, byte[] secret, UUID leftId, UUID rightId, Integer everyHours, Instant nextRunAt, Recipe recipe, Warehouse.Table table, int rows, Instant loadedAt,
                          Warehouse.Chart chart, String shareCode, String description, List<String> tags, Map<String, String> notes, List<Advisor.Known> known, Integer leastScore, byte[] salt) {}
    /** What is known about the stored file, without the file. */
    public record FileInfo(String format, String part, List<Reader.Part> parts, Instant fetchedAt, int size) {}
    public record ChangeSet(List<Advisor.Change> changes, Instant at) {}

    private final JdbcClient db;
    private final Json json;

    Datasets(JdbcClient db, Json json) {
        this.db = db;
        this.json = json;
    }

    private Dataset read(ResultSet row, int number) throws SQLException {
        var table = row.getString("table_name");
        return new Dataset(row.getObject("id", UUID.class), row.getObject("user_id", UUID.class), row.getString("name"), json.read(row.getString("origin"), Origin.class), row.getBytes("secret"), row.getObject("left_id", UUID.class), row.getObject("right_id", UUID.class),
                (Integer) row.getObject("every_hours"), time(row, "next_run_at"),
                json.read(row.getString("recipe"), Recipe.class), table == null ? null : new Warehouse.Table(table, json.read(row.getString("loaded_columns"), new TypeReference<List<Warehouse.Field>>() {})),
                row.getInt("loaded_rows"), time(row, "loaded_at"), json.read(row.getString("chart"), Warehouse.Chart.class), row.getString("share_code"),
                row.getString("description"), json.read(row.getString("tags"), new TypeReference<List<String>>() {}), json.read(row.getString("notes"), new TypeReference<Map<String, String>>() {}),
                json.read(row.getString("known_columns"), new TypeReference<List<Advisor.Known>>() {}), (Integer) row.getObject("least_score"), row.getBytes("salt"));
    }

    public static Instant time(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public List<Dataset> of(UUID user) {
        return db.sql("select * from datasets where user_id = ? order by created_at desc").param(user).query(this::read).list();
    }

    /** Only finds what belongs to this person. */
    public Dataset get(UUID user, UUID id) {
        return db.sql("select * from datasets where id = ? and user_id = ?").params(id, user).query(this::read).optional().orElseThrow(Problem::notFound);
    }

    public Dataset get(UUID id) {
        return db.sql("select * from datasets where id = ?").param(id).query(this::read).single();
    }

    /** Holds the dataset until the end of the transaction, so a run can't replace the table while somebody reads it. */
    public Dataset hold(UUID user, UUID id) {
        return db.sql("select * from datasets where id = ? and user_id = ? for share").params(id, user).query(this::read).optional().orElseThrow(Problem::notFound);
    }

    public Dataset holdShared(String code) {
        return db.sql("select * from datasets where share_code = ? and table_name is not null for share").param(code).query(this::read).optional().orElseThrow(Problem::notFound);
    }

    public RawFile file(UUID id) {
        return new RawFile(db.sql("select content from raw_files where dataset_id = ?").param(id).query((row, number) -> row.getBytes(1)).single());
    }

    /** The file as it came, to read another part of it. */
    public byte[] original(UUID id) {
        return db.sql("select coalesce(original, content) from raw_files where dataset_id = ?").param(id).query((row, number) -> row.getBytes(1)).single();
    }

    public FileInfo info(UUID id) {
        return db.sql("select format, part, parts, fetched_at, octet_length(coalesce(original, content)) as size from raw_files where dataset_id = ?").param(id)
                .query((row, number) -> new FileInfo(row.getString("format"), row.getString("part"), json.read(row.getString("parts"), new TypeReference<List<Reader.Part>>() {}), time(row, "fetched_at"), row.getInt("size"))).single();
    }

    /** The datasets that are made from this one. */
    public List<UUID> usedBy(UUID id) {
        return db.sql("select id from datasets where left_id = :id or right_id = :id order by created_at").param("id", id).query(UUID.class).list();
    }

    public void replaceFile(UUID id, Fetcher.Fetched fetched, OffsetDateTime at) {
        var found = fetched.found();
        db.sql("update raw_files set content = ?, original = ?, format = ?, part = ?, parts = ?::jsonb, fetched_at = ? where dataset_id = ?").params(java.util.Arrays.asList(found.table(), fetched.original(), found.format(), found.part(), json.write(found.parts()), at, id)).update();
    }

    public void saveRecipe(UUID id, Recipe recipe) { db.sql("update datasets set recipe = ?::jsonb where id = ?").params(json.write(recipe), id).update(); }

    /** Writes down what is different in the file, but the same difference only once. */
    public void noteChanges(UUID id, List<Advisor.Change> changes, List<Advisor.Known> now) {
        if (changes.isEmpty()) return;
        var last = db.sql("select now from column_changes where dataset_id = ? order by id desc limit 1").param(id).query(String.class).optional().map(text -> json.read(text, new TypeReference<List<Advisor.Known>>() {})).orElse(null);
        if (!now.equals(last)) db.sql("insert into column_changes (dataset_id, changes, now) values (?, ?::jsonb, ?::jsonb)").params(id, json.write(changes), json.write(now)).update();
    }

    public List<ChangeSet> changes(UUID id) {
        return db.sql("select changes, happened_at from column_changes where dataset_id = ? order by id desc limit 30").param(id).query((row, number) -> new ChangeSet(json.read(row.getString(1), new TypeReference<List<Advisor.Change>>() {}), time(row, "happened_at"))).list();
    }

    @Transactional
    public UUID create(UUID user, String name, Origin origin, byte[] secret, UUID left, UUID right, Fetcher.Fetched fetched) {
        var profile = Profiler.of(new RawFile(fetched.found().table()));
        // The lock makes two requests at the same time count one after the other.
        var isDemo = db.sql("select is_demo from users where id = ? for update").param(user).query(Boolean.class).single();
        var most = isDemo ? MOST_IN_DEMO : MOST;
        if (db.sql("select count(*) from datasets where user_id = ?").param(user).query(Integer.class).single() >= most) throw Problem.conflict("You have " + most + " datasets, which is the limit. Delete one first.");
        var id = UUID.randomUUID();
        db.sql("insert into datasets (id, user_id, name, origin, secret, left_id, right_id, recipe, known_columns) values (?, ?, ?, ?::jsonb, ?, ?, ?, ?::jsonb, ?::jsonb)")
                .params(java.util.Arrays.asList(id, user, name, json.write(origin), secret, left, right, json.write(Advisor.suggest(profile)), json.write(Advisor.known(profile)))).update();
        var found = fetched.found();
        db.sql("insert into raw_files (dataset_id, content, original, format, part, parts) values (?, ?, ?, ?, ?, ?::jsonb)").params(java.util.Arrays.asList(id, found.table(), fetched.original(), found.format(), found.part(), json.write(found.parts()))).update();
        return id;
    }
}
