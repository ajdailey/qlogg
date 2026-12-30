package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** {@link MemberLinks} with the folder {@code far} standing in for another computer. */
class MemberLinksTest {
  @TempDir Path temp;

  private Path logs;
  private Path far;
  private Path given;
  private MemberLinks links;

  @BeforeEach
  void createFolders() throws IOException {
    logs = Files.createDirectory(temp.toRealPath().resolve("logs"));
    far = Files.createDirectory(temp.toRealPath().resolve("far"));
    Files.writeString(far.resolve("x"), "far\n");
    given = link(logs.resolve("app.log"), far.resolve("x"));
    links =
        MemberLinks.of(
            given,
            null,
            new DeviceNames() {
              @Override
              public boolean opensDevice(String path) {
                return false;
              }

              @Override
              public boolean onNetwork(String folder, String path) {
                return Path.of(path).startsWith(far);
              }
            });
  }

  @Test
  void onlyTheGivenNameMayLeadToAnotherComputer() throws IOException {
    assertEquals(given, links.local(given));
    Path plain = Files.writeString(logs.resolve("app.log.1"), "a\n");
    assertEquals(plain, links.local(plain));
    Path near = link(logs.resolve("app.log.2"), plain);
    assertEquals(plain, links.local(near));
    Path away = link(logs.resolve("app.log.3"), far.resolve("x"));
    assertRefused(away);
    assertEquals(away, links.real(away));
    assertEquals(plain, links.real(near));
  }

  /** The member's link led into a folder that a link then replaced. */
  @Test
  void aReopeningSourceRefusesAReplacedParentFolder() throws IOException {
    Path sub = Files.createDirectory(logs.resolve("sub"));
    Files.writeString(sub.resolve("x"), "near\n");
    Path member = link(logs.resolve("app.log.1"), sub.resolve("x"));
    try (ReopeningByteSource source = links.openReopening(member)) {
      assertEquals(5, source.size());
      Files.delete(sub.resolve("x"));
      Files.delete(sub);
      link(sub, far);
      assertRefused(member);
      assertThrows(
          FileChangedException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              source.size();
            }
          });
      assertThrows(
          FileChangedException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              source.read(0, ByteBuffer.allocate(4));
            }
          });
      assertTrue(source.changed());
    }
  }

  private void assertRefused(final Path member) {
    assertThrows(
        IOException.class,
        new Executable() {
          @Override
          public void execute() throws IOException {
            links.local(member);
          }
        });
  }

  private static Path link(Path link, Path target) throws IOException {
    try {
      return Files.createSymbolicLink(link, target);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "symbolic links need a privilege on this system: " + e);
      return link;
    }
  }
}
