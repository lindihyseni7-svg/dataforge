package online.arlindhyseni.dataforge.data;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Writes down who changed what. */
@Component
public class History {
    public enum Kind { CREATED, RECIPE, SETTINGS, NEW_FILE, COLUMNS, SHARED, UNSHARED, EXPORTED, DELETED, STOPPED }
    public record Event(UUID datasetId, String datasetName, Kind kind, String detail, Instant at) {}

    private final JdbcClient db;
    private final Clock clock;

    History(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public void add(UUID user, UUID dataset, String name, Kind kind, String detail) {
        db.sql("insert into events (user_id, dataset_id, dataset_name, kind, detail, happened_at) values (?, ?, ?, ?, ?, ?)")
                .params(user, dataset, name, kind.name(), detail.length() > 300 ? detail.substring(0, 300) : detail, clock.instant().atOffset(ZoneOffset.UTC)).update();
    }

    public List<Event> of(UUID user, UUID dataset) {
        return db.sql("select * from events where user_id = :user and (cast(:dataset as uuid) is null or dataset_id = :dataset) order by id desc limit 100").param("user", user).param("dataset", dataset, java.sql.Types.OTHER)
                .query((row, number) -> new Event(row.getObject("dataset_id", UUID.class), row.getString("dataset_name"), Kind.valueOf(row.getString("kind")), row.getString("detail"), Datasets.time(row, "happened_at"))).list();
    }
}
