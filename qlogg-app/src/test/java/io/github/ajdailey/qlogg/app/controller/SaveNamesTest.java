package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SaveNamesTest {
  /** Regression: a CSV in column view proposed {@code orders.csv.tsv}. */
  @Test
  void theFormsExtensionReplacesTheFilesExtension() {
    Path csv = Path.of("data", "orders.csv");
    assertEquals("orders.tsv", SaveNames.proposed("orders.csv", csv, ".tsv"));
    assertEquals("orders.txt", SaveNames.proposed("orders.csv", csv, ".txt"));
    assertEquals("notes.txt", SaveNames.proposed("notes.txt", Path.of("notes.txt"), ".txt"));
  }

  @Test
  void aTitleNotEndingWithTheFilesExtensionKeepsItsText() {
    Path log = Path.of("app.log");
    assertEquals("app.log: ERROR.txt", SaveNames.proposed("app.log: ERROR", log, ".txt"));
    assertEquals("app.log (+2).txt", SaveNames.proposed("app.log (+2)", log, ".txt"));
    assertEquals("Clipboard.txt", SaveNames.proposed("Clipboard", null, ".txt"));
    assertEquals("README.txt", SaveNames.proposed("README", Path.of("README"), ".txt"));
    assertEquals(".env.txt", SaveNames.proposed(".env", Path.of(".env"), ".txt"));
  }
}
