package cc.irori.hyinit.shared;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DiagnosticsWriterTest {

    @Test
    void theWriterCanBeClaimedOnlyOnce() {
        DiagnosticsWriter.claim();
        assertThrows(IllegalStateException.class, DiagnosticsWriter::claim);
    }
}
