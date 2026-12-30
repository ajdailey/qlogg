package io.github.ajdailey.qlogg.core.util.os;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.testkit.SubstDrive;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AncestorWalkTest {
  @TempDir Path temp;

  /** A target such as {@code \parent\x} names no drive; the walk stays on the link's. */
  @Test
  void aRootedTargetIsWalkedOnTheLinksDrive() throws Exception {
    try (SubstDrive drive = SubstDrive.of(temp)) {
      Path parent = Files.createDirectory(drive.root().resolve("parent"));
      Path link = drive.root().resolve("link");
      try {
        Files.createSymbolicLink(link, Path.of("\\parent\\x"));
      } catch (IOException e) {
        assumeTrue(false, "symbolic links need a privilege on this system: " + e);
      }
      final List<Path> parents = new ArrayList<Path>();
      assertNull(
          AncestorWalk.refusal(
              link,
              new AncestorWalk.Checks() {
                @Override
                public String parentRefusal(Path folder, Path child, boolean childExists) {
                  parents.add(folder);
                  return null;
                }

                @Override
                public String linkRefusal(Path found) {
                  return null;
                }
              }));
      assertTrue(parents.contains(parent), parents.toString());
    }
  }
}
