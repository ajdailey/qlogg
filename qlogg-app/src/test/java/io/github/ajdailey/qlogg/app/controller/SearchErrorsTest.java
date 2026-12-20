package io.github.ajdailey.qlogg.app.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.ajdailey.qlogg.core.search.SearchEngine;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/** The reason a failed search shows; expected values are the English bundle's. */
class SearchErrorsTest {
  private static final String INTERNAL = "an internal error; the log has the details";

  // Regression: a worker failure showed its log message, "A search worker failed".
  @Test
  void aWorkerFailureShowsTheBundleText() {
    assertEquals(INTERNAL, SearchErrors.reason(new SearchEngine.WorkerFailure()));
  }

  @Test
  void aFailureWithoutAMessageShowsTheBundleText() {
    assertEquals(INTERNAL, SearchErrors.reason(null));
    assertEquals(INTERNAL, SearchErrors.reason(new IOException()));
  }

  @Test
  void anotherFailureShowsItsMessageOnOneLine() {
    assertEquals("mock_reason", SearchErrors.reason(new IOException("mock\nreason")));
  }
}
