package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.FolderTrust;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * A settings file's link is followed only when the user owns it and no other account can change the
 * folder of each hop or of the final target. Another owner cannot be made without root, so that
 * case runs through an injected {@link FolderTrust}.
 */
class SettingsLinksTest {
  @TempDir Path temp;

  private static final FolderTrust TRUSTING =
      new FolderTrust() {
        @Override
        public String refusal(Path folder) {
          return null;
        }

        @Override
        public String ancestorRefusal(Path path) {
          return null;
        }

        @Override
        public String linkRefusal(Path link) {
          return null;
        }

        @Override
        public String userLookupFailure() {

          return null;
        }
      };

  private Path folder(String name, String mode) throws IOException {
    Path folder = Files.createDirectory(temp.resolve(name));
    if (folder.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(mode));
    }
    return folder;
  }

  private static void link(Path link, Path target) {
    try {
      Files.createSymbolicLink(link, target);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "no symbolic links: " + e);
    }
  }

  @Test
  void aFileThatIsNotALinkResolvesToItself() throws IOException {
    Path file = temp.resolve("qlogg.conf");
    assertEquals(file, SettingsLinks.resolve(file));
    Files.writeString(file, "version=1\n", StandardCharsets.US_ASCII);
    assertEquals(file, SettingsLinks.resolve(file));
  }

  @Test
  void openReadsTheFileAnOwnLinkNamesAndThrowsNoSuchFileWhenMissing() throws IOException {
    Path settings = folder("settings", "rwx------");
    Path target = folder("dotfiles", "rwx------").resolve("qlogg.conf");
    Files.writeString(target, "version=1\n", StandardCharsets.US_ASCII);
    Path file = settings.resolve("qlogg.conf");
    link(file, target);
    try (InputStream in = SettingsLinks.open(file)) {
      assertEquals("version=1\n", new String(in.readAllBytes(), StandardCharsets.US_ASCII));
    }
    final Path missing = settings.resolve("missing.conf");
    assertThrows(
        NoSuchFileException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            SettingsLinks.open(missing).close();
          }
        });
  }

  @Test
  void aLinkTheUserOwnsIntoTheUsersFolderIsFollowed() throws IOException {
    Path settings = folder("settings", "rwx------");
    Path target = folder("dotfiles", "rwx------").resolve("qlogg.conf");
    Path chained = settings.resolve("chained.conf");
    link(chained, target);
    Path file = settings.resolve("qlogg.conf");
    link(file, chained);
    assertEquals(target, SettingsLinks.resolve(file));
  }

  @Test
  void aLinkIntoAFolderOthersCanWriteIsRefused() throws IOException {
    Path settings = folder("settings", "rwx------");
    Path shared = folder("shared", "rwxrwxrwx");
    assumeTrue(shared.getFileSystem().supportedFileAttributeViews().contains("posix"));
    final Path file = settings.resolve("qlogg.conf");
    link(file, shared.resolve("victim.txt"));
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                SettingsLinks.resolve(file);
              }
            });
    assertTrue(
        refused.getMessage().contains("can write " + shared.toRealPath()), refused.getMessage());
  }

  @Test
  void aLinkAnotherAccountOwnsIsRefused() throws IOException {
    Path settings = folder("settings", "rwx------");
    final Path file = settings.resolve("qlogg.conf");
    Path target = folder("dotfiles", "rwx------").resolve("qlogg.conf");
    link(file, target);
    final FolderTrust otherOwner =
        new FolderTrust() {
          @Override
          public String refusal(Path folder) {
            return null;
          }

          @Override
          public String ancestorRefusal(Path path) {
            return null;
          }

          @Override
          public String linkRefusal(Path link) {
            return link + " belongs to another account, mock-other";
          }

          @Override
          public String userLookupFailure() {

            return null;
          }
        };
    IOException refused =
        assertThrows(
            IOException.class,
            new Executable() {
              @Override
              public void execute() throws Throwable {
                SettingsLinks.resolve(file, otherOwner);
              }
            });
    assertTrue(refused.getMessage().contains("mock-other"), refused.getMessage());
    assertEquals(target, SettingsLinks.resolve(file, TRUSTING));
  }
}
