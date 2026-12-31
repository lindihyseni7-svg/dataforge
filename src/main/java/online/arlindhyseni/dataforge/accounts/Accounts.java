package online.arlindhyseni.dataforge.accounts;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import online.arlindhyseni.dataforge.data.History;
import online.arlindhyseni.dataforge.data.Warehouse;
import online.arlindhyseni.dataforge.web.Problem;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class Accounts {
    static final Duration DEMO_LIVES = Duration.ofDays(1);
    /** One that waited for so long shows old dates. */
    static final Duration DEMO_WAITS = Duration.ofDays(14);
    private static final int MOST_DEMOS = 50;

    public record User(UUID id, String name, String email, boolean isDemo) {}

    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final Warehouse warehouse;
    private final History history;
    private final Clock clock;
    private final String nobody;

    Accounts(JdbcClient db, PasswordEncoder passwords, Warehouse warehouse, History history, Clock clock) {
        this.db = db;
        this.passwords = passwords;
        this.warehouse = warehouse;
        this.history = history;
        this.clock = clock;
        nobody = passwords.encode(UUID.randomUUID().toString());
    }

    public User get(UUID id) {
        return db.sql("select id, name, email, is_demo from users where id = ?").param(id)
                .query((row, number) -> new User(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getBoolean(4))).optional().orElse(null);
    }

    UUID register(String name, String email, String password) {
        var id = UUID.randomUUID();
        var count = db.sql("insert into users (id, name, email, password_hash) values (?, ?, ?, ?) on conflict (email) do nothing").params(id, name.strip(), email.strip().toLowerCase(Locale.ROOT), passwords.encode(password)).update();
        if (count == 0) throw Problem.conflict("This email has an account already. Sign in instead.");
        return id;
    }

    UUID signIn(String email, String password) {
        record Found(UUID id, String hash) {}
        var found = db.sql("select id, password_hash from users where email = ? and not is_demo").param(email.strip().toLowerCase(Locale.ROOT)).query((row, number) -> new Found(row.getObject(1, UUID.class), row.getString(2))).optional();
        // Always compares a password, so the time doesn't say if there is an account.
        var fits = passwords.matches(password, found.map(Found::hash).orElse(nobody));
        if (!fits || found.isEmpty()) throw new Problem(HttpStatus.UNAUTHORIZED, "The email or the password is wrong.");
        return found.get().id();
    }

    boolean isFull() { return db.sql("select count(*) from users where is_demo").query(Integer.class).single() >= MOST_DEMOS; }

    UUID createDemo() {
        if (isFull()) throw new Problem(HttpStatus.SERVICE_UNAVAILABLE, "Too many people try the demo now. Come back later, or create an account.");
        var id = UUID.randomUUID();
        db.sql("insert into users (id, name, email, password_hash, is_demo, created_at) values (?, 'Guest', ?, ?, true, ?)").params(id, id + "@demo.invalid", nobody, clock.instant().atOffset(ZoneOffset.UTC)).update();
        return id;
    }

    @Transactional
    public void delete(UUID user) {
        // First the lock, so a run that is about to finish can't leave a table behind.
        var tables = db.sql("select table_name from datasets where user_id = ? for update").param(user).query((row, number) -> java.util.Optional.ofNullable(row.getString(1))).list();
        db.sql("delete from users where id = ?").param(user).update();
        tables.forEach(table -> table.ifPresent(warehouse::drop));
    }

    @Transactional
    public void deleteDataset(UUID user, UUID dataset) {
        var table = db.sql("select table_name from datasets where id = ? and user_id = ? for update").params(dataset, user).query((row, number) -> java.util.Optional.ofNullable(row.getString(1))).optional().orElseThrow(Problem::notFound);
        history.add(user, dataset, db.sql("select name from datasets where id = ?").param(dataset).query(String.class).single(), History.Kind.DELETED, "");
        db.sql("delete from datasets where id = ?").param(dataset).update();
        table.ifPresent(warehouse::drop);
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
    public void deleteOldDemos() {
        for (var id : db.sql("select id from users where is_demo and created_at < case when is_waiting then ? else ? end")
                .params(clock.instant().minus(DEMO_WAITS).atOffset(ZoneOffset.UTC), clock.instant().minus(DEMO_LIVES).atOffset(ZoneOffset.UTC)).query(UUID.class).list()) {
            try { delete(id); } catch (RuntimeException problem) { LoggerFactory.getLogger(Accounts.class).error("A demo could not be deleted", problem); }
        }
    }
}
