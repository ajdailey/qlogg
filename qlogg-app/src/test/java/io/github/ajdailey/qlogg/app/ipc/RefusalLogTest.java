package io.github.ajdailey.qlogg.app.ipc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RefusalLogTest {
  private final List<String> warnings = new ArrayList<String>();
  private final Logger logger = Logger.getLogger(RefusalLog.class.getName());
  private final Handler capture =
      new Handler() {
        @Override
        public void publish(LogRecord record) {
          if (record.getLevel() == Level.WARNING) {
            warnings.add(record.getMessage());
          }
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
      };
  private Level savedLevel;

  @BeforeEach
  void listen() {
    savedLevel = logger.getLevel();
    logger.setLevel(Level.INFO);
    logger.addHandler(capture);
  }

  @AfterEach
  void stopListening() {
    logger.removeHandler(capture);
    logger.setLevel(savedLevel);
  }

  private static String warning(int refused, int displaced) {
    return "Handoff connections ended without proof of the token since the last warning: "
        + refused
        + " refused, "
        + displaced
        + " closed for a newer one";
  }

  /** The start is negative, as {@link System#nanoTime} can be. */
  @Test
  void endedConnectionsWithinTheQuietTimeAreCountedInTheNextWarning() {
    RefusalLog log = new RefusalLog();
    long start = -5;
    for (int i = 0; i < 1000; i++) {
      log.refused(start + i);
      log.displaced(start + i);
    }
    assertEquals(List.of(warning(1, 0)), warnings);
    log.displaced(start + QuietTime.QUIET.toNanos());
    assertEquals(List.of(warning(1, 0), warning(999, 1001)), warnings);
  }
}
