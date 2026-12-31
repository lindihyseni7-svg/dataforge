package online.arlindhyseni.dataforge.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Where the data of a dataset comes from. Passwords are not in here. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Origin(Kind kind, String file, String address, String header, String pageBy, String host, Integer port, String database, String username, String table, String leftKey, String rightKey, Boolean keepAll) {
    public enum Kind { FILE, PASTE, SAMPLE, ADDRESS, API, DATABASE, JOIN }

    public static Origin of(Kind kind, String file) { return new Origin(kind, file, null, null, null, null, null, null, null, null, null, null, null); }
    public static Origin address(String address) { return new Origin(Kind.ADDRESS, null, address, null, null, null, null, null, null, null, null, null, null); }
    public static Origin api(String address, String header, String pageBy) { return new Origin(Kind.API, null, address, header, pageBy, null, null, null, null, null, null, null, null); }
    public static Origin database(String host, int port, String database, String username, String table) { return new Origin(Kind.DATABASE, null, null, null, null, host, port, database, username, table, null, null, null); }
    public static Origin join(String leftKey, String rightKey, boolean keepAll) { return new Origin(Kind.JOIN, null, null, null, null, null, null, null, null, null, leftKey, rightKey, keepAll); }

    /** Files stay as they are. The others can be asked again. */
    @JsonIgnore
    public boolean isLive() { return kind == Kind.ADDRESS || kind == Kind.API || kind == Kind.DATABASE || kind == Kind.JOIN; }
}
