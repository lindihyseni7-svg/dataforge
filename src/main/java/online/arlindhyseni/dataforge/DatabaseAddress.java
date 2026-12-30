package online.arlindhyseni.dataforge;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Database providers show an address like "postgresql://user:password@host/name", but Java wants "jdbc:postgresql://" and the account in extra settings. Both work here. */
final class DatabaseAddress {
    private DatabaseAddress() {}

    static Map<String, String> settings(String text) {
        var address = text == null ? "" : text.strip().replaceAll("^[\"']|[\"']$", "").strip();
        if (!address.matches("(?i)postgres(ql)?://.*")) return Map.of();
        // The message doesn't repeat the address, because it would write the password into the log.
        var problem = new IllegalStateException("The address of the database is not complete. It looks like postgresql://user:password@host/name.");
        URI uri;
        try { uri = URI.create(address); } catch (IllegalArgumentException wrong) { throw problem; }
        var account = uri.getRawUserInfo() == null ? new String[0] : uri.getRawUserInfo().split(":", 2);
        if (account.length != 2 || uri.getHost() == null || uri.getPath().length() < 2) throw problem;
        // The app keeps its own connections open, so it doesn't need the pooler of Neon, which can't keep locks.
        var host = uri.getHost().replace("-pooler.", ".");
        var ssl = uri.getQuery() != null && uri.getQuery().contains("sslmode=require") ? "?sslmode=require" : "";
        return Map.of(
            "spring.datasource.url", "jdbc:postgresql://%s:%d%s%s".formatted(host, uri.getPort() > 0 ? uri.getPort() : 5432, uri.getRawPath(), ssl),
            "spring.datasource.username", decode(account[0]),
            "spring.datasource.password", decode(account[1]));
    }

    private static String decode(String text) {
        return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
