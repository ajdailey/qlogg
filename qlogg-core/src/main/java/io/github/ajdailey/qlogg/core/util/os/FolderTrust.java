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
 *   <tr><th>System</th><th>Class</th><th>Trusted folder</th><th>Trusted parent folder</th></tr>
 *   <tr><td>Linux, macOS</td><td>{@link PosixFolderTrust}</td>
 *       <td>Owned by the user, no other write permission, no group write permission unless the
 *       group has the user's name</td>
 *       <td>Owned by the user or root; group write where the group has the user's name; otherwise
 *       group or other write only with the sticky bit and the next entry owned by the user or
 *       root</td></tr>
 *   <tr><td>Windows</td><td>{@link WindowsFolderTrust}</td>
 *       <td>Owner and every allow entry with a write right are trusted accounts ({@link
 *       AclTrust})</td>
 *       <td>Owner and every allow entry with a rename right are trusted accounts or
 *       {@code TrustedInstaller}</td></tr>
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
   * Checks the folders above a path, and each symbolic link on the way, against another account
   * renaming or replacing an entry on it: such an account can swap the settings folder for one of
   * its own after {@link #refusal} accepted it. The user and the system's administrator accounts
   * are trusted, so an installation folder the administrator owns, and a link the administrator
   * made, pass.
   *
   * @param path an absolute path, which need not exist; its own folder is not checked
   * @return null when only trusted accounts can change the path, else the reason, naming the folder
   *     or link and the account
   */
  String ancestorRefusal(Path path);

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
