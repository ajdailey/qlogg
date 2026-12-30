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

  private static String warning(int more) {
    return "Handoff refused: the peer did not prove the token; "
        + more
        + " more since the last warning";
  }

  /** The start is negative, as {@link System#nanoTime} can be. */
  @Test
  void refusalsWithinTheQuietTimeAreCountedInTheNextWarning() {
    RefusalLog log = new RefusalLog();
    long start = -5;
    for (int i = 0; i < 1000; i++) {
      log.refused(start + i);
    }
    assertEquals(List.of(warning(0)), warnings);
    log.refused(start + RefusalLog.QUIET.toNanos());
    assertEquals(List.of(warning(0), warning(999)), warnings);
  }
}
