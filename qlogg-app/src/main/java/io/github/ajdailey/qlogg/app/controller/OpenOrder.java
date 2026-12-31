package io.github.ajdailey.qlogg.app.controller;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The files of one open in the order given, with the path each opened as, so a file that opens late
 * takes its place in that order. Thread-safe.
 */
final class OpenOrder {
  private final AtomicReferenceArray<Path> opened;

  OpenOrder(int files) {
    opened = new AtomicReferenceArray<Path>(files);
  }

  /**
   * Records a file as opened.
   *
   * @param index the file's position
   * @param path the document's path
   */
  void opened(int index, Path path) {
    opened.set(index, path);
  }

  /**
   * Returns where a late file's tab goes: right of the nearest earlier file's tab and that tab's
   * filter tabs, else left of the nearest later file's, else last.
   *
   * @param index the late file's position
   * @param tabs the window's tabs
   * @return the tab index
   */
  int tabIndex(int index, WindowTabs tabs) {
    for (int i = index - 1; i >= 0; i--) {
      DocumentController earlier = tabs.find(opened.get(i));
      if (earlier != null) {
        int at = tabs.list().indexOf(earlier) + 1;
        while (at < tabs.list().size() && !tabs.list().get(at).ownsDocument()) {
          at++;
        }
        return at;
      }
    }
    for (int i = index + 1; i < opened.length(); i++) {
      DocumentController later = tabs.find(opened.get(i));
      if (later != null) {
        return tabs.list().indexOf(later);
      }
    }
    return tabs.list().size();
  }
}
