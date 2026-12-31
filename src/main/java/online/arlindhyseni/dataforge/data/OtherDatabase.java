package online.arlindhyseni.dataforge.data;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import javax.net.SocketFactory;
import online.arlindhyseni.dataforge.read.Sheet;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Reads one table of somebody's PostgreSQL. It can only read: the transaction is read-only, and nobody can write SQL here. */
@Component
public class OtherDatabase {
    public record Login(String host, int port, String database, String username, String password) {}

    private final boolean allowPrivate;

    OtherDatabase(@Value("${dataforge.allow-private-addresses}") boolean allowPrivate) { this.allowPrivate = allowPrivate; }

    /** The driver connects through these. Each one looks at the address that it really connects to. */
    public static final class PublicSockets extends SocketFactory {
        @Override public Socket createSocket() {
            return new Socket() {
                @Override public void connect(SocketAddress to, int limit) throws IOException {
                    if (!(to instanceof InetSocketAddress place) || place.getAddress() == null) throw new UnknownHostException();
                    if (!Source.isPublic(place.getAddress())) throw new Source.Refused();
                    super.connect(to, limit);
                }
            };
        }
        @Override public Socket createSocket(String host, int port) throws IOException { return connected(new InetSocketAddress(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress from, int fromPort) throws IOException { return createSocket(host, port); }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return connected(new InetSocketAddress(host, port)); }
        @Override public Socket createSocket(InetAddress host, int port, InetAddress from, int fromPort) throws IOException { return createSocket(host, port); }
        private Socket connected(SocketAddress to) throws IOException { var socket = createSocket(); socket.connect(to, 8_000); return socket; }
    }

    private Connection open(Login login) throws SQLException {
        // Only letters that can be in a name of a server, so nobody can add settings to the address of the driver.
        if (!login.host().matches("[A-Za-z0-9.-]{1,253}")) throw Problem.badInput("Write only the name of the server, such as db.example.com.");
        if (!login.database().matches("[A-Za-z0-9_.-]{1,63}")) throw Problem.badInput("This name of a database is not possible.");
        var settings = new Properties();
        settings.setProperty("user", login.username());
        settings.setProperty("password", login.password() == null ? "" : login.password());
        settings.setProperty("connectTimeout", "8");
        settings.setProperty("loginTimeout", "12");
        settings.setProperty("socketTimeout", "25");
        settings.setProperty("ApplicationName", "DataForge");
        settings.setProperty("readOnly", "true");
        // The password never travels in the open, except on the own computer in a test.
        settings.setProperty("sslmode", allowPrivate ? "prefer" : "require");
        if (!allowPrivate) settings.setProperty("socketFactory", PublicSockets.class.getName());
        var connection = DriverManager.getConnection("jdbc:postgresql://" + login.host() + ":" + login.port() + "/" + login.database(), settings);
        try {
            connection.setAutoCommit(false);
            connection.setReadOnly(true);
            try (var statement = connection.createStatement()) { statement.execute("set statement_timeout = 20000"); }
            return connection;
        } catch (SQLException problem) { connection.close(); throw problem; }
    }

    private static Problem explain(SQLException problem) {
        for (Throwable cause = problem; cause != null; cause = cause.getCause()) {
            if (cause instanceof Source.Refused) return Problem.badInput("This address is in a private network.");
            if (cause instanceof UnknownHostException) return Problem.badInput("There is no server with this name.");
        }
        return Problem.badInput(switch (problem.getSQLState() == null ? "" : problem.getSQLState()) {
            case "28P01", "28000" -> "The database refused the user or the password.";
            case "3D000" -> "There is no database with this name.";
            case "42501" -> "This user may not read the table.";
            case "57014" -> "Reading took more than 20 seconds.";
            case "08001", "08004", "08006" -> "The database can't be reached. Check the server, the port, and that it accepts encrypted connections from outside.";
            default -> "The database answered with a problem (" + problem.getSQLState() + ").";
        });
    }

    /** All tables and views that this user may read, as "schema.table". */
    public List<String> tables(Login login) {
        try (var connection = open(login)) { return tables(connection); } catch (SQLException problem) { throw explain(problem); }
    }

    private static List<String> tables(Connection connection) throws SQLException {
        var names = new ArrayList<String>();
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("""
                select table_schema || '.' || table_name from information_schema.tables
                where table_schema not in ('pg_catalog', 'information_schema') and has_table_privilege(quote_ident(table_schema) || '.' || quote_ident(table_name), 'select') order by 1 limit 500
                """)) {
            while (rows.next()) names.add(rows.getString(1));
        }
        return names;
    }

    public byte[] read(Login login, String table) {
        try (var connection = open(login)) {
            // Only a table from the list, so the name can't be anything else.
            if (table == null || !tables(connection).contains(table)) throw Problem.badInput("The table \"" + table + "\" is not there, or this user may not read it.");
            var dot = table.indexOf('.');
            var name = quote(table.substring(0, dot)) + "." + quote(table.substring(dot + 1));
            try (var statement = connection.createStatement()) {
                statement.setFetchSize(1_000);
                try (var rows = statement.executeQuery("select * from " + name + " limit " + (RawFile.MOST_ROWS + 1))) {
                    var about = rows.getMetaData();
                    var sheet = new Sheet();
                    var names = new ArrayList<String>();
                    for (var index = 1; index <= about.getColumnCount(); index++) names.add(about.getColumnName(index));
                    sheet.add(names);
                    while (rows.next()) {
                        var cells = new ArrayList<String>();
                        for (var index = 1; index <= names.size(); index++) cells.add(switch (about.getColumnTypeName(index)) {
                            case "timestamptz" -> { var time = rows.getObject(index, OffsetDateTime.class); yield time == null ? "" : time.toString(); }
                            case "timestamp" -> { var time = rows.getObject(index, LocalDateTime.class); yield time == null ? "" : time.toString(); }
                            case "bool" -> { var yes = rows.getBoolean(index); yield rows.wasNull() ? "" : yes ? "Yes" : "No"; }
                            case "bytea" -> "";
                            default -> rows.getString(index);
                        });
                        sheet.add(cells);
                    }
                    return sheet.bytes();
                }
            }
        } catch (SQLException problem) { throw explain(problem); }
    }

    private static String quote(String name) { return "\"" + name.replace("\"", "\"\"") + "\""; }
}
