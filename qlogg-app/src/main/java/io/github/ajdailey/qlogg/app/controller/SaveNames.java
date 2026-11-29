package io.github.ajdailey.qlogg.app.controller;

import java.nio.file.Path;

/** The file name the save chooser proposes. */
final class SaveNames {
  private SaveNames() {}

  /**
   * Proposes {@code title} with the file's extension at its end replaced by {@code extension}, so
   * {@code orders.csv} in column view proposes {@code orders.tsv}. A title that does not end with
   * the file's extension, a filter tab's for one, keeps all its text.
   *
   * @param title the tab's title
   * @param file the document's file, or null for pasted text
   * @param extension the form's extension with its dot, for example {@code .tsv}
   * @return the proposed name
   */
  static String proposed(String title, Path file, String extension) {
    String base = title;
    Path name = file == null ? null : file.getFileName();
    if (name != null) {
      String text = name.toString();
      int dot = text.lastIndexOf('.');
      if (dot > 0) {
        String own = text.substring(dot);
        if (title.length() > own.length() && title.endsWith(own)) {
          base = title.substring(0, title.length() - own.length());
        }
      }
    }
    return base + extension;
  }
}
