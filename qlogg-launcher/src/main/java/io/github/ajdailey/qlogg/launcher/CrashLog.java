package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.core.io.AtomicFiles;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The crash file a quit for UI-thread failures writes: {@code
 * <settings>/logs/crash-<yyyyMMdd'T'HHmmssSSS'Z'>-<pid>.log}, owner-only, holding the failure's
 * stack. The UTC time first makes the names sort by time. A write keeps the newest {@link #KEEP}
 * crash files and deletes the older ones. Blocking; uses no SWT and starts no thread, so the
 * failure handler calls it on the UI thread.
 */
final class CrashLog {
  /** Crash files kept in the logs folder. */
  static final int KEEP = 10;

  private static final Logger LOG = LoggerFactory.getLogger(CrashLog.class);
  private static final Pattern NAME = Pattern.compile("crash-[0-9]{8}T[0-9]{9}Z-[0-9]{1,18}\\.log");
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC);

  private final Path settings;

  /**
   * Creates the crash log; nothing is written.
   *
   * @param settings the settings directory
   */
  CrashLog(Path settings) {
    this.settings = settings;
  }

  /**
   * Returns a crash file's name.
   *
   * @param time the failure time
   * @param pid the process id
   * @return {@code crash-<time>-<pid>.log}
   */
  static String fileName(Instant time, long pid) {
    return "crash-" + stamp(time, pid) + ".log";
  }

  /** Returns {@code <time>-<pid>}, which sorts by time. */
  static String stamp(Instant time, long pid) {
    return TIME.format(time) + "-" + pid;
  }

  /**
   * Resolves a crash file's name in the logs folder.
   *
   * @param settings the settings directory
   * @param name a name {@link #fileName} gives, or null
   * @return the path, or null when the name is null or not a crash file's name
   */
  static Path resolve(Path settings, String name) {
    if (name == null || !NAME.matcher(name).matches()) {
      return null;
    }
    try {
      return SafePaths.child(SafePaths.child(settings, FileLog.FOLDER), name);
    } catch (IOException e) {
      return null;
    }
  }

  /**
   * Writes a failure's stack to a new crash file, creating the logs folder owner-only when missing,
   * then deletes the crash files past the newest {@link #KEEP}.
   *
   * @param failure the failure
   * @param time the failure time
   * @param pid the process id
   * @return the file written
   * @throws IOException when the folder or the file cannot be written
   */
  Path write(Throwable failure, Instant time, long pid) throws IOException {
    Path folder = SafePaths.settingsDirectory(SafePaths.child(settings, FileLog.FOLDER));
    Path file = SafePaths.child(folder, fileName(time, pid));
    String text =
        "QLogg internal error at "
            + time
            + " on thread "
            + LogText.oneLine(Thread.currentThread().getName())
            + System.lineSeparator()
            + LineFormatter.stackTrace(failure);
    AtomicFiles.writeOwnerOnly(file, text.getBytes(StandardCharsets.UTF_8));
    prune(settings, NAME, KEEP, file);
    return file;
  }

  /**
   * Deletes the files in the logs folder past the newest ones, unless that folder is a link; a
   * failure logs at DEBUG.
   *
   * @param settings the settings directory
   * @param pattern the names counted, which sort by time
   * @param keep the files kept
   * @param written the file just written, kept also when the clock was set back
   */
  static void prune(Path settings, Pattern pattern, int keep, Path written) {
    List<String> names = new ArrayList<String>();
    Path folder;
    try {
      folder = SafePaths.child(settings, FileLog.FOLDER);
      if (SafePaths.passesLink(settings, folder)) {
        return;
      }
    } catch (IOException e) {
      LOG.debug("Cannot resolve the logs folder: {}", LogText.oneLine(e.getMessage()));
      return;
    }
    try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
      for (Path entry : entries) {
        Path name = entry.getFileName();
        if (name != null && pattern.matcher(name.toString()).matches()) {
          names.add(name.toString());
        }
      }
    } catch (NoSuchFileException e) {
      return;
    } catch (IOException | DirectoryIteratorException e) {
      LOG.debug("Cannot list {}: {}", LogText.oneLine(folder), LogText.oneLine(e.getMessage()));
      return;
    }
    Collections.sort(names);
    for (int i = 0; i < names.size() - keep; i++) {
      if (written.endsWith(names.get(i))) {
        continue;
      }
      try {
        Files.deleteIfExists(SafePaths.child(folder, names.get(i)));
      } catch (IOException e) {
        LOG.debug(
            "Cannot delete {}: {}", LogText.oneLine(names.get(i)), LogText.oneLine(e.getMessage()));
      }
    }
  }
}
