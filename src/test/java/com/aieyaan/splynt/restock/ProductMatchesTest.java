package com.aieyaan.splynt.restock;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductMatchesTest {
    @Test
    void savedMatchesCarryThroughAndSeparationBlocksIndirectAutomaticMerges() {
        var groups = new ProductMatches.Groups(List.of(
                new ProductMatches.Decision(1, 2, true),
                new ProductMatches.Decision(1, 4, false)));
        groups.suggest(2, 3);
        groups.suggest(3, 4);
        assertTrue(groups.same(1, 3));
        assertFalse(groups.same(1, 4));
    }
}
