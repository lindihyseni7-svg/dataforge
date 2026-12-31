package online.arlindhyseni.dataforge.data;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import online.arlindhyseni.dataforge.read.Sheet;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.recipe.Recipe;
import online.arlindhyseni.dataforge.recipe.Recipe.Type;
import online.arlindhyseni.dataforge.web.Problem;
import org.postgresql.PGConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The tables with the clean data. Their names and the names of their columns are made here (c0, c1, ...),
 * so nothing that a person wrote becomes a part of an SQL command.
 */
@Component
public class Warehouse {
    /** One column of a loaded table. */
    public record Field(String key, String label, Type type) {}
    public record Table(String name, List<Field> fields) {
        Field field(String key) {
            return fields.stream().filter(field -> field.key().equals(key)).findFirst().orElseThrow(() -> Problem.badInput("This column does not exist any more."));
        }
    }
    /** What to show. The filter is for one column with one value, and empty for cells without a value. */
    public record Query(String search, String sort, Boolean down, String filter, String value) {}
    public record Page(List<Object[]> rows, long total) {}
    public record Profile(String label, Type type, long filled, long different, String least, String most) {}

    public enum Measure { COUNT, SUM, AVERAGE, LEAST, MOST }
    public record Chart(String by, Measure measure, String of) {}
    /** The value to filter by is only there when a bar stands for exactly one value. */
    public record Point(String label, BigDecimal value, long rows, String filter) {}
    public record ChartData(String kind, List<Point> points, long groups) {}

    private static final int BARS = 12;

    private final JdbcClient db;
    private final JdbcTemplate template;

    Warehouse(JdbcClient db, JdbcTemplate template) {
        this.db = db;
        this.template = template;
    }

    public static List<Field> fieldsOf(Recipe recipe) {
        var fields = new ArrayList<Field>();
        for (var column : recipe.kept()) fields.add(new Field("c" + fields.size(), column.label(), recipe.isMasked(column.name()) ? Type.TEXT : column.type()));
        return fields;
    }

    private static String sqlType(Type type) {
        return switch (type) { case TEXT -> "text"; case NUMBER -> "numeric"; case DATE -> "date"; case TIME -> "timestamptz"; case YES_NO -> "boolean"; };
    }

    /** Fills a new table with COPY, which is much faster than single inserts. Runs in the transaction of the caller. */
    public Table create(UUID run, List<Field> fields, Iterable<Object[]> rows) {
        var table = new Table("warehouse.r_" + run.toString().replace("-", ""), fields);
        db.sql("create table " + table.name() + " (line serial primary key, " + fields.stream().map(field -> field.key() + " " + sqlType(field.type())).collect(Collectors.joining(", ")) + ")").update();
        template.execute((java.sql.Connection connection) -> {
            var copy = connection.unwrap(PGConnection.class).getCopyAPI().copyIn("copy " + table.name() + " (" + fields.stream().map(Field::key).collect(Collectors.joining(", ")) + ") from stdin");
            try {
                var text = new StringBuilder();
                for (var row : rows) {
                    for (var index = 0; index < row.length; index++) text.append(index == 0 ? "" : "\t").append(escape(row[index]));
                    text.append('\n');
                    if (text.length() > 60_000) { send(copy, text); text.setLength(0); }
                }
                send(copy, text);
                copy.endCopy();
            } finally {
                if (copy.isActive()) copy.cancelCopy();
            }
            return null;
        });
        return table;
    }

    private static void send(org.postgresql.copy.CopyIn copy, StringBuilder text) throws SQLException {
        var bytes = text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        copy.writeToCopy(bytes, 0, bytes.length);
    }

    private static String escape(Object value) {
        return switch (value) {
            case null -> "\\N";
            case BigDecimal number -> number.toPlainString();
            case String text -> text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
            default -> value.toString();
        };
    }

    public void drop(String table) {
        if (table != null) db.sql("drop table if exists " + table).update();
    }

    /**
     * Puts the rows of two tables next to each other where the keys are the same, and gives them as a new file.
     * Capitals don't matter. With "keepAll" the rows of the left table stay also when the right one has nothing for them.
     */
    public byte[] join(Table left, Table right, String rightName, String leftKey, String rightKey, boolean keepAll) {
        var sheet = new Sheet();
        var names = new ArrayList<String>(left.fields().stream().map(Field::label).toList());
        var added = right.fields().stream().filter(field -> !field.key().equals(rightKey)).toList();
        for (var field : added) names.add(names.stream().anyMatch(name -> name.equalsIgnoreCase(field.label())) ? field.label() + " (" + rightName + ")" : field.label());
        sheet.add(names);
        var fields = new ArrayList<Field>(left.fields());
        fields.addAll(added);
        var columns = left.fields().stream().map(field -> "l." + field.key()).collect(Collectors.joining(", ")) + added.stream().map(field -> ", r." + field.key()).collect(Collectors.joining());
        var both = new Table("", fields);
        db.sql("select " + columns + " from " + left.name() + " l " + (keepAll ? "left " : "") + "join " + right.name() + " r on lower(l." + left.field(leftKey).key() + "::text) = lower(r." + right.field(rightKey).key() + "::text) order by l.line, r.line limit " + (RawFile.MOST_ROWS + 1))
                .withFetchSize(1_000).query(row -> { sheet.add(java.util.Arrays.stream(cells(both, row)).map(value -> switch (value) { case null -> ""; case BigDecimal number -> number.toPlainString(); case Boolean yes -> yes ? "Yes" : "No"; default -> value.toString(); }).toList()); });
        if (sheet.rows() == 0) throw Problem.badInput("No row of the two tables has the same value. Check the columns that you chose.");
        return sheet.bytes();
    }

    /** How full each column is, and what is in it. */
    public List<Profile> profile(Table table) {
        var all = new ArrayList<Profile>();
        for (var field : table.fields()) {
            var key = field.key();
            var hasOrder = field.type() != Type.TEXT && field.type() != Type.YES_NO;
            all.add(db.sql("select count(%1$s), count(distinct %1$s), %2$s from %3$s".formatted(key, hasOrder ? "min(" + key + ")::text, max(" + key + ")::text" : "null, null", table.name()))
                    .query((row, number) -> new Profile(field.label(), field.type(), row.getLong(1), row.getLong(2), row.getString(3), row.getString(4))).single());
        }
        return all;
    }

    private record Where(String sql, Map<String, Object> values) {}

    private static Where where(Table table, Query query) {
        var parts = new ArrayList<String>();
        var values = new HashMap<String, Object>();
        if (query.search() != null && !query.search().isBlank()) {
            parts.add("(" + table.fields().stream().map(field -> "position(lower(:search) in lower(" + field.key() + "::text)) > 0").collect(Collectors.joining(" or ")) + ")");
            values.put("search", query.search().strip());
        }
        if (query.filter() != null) {
            var field = table.field(query.filter());
            if (query.value() == null || query.value().isEmpty()) parts.add(field.key() + " is null");
            else { parts.add(field.key() + "::text = :value"); values.put("value", query.value()); }
        }
        return new Where(parts.isEmpty() ? "" : " where " + String.join(" and ", parts), values);
    }

    private static String select(Table table, Query query, Where where) {
        var order = query.sort() == null ? "line" : table.field(query.sort()).key() + (Boolean.TRUE.equals(query.down()) ? " desc" : "") + " nulls last, line";
        return "select " + table.fields().stream().map(Field::key).collect(Collectors.joining(", ")) + " from " + table.name() + where.sql() + " order by " + order;
    }

    private static Object cell(java.sql.ResultSet row, int index, Type type) throws SQLException {
        return switch (type) {
            case NUMBER -> row.getBigDecimal(index);
            case TIME -> { var time = row.getObject(index, OffsetDateTime.class); yield time == null ? null : time.toInstant().toString(); }
            case YES_NO -> { var value = row.getBoolean(index); yield row.wasNull() ? null : value; }
            default -> row.getString(index);
        };
    }

    private static Object[] cells(Table table, java.sql.ResultSet row) throws SQLException {
        var cells = new Object[table.fields().size()];
        for (var index = 0; index < cells.length; index++) cells[index] = cell(row, index + 1, table.fields().get(index).type());
        return cells;
    }

    public Page rows(Table table, Query query, int page, int size) {
        var where = where(table, query);
        var total = db.sql("select count(*) from " + table.name() + where.sql()).params(where.values()).query(Long.class).single();
        var rows = db.sql(select(table, query, where) + " limit " + size + " offset " + (long) page * size).params(where.values()).query((row, number) -> cells(table, row)).list();
        return new Page(rows, total);
    }

    public void export(Table table, Query query, Writer to) {
        var where = where(table, query);
        try {
            to.write(table.fields().stream().map(field -> quote(field.label())).collect(Collectors.joining(",")) + "\r\n");
            // Asks for 1,000 rows at a time, so the whole table is never in the memory.
            try (var rows = db.sql(select(table, query, where)).withFetchSize(1_000).params(where.values()).query((row, number) -> cells(table, row)).stream()) {
                for (var row : (Iterable<Object[]>) rows::iterator) {
                    for (var index = 0; index < row.length; index++) {
                        if (index > 0) to.write(',');
                        to.write(row[index] == null ? "" : row[index] instanceof BigDecimal number ? number.toPlainString() : quote(row[index].toString()));
                    }
                    to.write("\r\n");
                }
            }
        } catch (IOException closed) {
            throw new java.io.UncheckedIOException(closed);
        }
    }

    /** A text like "=1+1" would run as a formula in Excel. The apostrophe makes it a text again. */
    static String quote(String text) {
        var safe = !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0 ? "'" + text : text;
        return safe.matches("(?s).*[\",\r\n].*") ? "\"" + safe.replace("\"", "\"\"") + "\"" : safe;
    }

    public ChartData chart(Table table, Chart chart) {
        var by = table.field(chart.by());
        var measure = "count(*)";
        if (chart.measure() != Measure.COUNT) {
            var of = table.field(chart.of());
            if (of.type() != Type.NUMBER) throw Problem.badInput("Choose a column with numbers.");
            measure = switch (chart.measure()) { case SUM -> "sum"; case AVERAGE -> "avg"; case LEAST -> "min"; default -> "max"; } + "(" + of.key() + ")";
        }
        return switch (by.type()) {
            case TEXT, YES_NO -> values(table, by, measure);
            case NUMBER -> ranges(table, by, measure);
            case DATE, TIME -> times(table, by, measure);
        };
    }

    private ChartData values(Table table, Field by, String measure) {
        var groups = db.sql("select count(distinct coalesce(" + by.key() + "::text, '')) from " + table.name()).query(Long.class).single();
        var points = db.sql("select " + by.key() + "::text, round(" + measure + ", 4), count(*) from " + table.name() + " group by 1 order by 2 desc nulls last, 1 limit " + BARS)
                .query((row, number) -> new Point(name(row.getString(1), by.type()), row.getBigDecimal(2), row.getLong(3), row.getString(1) == null ? "" : row.getString(1))).list();
        return new ChartData("VALUES", points, groups);
    }

    private static String name(String value, Type type) {
        return value == null ? "Empty" : type == Type.YES_NO ? (value.equals("true") ? "Yes" : "No") : value;
    }

    private ChartData ranges(Table table, Field by, String measure) {
        var ends = db.sql("select min(%1$s), max(%1$s) from %2$s".formatted(by.key(), table.name())).query((row, number) -> new BigDecimal[] {row.getBigDecimal(1), row.getBigDecimal(2)}).single();
        if (ends[0] == null) return new ChartData("RANGES", List.of(), 0);
        var step = niceStep(ends[1].subtract(ends[0]).doubleValue() / 10);
        var found = db.sql("select floor(" + by.key() + " / :step) as part, round(" + measure + ", 4), count(*) from " + table.name() + " where " + by.key() + " is not null group by 1 order by 1").param("step", step)
                .query((row, number) -> Map.entry(row.getBigDecimal(1).toBigInteger(), new Point("", row.getBigDecimal(2), row.getLong(3), null))).list();
        var points = new ArrayList<Point>();
        var next = found.getFirst().getKey();
        for (var entry : found) {
            // A gap in the numbers has to be a gap in the chart.
            for (; next.compareTo(entry.getKey()) < 0; next = next.add(java.math.BigInteger.ONE)) points.add(new Point(range(next, step), null, 0, null));
            points.add(new Point(range(next, step), entry.getValue().value(), entry.getValue().rows(), null));
            next = next.add(java.math.BigInteger.ONE);
        }
        return new ChartData("RANGES", points, points.size());
    }

    private static String range(java.math.BigInteger part, BigDecimal step) {
        var from = step.multiply(new BigDecimal(part));
        return from.stripTrailingZeros().toPlainString() + " to " + from.add(step).stripTrailingZeros().toPlainString();
    }

    /** 1, 2 or 5 with zeros, so the limits are numbers that people like to read. */
    static BigDecimal niceStep(double about) {
        if (!(about > 0)) return BigDecimal.ONE;
        var power = (int) Math.floor(Math.log10(about));
        var first = about / Math.pow(10, power);
        return BigDecimal.valueOf(first <= 1 ? 1 : first <= 2 ? 2 : first <= 5 ? 5 : 10).scaleByPowerOfTen(power);
    }

    private ChartData times(Table table, Field by, String measure) {
        var days = db.sql("select (max(%1$s)::date - min(%1$s)::date) from %2$s".formatted(by.key(), table.name())).query(Integer.class).optional().orElse(null);
        if (days == null) return new ChartData("DAY", List.of(), 0);
        var unit = days <= 62 ? "day" : days <= 366 * 5 ? "month" : "year";
        // generate_series gives also the days on which nothing happened.
        var time = by.type() == Type.TIME ? by.key() + " at time zone 'UTC'" : by.key() + "::timestamp";
        var points = db.sql("""
                with found as (select date_trunc('%1$s', %2$s) as part, round(%3$s, 4) as value, count(*) as rows from %4$s where %5$s is not null group by 1)
                select part::date::text, case when '%3$s' = 'count(*)' then coalesce(value, 0) else value end, coalesce(rows, 0)
                from generate_series((select min(part) from found), (select max(part) from found), interval '1 %1$s') as part left join found using (part) order by 1
                """.formatted(unit, time, measure, table.name(), by.key())).query((row, number) -> new Point(row.getString(1), row.getBigDecimal(2), row.getLong(3), null)).list();
        return new ChartData(unit.toUpperCase(), points, points.size());
    }
}
