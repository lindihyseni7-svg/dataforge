package online.arlindhyseni.dataforge.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import online.arlindhyseni.dataforge.web.Problem;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Files to try things with. All of them are made up, and their names say so. */
@Component
public class Samples {
    public record Sample(String key, String name, String file, String about) {}

    private static final List<Sample> ALL = List.of(
            new Sample("orders", "Shop orders (made up)", "shop-orders.csv", "485 rows with mixed dates, prices with signs, duplicates and a few impossible numbers."),
            new Sample("customers", "Customers (made up)", "customers.xlsx", "An Excel file with two sheets, a title above the table, emails, phone numbers and bank accounts."),
            new Sample("deliveries", "Deliveries (made up)", "deliveries.json", "What an API could answer: a list deep inside, with objects in objects."));

    public List<Sample> all() { return ALL; }
    public Sample get(String key) { return ALL.stream().filter(sample -> sample.key().equals(key)).findFirst().orElseThrow(Problem::notFound); }

    public byte[] content(Sample sample) {
        try { return new ClassPathResource("demo/" + sample.file()).getContentAsByteArray(); } catch (IOException problem) { throw new UncheckedIOException(problem); }
    }
}
