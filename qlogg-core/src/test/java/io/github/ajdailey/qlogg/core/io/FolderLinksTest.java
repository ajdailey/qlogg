package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link FolderLinks} with local folders standing in for the network and for devices. */
class FolderLinksTest {
  @TempDir Path temp;

  /** Names the paths under {@code remote} as on the network and under {@code dev} as devices. */
  private DeviceNames names() throws IOException {
    final Path root = temp.toRealPath();
    return new DeviceNames() {
      @Override
      public boolean opensDevice(String path) {
        return Path.of(path).startsWith(root.resolve("dev"));
      }

      @Override
      public boolean onNetwork(String folder, String path) {
        return Path.of(path).startsWith(root.resolve("remote"));
      }
    };
  }

  private Path link(Path link, Path target) throws IOException {
    try {
      return Files.createSymbolicLink(link, target);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "symbolic links need a privilege on this system: " + e);
      return link;
    }
  }

  @Test
  void aLinkLeadsWhereItsLastHopDoes() throws IOException {
    Path folder = Files.createDirectory(temp.resolve("logs"));
    Path remote = Files.createDirectory(temp.toRealPath().resolve("remote"));
    Path file = Files.writeString(folder.resolve("a.log"), "x");
    assertEquals(LinkHops.Kind.LOCAL, FolderLinks.reach(file, names()));
    Path local = link(folder.resolve("local.log"), Path.of("a.log"));
    assertEquals(LinkHops.Kind.LOCAL, FolderLinks.reach(local, names()));
    Path direct = link(folder.resolve("direct.log"), remote.resolve("x.log"));
    assertEquals(LinkHops.Kind.NETWORK, FolderLinks.reach(direct, names()));
    Path chained = link(folder.resolve("chained.log"), Path.of("direct.log"));
    assertEquals(LinkHops.Kind.NETWORK, FolderLinks.reach(chained, names()));
    Path upward = link(folder.resolve("up.log"), Path.of("..", "remote", "x.log"));
    assertEquals(LinkHops.Kind.NETWORK, FolderLinks.reach(upward, names()));
    Path device = link(folder.resolve("dev.log"), temp.toRealPath().resolve("dev").resolve("x"));
    assertEquals(LinkHops.Kind.DEVICE, FolderLinks.reach(device, names()));
  }

  /** The user chose to list a folder on the network, here through a link to it. */
  @Test
  void aLinkInAFolderOnTheNetworkIsLocal() throws IOException {
    Path remote = Files.createDirectory(temp.toRealPath().resolve("remote"));
    Files.writeString(remote.resolve("a.log"), "x");
    link(remote.resolve("b.log"), Path.of("a.log"));
    Path chosen = link(temp.resolve("chosen"), remote);
    assertEquals(LinkHops.Kind.LOCAL, FolderLinks.reach(chosen.resolve("b.log"), names()));
  }

  @Test
  void eachSystemNamesItsNetworkPaths() {
    DeviceNames posix = OsTraits.of("Linux").deviceNames();
    assertTrue(posix.onNetwork(null, "/net/mockhost/x"));
    assertTrue(posix.onNetwork(null, "/net"));
    assertFalse(posix.onNetwork(null, "/network/x"));
    DeviceNames windows = OsTraits.of("Windows 11").deviceNames();
    assertTrue(windows.onNetwork("C:\\logs", "\\\\mockhost\\share\\x"));
    assertTrue(windows.onNetwork("\\\\mockhost\\other", "//mockhost/share/x"));
    assertFalse(windows.onNetwork("\\\\MOCKHOST\\Share\\logs", "\\\\mockhost\\share\\x"));
    assertFalse(windows.onNetwork("C:\\logs", "D:\\x"));
  }
}
