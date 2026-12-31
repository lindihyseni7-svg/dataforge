package online.arlindhyseni.dataforge.accounts;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import online.arlindhyseni.dataforge.data.Demo;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Filling a demo takes many seconds on a small server. So some are filled before anybody asks,
 * and because they wait in the database, one is ready also when the server has just started.
 */
@Component
public class Guests {
    private static final int READY = 2;

    private final Accounts accounts;
    private final Demo demo;
    private final JdbcClient db;
    private final Clock clock;

    Guests(Accounts accounts, Demo demo, JdbcClient db, Clock clock) {
        this.accounts = accounts;
        this.demo = demo;
        this.db = db;
        this.clock = clock;
    }

    /** The day of a demo starts when somebody takes it. */
    UUID welcome() {
        return db.sql("update users set is_waiting = false, created_at = ? where id = (select id from users where is_waiting order by created_at limit 1 for update skip locked) returning id")
                .param(clock.instant().atOffset(ZoneOffset.UTC)).query(UUID.class).optional().orElseGet(this::make);
    }

    public void prepare() {
        if (db.sql("select count(*) from users where is_waiting").query(Integer.class).single() >= READY || accounts.isFull()) return;
        db.sql("update users set is_waiting = true where id = ?").param(make()).update();
    }

    private UUID make() {
        var id = accounts.createDemo();
        demo.fill(id);
        return id;
    }

    @Component
    @ConditionalOnBooleanProperty("dataforge.worker")
    static class Plan {
        private final Guests guests;

        Plan(Guests guests) { this.guests = guests; }

        @Scheduled(initialDelay = 30_000, fixedDelay = 20_000)
        void prepare() { guests.prepare(); }
    }
}
