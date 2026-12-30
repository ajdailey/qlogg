package io.github.ajdailey.qlogg.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.testkit.SubstDrive;
import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link FolderLinks} and {@link LinkHops} with local folders standing in: {@code net} for the
 * automounter's {@code /net} and {@code dev} for devices.
 */
class FolderLinksTest {
  @TempDir Path temp;

  private DeviceNames names() throws IOException {
    return names("Linux");
  }

  /** A system's {@code onNetwork}, with the temporary folder taken as the root folder. */
  private DeviceNames names(String os) throws IOException {
    final Path root = temp.toRealPath();
    final DeviceNames system = OsTraits.of(os).deviceNames();
    return new DeviceNames() {
      @Override
      public boolean opensDevice(String path) {
        return Path.of(path).startsWith(root.resolve("dev"));
      }

      @Override
      public boolean onNetwork(String folder, String path) {
        return system.onNetwork(inRoot(folder), inRoot(path));
      }

      private String inRoot(String text) {
        Path path = Path.of(text);
        return path.startsWith(root)
            ? "/" + root.relativize(path).toString().replace(File.separatorChar, '/')
            : text;
      }
    };
  }

  private static LinkHops.Kind kind(Path entry, DeviceNames names) throws IOException {
    return FolderLinks.reach(entry, names).kind();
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
    Path real = folder.toRealPath();
    Path net = Files.createDirectory(temp.toRealPath().resolve("net"));
    Path file = Files.writeString(folder.resolve("a.log"), "x");
    assertEquals(new LinkHops.Reach(LinkHops.Kind.LOCAL, file), FolderLinks.reach(file, names()));
    Path local = link(folder.resolve("local.log"), Path.of("a.log"));
    assertEquals(
        new LinkHops.Reach(LinkHops.Kind.LOCAL, real.resolve("a.log")),
        FolderLinks.reach(local, names()));
    Path direct = link(folder.resolve("direct.log"), net.resolve("hosta").resolve("x.log"));
    assertEquals(LinkHops.Kind.NETWORK, kind(direct, names()));
    Path chained = link(folder.resolve("chained.log"), Path.of("direct.log"));
    assertEquals(LinkHops.Kind.NETWORK, kind(chained, names()));
    Path upward = link(folder.resolve("up.log"), Path.of("..", "net", "hosta", "x.log"));
    assertEquals(LinkHops.Kind.NETWORK, kind(upward, names()));
    Path device = link(folder.resolve("dev.log"), temp.toRealPath().resolve("dev").resolve("x"));
    assertEquals(LinkHops.Kind.DEVICE, kind(device, names()));
  }

  /** The user chose to list the folder, here through a link to it. */
  @Test
  void aLinkInANetworkFolderIsLocalOnItsOwnHostOnly() throws IOException {
    Path net = Files.createDirectory(temp.toRealPath().resolve("net"));
    Path hosta = Files.createDirectory(net.resolve("hosta"));
    Path hostb = Files.createDirectory(net.resolve("hostb"));
    Path file = Files.writeString(hosta.resolve("a.log"), "x");
    Files.writeString(hostb.resolve("b.log"), "x");
    link(hosta.resolve("near.log"), Path.of("a.log"));
    link(hosta.resolve("same.log"), file);
    link(hosta.resolve("up.log"), Path.of("..", "hostb", "b.log"));
    link(hosta.resolve("other.log"), hostb.resolve("b.log"));
    link(hosta.resolve("all.log"), net);
    Path chosen = link(temp.resolve("chosen"), hosta);
    LinkHops.Reach own = new LinkHops.Reach(LinkHops.Kind.LOCAL, file);
    assertEquals(own, FolderLinks.reach(chosen.resolve("near.log"), names()));
    assertEquals(own, FolderLinks.reach(chosen.resolve("same.log"), names()));
    assertEquals(LinkHops.Kind.NETWORK, kind(chosen.resolve("up.log"), names()));
    assertEquals(LinkHops.Kind.NETWORK, kind(chosen.resolve("other.log"), names()));
    assertEquals(LinkHops.Kind.NETWORK, kind(chosen.resolve("all.log"), names()));
  }

  /**
   * A file on the network is walked past its own {@code /net/<host>}, though {@code /net} is not.
   */
  @Test
  void aNetworkFileIsWalkedPastItsOwnHost() throws IOException {
    Path hosta =
        Files.createDirectories(temp.toRealPath().resolve("net").resolve("hosta").resolve("logs"));
    Path file = Files.writeString(hosta.resolve("a.log"), "x");
    assertEquals(new LinkHops.Reach(LinkHops.Kind.LOCAL, file), LinkHops.follow(file, names()));
  }

  /** As macOS links {@code /home}, and as {@code /net} can be where it is set up. */
  @Test
  void aNetThatIsALinkIsFollowedToTheFoldersOwnHostOnly() throws IOException {
    Path root = temp.toRealPath();
    Path data = root.resolve("System").resolve("Volumes").resolve("Data").resolve("net");
    Path hosta = Files.createDirectories(data.resolve("hosta"));
    Files.createDirectories(data.resolve("hostb"));
    Path net = link(root.resolve("net"), data);
    Path file = Files.writeString(hosta.resolve("a.log"), "x");
    link(hosta.resolve("same.log"), net.resolve("hosta").resolve("a.log"));
    link(hosta.resolve("other.log"), net.resolve("hostb").resolve("b.log"));
    DeviceNames mac = names("Mac OS X");
    Path folder = net.resolve("hosta");
    assertEquals(
        new LinkHops.Reach(LinkHops.Kind.LOCAL, file),
        FolderLinks.reach(folder.resolve("same.log"), mac));
    assertEquals(
        new LinkHops.Reach(LinkHops.Kind.NETWORK, net.resolve("hostb").resolve("b.log")),
        FolderLinks.reach(folder.resolve("other.log"), mac),
        "the link at net is not followed");
    Path logs = Files.createDirectory(root.resolve("logs"));
    Path away = link(logs.resolve("away.log"), net.resolve("hosta").resolve("a.log"));
    assertEquals(
        new LinkHops.Reach(LinkHops.Kind.NETWORK, net.resolve("hosta").resolve("a.log")),
        FolderLinks.reach(away, mac));
    Path prefixed = link(logs.resolve("prefixed.log"), file);
    assertEquals(new LinkHops.Reach(LinkHops.Kind.NETWORK, file), FolderLinks.reach(prefixed, mac));
  }

  /** A target such as {@code \hop\x} names no drive; Windows takes the link's. */
  @Test
  void aRootedTargetIsWalkedOnTheLinksDrive() throws Exception {
    try (SubstDrive drive = SubstDrive.of(temp)) {
      Path logs = Files.createDirectory(drive.root().resolve("logs"));
      link(drive.root().resolve("hop"), Path.of("\\\\mockhost.invalid\\share"));
      Path rooted = link(logs.resolve("a.log"), Path.of("\\hop\\x"));
      assertEquals(
          LinkHops.Kind.NETWORK,
          LinkHops.follow(rooted, OsTraits.of("Windows 11").deviceNames()).kind());
    }
  }

  @Test
  void eachSystemNamesItsNetworkPaths() {
    DeviceNames posix = OsTraits.of("Linux").deviceNames();
    assertTrue(posix.onNetwork(null, "/net/mockhost/x"));
    assertTrue(posix.onNetwork(null, "/net"));
    assertFalse(posix.onNetwork(null, "/network/x"));
    assertFalse(posix.onNetwork("/net/mockhost/logs", "/net/mockhost/x"));
    assertTrue(posix.onNetwork("/net/mockhost/logs", "/net/otherhost/x"));
    assertTrue(posix.onNetwork("/net/mockhost/logs", "/net/mockhost2"));
    assertTrue(posix.onNetwork("/net/mockhost/logs", "/net"));
    assertTrue(posix.onNetwork("/var/log", "/net/mockhost/x"));
    assertFalse(posix.onNetwork(null, "/Net/mockhost/x"));
    assertFalse(posix.onNetwork(null, "/System/Volumes/Data/net/mockhost/x"));
    DeviceNames windows = OsTraits.of("Windows 11").deviceNames();
    assertTrue(windows.onNetwork("C:\\logs", "\\\\mockhost\\share\\x"));
    assertTrue(windows.onNetwork("\\\\mockhost\\other", "//mockhost/share/x"));
    assertFalse(windows.onNetwork("\\\\MOCKHOST\\Share\\logs", "\\\\mockhost\\share\\x"));
    assertFalse(windows.onNetwork("C:\\logs", "D:\\x"));
  }

  @Test
  void macosIgnoresCaseAndTheDataVolumePrefix() {
    DeviceNames mac = OsTraits.of("Mac OS X").deviceNames();
    for (String net :
        List.of("/net", "/Net", "/System/Volumes/Data/net", "/system/volumes/DATA/NET")) {
      assertTrue(mac.onNetwork(null, net), net);
      assertTrue(mac.onNetwork(null, net + "/mockhost"), net);
      assertTrue(mac.onNetwork("/var/log", net + "/mockhost/x"), net);
      assertTrue(mac.onNetwork("/net/mockhost/logs", net), net);
      assertTrue(mac.onNetwork("/net/mockhost/logs", net + "/otherhost/x"), net);
      assertFalse(mac.onNetwork("/net/mockhost/logs", net + "/MockHost/x"), net);
      assertFalse(mac.onNetwork(net + "/mockhost/logs", "/net/mockhost/x"), net);
    }
    for (String local :
        List.of("/network/x", "/System/Volumes/Data", "/System/Volumes/Database/net/x", "/x/net")) {
      assertFalse(mac.onNetwork(null, local), local);
    }
    assertTrue(mac.onNetwork("/net/k", "/net/\u212A"), "the Kelvin sign is no ASCII k");
  }
}
