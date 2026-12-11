package com.securepad.app;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DocumentMetricsTest {
    @Test
    void indexesMixedUnicodeAndTrailingEmptyLine() {
        var metrics = new DocumentMetrics("a \uD83D\uDE42\n\u0646\u064e\n");
        assertEquals(3, metrics.words());
        assertEquals(7, metrics.characters());
        assertEquals(new DocumentMetrics.Location(1, 4), metrics.location(4));
        assertEquals(new DocumentMetrics.Location(2, 1), metrics.location(5));
        assertEquals(new DocumentMetrics.Location(2, 3), metrics.location(7));
        assertEquals(new DocumentMetrics.Location(3, 1), metrics.location(8));
    }
}
