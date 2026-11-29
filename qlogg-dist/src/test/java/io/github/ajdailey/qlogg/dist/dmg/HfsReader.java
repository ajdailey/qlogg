package io.github.ajdailey.qlogg.dist.dmg;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Reads the volume header and the catalog leaf records of an HFS+ image for the tests. */
final class HfsReader {
  static final int CATALOG_FORK = 272;

  /** A catalog leaf record: its key and the absolute offset of its data. */
  record Leaf(int parentId, String name, int data) {}

  final ByteBuffer image;
  final int catalog;

  HfsReader(byte[] image) {
    this.image = ByteBuffer.wrap(image);
    this.catalog = header(CATALOG_FORK + 16) * HfsPlusVolume.BLOCK;
  }

  int u16(int offset) {
    return image.getShort(offset) & 0xFFFF;
  }

  int u32(int offset) {
    return image.getInt(offset);
  }

  /** A 32-bit field of the primary volume header. */
  int header(int field) {
    return u32(HfsPlusVolume.VOLUME_HEADER + field);
  }

  /** The absolute offset of catalog node {@code number}. */
  int node(int number) {
    return catalog + number * BTree.NODE;
  }

  /** The absolute offset of record {@code index} of the node at {@code node}. */
  int record(int node, int index) {
    return node + u16(node + BTree.NODE - 2 * (index + 1));
  }

  /** The catalog header record field at {@code field}, 32 bits. */
  int treeHeader(int field) {
    return u32(catalog + BTree.DESCRIPTOR + field);
  }

  /** The key name of the record at {@code record}. */
  String name(int record) {
    int length = u16(record + 6);
    StringBuilder name = new StringBuilder();
    for (int i = 0; i < length; i++) {
      name.append(image.getChar(record + 8 + 2 * i));
    }
    return name.toString();
  }

  /** Every leaf record, following the leaf nodes' forward links from the first leaf. */
  List<Leaf> leaves() {
    List<Leaf> leaves = new ArrayList<>();
    int number = treeHeader(10); // firstLeafNode
    while (number != 0) {
      int node = node(number);
      int count = u16(node + 10);
      for (int i = 0; i < count; i++) {
        int record = record(node, i);
        leaves.add(new Leaf(u32(record + 2), name(record), record + 2 + u16(record)));
      }
      number = u32(node);
    }
    return leaves;
  }

  /** The leaf record keyed {@code parentId} and {@code name}. */
  Leaf find(int parentId, String name) {
    for (Leaf leaf : leaves()) {
      if (leaf.parentId() == parentId && leaf.name().equals(name)) {
        return leaf;
      }
    }
    throw new AssertionError("no record " + parentId + "/" + name);
  }

  /** The contents of the file whose record data is at {@code data}. */
  byte[] contents(int data) {
    long size = image.getLong(data + 88);
    int start = u32(data + 88 + 16);
    byte[] contents = new byte[(int) size];
    image.get(start * HfsPlusVolume.BLOCK, contents);
    return contents;
  }
}
