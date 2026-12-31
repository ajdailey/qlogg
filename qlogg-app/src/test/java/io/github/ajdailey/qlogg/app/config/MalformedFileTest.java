package io.github.ajdailey.qlogg.app.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MalformedFileTest {
  private static final Pattern NO_SEARCH = Pattern.compile("(?s)(?!.*search\\.)[a-z.]+=");

  @TempDir Path temp;

  private String retained(String text) throws IOException {
    Path file = temp.resolve("mock.conf");
    Files.writeString(file, text);
    MalformedFile.retainLines(file, 1024, NO_SEARCH);
    return Files.readString(file);
  }

  /** Regression: the continuation was removed, which joined the next key to the value. */
  @Test
  void aContinuedLineStaysWhole() throws IOException {
    String kept = "folder=one\\\r\n  two\\\n  three\nsize=3\n";
    assertEquals(kept, retained(kept + "search.a=needle\n"));
  }

  @Test
  void aContinuedSearchGoesWhole() throws IOException {
    assertEquals("size=3\n", retained("search.a=nee\\\nfound=dle\nsize=3\n"));
  }

  @Test
  void aSearchInAContinuationTakesTheLineWithIt() throws IOException {
    assertEquals("size=3\n", retained("folder=one\\\nsearch.a=needle\nsize=3\n"));
  }

  @Test
  void anEvenNumberOfBackslashesOrACommentContinuesNothing() throws IOException {
    assertEquals(
        "folder=c:\\\\\nsize=3\n", retained("folder=c:\\\\\nsearch.a=x\n# note\\\nsize=3\n"));
  }

  @Test
  void aBackslashAtTheEndOfTheFileStays() throws IOException {
    assertEquals("size=3\\", retained("search.a=x\nsize=3\\"));
  }
}
