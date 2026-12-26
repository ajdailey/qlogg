package io.github.ajdailey.qlogg.core.util.os;

import java.nio.file.Path;

/**
 * Checks that no account other than the current user can change a folder QLogg keeps its settings
 * in, or a symbolic link it follows there, one implementation per system from {@link
 * OsTraits#folderTrust}. Another account that can write the settings folder can plant a link in it,
 * and a save through that link overwrites any file the user can write.
 *
 * <table>
 *   <caption>Implementation per system</caption>
 *   <tr><th>System</th><th>Class</th><th>Trusted folder</th></tr>
 *   <tr><td>Linux, macOS</td><td>{@link PosixFolderTrust}</td>
 *       <td>Owned by the user, no group or other write permission</td></tr>
 *   <tr><td>Windows</td><td>{@link WindowsFolderTrust}</td>
 *       <td>Owner and every allow entry with a write right are trusted accounts ({@link
 *       AclTrust})</td></tr>
 * </table>
 */
public interface FolderTrust {
  /**
   * Checks a folder, not following a link.
   *
   * @param folder the folder, as a real path
   * @return null when only trusted accounts can change it, else the reason, naming the folder and
   *     the owner or the account that can write it
   */
  String refusal(Path folder);

  /**
   * Checks a symbolic link's own owner; the permissions of a link are not checked.
   *
   * @param link the link
   * @return null when a trusted account owns it, else the reason
   */
  String linkRefusal(Path link);

  /**
   * Reports why the owner part of the checks is skipped: the current user's name, or on Windows the
   * profile accounts, do not resolve, as in a container without a passwd entry for the user or with
   * the domain controller out of reach. The checks then test only who else can write.
   *
   * @return null when the accounts resolve, else the reason
   */
  String userLookupFailure();
}
