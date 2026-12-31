package dev.tako.publichealthdisplay;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import static org.junit.jupiter.api.Assertions.*;

class SponsorsTest {
    @Test void sharesFirstResultUntilExactlyThirtyMinutesHavePassed() {
        var sponsors = new Sponsors(Logger.getAnonymousLogger());
        try {
            long window = Duration.ofMinutes(30).toNanos();
            var first = new CompletableFuture<List<String>>();
            assertSame(first, sponsors.fetch(0, () -> first));
            assertSame(first, sponsors.fetch(1, () -> fail("Duplicate request")));
            first.complete(List.of("Alice"));
            assertSame(first, sponsors.fetch(window - 1, () -> fail("Early refresh")));
            var empty = CompletableFuture.completedFuture(List.<String>of());
            assertSame(empty, sponsors.fetch(window, () -> empty));
            assertSame(empty, sponsors.fetch(window + 1, () -> fail("Retry after failure")));
        } finally {
            sponsors.close();
        }
    }

    @Test void preservesLineOrderAndDuplicates() {
        String text = "\ufeff# Sponsor list\r\n\n  Alice  \n\t\n小明\r#ignored\nAlice\nA#B\n";
        assertEquals(List.of("Alice", "小明", "Alice", "A#B"), Sponsors.names(200, text));
    }

    @Test void onlyHashInTheFirstColumnIsAComment() {
        assertEquals(List.of("#Name"), Sponsors.names(200, "  #Name\n#comment"));
    }

    @Test void emptyAndUnavailableListsHaveTheSameResult() {
        assertTrue(Sponsors.names(200, "# Sponsor list\n   \n").isEmpty());
        assertTrue(Sponsors.names(200, "").isEmpty());
        assertTrue(Sponsors.names(404, "Not Found").isEmpty());
        assertTrue(Sponsors.names(503, null).isEmpty());
    }
}
