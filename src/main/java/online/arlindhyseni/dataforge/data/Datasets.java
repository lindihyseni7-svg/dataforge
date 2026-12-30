package online.arlindhyseni.dataforge.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.recipe.Advisor;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

@Component
public class Datasets {
    public static final int MOST = 10, MOST_IN_DEMO = 4;

    public record Dataset(UUID id, UUID userId, String name, String sourceUrl, Integer everyHours, Instant nextRunAt, Recipe recipe, Warehouse.Table table, int rows, Instant loadedAt, Warehouse.Chart chart, String shareCode) {}

    private final JdbcClient db;
    private final Json json;

    Datasets(JdbcClient db, Json json) {
        this.db = db;
        this.json = json;
    }

    private Dataset read(ResultSet row, int number) throws SQLException {
        var table = row.getString("table_name");
        return new Dataset(row.getObject("id", UUID.class), row.getObject("user_id", UUID.class), row.getString("name"), row.getString("source_url"), (Integer) row.getObject("every_hours"), time(row, "next_run_at"),
                json.read(row.getString("recipe"), Recipe.class), table == null ? null : new Warehouse.Table(table, json.read(row.getString("loaded_columns"), new TypeReference<List<Warehouse.Field>>() {})),
                row.getInt("loaded_rows"), time(row, "loaded_at"), json.read(row.getString("chart"), Warehouse.Chart.class), row.getString("share_code"));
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

    @Transactional
    public UUID create(UUID user, String name, String sourceUrl, byte[] content) {
        var file = new RawFile(content);
        // The lock makes two requests at the same time count one after the other.
        var isDemo = db.sql("select is_demo from users where id = ? for update").param(user).query(Boolean.class).single();
        var most = isDemo ? MOST_IN_DEMO : MOST;
        if (db.sql("select count(*) from datasets where user_id = ?").param(user).query(Integer.class).single() >= most) throw Problem.conflict("You have " + most + " datasets, which is the limit. Delete one first.");
        var id = UUID.randomUUID();
        db.sql("insert into datasets (id, user_id, name, source_url, recipe) values (?, ?, ?, ?, ?::jsonb)").params(id, user, name, sourceUrl, json.write(Advisor.suggest(file))).update();
        db.sql("insert into raw_files (dataset_id, content) values (?, ?)").params(id, content).update();
        return id;
    }
}
