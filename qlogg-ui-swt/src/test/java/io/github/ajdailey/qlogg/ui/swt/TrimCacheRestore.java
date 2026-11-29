package io.github.ajdailey.qlogg.ui.swt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Gives every test the SWT GTK trim cache, {@code ~/.swt/trims.prefs}, that the test JVM started
 * with: restores it before and after each test, its {@code @BeforeEach} and {@code @AfterEach}
 * included, and deletes it when the JVM started without one. Each new {@code Display} reads the
 * file and each dispose writes it, so without the restore a trim one test's shell records sizes the
 * shells of every later test. Registered for every test in this module through {@code
 * META-INF/services/org.junit.jupiter.api.extension.Extension}.
 */
public final class TrimCacheRestore implements BeforeEachCallback, AfterEachCallback {
  static final Path FILE = Path.of(System.getProperty("user.home"), ".swt", "trims.prefs");
  private static final byte[] START = read();

  private static byte[] read() {
    try {
      return Files.isRegularFile(FILE) ? Files.readAllBytes(FILE) : null;
    } catch (IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @Override
  public void beforeEach(ExtensionContext context) throws IOException {
    restore();
  }

  @Override
  public void afterEach(ExtensionContext context) throws IOException {
    restore();
  }

  /** Writes back the file the test JVM started with, or deletes the file if there was none. */
  static void restore() throws IOException {
    if (START == null) {
      Files.deleteIfExists(FILE);
    } else {
      Files.createDirectories(FILE.getParent());
      Files.write(FILE, START);
    }
  }
}
