package online.arlindhyseni.dataforge.read;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Finds the lists in JSON and makes them flat: {"address": {"city": "Peja"}} becomes the column "address.city". */
public final class JsonTable {
    private JsonTable() {}

    private static final JsonMapper MAPPER = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).disable(tools.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    private static final String WHOLE = "whole file";

    /** Several texts are the pages of one answer. */
    public static Reader.Found read(List<String> pages, String part) {
        var first = tree(pages.getFirst());
        var isLines = first.lines();
        var lists = new LinkedHashMap<String, JsonNode>();
        find(first.node(), "", lists, 0);
        if (lists.isEmpty() && first.node().isObject()) lists.put(WHOLE, MAPPER.createArrayNode().add(first.node()));
        var parts = lists.entrySet().stream().limit(50).map(entry -> new Reader.Part(entry.getKey(), entry.getValue().size())).toList();
        var chosen = Reader.choose(parts, part);
        var rows = new ArrayList<Map<String, String>>();
        add(lists.get(chosen.name()), rows);
        for (var page : pages.subList(1, pages.size())) {
            var more = new LinkedHashMap<String, JsonNode>();
            find(tree(page).node(), "", more, 0);
            if (more.containsKey(chosen.name())) add(more.get(chosen.name()), rows);
        }
        if (rows.isEmpty()) throw Problem.badInput("The list is empty.");
        return new Reader.Found(Sheet.of(rows).bytes(), isLines ? "JSON lines" : "JSON", parts.size() > 1 ? parts : List.of(), chosen.name());
    }

    /** How many rows the list has, to know when the pages end. */
    public static int count(String page, String part) {
        var lists = new LinkedHashMap<String, JsonNode>();
        find(tree(page).node(), "", lists, 0);
        return part == null ? lists.values().stream().mapToInt(JsonNode::size).max().orElse(0) : lists.containsKey(part) ? lists.get(part).size() : 0;
    }

    private record Tree(JsonNode node, boolean lines) {}

    private static Tree tree(String text) {
        try {
            return new Tree(MAPPER.readTree(text), false);
        } catch (JacksonException notOne) {
            // Or it has one object in each line.
            var list = MAPPER.createArrayNode();
            var number = 0;
            for (var line : (Iterable<String>) text.lines()::iterator) {
                number++;
                if (line.isBlank()) continue;
                try {
                    list.add(MAPPER.readTree(line));
                } catch (JacksonException wrong) {
                    var at = notOne.getLocation();
                    throw Problem.badInput(list.size() < 2 && at != null ? "The JSON has a mistake in line " + at.getLineNr() + "." : "Line " + number + " is not correct JSON.");
                }
                if (list.size() > RawFile.MOST_ROWS) throw Problem.badInput("The file has more than 100,000 rows.");
            }
            return new Tree(list, true);
        }
    }

    private static void find(JsonNode node, String path, Map<String, JsonNode> lists, int depth) {
        if (node.isArray()) {
            if (!node.isEmpty() && (node.get(0).isObject() || node.get(0).isArray() || path.isEmpty())) lists.put(path.isEmpty() ? WHOLE : path, node);
        } else if (node.isObject() && depth < 4) {
            node.properties().forEach(entry -> find(entry.getValue(), path.isEmpty() ? entry.getKey() : path + "." + entry.getKey(), lists, depth + 1));
        }
    }

    private static void add(JsonNode list, List<Map<String, String>> rows) {
        for (var item : list) {
            if (rows.size() > RawFile.MOST_ROWS) throw Problem.badInput("The list has more than 100,000 rows.");
            var row = new LinkedHashMap<String, String>();
            if (item.isObject() && item.path("type").asString("").equals("Feature") && item.path("properties").isObject()) {
                // A point on a map, as in GeoJSON.
                if (item.has("id")) row.put("id", item.get("id").asString());
                flat(item.get("properties"), "", row, 0);
                var place = item.path("geometry");
                if (place.path("type").asString("").equals("Point")) { row.put("longitude", place.at("/coordinates/0").asString("")); row.put("latitude", place.at("/coordinates/1").asString("")); }
            } else if (item.isObject()) flat(item, "", row, 0);
            else if (item.isArray()) for (var index = 0; index < item.size(); index++) row.put("column " + (index + 1), text(item.get(index)));
            else row.put("value", text(item));
            rows.add(row);
        }
    }

    private static void flat(JsonNode node, String path, Map<String, String> row, int depth) {
        for (var entry : node.properties()) {
            var name = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
            if (entry.getValue().isObject() && depth < 3) flat(entry.getValue(), name, row, depth + 1);
            else row.put(name, text(entry.getValue()));
        }
    }

    private static String text(JsonNode value) {
        if (value.isNull()) return "";
        if (value.isArray()) {
            var parts = new ArrayList<String>();
            for (var item : value) { if (item.isContainer()) return value.toString(); parts.add(item.isNull() ? "" : item.asString()); }
            return String.join(", ", parts);
        }
        return value.isObject() ? value.toString() : value.isNumber() ? value.decimalValue().toPlainString() : value.asString();
    }
}
