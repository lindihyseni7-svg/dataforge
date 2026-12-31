package online.arlindhyseni.dataforge.data;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import online.arlindhyseni.dataforge.read.JsonTable;
import online.arlindhyseni.dataforge.read.Reader;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Asks a source for its data now. */
@Component
public class Fetcher {
    /** The bytes as they came, or null when they were a CSV table already. */
    public record Fetched(byte[] original, Reader.Found found) {
        public static Fetched of(byte[] content, String part) {
            var found = Reader.read(content, part);
            return new Fetched(found.table() == content ? null : content, found);
        }
    }

    private final Source source;
    private final OtherDatabase databases;
    private final Datasets datasets;
    private final Warehouse warehouse;
    private final TransactionTemplate transaction;

    Fetcher(Source source, OtherDatabase databases, Datasets datasets, Warehouse warehouse, TransactionTemplate transaction) {
        this.source = source;
        this.databases = databases;
        this.datasets = datasets;
        this.warehouse = warehouse;
        this.transaction = transaction;
    }

    public Fetched fetch(UUID user, Origin origin, String secret, UUID left, UUID right, String part) {
        return switch (origin.kind()) {
            case ADDRESS -> Fetched.of(source.download(origin.address()), part);
            case API -> {
                var pages = source.pages(origin.address(), origin.header(), secret, origin.pageBy());
                if (pages.size() == 1) yield Fetched.of(pages.getFirst().getBytes(StandardCharsets.UTF_8), part);
                yield new Fetched(null, JsonTable.read(pages, part));
            }
            case DATABASE -> new Fetched(null, new Reader.Found(databases.read(new OtherDatabase.Login(origin.host(), origin.port(), origin.database(), origin.username(), secret), origin.table()), "PostgreSQL", List.of(), null));
            case JOIN -> transaction.execute(status -> {
                if (left == null || right == null) throw Problem.badInput("One of the two datasets was deleted, so they can't be joined again.");
                // Always in the same order, so two joins can't wait for each other.
                var first = datasets.hold(user, left.compareTo(right) < 0 ? left : right);
                var second = datasets.hold(user, left.compareTo(right) < 0 ? right : left);
                Datasets.Dataset a = first.id().equals(left) ? first : second, b = first.id().equals(left) ? second : first;
                if (a.table() == null || b.table() == null) throw Problem.badInput("Both datasets need a finished table before they can be joined.");
                return new Fetched(null, new Reader.Found(warehouse.join(a.table(), b.table(), b.name(), key(a, origin.leftKey()), key(b, origin.rightKey()), Boolean.TRUE.equals(origin.keepAll())), "Joined", List.of(), null));
            });
            case FILE, PASTE, SAMPLE -> throw Problem.badInput("A file can't be loaded again. Give a new version of it.");
        };
    }

    /** The join knows its columns by their names, because their places can change with every recipe. */
    private static String key(Datasets.Dataset dataset, String label) {
        return dataset.table().fields().stream().filter(field -> field.label().equals(label)).findFirst().map(Warehouse.Field::key)
                .orElseThrow(() -> Problem.badInput("\"" + dataset.name() + "\" has no column \"" + label + "\" any more."));
    }
}
