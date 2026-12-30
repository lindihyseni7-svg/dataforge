package online.arlindhyseni.dataforge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseAddressTest {
    @Test
    void readsTheAddressThatAProviderShows() {
        assertEquals(
            Map.of("spring.datasource.url", "jdbc:postgresql://ep-one.eu.example.com:5432/shop?sslmode=require", "spring.datasource.username", "owner", "spring.datasource.password", "p@ss+word"),
            DatabaseAddress.settings(" \"postgresql://owner:p%40ss+word@ep-one-pooler.eu.example.com/shop?sslmode=require&channel_binding=require\" "));
    }

    @Test
    void leavesOtherTextsAsTheyAre() {
        assertEquals(Map.of(), DatabaseAddress.settings("jdbc:postgresql://localhost:5432/dataforge"));
        assertEquals(Map.of(), DatabaseAddress.settings(null));
    }

    @Test
    void doesntWriteThePasswordIntoTheLog() {
        for (var address : new String[] {"postgresql://owner:secret@host", "postgresql://owner:sec ret@host/name"}) {
            var problem = assertThrows(IllegalStateException.class, () -> DatabaseAddress.settings(address));
            assertFalse(problem.getMessage().contains("sec"));
        }
    }
}
