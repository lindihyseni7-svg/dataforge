package online.arlindhyseni.dataforge.recipe;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiConsumer;
import online.arlindhyseni.dataforge.web.Problem;
import org.apache.commons.csv.CSVException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;

/** A CSV file as it came. Finds out by itself how it is written. */
public final class RawFile {
    public static final int MOST_BYTES = 5 * 1024 * 1024, MOST_ROWS = 100_000, MOST_COLUMNS = 60;

    private final String text;
    private final char separator;
    private final List<String> headers;

    public RawFile(byte[] content) {
        text = decode(content);
        if (text.isBlank()) throw Problem.badInput("The file is empty.");
        if (text.indexOf('\0') >= 0) throw Problem.badInput("This is not a CSV file. Save the table as CSV first.");
        separator = findSeparator(text);
        var first = new ArrayList<String>();
        read(1, -1, (line, cells) -> first.addAll(List.of(cells)));
        if (first.size() > MOST_COLUMNS) throw Problem.badInput("A file can have " + MOST_COLUMNS + " columns.");
        headers = nameColumns(first);
    }

    public List<String> headers() { return headers; }

    /** Gives each row with its number in the file. Every row gets as many cells as there are headers. */
    public void forEachRow(int most, BiConsumer<Integer, String[]> use) {
        read(most, headers.size(), use);
    }

    /** The same, with only these columns in this order. The order in the file doesn't matter. */
    public void forEachRow(int most, List<String> names, BiConsumer<Integer, String[]> use) {
        var places = names.stream().mapToInt(headers::indexOf).toArray();
        for (var index = 0; index < places.length; index++) if (places[index] < 0) throw Problem.badInput("The file has no column \"" + names.get(index) + "\" any more.");
        forEachRow(most, (line, cells) -> use.accept(line, Arrays.stream(places).mapToObj(place -> cells[place]).toArray(String[]::new)));
    }

    private void read(int most, int width, BiConsumer<Integer, String[]> use) {
        var format = CSVFormat.DEFAULT.builder().setDelimiter(separator).setIgnoreEmptyLines(true).setLenientEof(true).setTrailingData(true).get();
        try (var parser = format.parse(new StringReader(text))) {
            Iterator<CSVRecord> records = parser.iterator();
            if (width >= 0 && records.hasNext()) records.next();
            for (var count = 0; count < most && records.hasNext(); count++) {
                var record = records.next();
                var cells = new String[width < 0 ? record.size() : width];
                for (var index = 0; index < cells.length; index++) cells[index] = index < record.size() ? record.get(index) : "";
                use.accept((int) record.getRecordNumber(), cells);
            }
        } catch (CSVException | UncheckedIOException problem) {
            throw Problem.badInput("The file has a mistake that makes it unreadable. Check its quotation marks.");
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    private static String decode(byte[] content) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException notUtf8) {
            // Older versions of Excel save in this way.
            text = new String(content, Charset.forName("windows-1252"));
        }
        return text.startsWith("\ufeff") ? text.substring(1) : text;
    }

    private static char findSeparator(String text) {
        var counts = new int[128];
        var quoted = false;
        for (var letter : text.toCharArray()) {
            if (letter == '"') quoted = !quoted;
            else if (!quoted && letter == '\n') break;
            else if (!quoted && letter < 128) counts[letter]++;
        }
        var best = ',';
        for (var candidate : new char[] {';', '\t', '|'}) if (counts[candidate] > counts[best]) best = candidate;
        return best;
    }

    private static List<String> nameColumns(List<String> found) {
        var names = new ArrayList<String>();
        var used = new HashSet<String>();
        for (var index = 0; index < found.size(); index++) {
            var name = found.get(index).strip();
            if (name.isEmpty()) name = "column " + (index + 1);
            if (name.length() > 80) name = name.substring(0, 80);
            var unique = name;
            for (var number = 2; !used.add(unique.toLowerCase()); number++) unique = name + " " + number;
            names.add(unique);
        }
        return names;
    }
}
