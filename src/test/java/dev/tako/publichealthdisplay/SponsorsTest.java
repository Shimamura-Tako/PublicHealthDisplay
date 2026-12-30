package dev.tako.publichealthdisplay;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SponsorsTest {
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
