package io.github.ajdailey.qlogg.dist.dmg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DmgImageTest {
  private static final long SECONDS = 1764028800L;

  @TempDir Path temp;

  private static byte[] image(Entry root) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    DmgImage.write(root, SECONDS, out);
    return out.toByteArray();
  }

  /** The children of {@code folder}, at every level, in reverse order. */
  private static Entry reversed(Entry folder) {
    List<Entry> children = new ArrayList<>();
    for (Entry child : folder.children()) {
      children.add(child.isFolder() ? reversed(child) : child);
    }
    Collections.reverse(children);
    return new Entry(folder.name(), null, true, false, children, folder.finderFlags());
  }

  @Test
  void sameInputGivesSameBytes() throws IOException {
    byte[] icon = {1, 2, 3};
    Entry root = DmgImage.root("QLogg", HfsPlusVolumeTest.tree(500).children(), icon);
    byte[] first = image(root);
    assertArrayEquals(first, image(root));
    assertArrayEquals(first, image(reversed(root)));
  }

  @Test
  void volumeUuidIsSetInBothHeaders() throws IOException {
    byte[] volume = HfsPlusVolume.write(HfsPlusVolumeTest.tree(1), SECONDS);
    byte[] uuid = {1, 2, 3, 4, 5, 6, 7, 8};
    HfsPlusVolume.setUuid(volume, uuid);
    HfsReader reader = new HfsReader(volume);
    assertEquals(0x01020304, reader.header(HfsPlusVolume.UUID_OFFSET));
    assertEquals(0x05060708, reader.header(HfsPlusVolume.UUID_OFFSET + 4));
    int alternate = volume.length - HfsPlusVolume.VOLUME_HEADER + HfsPlusVolume.UUID_OFFSET;
    assertEquals(0x01020304, reader.u32(alternate));
  }

  @Test
  void readTakesTheOwnerExecuteBitAndLinks() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Path tree = Files.createDirectories(temp.resolve("tree/Contents"));
    Path run = Files.writeString(tree.resolve("run"), "#!/bin/sh\n", StandardCharsets.UTF_8);
    Files.setPosixFilePermissions(run, PosixFilePermissions.fromString("rwxr--r--"));
    Path plain = Files.writeString(tree.resolve("plain"), "text", StandardCharsets.UTF_8);
    Files.setPosixFilePermissions(plain, PosixFilePermissions.fromString("rw-rwxrwx"));
    Files.createSymbolicLink(tree.resolve("link"), Path.of("run"));

    List<Entry> entries = DmgImage.read(temp.resolve("tree"));
    assertEquals(1, entries.size());
    List<Entry> contents = entries.get(0).children();
    assertEquals(3, contents.size());
    for (Entry entry : contents) {
      if (entry.name().equals("run")) {
        assertTrue(entry.executable());
      } else if (entry.name().equals("plain")) {
        assertFalse(entry.executable());
        assertArrayEquals("text".getBytes(StandardCharsets.UTF_8), entry.data());
      } else {
        assertTrue(entry.link());
        assertArrayEquals("run".getBytes(StandardCharsets.UTF_8), entry.data());
      }
    }
  }
}
