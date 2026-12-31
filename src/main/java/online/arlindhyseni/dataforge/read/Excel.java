package online.arlindhyseni.dataforge.read;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import online.arlindhyseni.dataforge.recipe.RawFile;
import online.arlindhyseni.dataforge.web.Problem;
import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ExcelReaderException;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.ReadingOptions;

final class Excel {
    private Excel() {}

    static Reader.Found read(byte[] content, String part) {
        try (var book = new ReadableWorkbook(new ByteArrayInputStream(content), new ReadingOptions(true, false))) {
            var sheets = new ArrayList<Reader.Part>();
            for (var sheet : book.getSheets().toList()) try (var rows = sheet.openStream()) { sheets.add(new Reader.Part(sheet.getName(), (int) rows.filter(row -> row.getPhysicalCellCount() > 0).count() - 1)); }
            var chosen = Reader.choose(sheets, part);
            var rows = new ArrayList<List<String>>();
            try (var stream = book.findSheet(chosen.name()).orElseThrow().openStream()) {
                for (var row : (Iterable<org.dhatim.fastexcel.reader.Row>) stream::iterator) {
                    if (rows.size() > RawFile.MOST_ROWS + 50) throw Problem.badInput("The sheet has more than 100,000 rows.");
                    var cells = new ArrayList<String>();
                    // A cell far to the right would make thousands of empty ones.
                    for (var index = 0; index < Math.min(row.getCellCount(), 500); index++) cells.add(text(row.getCell(index), book.isDate1904()));
                    rows.add(cells);
                }
            }
            return new Reader.Found(Sheet.withoutTitle(rows).bytes(), "EXCEL", sheets.size() > 1 ? sheets : List.of(), chosen.name());
        } catch (IOException | ExcelReaderException broken) {
            throw Problem.badInput("The Excel file could not be read. It is damaged or has a password.");
        }
    }

    private static String text(Cell cell, boolean from1904) {
        if (cell == null || cell.getType() == CellType.EMPTY || cell.getType() == CellType.ERROR) return "";
        var raw = cell.getRawValue();
        if (cell.getType() == CellType.STRING) return cell.asString();
        if (cell.getType() == CellType.BOOLEAN) return "1".equals(raw) || "true".equalsIgnoreCase(raw) ? "Yes" : "No";
        if (raw == null) return cell.getText();
        try {
            var number = new BigDecimal(raw);
            if (isDate(cell.getDataFormatString()) && number.signum() > 0 && number.doubleValue() < 2_958_466) return date(number.doubleValue() + (from1904 ? 1462 : 0));
            // Excel saves 0.3 as 0.30000000000000004. It shows 15 digits itself.
            return number.round(new MathContext(15)).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException isText) {
            return raw;
        }
    }

    /** Excel has no dates, only numbers of days that are shown as dates. */
    static boolean isDate(String format) {
        if (format == null || format.equalsIgnoreCase("General")) return false;
        var letters = format.replaceAll("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\.", "").toLowerCase();
        return letters.matches(".*(y|d|h|s|mm).*") && !letters.matches(".*[0#?].*") || letters.matches(".*ss\\.0+.*");
    }

    static String date(double days) {
        var whole = (long) Math.floor(days);
        // The first two months count one day less, because Excel believes in 29 February 1900.
        var day = java.time.LocalDate.of(1899, 12, 30).plusDays(whole < 60 ? whole + 1 : whole);
        var seconds = Math.round((days - whole) * 86_400);
        if (seconds == 0) return day.toString();
        return day.atTime(LocalTime.MIDNIGHT).plusSeconds(seconds).format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss"));
    }
}
