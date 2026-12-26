package io.github.ajdailey.qlogg.core.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class GlobMatcherTest {
  private static final List<String> NAMES =
      List.of(
          "app.log",
          "app.log.1",
          "App.LOG",
          "server-2024.log.gz",
          "a",
          "",
          "abc",
          "a-b",
          "a]b",
          "x^y",
          "brace,comma",
          "}x{",
          "star*name",
          "q?mark",
          "back\\slash");

  private static final List<String> GLOBS =
      List.of(
          "*.log",
          "*.log*",
          "app.log.?",
          "*.{log,gz}",
          "{app,server}*",
          "{,a}b*",
          "[a-c]*",
          "[!a]*",
          "[-a]*",
          "[a-]*",
          "[^x]*",
          "x^y",
          "brace,comma",
          "}x{}",
          "star\\*name",
          "q\\?mark",
          "**",
          "*",
          "?",
          "",
          "a*b*c",
          "*[0-9]*.log*");

  @Test
  void matchesAsThePlatformPathMatcherDoes() {
    boolean ignoreCase = FileSystems.getDefault().getPathMatcher("glob:a").matches(Path.of("A"));
    for (String glob : GLOBS) {
      PathMatcher jdk;
      try {
        jdk = FileSystems.getDefault().getPathMatcher("glob:" + glob);
      } catch (IllegalArgumentException e) {
        continue;
      }
      GlobMatcher ours = GlobMatcher.compile(glob, ignoreCase);
      for (String name : NAMES) {
        Path path;
        try {
          path = Path.of(name);
        } catch (IllegalArgumentException e) {
          continue;
        }
        // A name the platform splits into folders (back\slash on Windows) is no file name.
        if (path.getNameCount() > 1) {
          continue;
        }
        boolean expected = jdk.matches(path);
        assertEquals(expected, ours.matches(name), glob + " on " + name);
      }
    }
  }

  @Test
  void caseIsComparedAsAsked() {
    assertTrue(GlobMatcher.compile("*.log", true).matches("APP.LOG"));
    assertTrue(GlobMatcher.compile("[a-c]x", true).matches("Bx"));
    assertFalse(GlobMatcher.compile("*.log", false).matches("APP.LOG"));
  }

  @Test
  void aMalformedGlobIsRefused() {
    for (final String glob : List.of("a\\", "[abc", "{a,b", "{a,{b}}", "[z-a]", "[a/b]")) {
      assertThrows(
          IllegalArgumentException.class,
          new Executable() {
            @Override
            public void execute() {
              GlobMatcher.compile(glob, false);
            }
          },
          glob);
    }
  }

  /**
   * Regression: the platform matcher backtracks, so this glob on this name ran for minutes on the
   * UI thread; the automaton steps over the name once.
   */
  @Test
  void aBacktrackingGlobMatchesInLinearTime() {
    final String glob = "*a*a*a*a*a*a*a*a*a*a*a*a*b";
    final String name = "a".repeat(20_000) + ".log";
    assertTimeoutPreemptively(
        Duration.ofSeconds(30),
        new Executable() {
          @Override
          public void execute() {
            assertFalse(GlobMatcher.compile(glob, false).matches(name));
          }
        });
  }
}
