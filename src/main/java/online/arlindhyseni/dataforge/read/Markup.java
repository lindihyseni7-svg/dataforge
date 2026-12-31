package online.arlindhyseni.dataforge.read;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

/** Tables of a web page, and lists of equal elements in XML. */
final class Markup {
    private Markup() {}

    static Reader.Found read(String text, String part) {
        var start = text.stripLeading().substring(0, Math.min(2_000, text.stripLeading().length())).toLowerCase(Locale.ROOT);
        return start.contains("<!doctype html") || start.contains("<html") || start.contains("<table") || start.contains("<head") ? html(text, part) : xml(text, part);
    }

    private static Reader.Found html(String text, String part) {
        var page = Jsoup.parse(text);
        page.select("sup.reference, style, script, .sortkey").remove();
        var tables = new LinkedHashMap<String, List<List<String>>>();
        for (var table : page.select("table")) {
            // A table around other tables only makes the layout of an old page.
            if (table.select("table").size() > 1) continue;
            var rows = rows(table);
            if (rows.size() < 2 || rows.getFirst().size() < 2) continue;
            var title = table.select("caption").text();
            if (title.isBlank()) { var before = table.previousElementSibling(); while (before != null && !before.is("h1, h2, h3, h4, div:has(> h2), div:has(> h3)")) before = before.previousElementSibling(); title = before == null ? "Table" : before.text(); }
            var name = title.length() > 80 ? title.substring(0, 80) : title;
            var unique = name;
            for (var number = 2; tables.containsKey(unique); number++) unique = name + " " + number;
            tables.put(unique, rows);
            if (tables.size() == 50) break;
        }
        if (tables.isEmpty()) throw Problem.badInput("This is a web page without a table. Perhaps it needs a sign-in, or it builds its table only in the browser.");
        var parts = tables.entrySet().stream().map(entry -> new Reader.Part(entry.getKey(), entry.getValue().size() - 1)).toList();
        var chosen = Reader.choose(parts, part);
        return new Reader.Found(Sheet.withoutTitle(tables.get(chosen.name())).bytes(), "Web page", parts.size() > 1 ? parts : List.of(), chosen.name());
    }

    private static List<List<String>> rows(Element table) {
        var rows = new ArrayList<List<String>>();
        // Cells that reach down from a row above: column -> text and how many rows are left.
        var down = new HashMap<Integer, Map.Entry<String, Integer>>();
        for (var row : table.select("tr")) {
            var cells = new ArrayList<String>();
            for (var cell : row.select("> th, > td")) {
                fill(cells, down);
                var text = cell.text().strip();
                int wide = size(cell, "colspan"), high = size(cell, "rowspan");
                for (var index = 0; index < wide; index++) {
                    if (high > 1) down.put(cells.size(), Map.entry(text, high - 1));
                    cells.add(text);
                }
            }
            fill(cells, down);
            if (!cells.isEmpty()) rows.add(cells);
            if (rows.size() > RawFile.MOST_ROWS) throw Problem.badInput("The table has more than 100,000 rows.");
        }
        return rows;
    }

    private static void fill(List<String> cells, Map<Integer, Map.Entry<String, Integer>> down) {
        for (var above = down.remove(cells.size()); above != null; above = down.remove(cells.size())) {
            if (above.getValue() > 1) down.put(cells.size(), Map.entry(above.getKey(), above.getValue() - 1));
            cells.add(above.getKey());
        }
    }

    private static int size(Element cell, String name) {
        try { return Math.clamp(Integer.parseInt(cell.attr(name).strip()), 1, name.equals("colspan") ? RawFile.MOST_COLUMNS : 1_000); } catch (NumberFormatException missing) { return 1; }
    }

    private static Reader.Found xml(String text, String part) {
        var root = Jsoup.parse(text, Parser.xmlParser());
        var groups = new LinkedHashMap<String, List<Element>>();
        for (var parent : root.getAllElements()) {
            var byName = new LinkedHashMap<String, List<Element>>();
            for (var child : parent.children()) byName.computeIfAbsent(child.tagName(), key -> new ArrayList<>()).add(child);
            byName.forEach((name, all) -> { if (all.size() > 1 && all.stream().anyMatch(one -> one.childrenSize() > 0 || one.attributesSize() > 0)) groups.computeIfAbsent(name, key -> new ArrayList<>()).addAll(all); });
        }
        if (groups.isEmpty()) throw Problem.badInput("The XML has no list of equal elements.");
        var parts = groups.entrySet().stream().limit(50).map(entry -> new Reader.Part(entry.getKey(), entry.getValue().size())).toList();
        var chosen = Reader.choose(parts, part);
        var rows = new ArrayList<Map<String, String>>();
        for (var element : groups.get(chosen.name())) {
            var row = new LinkedHashMap<String, String>();
            flat(element, "", row, 0);
            rows.add(row);
        }
        return new Reader.Found(Sheet.of(rows).bytes(), "XML", parts.size() > 1 ? parts : List.of(), chosen.name());
    }

    private static void flat(Element element, String path, Map<String, String> row, int depth) {
        element.attributes().forEach(attribute -> { if (!attribute.getKey().startsWith("xmlns")) row.put(path + attribute.getKey(), attribute.getValue()); });
        for (var child : element.children()) {
            var name = path + child.tagName();
            if (child.childrenSize() > 0 && depth < 3) flat(child, name + ".", row, depth + 1);
            else { row.merge(name, child.text(), (before, next) -> before + ", " + next); child.attributes().forEach(attribute -> row.put(name + "." + attribute.getKey(), attribute.getValue())); }
        }
        if (element.childrenSize() == 0 && !element.text().isBlank()) row.put(path.isEmpty() ? "value" : path.substring(0, path.length() - 1), element.text());
    }
}
