package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/** {@link TrimCacheRestore} puts back the trim cache a test overwrote. */
class TrimCacheRestoreTest {
  @Test
  void aRecordedTrimIsReplacedByTheStartingCache() throws IOException {
    byte[] start =
        Files.isRegularFile(TrimCacheRestore.FILE)
            ? Files.readAllBytes(TrimCacheRestore.FILE)
            : null;
    Files.createDirectories(TrimCacheRestore.FILE.getParent());
    Files.write(
        TrimCacheRestore.FILE,
        "trimWidths=0 4 6 5 114 0\ntrimHeights=0 4 6 28 40 23\n"
            .getBytes(StandardCharsets.US_ASCII));
    TrimCacheRestore.restore();
    if (start == null) {
      assertFalse(Files.exists(TrimCacheRestore.FILE));
    } else {
      assertArrayEquals(start, Files.readAllBytes(TrimCacheRestore.FILE));
    }
  }
}
