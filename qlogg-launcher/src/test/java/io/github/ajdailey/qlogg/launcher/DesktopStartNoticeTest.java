package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@link DesktopStartNotice} with a recording box, so no native box blocks. */
class DesktopStartNoticeTest {
  private final List<String> shown = new ArrayList<String>();

  private final List<Display> displays = new ArrayList<Display>();

  private final DesktopStartNotice.Box box =
      new DesktopStartNotice.Box() {
        @Override
        public void show(Display display, String text) {
          assertTrue(!display.isDisposed());
          displays.add(display);
          shown.add(text);
        }
      };

  /** A terminal or CI launch shows nothing and creates no Display. */
  @Test
  void aQuietLaunchShowsNothing() {
    new DesktopStartNotice(true, box).show("mock reason");
    assertEquals(List.of(), shown);
  }

  @Tag("swt")
  @Test
  void theBoxShowsOnItsOwnDisplayWhichIsDisposedAfter() {
    new DesktopStartNotice(false, box).show("mock reason");
    assertEquals(List.of("mock reason"), shown);
    assertTrue(displays.get(0).isDisposed());
  }

  /** A box that throws leaves the Display disposed and the launch going on to its exit. */
  @Tag("swt")
  @Test
  void aFailingBoxIsLoggedAndTheDisplayDisposed() {
    new DesktopStartNotice(
            false,
            new DesktopStartNotice.Box() {
              @Override
              public void show(Display display, String text) {
                displays.add(display);
                throw new IllegalStateException("mock failure");
              }
            })
        .show("mock reason");
    assertTrue(displays.get(0).isDisposed());
  }
}
