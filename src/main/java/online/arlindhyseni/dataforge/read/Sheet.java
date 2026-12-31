package online.arlindhyseni.dataforge.read;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;

/** Collects rows from any kind of source and writes them as CSV, so everything after it has to know only one kind of file. */
public final class Sheet {
    /** A small packed file can hold a lot of text. */
    static final int MOST_LETTERS = 10_000_000;

    private final StringBuilder text = new StringBuilder();
    private int rows;

    public void add(List<String> cells) {
        if (rows++ > RawFile.MOST_ROWS) throw Problem.badInput("The table has more than 100,000 rows.");
        if (cells.size() > RawFile.MOST_COLUMNS) throw Problem.badInput("The table has " + cells.size() + " columns. " + RawFile.MOST_COLUMNS + " are possible.");
        for (var index = 0; index < cells.size(); index++) {
            if (index > 0) text.append(',');
            var cell = cells.get(index) == null ? "" : cells.get(index).replace("\0", "");
            // Always with marks, so a row of empty cells is still a row, and no letter inside can be a separator.
            text.append('"').append(cell.replace("\"", "\"\"")).append('"');
        }
        text.append("\r\n");
        if (text.length() > MOST_LETTERS) throw Problem.badInput("The table has more than 10 MB of text.");
    }

    /** The rows after the first one, which has the names. */
    public int rows() { return Math.max(0, rows - 1); }

    public byte[] bytes() {
        if (rows == 0) throw Problem.badInput("There is no table in it.");
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Rows that name their cells, like objects in JSON. A name that comes later gets a column too. */
    static Sheet of(List<Map<String, String>> rows) {
        var names = new LinkedHashMap<String, Boolean>();
        rows.forEach(row -> row.keySet().forEach(name -> names.put(name, true)));
        var sheet = new Sheet();
        sheet.add(List.copyOf(names.keySet()));
        for (var row : rows) sheet.add(names.keySet().stream().map(name -> row.getOrDefault(name, "")).toList());
        return sheet;
    }

    /** People write titles over their tables. The names are in the first row that is nearly as wide as the widest one. */
    static Sheet withoutTitle(List<List<String>> rows) {
        var filled = rows.stream().map(row -> (int) row.stream().filter(cell -> !cell.isBlank()).count()).toList();
        var widest = filled.stream().limit(30).mapToInt(Integer::intValue).max().orElse(0);
        var first = 0;
        while (first < rows.size() && (filled.get(first) == 0 || filled.get(first) < widest * 0.6)) first++;
        var width = rows.stream().skip(first).mapToInt(row -> { for (var index = row.size(); index > 0; index--) if (!row.get(index - 1).isBlank()) return index; return 0; }).max().orElse(0);
        var sheet = new Sheet();
        for (var index = first; index < rows.size(); index++) {
            if (filled.get(index) == 0) continue;
            var row = new ArrayList<>(rows.get(index).subList(0, Math.min(width, rows.get(index).size())));
            while (row.size() < width) row.add("");
            sheet.add(row);
        }
        return sheet;
    }
}
