package io.github.ajdailey.qlogg.ui.swt.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.junit.jupiter.api.Test;

/** {@link CocoaMenuBehavior}'s pop-up rise and its open-document listener, on any host. */
class CocoaMenuBehaviorTest {
  @Test
  void aPopUpPointMovesDownSixPoints() {
    assertEquals(new Point(40, 76), new CocoaMenuBehavior().popupLocation(new Point(40, 70)));
  }

  @Test
  void anOpenDocumentEventPassesItsFileToTheActions() {
    final List<String> files = new ArrayList<String>();
    Listener listener =
        CocoaMenuBehavior.openDocuments(
            new MenuBehavior.AppMenuActions() {
              @Override
              public void select(int id) {}

              @Override
              public void quit() {}

              @Override
              public void open(String file) {
                files.add(file);
              }
            });
    Event named = new Event();
    named.text = "a.log";
    listener.handleEvent(named);
    listener.handleEvent(new Event());
    Event empty = new Event();
    empty.text = "";
    listener.handleEvent(empty);
    assertEquals(List.of("a.log"), files);
  }
}
