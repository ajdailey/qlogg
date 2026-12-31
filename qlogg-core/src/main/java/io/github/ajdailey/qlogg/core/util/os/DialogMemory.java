package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The folder the system remembers for this application's file dialogs, one implementation per
 * system from {@link OsTraits#dialogMemory}. macOS goes to the folder of the last dialog while it
 * makes the next one, whatever start folder the dialog is given; on a network share that does not
 * answer, that blocks the calling thread.
 *
 * <table>
 *   <caption>Implementation per system</caption>
 *   <tr><th>System</th><th>Class</th><th>Forgets</th></tr>
 *   <tr><td>macOS</td><td>{@link MacDialogMemory}</td>
 *       <td>the preference {@value MacDialogMemory#KEY}</td></tr>
 *   <tr><td>Windows, Linux</td><td>{@link NoDialogMemory}</td>
 *       <td>nothing: a dialog given a start folder goes there</td></tr>
 * </table>
 */
public interface DialogMemory {
  /**
   * Returns the folder the next dialog goes to first, without reading that folder.
   *
   * @return the folder, or null when none is remembered
   * @throws IOException when the system does not offer the calls
   */
  Path remembered() throws IOException;

  /**
   * Forgets the folder, so the next dialog starts where it is told to. Call it on a worker.
   *
   * @throws IOException when the system does not offer the call or refuses it
   */
  void forget() throws IOException;
}
