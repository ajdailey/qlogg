package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.ui.swt.EventLoop;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link Win32ElevatedDrop}: the foreign-function names resolve on this JDK; on win32 the SWT
 * members resolve, the Win32 calls link, the GitHub runner's account reads as elevated, and a
 * registered shell takes a posted {@code WM_DROPFILES} until disposal restores SWT's window
 * procedure. An unelevated process registers nothing, and a hook that throws returns false from
 * {@code register} without throwing. A failure after an SWT or JDK upgrade names the member that
 * went away.
 */
@Tag("swt")
class Win32ElevatedDropTest {
  private static final Duration BOUND = Duration.ofSeconds(10);

  @TempDir Path temp;

  private Display display;
  private Shell shell;
  private final List<String> dropped = new ArrayList<String>();

  private final ElevatedDrop.Receiver receiver =
      new ElevatedDrop.Receiver() {
        @Override
        public void dropped(String[] names) {
          dropped.addAll(List.of(names));
        }
      };

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  @Test
  void theForeignFunctionNamesResolve() throws ReflectiveOperationException {
    Win32ElevatedDrop.foreign(Win32ElevatedDrop.FOREIGN);
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void theSwtMembersResolveAndTheCallsLinkAndRun() throws ReflectiveOperationException {
    Win32ElevatedDrop.swt();
    Win32ElevatedDrop.Foreign foreign = Win32ElevatedDrop.foreign(Win32ElevatedDrop.FOREIGN);
    foreign.link();
    foreign.elevated();
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void theGitHubRunnerAccountIsElevated() {
    assumeTrue("true".equals(System.getenv("GITHUB_ACTIONS")), "a GitHub runner");
    assertTrue(new Win32ElevatedDrop().elevated());
  }

  @Test
  void anUnelevatedProcessRegistersNothing() {
    assertFalse(new Win32ElevatedDrop(false).register(shell, receiver));
    assertFalse(Win32ElevatedDrop.registered(shell));
  }

  /**
   * A hook that throws ends registration without throwing out of {@code register}: here the handle
   * field belongs to another class, so reading it from the shell throws {@code
   * IllegalArgumentException}.
   */
  @Test
  void aFailingHookDoesNotThrowOutOfRegister() throws NoSuchFieldException {
    Win32ElevatedDrop drop = new Win32ElevatedDrop(true);
    Win32ElevatedDrop.Swt swt =
        new Win32ElevatedDrop.Swt(
            MockWindow.class.getField("handle"), null, null, null, null, null, null, null, null);
    assertFalse(drop.register(shell, receiver, swt, new Win32ElevatedDrop.Foreign()));
    assertFalse(Win32ElevatedDrop.registered(shell));
    assertFalse(drop.register(shell, receiver));
    assertFalse(Win32ElevatedDrop.registered(shell));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void anUnelevatedProcessKeepsSwtsWindowProcedure() {
    long swtProc = Win32Windows.procedure(shell);
    new Win32ElevatedDrop(false).register(shell, receiver);
    assertEquals(swtProc, Win32Windows.procedure(shell));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void aRegisteredShellTakesAPostedDropUntilDisposed() throws Exception {
    Path first = Files.writeString(temp.resolve("a.txt"), "a\n");
    Path second = Files.writeString(temp.resolve("b c.txt"), "b\n");
    final long swtProc = Win32Windows.procedure(shell);
    assertTrue(new Win32ElevatedDrop(true).register(shell, receiver));
    assertTrue(Win32ElevatedDrop.registered(shell));
    assertNotEquals(swtProc, Win32Windows.procedure(shell));
    Win32Windows.postDrop(shell, first, second);
    assertTrue(EventLoop.runUntil(display, droppedNames(2), BOUND), "the posted drop");
    assertEquals(List.of(first.toString(), second.toString()), dropped);
    final long[] atDispose = {0};
    shell.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            atDispose[0] = Win32Windows.procedure(shell);
          }
        });
    shell.dispose();
    assertEquals(swtProc, atDispose[0]);
  }

  /** A class whose {@code handle} field a {@code Shell} does not have. */
  public static final class MockWindow {
    public long handle;
  }

  private BooleanSupplier droppedNames(final int count) {
    return new BooleanSupplier() {
      @Override
      public boolean getAsBoolean() {
        return dropped.size() >= count;
      }
    };
  }
}
