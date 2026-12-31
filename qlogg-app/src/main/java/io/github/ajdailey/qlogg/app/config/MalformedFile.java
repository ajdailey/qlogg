package io.github.ajdailey.qlogg.app.config;

import io.github.ajdailey.qlogg.core.io.AtomicFiles;
import io.github.ajdailey.qlogg.core.io.SettingsLinks;
import io.github.ajdailey.qlogg.core.util.Streams;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Removes the saved searches from a settings file that does not parse, for Clear Search History, so
 * its other lines can still be saved by hand.
 */
public final class MalformedFile {
  private MalformedFile() {}

  /**
   * Rewrites a file atomically with only the lines a pattern accepts, byte for byte. A line ending
   * in a backslash and the lines that continue it are matched, kept and removed as one. A missing
   * file, or one with nothing to remove, is left as it is. Blocking.
   *
   * @param file the file in the settings folder
   * @param limit the most bytes read
   * @param kept matched from the start of each line with its continuations, its bytes as ISO-8859-1
   * @throws IOException when the file is over the limit, holds UTF-16, or cannot be read or
   *     written; it is then unchanged
   */
  public static void retainLines(Path file, int limit, Pattern kept) throws IOException {
    byte[] bytes;
    try (InputStream in = SettingsLinks.open(file)) {
      bytes = Streams.readLimited(in, limit);
    } catch (NoSuchFileException e) {
      return;
    }
    String text = new String(bytes, StandardCharsets.ISO_8859_1);
    if (text.startsWith("\u00ff\u00fe") || text.startsWith("\u00fe\u00ff")) {
      throw new IOException("UTF-16 text");
    }
    StringBuilder rest = new StringBuilder(text.length());
    int start = 0;
    while (start < text.length()) {
      int end = lineEnd(text, start);
      int last = start;
      while (end < text.length() && !comment(text, start) && continues(text, last, end)) {
        last = end;
        end = lineEnd(text, end);
      }
      String line = text.substring(start, end);
      if (kept.matcher(line).lookingAt()) {
        rest.append(line);
      }
      start = end;
    }
    if (rest.length() < text.length()) {
      AtomicFiles.writeReplacingLink(
          SettingsLinks.resolve(file), rest.toString().getBytes(StandardCharsets.ISO_8859_1));
    }
  }

  /** Reports whether a line is a comment, which no backslash continues. */
  private static boolean comment(String text, int start) {
    int at = start;
    while (at < text.length() && " \t\f".indexOf(text.charAt(at)) >= 0) {
      at++;
    }
    return at < text.length() && (text.charAt(at) == '#' || text.charAt(at) == '!');
  }

  /** Reports whether a physical line ends in an odd number of backslashes. */
  private static boolean continues(String text, int start, int end) {
    int at = end;
    while (at > start && (text.charAt(at - 1) == '\n' || text.charAt(at - 1) == '\r')) {
      at--;
    }
    int count = 0;
    while (at - count > start && text.charAt(at - count - 1) == '\\') {
      count++;
    }
    return count % 2 != 0;
  }

  /** Returns the index after the terminator, LF, CR or CRLF, of the line at {@code start}. */
  private static int lineEnd(String text, int start) {
    int at = start;
    while (at < text.length() && text.charAt(at) != '\n' && text.charAt(at) != '\r') {
      at++;
    }
    at += text.startsWith("\r\n", at) ? 2 : 1;
    return Math.min(text.length(), at);
  }
}
