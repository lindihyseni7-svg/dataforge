package online.arlindhyseni.dataforge.read;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;

/** Finds out what a file is by looking into it, not at its name, and makes a CSV table of it. */
public final class Reader {
    private Reader() {}

    static final int MOST_UNPACKED = 60 * 1024 * 1024;

    /** One table of a file: a sheet in Excel, a list in JSON, a file in a ZIP. */
    public record Part(String name, int rows) {}
    /** The table as CSV, and which other tables the file has. */
    public record Found(byte[] table, String format, List<Part> parts, String part) {}

    public static Found read(byte[] content, String part) {
        if (content.length == 0) throw Problem.badInput("The file is empty.");
        if (starts(content, 0x1f, 0x8b)) return read(unpack(content), part);
        if (starts(content, 'P', 'K', 3, 4)) {
            var names = names(content);
            if (names.contains("xl/workbook.xml")) return Excel.read(content, part);
            return zip(content, names, part);
        }
        if (starts(content, 0xd0, 0xcf, 0x11, 0xe0)) throw Problem.badInput("This is the old Excel format. Open it and save it as .xlsx.");
        if (starts(content, '%', 'P', 'D', 'F')) throw Problem.badInput("This is a PDF. DataForge needs the table itself, for example as Excel or CSV.");
        if (content.length > RawFile.MOST_BYTES * 2) throw Problem.badInput("The file has more than 10 MB of text.");
        var text = RawFile.decode(content);
        var start = text.stripLeading();
        if (start.startsWith("{") || start.startsWith("[")) return JsonTable.read(List.of(text), part);
        if (start.startsWith("<")) return Markup.read(text, part);
        // Reads the names once, so a wrong file is refused here and not later.
        new RawFile(content);
        return new Found(content, "CSV", List.of(), null);
    }

    static boolean starts(byte[] content, int... first) {
        if (content.length < first.length) return false;
        for (var index = 0; index < first.length; index++) if ((content[index] & 255) != first[index]) return false;
        return true;
    }

    private static byte[] unpack(byte[] content) {
        try (var stream = new GZIPInputStream(new ByteArrayInputStream(content))) {
            return all(stream, RawFile.MOST_BYTES * 2);
        } catch (IOException broken) {
            throw Problem.badInput("The packed file is damaged.");
        }
    }

    static byte[] all(InputStream stream, int most) throws IOException {
        var result = new ByteArrayOutputStream();
        var part = new byte[16_384];
        for (int count; (count = stream.read(part)) >= 0; ) {
            result.write(part, 0, count);
            if (result.size() > most) throw Problem.badInput("The file has more than " + most / 1024 / 1024 + " MB when it is unpacked.");
        }
        return result.toByteArray();
    }

    /** Also counts how big everything is, because a ZIP of a few KB can hold gigabytes. */
    private static List<String> names(byte[] content) {
        var names = new ArrayList<String>();
        long size = 0;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            var part = new byte[16_384];
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.isDirectory()) names.add(entry.getName());
                for (int count; (count = zip.read(part)) >= 0; ) if ((size += count) > MOST_UNPACKED) throw Problem.badInput("The file has more than " + MOST_UNPACKED / 1024 / 1024 + " MB when it is unpacked.");
                if (names.size() > 2_000) throw Problem.badInput("The ZIP has too many files.");
            }
        } catch (IOException | IllegalArgumentException broken) {
            throw Problem.badInput("The packed file is damaged.");
        }
        return names;
    }

    private static Found zip(byte[] content, List<String> names, String part) {
        var tables = names.stream().filter(name -> !name.startsWith("__MACOSX/") && name.toLowerCase(Locale.ROOT).matches(".*\\.(csv|tsv|txt|json|jsonl|ndjson|geojson|xml|html|xlsx)$")).toList();
        if (tables.isEmpty()) throw Problem.badInput("The ZIP has no table, such as a CSV, Excel or JSON file.");
        var chosen = part != null && tables.contains(part) ? part : tables.getFirst();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.getName().equals(chosen)) continue;
                var inner = read(all(zip, RawFile.MOST_BYTES * 2), null);
                return new Found(inner.table(), inner.format(), tables.size() > 1 ? tables.stream().limit(50).map(name -> new Part(name, -1)).toList() : List.of(), chosen);
            }
        } catch (IOException broken) { /* The same message as below. */ }
        throw Problem.badInput("The packed file is damaged.");
    }

    static Part choose(List<Part> parts, String wanted) {
        return parts.stream().filter(part -> part.name().equals(wanted)).findFirst()
                // Without a wish it is the biggest table.
                .orElseGet(() -> parts.stream().max((a, b) -> a.rows() == b.rows() ? parts.indexOf(b) - parts.indexOf(a) : a.rows() - b.rows()).orElseThrow(() -> Problem.badInput("There is no table in it.")));
    }
}
