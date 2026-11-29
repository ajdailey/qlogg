package io.github.ajdailey.qlogg.dist.dmg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.junit.jupiter.api.Test;

class UdifTest {
  private static final byte[] SEGMENT = new byte[16];

  /** Chunk 0 compressible text, chunk 1 random bytes, then a partial compressible chunk. */
  private static byte[] device() {
    byte[] device = new byte[2 * Udif.CHUNK + 8 * Udif.SECTOR];
    byte[] text = "mock line of a log\n".getBytes(StandardCharsets.US_ASCII);
    for (int i = 0; i < device.length; i++) {
      device[i] = text[i % text.length];
    }
    byte[] noise = new byte[Udif.CHUNK];
    new Random(7).nextBytes(noise);
    System.arraycopy(noise, 0, device, Udif.CHUNK, Udif.CHUNK);
    return device;
  }

  private static byte[] image(byte[] device) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Udif.write(device, SEGMENT, out);
    return out.toByteArray();
  }

  private static int crc(byte[] data, int offset, int length) {
    CRC32 crc = new CRC32();
    crc.update(data, offset, length);
    return (int) crc.getValue();
  }

  /** The mish table in the image's property list. */
  private static ByteBuffer table(byte[] image, ByteBuffer koly) {
    String plist =
        new String(image, (int) koly.getLong(216), (int) koly.getLong(224), StandardCharsets.UTF_8);
    String data = plist.substring(plist.indexOf("<data>") + 6, plist.indexOf("</data>"));
    return ByteBuffer.wrap(Base64.getMimeDecoder().decode(data.trim()));
  }

  @Test
  void trailer() throws IOException {
    byte[] device = device();
    byte[] image = image(device);
    ByteBuffer koly = ByteBuffer.wrap(image, image.length - 512, 512).slice();
    assertEquals(0x6B6F6C79, koly.getInt(0)); // 'koly'
    assertEquals(4, koly.getInt(4));
    assertEquals(512, koly.getInt(8));
    assertEquals(1, koly.getInt(12)); // flattened
    long fork = koly.getLong(32);
    assertEquals(fork, koly.getLong(216)); // the property list follows the data fork
    assertEquals(image.length - 512, fork + koly.getLong(224));
    assertEquals(Udif.CRC32_TYPE, koly.getInt(80));
    assertEquals(crc(image, 0, (int) fork), koly.getInt(88));
    byte[] deviceCrc = ByteBuffer.allocate(4).putInt(crc(device, 0, device.length)).array();
    assertEquals(crc(deviceCrc, 0, 4), koly.getInt(360)); // master checksum
    assertEquals(Udif.PARTITION_IMAGE, koly.getInt(488));
    assertEquals(device.length / Udif.SECTOR, koly.getLong(492));
  }

  @Test
  void chunkTable() throws IOException, DataFormatException {
    byte[] device = device();
    byte[] image = image(device);
    ByteBuffer table = table(image, ByteBuffer.wrap(image, image.length - 512, 512).slice());
    assertEquals(0x6D697368, table.getInt(0)); // 'mish'
    long sectors = device.length / Udif.SECTOR;
    assertEquals(sectors, table.getLong(16));
    assertEquals(Udif.CHUNK / Udif.SECTOR + 8, table.getInt(32)); // buffersNeeded
    assertEquals(Udif.ENTIRE_DEVICE, table.getInt(36));
    assertEquals(crc(device, 0, device.length), table.getInt(72));
    int entries = table.getInt(200);
    assertEquals(4, entries);
    int[] types = new int[entries];
    long sector = 0;
    long offset = 0;
    for (int i = 0; i < entries; i++) {
      int entry = Udif.TABLE_HEADER + i * Udif.CHUNK_ENTRY;
      types[i] = table.getInt(entry);
      assertEquals(sector, table.getLong(entry + 8));
      assertEquals(offset, table.getLong(entry + 24));
      long count = table.getLong(entry + 16);
      int length = (int) table.getLong(entry + 32);
      int start = (int) (sector * Udif.SECTOR);
      int size = (int) (count * Udif.SECTOR);
      if (types[i] == Udif.RAW) {
        assertEquals(size, length);
        assertArrayEquals(
            Arrays.copyOfRange(device, start, start + size),
            Arrays.copyOfRange(image, (int) offset, (int) offset + length));
      } else if (types[i] == Udif.ZLIB) {
        assertTrue(length < size, "zlib chunk " + i + " is smaller than the chunk");
        Inflater inflater = new Inflater();
        byte[] inflated = new byte[size];
        inflater.setInput(image, (int) offset, length);
        assertEquals(size, inflater.inflate(inflated));
        assertTrue(inflater.finished());
        inflater.end();
        assertArrayEquals(Arrays.copyOfRange(device, start, start + size), inflated);
      }
      sector += count;
      offset += length;
    }
    assertEquals(Udif.ZLIB, types[0]);
    assertEquals(Udif.RAW, types[1]);
    assertEquals(Udif.ZLIB, types[2]);
    assertEquals(Udif.TERMINATOR, types[3]);
    assertEquals(sectors, sector);
  }
}
