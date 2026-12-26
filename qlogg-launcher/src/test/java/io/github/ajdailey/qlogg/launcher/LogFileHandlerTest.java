package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class LogFileHandlerTest {
  @TempDir Path temp;

  private static final LogFileHandler.Failure FAILURE =
      new LogFileHandler.Failure() {
        @Override
        public void failed(LogFileHandler handler, IOException error) {
          throw new AssertionError(error);
        }

        @Override
        public void rollFailed(LogFileHandler handler, IOException error) {
          throw new AssertionError(error);
        }
      };

  /** Regression: the debug log appended to whatever file a link planted at its name named. */
  @Test
  void aLinkAtTheLogFileFailsTheOpenAndLeavesItsTarget() throws IOException {
    Path target = Files.writeString(temp.resolve("victim.txt"), "original\n");
    for (String name : new String[] {"existing.log", "dangling.log"}) {
      Path pointed = name.equals("existing.log") ? target : temp.resolve("made.txt");
      final Path log;
      try {
        log = Files.createSymbolicLink(temp.resolve(name), pointed);
      } catch (UnsupportedOperationException | FileSystemException e) {
        assumeTrue(false, "no symbolic links here: " + e);
        return;
      }
      assertThrows(
          IOException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              new LogFileHandler(log, FileLog.ROLL_BYTES, FAILURE).close();
            }
          });
    }
    assertEquals("original\n", Files.readString(target));
    assertEquals(false, Files.exists(temp.resolve("made.txt")));
  }
}
