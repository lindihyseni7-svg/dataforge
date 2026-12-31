package online.arlindhyseni.dataforge.read;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;

class ReaderTest {
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static List<List<String>> table(Reader.Found found) {
        var file = new RawFile(found.table());
        var rows = new ArrayList<List<String>>();
        rows.add(file.headers());
        file.forEachRow(1_000, (line, cells) -> rows.add(List.of(cells)));
        return rows;
    }
    private static List<List<String>> table(String text) { return table(Reader.read(bytes(text), null)); }

    @Test
    void readsExcelWithATitleDatesAndSheets() throws Exception {
        var content = new ClassPathResource("demo/customers.xlsx").getContentAsByteArray();
        var found = Reader.read(content, null);
        assertThat(found.format()).isEqualTo("EXCEL");
        assertThat(found.parts()).extracting(Reader.Part::name).containsExactly("Customers", "Cities");
        assertThat(found.part()).isEqualTo("Customers");
        var rows = table(found);
        assertThat(rows.getFirst()).startsWith("Name", "Email", "Phone").endsWith("Newsletter");
        assertThat(rows).hasSize(26);
        assertThat(rows.get(1).get(5)).matches("20\\d\\d-\\d\\d-\\d\\d");
        assertThat(rows.get(1).getLast()).isIn("Yes", "No");
        assertThat(table(Reader.read(content, "Cities")).get(1)).containsExactly("Prishtina", "1");
    }

    @ParameterizedTest
    @CsvSource({"dd.mm.yyyy,true", "yyyy-mm-dd hh:mm:ss,true", "General,false", "0.00,false", "'#,##0.00 \"day\"',false", "[Red]0,false", "mmm yy,true"})
    void knowsWhichNumbersAreDates(String format, boolean isDate) { assertThat(Excel.isDate(format)).isEqualTo(isDate); }

    @Test
    void countsDaysLikeExcel() {
        assertThat(Excel.date(1)).isEqualTo("1900-01-01");
        assertThat(Excel.date(61)).isEqualTo("1900-03-01");
        assertThat(Excel.date(46023.75)).isEqualTo("2026-01-01T18:00:00");
    }

    @Test
    void makesJsonFlat() {
        assertThat(table("{\"page\":1,\"small\":[{\"x\":1}],\"data\":{\"rows\":[{\"id\":1,\"at\":{\"city\":\"Peja\"},\"tags\":[\"a\",\"b\"]},{\"id\":2.50,\"extra\":null,\"at\":{\"city\":\"Prizren\"}}]}}"))
                .containsExactly(List.of("id", "at.city", "tags", "extra"), List.of("1", "Peja", "a, b", ""), List.of("2.50", "Prizren", "", ""));
        assertThat(table("[[1,\"a\"],[2,\"b\"]]").get(2)).containsExactly("2", "b");
        assertThat(table("{\"a\":1}\n\n{\"a\":2,\"b\":3}\n")).containsExactly(List.of("a", "b"), List.of("1", ""), List.of("2", "3"));
        assertThat(table("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"properties\":{\"name\":\"Peja\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[20.29,42.66]}}]}").get(1)).containsExactly("Peja", "20.29", "42.66");
        assertThatThrownBy(() -> table("{\"a\":\n[1,}")).isInstanceOf(Problem.class).hasMessage("The JSON has a mistake in line 2.");
        assertThatThrownBy(() -> table("[]")).isInstanceOf(Problem.class);
    }

    @Test
    void readsTablesOfWebPages() {
        var page = "<!DOCTYPE html><html><body><table><tr><td>menu</td></tr></table><h2>Cities</h2><table><tr><th>City</th><th colspan=2>People</th></tr><tr><td rowspan=2>Peja<sup class=reference>[1]</sup></td><td>1</td><td>2</td></tr><tr><td>3</td><td>4</td></tr></table></body></html>";
        var found = Reader.read(bytes(page), null);
        assertThat(found.part()).isEqualTo("Cities");
        assertThat(table(found)).containsExactly(List.of("City", "People", "People 2"), List.of("Peja", "1", "2"), List.of("Peja", "3", "4"));
        assertThatThrownBy(() -> table("<!doctype html><p>Sign in</p>")).hasMessageContaining("web page without a table");
    }

    @Test
    void readsXml() {
        assertThat(table("<?xml version=\"1.0\"?><shop><order id=\"1\"><city>Peja</city><to><zip>30000</zip></to></order><order id=\"2\"><city>Gjilan</city></order></shop>"))
                .containsExactly(List.of("id", "city", "to.zip"), List.of("1", "Peja", "30000"), List.of("2", "Gjilan", ""));
    }

    @Test
    void unpacksFiles() throws Exception {
        var packed = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(packed)) { gzip.write(bytes("a,b\n1,2\n")); }
        assertThat(table(Reader.read(packed.toByteArray(), null)).get(1)).containsExactly("1", "2");
        var zipped = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(zipped)) {
            for (var entry : List.of("readme.md", "one.csv", "two.json")) { zip.putNextEntry(new ZipEntry(entry)); zip.write(bytes(entry.equals("two.json") ? "[{\"c\":5}]" : "a,b\n1,2\n")); zip.closeEntry(); }
        }
        var found = Reader.read(zipped.toByteArray(), "two.json");
        assertThat(found.parts()).extracting(Reader.Part::name).containsExactly("one.csv", "two.json");
        assertThat(table(found)).containsExactly(List.of("c"), List.of("5"));
    }

    @Test
    void refusesWhatIsNoTableOrTooBig() throws Exception {
        var bomb = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(bomb)) { for (var part = 0; part < 20; part++) gzip.write(new byte[1_000_000]); }
        assertThatThrownBy(() -> Reader.read(bomb.toByteArray(), null)).hasMessageContaining("when it is unpacked");
        assertThatThrownBy(() -> Reader.read(bytes("%PDF-1.7"), null)).hasMessageContaining("PDF");
        assertThatThrownBy(() -> Reader.read(new byte[] {(byte) 0xd0, (byte) 0xcf, 0x11, (byte) 0xe0, 1}, null)).hasMessageContaining(".xlsx");
        assertThatThrownBy(() -> Reader.read(new byte[] {'P', 'K', 3, 4, 9, 9}, null)).isInstanceOf(Problem.class);
        assertThatThrownBy(() -> Reader.read(new byte[] {1, 0, 2}, null)).hasMessageContaining("not a table");
    }
}
