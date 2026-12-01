package io.github.ajdailey.qlogg.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.core.io.ByteSource;
import io.github.ajdailey.qlogg.core.io.FileByteSource;
import io.github.ajdailey.qlogg.core.io.FileIdentity;
import io.github.ajdailey.qlogg.core.io.ReopeningByteSource;
import io.github.ajdailey.qlogg.core.rotate.MemberIdentity;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileCheckTest {
  @TempDir Path dir;

  /**
   * Regression: an indexing pass that ended after a copy-truncate recorded digests of the truncated
   * file, so the copy failed to match the member's identity and the set reported ROLLED instead of
   * following the copy.
   */
  @Test
  void recordOnATruncatedFileKeepsTheIdentityTheCopyMatches() throws Exception {
    Path file = dir.resolve("app.log");
    String text = "app.log line 0\napp.log line 1\napp.log line 2\n";
    Files.writeString(file, text, StandardCharsets.US_ASCII);
    long end = Files.size(file);
    try (FileByteSource source = FileByteSource.open(file, null)) {
      FileCheck check = new FileCheck(source);
      check.record(file, end);
      MemberIdentity before = check.identity();
      assertNotNull(before);
      Path copy = dir.resolve("app.log.1");
      Files.copy(file, copy);
      try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
        channel.truncate(0);
      }
      check.record(file, end);
      assertEquals(before, check.identity());
      assertEquals(
          MemberIdentity.Outcome.FOUND, check.identity().byContent().find(List.of(copy)).outcome());
    }
  }

  /**
   * Regression: with Keep file closed on, a copy-truncate between the size check and the digest
   * read failed the verified read, the failure cleared the record, and the set, finding no identity
   * to match the copy by, reported ROLLED.
   */
  @Test
  void readFailingOnATruncatedFileKeepsTheIdentityTheCopyMatches() throws Exception {
    final Path file = dir.resolve("app.log");
    String text = "app.log line 0\napp.log line 1\napp.log line 2\n";
    Files.writeString(file, text, StandardCharsets.US_ASCII);
    long end = Files.size(file);
    final Path copy = dir.resolve("app.log.1");
    final AtomicBoolean armed = new AtomicBoolean();
    final ReopeningByteSource reopening;
    try (FileByteSource opened = FileByteSource.open(file, null)) {
      reopening = ReopeningByteSource.of(opened);
    }
    ByteSource source =
        new ByteSource() {
          @Override
          public Path path() {
            return reopening.path();
          }

          @Override
          public long size() throws IOException {
            long size = reopening.size();
            if (armed.getAndSet(false)) {
              Files.copy(file, copy);
              try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                channel.truncate(0);
              }
            }
            return size;
          }

          @Override
          public int read(long position, ByteBuffer dst) throws IOException {
            return reopening.read(position, dst);
          }

          @Override
          public FileIdentity identity() {
            return reopening.identity();
          }

          @Override
          public void close() {
            reopening.close();
          }
        };
    try (ByteSource closing = source) {
      FileCheck check = new FileCheck(closing);
      check.record(file, end);
      MemberIdentity before = check.identity();
      assertNotNull(before);
      armed.set(true);
      check.record(file, end);
      assertTrue(reopening.changed());
      assertEquals(before, check.identity());
      assertEquals(
          MemberIdentity.Outcome.FOUND, check.identity().byContent().find(List.of(copy)).outcome());
    }
  }
}
