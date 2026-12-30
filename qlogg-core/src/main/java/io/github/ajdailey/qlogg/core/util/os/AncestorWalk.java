package io.github.ajdailey.qlogg.core.util.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Walks a path one name at a time from its root for {@link FolderTrust#ancestorRefusal}, following
 * each symbolic link on the way (40 at most). Each folder is checked as the parent of the next name
 * and each link by its own owner; the walk stops at the first missing name, after checking its
 * parent. The last name is checked only as a child, never as a parent.
 */
final class AncestorWalk {
  /** Most symbolic links one walk follows. */
  private static final int MAX_LINKS = 40;

  /** One system's checks. */
  interface Checks {
    /**
     * Checks a folder on the path against another account renaming or replacing its entry {@code
     * child}.
     *
     * @param parent the folder
     * @param child the next entry, which may be missing
     * @param childExists false when {@code child} is missing
     * @return null when only trusted accounts can, else the reason
     */
    String parentRefusal(Path parent, Path child, boolean childExists);

    /**
     * Checks a link on the path by its owner.
     *
     * @param link the link
     * @return null when a trusted account owns it, else the reason
     */
    String linkRefusal(Path link);
  }

  private AncestorWalk() {}

  /**
   * Walks a path.
   *
   * @param path an absolute path, which need not exist
   * @param checks the system's checks
   * @return null when every check passes, else the first reason
   */
  static String refusal(Path path, Checks checks) {
    Path current = path.getRoot();
    if (current == null) {
      return path + " is not absolute";
    }
    Deque<Path> names = new ArrayDeque<Path>();
    push(names, path);
    int links = 0;
    while (!names.isEmpty()) {
      String name = names.removeFirst().toString();
      if (name.equals(".")) {
        continue;
      }
      if (name.equals("..")) {
        Path up = current.getParent();
        current = up == null ? current : up;
        continue;
      }
      Path next = current.resolve(name);
      BasicFileAttributes attributes;
      try {
        attributes =
            Files.readAttributes(next, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      } catch (NoSuchFileException e) {
        return checks.parentRefusal(current, next, false);
      } catch (IOException e) {
        return "the attributes of " + next + " cannot be read: " + e.getMessage();
      }
      String refusal = checks.parentRefusal(current, next, true);
      if (refusal != null) {
        return refusal;
      }
      if (attributes.isSymbolicLink()) {
        if (++links > MAX_LINKS) {
          return "more than " + MAX_LINKS + " symbolic links on " + path;
        }
        refusal = checks.linkRefusal(next);
        if (refusal != null) {
          return refusal;
        }
        Path target;
        try {
          target = Files.readSymbolicLink(next);
        } catch (IOException e) {
          return "the symbolic link " + next + " cannot be read: " + e.getMessage();
        }
        if (target.getRoot() != null) {
          // Windows: a target such as \dir has the root \ and stays on the link's drive.
          current = current.resolve(target).getRoot();
        }
        push(names, target);
        continue;
      }
      current = next;
    }
    return null;
  }

  /** Puts a path's names in front of the names still to walk. */
  private static void push(Deque<Path> names, Path path) {
    for (int i = path.getNameCount() - 1; i >= 0; i--) {
      names.addFirst(path.getName(i));
    }
  }
}
