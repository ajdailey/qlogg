package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;

/**
 * Gives a test folder a group not named like the user, so its group write is refused: a folder
 * created on a system with per-user private groups has the user's own group, which the folder
 * checks trust.
 */
public final class ForeignGroup {
  private ForeignGroup() {}

  /**
   * Moves a folder to another of the user's groups when its group has the user's name; skips the
   * test when the user has no other group.
   *
   * @param folder the folder, on a file system with POSIX permissions
   * @throws Exception when the group cannot be read or set, or {@code id} cannot run
   */
  public static void apply(Path folder) throws Exception {
    PosixFileAttributeView view =
        Files.getFileAttributeView(folder, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    PosixFileAttributes attributes = view.readAttributes();
    String user = System.getProperty("user.name");
    if (!attributes.group().getName().equals(user)) {
      return;
    }
    Process id = new ProcessBuilder("id", "-Gn").redirectErrorStream(true).start();
    String names;
    try (InputStream in = id.getInputStream()) {
      names = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
    }
    assumeTrue(id.waitFor() == 0, "id -Gn failed: " + names);
    for (String name : names.split("\\s+")) {
      if (!name.isEmpty() && !name.equals(user)) {
        try {
          GroupPrincipal group =
              folder
                  .getFileSystem()
                  .getUserPrincipalLookupService()
                  .lookupPrincipalByGroupName(name);
          view.setGroup(group);
          return;
        } catch (IOException e) {
          // Try the next group.
        }
      }
    }
    assumeTrue(false, "the user has no group other than its own private group");
  }
}
