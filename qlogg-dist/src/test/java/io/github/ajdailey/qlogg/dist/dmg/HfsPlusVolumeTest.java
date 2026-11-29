package io.github.ajdailey.qlogg.dist.dmg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class HfsPlusVolumeTest {
  private static final long SECONDS = 1764028800L; // 2025-11-25T00:00:00Z
  private static final int DATE = (int) (SECONDS + HfsPlusVolume.MAC_EPOCH_OFFSET);

  /** A.app/Contents/{run (executable), Many/f-0..f-<count-1>}, b.txt, an empty file and a link. */
  static Entry tree(int count) {
    List<Entry> many = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      many.add(Entry.file("f-" + i, ("line " + i + "\n").getBytes(StandardCharsets.UTF_8), false));
    }
    List<Entry> contents = new ArrayList<>();
    contents.add(Entry.file("run", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8), true));
    contents.add(Entry.folder("Many", many));
    List<Entry> root = new ArrayList<>();
    root.add(Entry.folder("A.app", List.of(Entry.folder("Contents", contents))));
    root.add(Entry.file("b.txt", new byte[5000], false));
    root.add(Entry.file("empty", new byte[0], false));
    root.add(Entry.link("Applications", "/Applications"));
    return Entry.folder("QLogg", root);
  }

  @Test
  void volumeHeaderFields() {
    byte[] image = HfsPlusVolume.write(tree(3), SECONDS);
    HfsReader reader = new HfsReader(image);
    int header = HfsPlusVolume.VOLUME_HEADER;
    assertEquals(0x482B, reader.u16(header)); // 'H+'
    assertEquals(4, reader.u16(header + 2));
    assertEquals(0x100, reader.header(4)); // unmounted
    assertEquals(DATE, reader.header(16)); // createDate
    assertEquals(DATE, reader.header(20)); // modifyDate
    assertEquals(0, reader.header(24)); // backupDate
    assertEquals(DATE, reader.header(28)); // checkedDate
    assertEquals(7, reader.header(32)); // files: run, f-0..f-2, b.txt, empty, Applications
    assertEquals(3, reader.header(36)); // folders: A.app, Contents, Many
    assertEquals(HfsPlusVolume.BLOCK, reader.header(40));
    assertEquals(image.length, reader.header(44) * HfsPlusVolume.BLOCK); // totalBlocks
    assertEquals(0, reader.header(48)); // freeBlocks
    assertEquals(HfsPlusVolume.FIRST_USER_ID + 10, reader.header(64)); // nextCatalogID
    assertArrayEquals(
        Arrays.copyOfRange(image, header, header + 512),
        Arrays.copyOfRange(image, image.length - header, image.length - header + 512));
  }

  @Test
  void allocationBitmapMarksEveryBlock() {
    byte[] image = HfsPlusVolume.write(tree(3), SECONDS);
    int blocks = image.length / HfsPlusVolume.BLOCK;
    for (int block = 0; block < blocks; block++) {
      int bit = image[HfsPlusVolume.BLOCK + block / 8] & (0x80 >>> (block % 8));
      assertTrue(bit != 0, "block " + block);
    }
  }

  @Test
  void leafRecordsAreInKeyOrderWithAThreadPerItem() {
    byte[] image = HfsPlusVolume.write(tree(3000), SECONDS);
    HfsReader reader = new HfsReader(image);
    List<HfsReader.Leaf> leaves = reader.leaves();
    assertEquals(2 * (1 + 3007), leaves.size());
    assertEquals(leaves.size(), reader.treeHeader(6)); // leafRecords
    for (int i = 1; i < leaves.size(); i++) {
      HfsReader.Leaf a = leaves.get(i - 1);
      HfsReader.Leaf b = leaves.get(i);
      int order = Integer.compareUnsigned(a.parentId(), b.parentId());
      if (order == 0) {
        order = HfsPlusVolume.compareNames(a.name(), b.name());
      }
      assertTrue(order < 0, a + " before " + b);
    }
    int threads = 0;
    for (HfsReader.Leaf leaf : leaves) {
      int type = reader.u16(leaf.data());
      if (type == HfsPlusVolume.FOLDER_THREAD || type == HfsPlusVolume.FILE_THREAD) {
        assertEquals("", leaf.name());
        threads++;
      }
    }
    assertEquals(leaves.size() / 2, threads);
  }

  @Test
  void nodeLayout() {
    byte[] image = HfsPlusVolume.write(tree(3000), SECONDS);
    HfsReader reader = new HfsReader(image);
    int header = reader.node(0);
    assertEquals(BTree.HEADER, image[header + 8]);
    assertEquals(3, reader.u16(header + 10));
    assertEquals(BTree.NODE, reader.u16(header + BTree.DESCRIPTOR + 18));
    assertEquals(BTree.CATALOG_MAX_KEY, reader.u16(header + BTree.DESCRIPTOR + 20));
    assertEquals(BTree.BIG_KEYS | BTree.VARIABLE_INDEX_KEYS, reader.treeHeader(38));
    int depth = reader.u16(header + BTree.DESCRIPTOR);
    assertTrue(depth >= 2, "depth " + depth);
    int total = reader.treeHeader(22);
    assertEquals(0, reader.treeHeader(26)); // freeNodes
    assertEquals(total - 1, reader.treeHeader(2)); // the root is the last node
    for (int number = 1; number < total; number++) {
      int node = reader.node(number);
      int count = reader.u16(node + 10);
      int previous = BTree.DESCRIPTOR;
      assertEquals(BTree.DESCRIPTOR, reader.u16(node + BTree.NODE - 2));
      for (int i = 1; i <= count; i++) {
        int offset = reader.u16(node + BTree.NODE - 2 * (i + 1));
        assertTrue(offset > previous && offset <= BTree.NODE - 2 * (count + 1), "offset " + i);
        previous = offset;
      }
      if (image[node + 8] == BTree.INDEX) {
        for (int i = 0; i < count; i++) {
          int record = reader.record(node, i);
          int child = reader.node(reader.u32(record + 2 + reader.u16(record)));
          int first = reader.record(child, 0);
          assertEquals(reader.u32(first + 2), reader.u32(record + 2));
          assertEquals(reader.name(first), reader.name(record));
          assertEquals(image[node + 9] - 1, image[child + 9]); // height
        }
      }
    }
  }

  @Test
  void filesLinksAndModes() {
    byte[] image = HfsPlusVolume.write(tree(3), SECONDS);
    HfsReader reader = new HfsReader(image);
    HfsReader.Leaf b = reader.find(HfsPlusVolume.ROOT_FOLDER_ID, "b.txt");
    assertArrayEquals(new byte[5000], reader.contents(b.data()));
    assertEquals(0100644, reader.u16(b.data() + 32 + 10));
    assertEquals(HfsPlusVolume.UNKNOWN_USER, reader.u32(b.data() + 32));
    HfsReader.Leaf link = reader.find(HfsPlusVolume.ROOT_FOLDER_ID, "Applications");
    assertEquals(0120755, reader.u16(link.data() + 32 + 10));
    assertEquals(0x736C6E6B, reader.u32(link.data() + 48)); // 'slnk'
    assertEquals(0x72686170, reader.u32(link.data() + 52)); // 'rhap'
    assertArrayEquals(
        "/Applications".getBytes(StandardCharsets.UTF_8), reader.contents(link.data()));
    HfsReader.Leaf app = reader.find(HfsPlusVolume.ROOT_FOLDER_ID, "A.app");
    HfsReader.Leaf contents = reader.find(reader.u32(app.data() + 8), "Contents");
    HfsReader.Leaf run = reader.find(reader.u32(contents.data() + 8), "run");
    assertEquals(0100755, reader.u16(run.data() + 32 + 10));
    assertEquals(DATE, reader.u32(run.data() + 12));
  }

  @Test
  void volumeIconFlags() {
    byte[] icon = {'i', 'c', 'n', 's', 0, 0, 0, 8};
    Entry root = DmgImage.root("QLogg", tree(1).children(), icon);
    HfsReader reader = new HfsReader(HfsPlusVolume.write(root, SECONDS));
    HfsReader.Leaf folder = reader.find(HfsPlusVolume.ROOT_PARENT_ID, "QLogg");
    assertEquals(Entry.HAS_CUSTOM_ICON, reader.u16(folder.data() + 56));
    HfsReader.Leaf file = reader.find(HfsPlusVolume.ROOT_FOLDER_ID, DmgImage.VOLUME_ICON);
    assertEquals(Entry.IS_INVISIBLE, reader.u16(file.data() + 56));
    assertArrayEquals(icon, reader.contents(file.data()));
  }

  @Test
  void rejectsNamesHfsCannotHold() {
    final Entry caseOnly =
        Entry.folder(
            "QLogg",
            List.of(
                Entry.file("Read", new byte[1], false), Entry.file("read", new byte[1], false)));
    assertThrows(
        IllegalArgumentException.class,
        new Executable() {
          @Override
          public void execute() {
            HfsPlusVolume.write(caseOnly, SECONDS);
          }
        });
    final Entry nonAscii = Entry.folder("QLogg", List.of(Entry.file("café", new byte[1], false)));
    assertThrows(
        IllegalArgumentException.class,
        new Executable() {
          @Override
          public void execute() {
            HfsPlusVolume.write(nonAscii, SECONDS);
          }
        });
  }
}
