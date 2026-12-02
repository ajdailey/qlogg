package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link EncodingSlices}: a disposed shell or {@link EncodingSlices#stop} ends a fill without its
 * completion. Each {@code readAndDispatch} runs one posted task.
 */
@Tag("swt")
class EncodingSlicesTest {
  private Display display;
  private Shell shell;
  private MenuItem other;
  private final List<Charset> charsets = new ArrayList<Charset>();
  private final AtomicInteger completions = new AtomicInteger();

  private final EncodingSlices.Items items =
      new EncodingSlices.Items() {
        @Override
        public void add(Menu menu, Charset charset) {
          new MenuItem(menu, SWT.RADIO).setText(charset.name());
        }
      };

  private final Runnable done =
      new Runnable() {
        @Override
        public void run() {
          completions.incrementAndGet();
        }
      };

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
    Menu menu = new Menu(shell, SWT.POP_UP);
    other = new MenuItem(menu, SWT.CASCADE);
    other.setMenu(new Menu(shell, SWT.DROP_DOWN));
    for (Charset charset : Charset.availableCharsets().values()) {
      if (charsets.size() < EncodingSlices.SLICE * 4) {
        charsets.add(charset);
      }
    }
  }

  @AfterEach
  void close() {
    display.dispose();
  }

  private void drain() {
    while (display.readAndDispatch()) {
      // Runs queued work.
    }
  }

  @Test
  void aFillAddsEveryItemAndCompletesOnce() {
    EncodingSlices.start(other, charsets, items, done);
    assertEquals(0, other.getMenu().getItemCount());
    drain();
    assertEquals(charsets.size(), other.getMenu().getItemCount());
    assertEquals(1, completions.get());
  }

  @Test
  void aShellDisposedMidFillStopsIt() {
    EncodingSlices.start(other, charsets, items, done);
    while (other.getMenu().getItemCount() == 0) {
      assertTrue(display.readAndDispatch(), "no slice ran");
    }
    shell.dispose();
    drain();
    assertTrue(other.isDisposed());
    assertEquals(0, completions.get());
  }

  @Test
  void aStopMidFillEndsItWithoutTheCompletion() {
    EncodingSlices fill = EncodingSlices.start(other, charsets, items, done);
    assertTrue(display.readAndDispatch(), "no slice ran");
    int partial = other.getMenu().getItemCount();
    assertFalse(partial == charsets.size(), partial + " items after one turn");
    fill.stop();
    drain();
    assertEquals(partial, other.getMenu().getItemCount());
    assertEquals(0, completions.get());
  }
}
