package io.github.ajdailey.qlogg.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.MemoryShare;
import io.github.ajdailey.qlogg.core.concurrent.OperationOutcome;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.IndexProgress;
import io.github.ajdailey.qlogg.core.index.IndexSettings;
import io.github.ajdailey.qlogg.core.index.Indexer;
import io.github.ajdailey.qlogg.core.io.BlockCache;
import io.github.ajdailey.qlogg.core.io.FileChangedException;
import io.github.ajdailey.qlogg.core.io.MemberLinks;
import io.github.ajdailey.qlogg.core.rotate.SetFiles;
import io.github.ajdailey.qlogg.core.search.SearchEngine;
import io.github.ajdailey.qlogg.core.search.SearchSettings;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import io.github.ajdailey.qlogg.core.testkit.Poll;
import io.github.ajdailey.qlogg.core.testkit.Renames;
import io.github.ajdailey.qlogg.core.util.os.DeviceNames;
import io.github.ajdailey.qlogg.core.watch.FileChange;
import io.github.ajdailey.qlogg.core.watch.FileMonitor;
import io.github.ajdailey.qlogg.core.watch.MonitorSettings;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Members of an open set whose names start to lead to another computer. The folder {@code far}
 * stands in for that computer. Its entry {@code hop} is a link, so following a member there moves
 * {@code hop}'s access time; where the file system records none, only the set's response is
 * asserted.
 */
class MemberLinksFollowTest {
  private static final Duration BOUND = Duration.ofSeconds(30);
  private static final Duration PROBE = Duration.ofSeconds(2);
  private static final long HOUR_MILLIS = 3_600_000L;

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
  private final Events events = new Events();
  private Workers workers;
  private MemoryBudget budget;
  private DocumentServices services;
  private Path logs;
  private Path far;
  private Path hop;
  private FileTime untouched;
  private boolean recorded;

  /** Records file changes and the first index outcome. */
  private static final class Events implements DocumentListener {
    final List<FileChange> changes = new CopyOnWriteArrayList<FileChange>();
    final CountDownLatch firstIndex = new CountDownLatch(1);

    @Override
    public void indexProgressed(IndexProgress progress) {}

    @Override
    public void indexFinished(OperationOutcome outcome, IOException failure) {
      firstIndex.countDown();
    }

    @Override
    public void fileChanged(FileChange change) {
      changes.add(change);
    }

    @Override
    public void closed() {}
  }

  @BeforeEach
  void createServices() throws Exception {
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                failures.add(error);
              }
            });
    budget = MemoryBudget.of(1L << 28);
    services =
        new DocumentServices(
            workers,
            new Indexer(workers, IndexSettings.defaults(2, budget)),
            new SearchEngine(
                workers, StandardMatchers.INSTANCE, SearchSettings.defaults(2, budget)),
            new BlockCache(65536, 1 << 20),
            budget,
            StandardCharsets.ISO_8859_1);
    logs = Files.createDirectory(temp.toRealPath().resolve("logs"));
    far = Files.createDirectory(temp.toRealPath().resolve("far"));
    Files.writeString(far.resolve("target"), lines("far", 9), StandardCharsets.US_ASCII);
    hop = link(far.resolve("hop"), far.resolve("target"));
    untouched = accessed(hop);
    final Path probe = link(far.resolve("probe"), far.resolve("target"));
    final FileTime before = accessed(probe);
    recorded =
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                try {
                  Files.size(probe);
                  return !accessed(probe).equals(before);
                } catch (IOException e) {
                  return false;
                }
              }
            },
            PROBE);
  }

  @AfterEach
  void closeServices() {
    assertTrue(workers.close(Workers.CLOSE_BOUND));
    assertEquals(0, budget.reserved(MemoryShare.LINE_INDEX));
    assertTrue(failures.isEmpty(), failures.toString());
  }

  /** Regression: the watch followed the new link at its next check. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMemberLinkRetargetedToAnotherComputerLeavesUnread(boolean keepClosed) throws Exception {
    Path near = Files.writeString(temp.resolve("near"), lines("near", 3));
    age(near, 2);
    Path member = link(logs.resolve("app.log.1"), near.toRealPath());
    LogDocument document = watched(member("app.log", 2, 1), keepClosed);
    try {
      retarget(member, hop);
      assertLeft(document, member);
    } finally {
      document.close();
    }
  }

  /** Regression: as for a link, with an ordinary file of the set replaced by one. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMemberReplacedByALinkToAnotherComputerLeavesUnread(boolean keepClosed) throws Exception {
    Path member = member("app.log.1", 3, 2);
    LogDocument document = watched(member("app.log", 2, 1), keepClosed);
    try {
      retarget(member, hop);
      assertLeft(document, member);
    } finally {
      document.close();
    }
  }

  /** Regression: each read opens the member again and followed the link. */
  @Test
  void aReadWithTheFileKeptClosedDoesNotFollowTheLink() throws Exception {
    Path member = member("app.log.1", 3, 2);
    final LogDocument document = indexed(member("app.log", 2, 1), true);
    try {
      retarget(member, hop);
      assertThrows(
          FileChangedException.class,
          new Executable() {
            @Override
            public void execute() throws IOException {
              document.bytes().read(0, ByteBuffer.allocate(4));
            }
          });
      assertUntouched();
    } finally {
      document.close();
    }
  }

  /**
   * Regression: only the file the user opened is exempt, not the active file of the set it opened.
   * The held content stays readable.
   */
  @Test
  void theActiveFileReplacedByALinkIsMissingWhenTheUserOpenedAnother() throws Exception {
    Path opened = member("app.log.1", 3, 2);
    Path active = member("app.log", 2, 1);
    LogDocument document = watched(opened, false);
    try {
      retarget(active, hop);
      await(FileChange.MISSING);
      // A later file joins, so every check before this one ran.
      Files.delete(active);
      member("app.log", 4, 0);
      awaitAny(FileChange.ROLLED, FileChange.APPENDED);
      assertEquals(1, Collections.frequency(events.changes, FileChange.MISSING));
      assertUntouched();
    } finally {
      document.close();
    }
  }

  /** The file the user opened may lead anywhere, under Keep file closed too. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theUsersOwnLinkToAnotherComputerIsFollowed(boolean keepClosed) throws Exception {
    member("app.log.1", 3, 2);
    Path own = link(logs.resolve("app.log"), hop);
    LogDocument document = watched(own, keepClosed);
    try {
      assertEquals(12, document.index().lineCount());
      Files.writeString(far.resolve("target"), lines("late", 2), StandardOpenOption.APPEND);
      awaitLines(document, 14);
      assertFalse(events.changes.contains(FileChange.ROLLED), events.changes.toString());
    } finally {
      document.close();
    }
  }

  /** Regression: a rescan left out the rotated file the user opened when it is such a link. */
  @Test
  void theUsersOwnRotatedLinkStaysThroughARescan() throws Exception {
    Files.setLastModifiedTime(
        far.resolve("target"), FileTime.fromMillis(System.currentTimeMillis() - 2 * HOUR_MILLIS));
    Path own = link(logs.resolve("app.log.1"), hop);
    Path active = member("app.log", 2, 1);
    LogDocument document = watched(own, false);
    try {
      Files.move(active, logs.resolve("app.log.0"));
      member("app.log", 4, 0);
      awaitLines(document, 15);
      assertEquals(List.of("app.log.1", "app.log.0", "app.log"), names(document));
    } finally {
      document.close();
    }
  }

  /** The exemption stays with the name: the user's link is checked once a roll renames it. */
  @Test
  void theUsersOwnLinkRenamedByARollLeaves() throws Exception {
    member("app.log.1", 3, 3);
    Path own = link(logs.resolve("app.log"), hop);
    LogDocument document = watched(own, false);
    try {
      Files.move(logs.resolve("app.log.1"), logs.resolve("app.log.2"));
      Files.move(own, logs.resolve("app.log.1"));
      member("app.log", 4, 0);
      await(FileChange.ROLLED);
      assertEquals(List.of(own), document.lineMap().dropped());
    } finally {
      document.close();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aMemberLinkRetargetedToALocalFileIsReadAgain(boolean keepClosed) throws Exception {
    Path near = Files.writeString(temp.resolve("near"), lines("near", 3));
    age(near, 2);
    Path next = Files.writeString(temp.resolve("next"), lines("next", 5));
    age(next, 2);
    Path member = link(logs.resolve("app.log.1"), near.toRealPath());
    Path active = member("app.log", 2, 1);
    LogDocument document = watched(active, keepClosed);
    try {
      retarget(member, next.toRealPath());
      await(FileChange.ROLLED);
    } finally {
      document.close();
    }
    LogDocument again = new LogDocument(open(active, keepClosed), services);
    try {
      assertEquals(List.of("app.log.1", "app.log"), names(again));
      assertEquals(
          Files.size(next) + Files.size(active), again.bytes().size(), "the new target is read");
    } finally {
      again.close();
    }
  }

  private void assertLeft(LogDocument document, Path member) throws Exception {
    await(FileChange.ROLLED);
    assertEquals(List.of(member), document.lineMap().dropped());
    assertUntouched();
  }

  /** Asserts that nothing followed {@code hop}, then that following it would have shown. */
  private void assertUntouched() throws IOException {
    if (!recorded) {
      return;
    }
    assertEquals(untouched, accessed(hop), "the link's target was followed");
    Files.size(hop);
    assertNotEquals(untouched, accessed(hop), "the access time does not show a follow");
  }

  private static FileTime accessed(Path link) throws IOException {
    return Files.readAttributes(link, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
        .lastAccessTime();
  }

  private RotatedContent open(Path given, boolean keepClosed) throws IOException {
    DeviceNames devices =
        new DeviceNames() {
          @Override
          public boolean opensDevice(String path) {
            return false;
          }

          @Override
          public boolean onNetwork(String folder, String path) {
            return Path.of(path).startsWith(far);
          }
        };
    return RotatedContent.open(
        MemberLinks.of(given, null, devices), null, services, true, keepClosed, false);
  }

  private LogDocument indexed(Path given, boolean keepClosed) throws Exception {
    LogDocument document = new LogDocument(open(given, keepClosed), services);
    document.addListener(events);
    document.startIndexing();
    assertTrue(events.firstIndex.await(BOUND.toMillis(), TimeUnit.MILLISECONDS));
    return document;
  }

  private LogDocument watched(Path given, boolean keepClosed) throws Exception {
    LogDocument document = indexed(given, keepClosed);
    document.startWatching(new FileMonitor(workers, new MonitorSettings(20, true)));
    return document;
  }

  private void await(FileChange change) throws InterruptedException {
    awaitAny(change, change);
  }

  private void awaitAny(final FileChange one, final FileChange other) throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return events.changes.contains(one) || events.changes.contains(other);
              }
            },
            BOUND),
        events.changes.toString());
  }

  private void awaitLines(final LogDocument document, final long count)
      throws InterruptedException {
    assertTrue(
        Poll.until(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return document.index().lineCount() == count && !document.status().indexing();
              }
            },
            BOUND),
        events.changes + " " + document.index().lineCount());
  }

  private static List<String> names(LogDocument document) {
    List<String> names = new ArrayList<String>();
    for (SetFiles.Loaded member : document.files().members()) {
      names.add(member.path().getFileName().toString());
    }
    return names;
  }

  /**
   * Writes a file of the series, modified hours ago. Its lines name its count: without file keys
   * (Windows) a new file that starts with all of the old one's lines counts as the old one grown.
   */
  private Path member(String name, int count, int hoursAgo) throws IOException {
    Path file = Files.writeString(logs.resolve(name), lines(name + " of " + count, count));
    age(file, hoursAgo);
    return file;
  }

  private static void age(Path file, int hoursAgo) throws IOException {
    Files.setLastModifiedTime(
        file, FileTime.fromMillis(System.currentTimeMillis() - hoursAgo * HOUR_MILLIS));
  }

  private static String lines(String prefix, int count) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < count; i++) {
      text.append(prefix).append(" line ").append(i).append('\n');
    }
    return text.toString();
  }

  /**
   * Replaces a file by a link; a file is moved aside first, since Windows can refuse a rename over
   * one held open.
   */
  private void retarget(Path file, Path target) throws IOException, InterruptedException {
    Path next = link(temp.resolve("new"), target);
    if (!Files.isSymbolicLink(file)) {
      Files.move(file, temp.resolve("aside"));
    }
    Renames.replace(next, file);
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
