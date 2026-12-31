package io.github.ajdailey.qlogg.app.controller;

import java.nio.file.Path;
import java.util.BitSet;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The files of one open in the order given, with the path each opened as, so a file that opens late
 * takes its place in that order. Thread-safe except as noted.
 */
final class OpenOrder {
  private final AtomicReferenceArray<Path> opened;
  private final DocumentController shown;

  /** Files whose open ended; confined to the UI thread. */
  private final BitSet ended = new BitSet();

  /**
   * Creates the order of one open.
   *
   * @param files the number of files
   * @param shown the window's shown tab at the start of an open of one file the user asked for, so
   *     the late file is shown while that tab still is; else null
   */
  OpenOrder(int files, DocumentController shown) {
    this.opened = new AtomicReferenceArray<Path>(files);
    this.shown = shown;
  }

  /** Records on the UI thread that a file's open ended and its calls were made. */
  void end(int index) {
    ended.set(index);
  }

  /** Reports whether {@link #end} ran for a file. */
  boolean ended(int index) {
    return ended.get(index);
  }

  /**
   * Reports whether a late file is shown.
   *
   * @param active the window's shown tab
   * @return true for the only file of its open while the user stayed on the same tab
   */
  boolean shows(DocumentController active) {
    return shown != null && shown == active;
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
    DocumentController earlier = earlier(index, tabs);
    if (earlier != null) {
      int at = tabs.list().indexOf(earlier) + 1;
      while (at < tabs.list().size() && !tabs.list().get(at).ownsDocument()) {
        at++;
      }
      return at;
    }
    DocumentController later = later(index, tabs);
    return later == null ? tabs.list().size() : tabs.list().indexOf(later);
  }

  /** Returns the open tab of the nearest file before one, or null. */
  DocumentController earlier(int index, WindowTabs tabs) {
    for (int i = index - 1; i >= 0; i--) {
      DocumentController tab = tabs.find(opened.get(i));
      if (tab != null) {
        return tab;
      }
    }
    return null;
  }

  /** Returns the open tab of the nearest file after one, or null. */
  DocumentController later(int index, WindowTabs tabs) {
    for (int i = index + 1; i < opened.length(); i++) {
      DocumentController tab = tabs.find(opened.get(i));
      if (tab != null) {
        return tab;
      }
    }
    return null;
  }
}
