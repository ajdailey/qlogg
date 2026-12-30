package io.github.ajdailey.qlogg.core.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Windows: a free drive letter naming a folder through {@code subst}, for a test that needs a drive
 * other than the process's current one. Closing it removes the drive.
 */
public final class SubstDrive implements AutoCloseable {
  private static final long BOUND_SECONDS = 30;

  private final String drive;

  private SubstDrive(String drive) {
    this.drive = drive;
  }

  /**
   * Names a folder with a free letter; skips the test outside Windows or with no letter free.
   *
   * @param folder the folder
   * @return the drive; the caller closes it
   * @throws Exception when {@code subst} fails
   */
  public static SubstDrive of(Path folder) throws Exception {
    assumeTrue(File.separatorChar == '\\', "drives are on Windows only");
    for (char letter = 'Z'; letter > 'D'; letter--) {
      String drive = letter + ":";
      if (!Files.exists(Path.of(drive + "\\")) && subst(drive, folder.toString()) == 0) {
        return new SubstDrive(drive);
      }
    }
    assumeTrue(false, "no free drive letter");
    return null;
  }

  /**
   * Returns the drive's root.
   *
   * @return the root folder
   */
  public Path root() {
    return Path.of(drive + "\\");
  }

  @Override
  public void close() throws Exception {
    assertEquals(0, subst(drive, "/D"), "subst " + drive + " /D");
  }

  private static int subst(String drive, String argument) throws IOException, InterruptedException {
    Process process =
        new ProcessBuilder("subst", drive, argument)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), "subst did not end");
    return process.exitValue();
  }
}
