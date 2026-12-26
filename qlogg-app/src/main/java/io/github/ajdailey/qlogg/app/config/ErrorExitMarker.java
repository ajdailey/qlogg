package io.github.ajdailey.qlogg.app.config;

import io.github.ajdailey.qlogg.core.io.AtomicFiles;
import io.github.ajdailey.qlogg.core.io.SafePaths;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The file {@code qlogg_error.flag} in the settings directory, present after a run that quit for
 * UI-thread failures: the crash file's name, or empty when none was written, until a launch shows
 * the notice, then the line {@value #SHOWN}. A launch that would restore the session and finds it
 * does not restore the saved session's tabs. Blocking; a failure is logged at WARN and not thrown.
 * Uses no SWT and starts no thread, so the failure handler can call {@link #write} on the UI
 * thread.
 */
public final class ErrorExitMarker {
  /** The file name in the settings directory. */
  public static final String FILE = "qlogg_error.flag";

  /** The content once a launch showed the notice. */
  public static final String SHOWN = "noticeShown";

  /** What the file records. */
  public enum State {
    /** No file. */
    ABSENT,
    /** The file exists and no launch showed the notice. */
    PENDING,
    /** A launch showed the notice. */
    SHOWN
  }

  private static final Logger LOG = LoggerFactory.getLogger(ErrorExitMarker.class);

  /** Bytes read from the file. */
  private static final int MAX_BYTES = 256;

  private final SettingsLocation location;

  /**
   * Creates the marker.
   *
   * @param location the settings directory
   */
  public ErrorExitMarker(SettingsLocation location) {
    this.location = location;
  }

  /**
   * Writes the marker atomically, creating a per-user directory first.
   *
   * @return false when the write failed
   */
  public boolean write() {
    return write((String) null);
  }

  /**
   * Writes the marker atomically holding a crash file's name, creating a per-user directory first.
   *
   * @param crashFile the crash file's name in the logs folder, or null for none
   * @return false when the write failed
   */
  public boolean write(String crashFile) {
    return write(
        crashFile == null ? new byte[0] : (crashFile + "\n").getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Records atomically that a launch showed the notice.
   *
   * @return false when the write failed
   */
  public boolean markShown() {
    return write((SHOWN + "\n").getBytes(StandardCharsets.US_ASCII));
  }

  private boolean write(byte[] content) {
    try {
      Path dir = location.directory();
      if (location.mode() == SettingsMode.PER_USER && !Files.isDirectory(dir)) {
        SafePaths.settingsDirectory(dir);
      }
      AtomicFiles.writeReplacingLink(SafePaths.child(dir, FILE), content);
      return true;
    } catch (IOException e) {
      LOG.warn(
          "Cannot write {} in {}: {}",
          FILE,
          LogText.oneLine(location.directory()),
          LogText.oneLine(e.getMessage()));
      return false;
    }
  }

  /**
   * Reads the marker; any content other than {@value #SHOWN} reads as {@link State#PENDING}.
   *
   * @return the state; {@link State#ABSENT} when the file is missing or cannot be read
   */
  public State read() {
    String text = content();
    if (text == null) {
      return State.ABSENT;
    }
    return SHOWN.equals(text) ? State.SHOWN : State.PENDING;
  }

  /**
   * Returns the crash file's name a pending marker holds.
   *
   * @return the name, unchecked; null when the marker is absent, shown or empty
   */
  public String crashFile() {
    String text = content();
    return text == null || text.isEmpty() || SHOWN.equals(text) ? null : text;
  }

  /** Returns the file's first {@link #MAX_BYTES} bytes, stripped, or null when it is absent. */
  private String content() {
    try (FileChannel channel =
        OsTraits.current().regularOpen().open(SafePaths.child(location.directory(), FILE))) {
      return new String(
              Channels.newInputStream(channel).readNBytes(MAX_BYTES), StandardCharsets.UTF_8)
          .strip();
    } catch (NoSuchFileException e) {
      return null;
    } catch (IOException e) {
      LOG.warn(
          "Cannot read {} in {}: {}",
          FILE,
          LogText.oneLine(location.directory()),
          LogText.oneLine(e.getMessage()));
      return null;
    }
  }

  /** Deletes the marker. */
  public void clear() {
    try {
      Files.deleteIfExists(SafePaths.child(location.directory(), FILE));
    } catch (IOException e) {
      LOG.warn(
          "Cannot delete {} in {}: {}",
          FILE,
          LogText.oneLine(location.directory()),
          LogText.oneLine(e.getMessage()));
    }
  }
}
