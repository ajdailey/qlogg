package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.Preferences;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.IndexSettings;
import io.github.ajdailey.qlogg.core.index.Indexer;
import io.github.ajdailey.qlogg.core.io.BlockCache;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.model.Rgb;
import io.github.ajdailey.qlogg.core.model.Selection;
import io.github.ajdailey.qlogg.core.model.TextPosition;
import io.github.ajdailey.qlogg.core.search.SearchEngine;
import io.github.ajdailey.qlogg.core.search.SearchSettings;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import io.github.ajdailey.qlogg.ui.swt.platform.KeyboardMenu;
import io.github.ajdailey.qlogg.ui.swt.platform.MenuBehavior;
import io.github.ajdailey.qlogg.ui.swt.platform.Win32Windows;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.dnd.DND;
import org.eclipse.swt.dnd.DropTarget;
import org.eclipse.swt.dnd.FileTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** One tab per file: switching, dragging, closing, and the follow key, under Xvfb. */
@Tag("swt")
class TabsTest {
  private static final Duration BOUND = Duration.ofSeconds(20);

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
  private Display display;
  private Workers workers;
  private MainWindow window;
  private ApplicationController controller;

  @BeforeEach
  void open() throws Exception {
    display = new Display();
    workers =
        new Workers(
            2,
            new Thread.UncaughtExceptionHandler() {
              @Override
              public void uncaughtException(Thread thread, Throwable error) {
                failures.add(error);
              }
            });
    MemoryBudget budget = MemoryBudget.of(1L << 28);
    DocumentServices services =
        new DocumentServices(
            workers,
            new Indexer(workers, IndexSettings.defaults(2, budget)),
            new SearchEngine(
                workers, StandardMatchers.INSTANCE, SearchSettings.defaults(2, budget)),
            new BlockCache(65536, 1 << 20),
            budget,
            StandardCharsets.ISO_8859_1);
    window = new MainWindow(display, new RecordingPrograms());
    controller =
        new ApplicationController(
            workers,
            new SwtUiDispatcher(display),
            window,
            services,
            new ConfigStore(new SettingsLocation(SettingsMode.EXPLICIT, temp)),
            Preferences.DEFAULTS);
    window.attach(controller);
    window.place(new WindowGeometry.Request(0, 0, 800, 400), null);
    window.open();
    Path first = Files.writeString(temp.resolve("first.log"), "a\nb\nc\n");
    Path second = Files.writeString(temp.resolve("second.log"), "x\ny\n");
    controller.open(List.of(new FileRequest(first, 0), new FileRequest(second, 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                DocumentController shown = controller.activeDocument();
                return window.tabStrip().tabs().getItemCount() == 2
                    && shown != null
                    && shown.state().title().equals("second.log")
                    && !shown.state().indexing()
                    && window.canvas() != null;
              }
            }));
  }

  @AfterEach
  void close() {
    controller.shutdown();
    runUntil(
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            return window.shell().isDisposed();
          }
        });
    display.dispose();
    assertTrue(failures.isEmpty(), failures.toString());
  }

  private boolean runUntil(BooleanSupplier condition) {
    return EventLoop.runUntil(display, condition, BOUND);
  }

  private static DocumentController documentOf(CTabItem item) {
    return (DocumentController) item.getData();
  }

  @Test
  void aRotatedSetShowsItsFilesTheCaretMemberAndARuleAtEachFile() throws Exception {
    Path old = Files.writeString(temp.resolve("set.log.1"), "a\nb\n");
    Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
    Path active = Files.writeString(temp.resolve("set.log"), "c\nd\ne\n");
    controller.open(List.of(new FileRequest(active, 0, true)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                DocumentController shown = controller.activeDocument();
                return shown != null
                    && shown.state().title().equals("set.log +1")
                    && !shown.state().indexing()
                    && window.canvas() != null
                    && window.canvas().document() == shown;
              }
            }));
    final DocumentController set = controller.activeDocument();
    CTabItem item = window.tabStrip().tabs().getSelection();
    assertEquals("set.log +1", item.getText());
    assertTrue(item.getToolTipText().contains("\nset.log.1  4 B  "), item.getToolTipText());
    set.setFollowing(false);
    set.select(Selection.caretAt(new TextPosition(1, 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.positionText().endsWith("set.log.1:2");
              }
            }),
        window.positionText());
    final Canvas canvas = window.canvas().control();
    final int height = window.canvas().lineHeight();
    Rgb lineNumbers = window.canvas().palette().lineNumbers();
    final RGB expected = new RGB(lineNumbers.red(), lineNumbers.green(), lineNumbers.blue());
    final PrintPacing pacing = new PrintPacing();
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return set.lines().contains(4)
                    && pacing.due()
                    && expected.equals(pixel(canvas, canvas.getSize().x / 2, 2 * height));
              }
            }),
        "rule above set.log: " + pixel(canvas, canvas.getSize().x / 2, 2 * height));
  }

  /** Paints a canvas into an image and returns the pixel at a point. */
  private RGB pixel(Canvas canvas, int x, int y) {
    Image image = new Image(display, canvas.getSize().x, canvas.getSize().y);
    GC gc = new GC(image);
    try {
      Gtk4.assertPrinted(canvas.print(gc));
      ImageData data = Pixels.read(image, canvas);
      return data.palette.getRGB(data.getPixel(x, y));
    } finally {
      gc.dispose();
      image.dispose();
    }
  }

  @Test
  void selectingATabShowsItsDocument() {
    CTabFolder tabs = window.tabStrip().tabs();
    assertTrue(
        tabs.getSize().y <= tabs.getTabHeight() + 8,
        "tab strip " + tabs.getSize().y + " px for " + tabs.getTabHeight() + " px tabs");
    assertEquals("first.log", tabs.getItem(0).getText());
    assertEquals(tabs.getItem(1), tabs.getSelection());
    assertSame(controller.activeDocument(), window.canvas().document());
    assertTrue(window.infoText().contains("4 B"), window.infoText());
    Event event = new Event();
    event.item = tabs.getItem(0);
    tabs.setSelection(0);
    tabs.notifyListeners(SWT.Selection, event);
    assertSame(documentOf(tabs.getItem(0)), controller.activeDocument());
    assertSame(controller.activeDocument(), window.canvas().document());
    assertTrue(window.infoText().contains("6 B"), window.infoText());
  }

  @Test
  void draggingATabMovesItAndClosingRemovesIt() {
    CTabFolder tabs = window.tabStrip().tabs();
    DocumentController first = documentOf(tabs.getItem(0));
    Rectangle from = tabs.getItem(0).getBounds();
    Rectangle to = tabs.getItem(1).getBounds();
    mouse(tabs, SWT.MouseDown, from.x + from.width / 2, from.y + from.height / 2);
    mouse(tabs, SWT.MouseUp, to.x + to.width / 2, to.y + to.height / 2);
    assertSame(first, documentOf(tabs.getItem(1)));
    assertSame(first, controller.documents().get(1));
    controller.closeDocument(first);
    assertEquals(1, tabs.getItemCount());
    assertTrue(first.isClosed());
    controller.execute(CommandId.CLOSE_ALL);
    assertEquals(0, tabs.getItemCount());
    assertNull(window.canvas());
  }

  @Test
  void theFollowKeyFollowsTheShownDocument() {
    Event event = new Event();
    event.keyCode = 'f';
    event.character = 'f';
    window.canvas().control().notifyListeners(SWT.KeyDown, event);
    assertTrue(controller.activeDocument().following());
    assertTrue(window.statusText().contains("Following"), window.statusText());
  }

  @Test
  void theTabMenuMatchesTheTab() {
    CTabFolder tabs = window.tabStrip().tabs();
    DocumentController first = documentOf(tabs.getItem(0));
    Menu menu = window.tabStrip().showTabMenu(first, 0, 0);
    MenuItem[] items = menu.getItems();
    assertEquals(15, items.length);
    assertEquals("&Close", items[0].getText());
    assertEquals("Time S&ync", items[13].getText());
    assertEquals("Move to New &Window", items[14].getText());
    assertTrue(items[14].getEnabled());
    assertFalse(items[2].getEnabled(), "close to the left of the first tab");
    assertTrue(items[3].getEnabled());
    assertEquals("Copy &Full Path", items[6].getText());
    assertEquals("Copy File &Name", items[7].getText());
    assertEquals("Rena&me Tab...", items[10].getText());
    menu.setVisible(false);
    items[3].notifyListeners(SWT.Selection, new Event());
    assertEquals(1, tabs.getItemCount());
    Menu again = window.tabStrip().showTabMenu(first, 0, 0);
    again.setVisible(false);
    assertSame(menu, again);
    assertEquals(15, again.getItemCount());
    assertTrue(items[0].isDisposed(), "the previous items are disposed");
    controller.setTabName(first, "renamed");
    assertEquals("renamed", tabs.getItem(0).getText());
  }

  @Test
  void aKeyboardMenuRequestOpensBelowTheSelectedTabWithThePointerOverAnother() {
    assumeFalse("cocoa".equals(SWT.getPlatform()), "cocoa runs the tab menu in a modal loop");
    CTabFolder tabs = window.tabStrip().tabs();
    tabs.setSelection(1);
    Rectangle other = tabs.getItem(0).getBounds();
    Point pointer = tabs.toDisplay(other.x + other.width / 2, other.y + other.height / 2);
    Event event = new Event();
    event.x = pointer.x;
    event.y = pointer.y;
    event.detail = SWT.MENU_KEYBOARD;
    tabs.notifyListeners(SWT.MenuDetect, event);
    // The strip's one menu, hidden before any dispatch.
    window.tabStrip().showTabMenu(documentOf(tabs.getItem(1)), 0, 0).setVisible(false);
    assertFalse(event.doit);
    Point shift = MenuBehavior.PLATFORM.popupLocation(new Point(0, 0));
    Point at = tabs.toControl(event.x - shift.x, event.y - shift.y);
    assertSame(tabs.getItem(1), tabs.getItem(new Point(at.x + 1, at.y - 1)), "menu at " + at);
  }

  @Test
  void aKeyboardOpenOfTheTabRowOpensTheSelectedTabsMenuBelowIt() {
    assumeFalse("cocoa".equals(SWT.getPlatform()), "cocoa runs the tab menu in a modal loop");
    final CTabFolder tabs = window.tabStrip().tabs();
    tabs.setSelection(1);
    final Event[] seen = {null};
    Listener after =
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            seen[0] = event;
          }
        };
    tabs.addListener(SWT.MenuDetect, after);
    try {
      KeyboardMenu.open(tabs);
    } finally {
      tabs.removeListener(SWT.MenuDetect, after);
      // The strip's one menu, hidden before any dispatch.
      window.tabStrip().showTabMenu(documentOf(tabs.getItem(1)), 0, 0).setVisible(false);
    }
    assertNotNull(seen[0]);
    assertEquals(SWT.MENU_KEYBOARD, seen[0].detail);
    assertFalse(seen[0].doit, "the strip shows its own menu");
    Point shift = MenuBehavior.PLATFORM.popupLocation(new Point(0, 0));
    Point at = tabs.toControl(seen[0].x - shift.x, seen[0].y - shift.y);
    assertSame(tabs.getItem(1), tabs.getItem(new Point(at.x + 1, at.y - 1)), "menu at " + at);
  }

  @Test
  void aMiddleClickClosesTabsAndNoFileHidesTheTabRow() {
    CTabFolder tabs = window.tabStrip().tabs();
    assertTrue(tabs.getVisible(), "two files show the tab row");
    DocumentController second = documentOf(tabs.getItem(1));
    middleClick(tabs, 1);
    assertEquals(1, tabs.getItemCount());
    assertTrue(second.isClosed());
    assertTrue(tabs.getVisible(), "one file shows the tab row");
    DocumentController last = documentOf(tabs.getItem(0));
    assertEquals(last.state().path(), window.pathField().getText());
    middleClick(tabs, 0);
    assertEquals(0, tabs.getItemCount());
    assertTrue(last.isClosed(), "a middle click closes the last tab");
    assertFalse(tabs.getVisible(), "no file hides the tab row");
    assertFalse(window.shell().isDisposed(), "the window stays open");
    assertEquals("", window.pathField().getText());
    assertFalse(window.pathField().getEnabled());
  }

  @Test
  void tabsShowFileNamesAndTheTabRowFollowsTheFileCount() {
    CTabFolder tabs = window.tabStrip().tabs();
    assertEquals("first.log", tabs.getItem(0).getText());
    assertEquals("second.log", tabs.getItem(1).getText());
    assertEquals(documentOf(tabs.getItem(0)).state().path(), tabs.getItem(0).getToolTipText());
    Rectangle row = window.toolBar().getParent().getBounds();
    assertTrue(tabs.getBounds().y >= row.y + row.height, "tab row under the top row");
    controller.closeDocument(documentOf(tabs.getItem(1)));
    assertTrue(tabs.getVisible(), "one file shows the tab row");
    assertEquals("first.log", tabs.getItem(0).getText());
    controller.closeDocument(documentOf(tabs.getItem(0)));
    assertFalse(tabs.getVisible(), "no file hides the tab row");
    controller.open(List.of(new FileRequest(temp.resolve("second.log"), 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.tabStrip().tabs().getItemCount() == 1;
              }
            }));
    assertTrue(tabs.getVisible(), "a file shows the tab row again");
  }

  @Test
  void theTopRowHoldsToolbarPathStopAndFileFields() {
    Control[] row = window.toolBar().getParent().getChildren();
    assertSame(window.toolBar(), row[0]);
    assertSame(window.pathField(), row[1]);
    assertTrue(row[2] instanceof ToolBar);
    assertTrue(((ToolBar) row[2]).getItem(0).getToolTipText().startsWith("Stop Loading"));
    assertEquals(controller.activeDocument().state().path(), window.pathField().getText());
    assertTrue(window.pathField().getEditable() == false);
    MenuItem[] menu = window.pathField().getMenu().getItems();
    assertEquals("Copy &Full Path", menu[0].getText());
    assertEquals("Copy File &Name", menu[1].getText());
    assertEquals("Open Containing Fol&der", menu[2].getText());
    assertEquals("&Copy", menu[4].getText());
    assertEquals("Select &All", menu[6].getText());
    assertTrue(window.infoText().contains("4 B"), window.infoText());
    assertTrue(
        window.sizeTip().matches("Last modified \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"),
        window.sizeTip());
    assertTrue(window.positionText().startsWith("Ln "), window.positionText());
  }

  private static void middleClick(CTabFolder tabs, int index) {
    Rectangle bounds = tabs.getItem(index).getBounds();
    Event middle = new Event();
    middle.button = 2;
    middle.x = bounds.x + bounds.width / 2;
    middle.y = bounds.y + bounds.height / 2;
    tabs.notifyListeners(SWT.MouseUp, middle);
  }

  @Test
  void theToolBarFollowsTheShownDocument() {
    ToolBar bar = window.toolBar();
    assertEquals(3, bar.getItemCount());
    ToolItem follow = bar.getItem(2);
    assertNotNull(follow.getImage());
    assertTrue(follow.getToolTipText().startsWith("Follow"), follow.getToolTipText());
    assertTrue(follow.getEnabled());
    follow.setSelection(true);
    follow.notifyListeners(SWT.Selection, new Event());
    assertTrue(controller.activeDocument().following());
    assertTrue(follow.getSelection());
    controller.execute(CommandId.CLOSE_ALL);
    assertFalse(follow.getEnabled());
    assertFalse(bar.getItem(1).getEnabled());
  }

  @Test
  void openedFilesListsEveryTabAndSwitchToFileFilters() {
    window.syncMenu();
    MenuItem[] opened = window.openedFilesMenu().getItems();
    assertEquals(2, opened.length);
    assertTrue(opened[1].getSelection());
    assertTrue(opened[0].getText().endsWith("first.log"), opened[0].getText());
    SwitchFileDialog dialog = new SwitchFileDialog(window.shell(), controller);
    dialog.open();
    dialog.filter().setText("FIRST");
    assertEquals(1, dialog.table().getItemCount());
    assertEquals(0, dialog.table().getSelectionIndex());
    assertTrue((dialog.table().getStyle() & SWT.FULL_SELECTION) != 0);
    dialog.ok().notifyListeners(SWT.Selection, new Event());
    assertTrue(dialog.shell().isDisposed());
    assertEquals("first.log", controller.activeDocument().state().title());
  }

  @Test
  void anAmpersandInAFileNameShowsAsWrittenInTheTabAndOpenedFiles() throws Exception {
    Path named = Files.writeString(temp.resolve("R&D.log"), "r\n");
    controller.open(List.of(new FileRequest(named, 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.tabStrip().tabs().getItemCount() == 3;
              }
            }));
    assertEquals("R&&D.log", window.tabStrip().tabs().getItem(2).getText());
    window.syncMenu();
    MenuItem[] opened = window.openedFilesMenu().getItems();
    assertEquals(3, opened.length);
    assertTrue(opened[2].getText().endsWith("R&&D.log"), opened[2].getText());
  }

  @Test
  void droppedFilesOpenInTabs() throws Exception {
    Path third = Files.writeString(temp.resolve("third.log"), "z\n");
    window.dropped(new String[] {third.toString()});
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.tabStrip().tabs().getItemCount() == 3;
              }
            }));
  }

  @Test
  void aShellWithoutTheClassicDropTakesFileDropsAndNothingElse() {
    assumeFalse(Win32Windows.takesClassicDrop(window.shell()), "the classic drop");
    DropTarget target =
        assertInstanceOf(DropTarget.class, window.shell().getData(DND.DROP_TARGET_KEY));
    assertArrayEquals(new Transfer[] {FileTransfer.getInstance()}, target.getTransfer());
  }

  /**
   * The GitHub runners run elevated, so the window takes the classic drop there and has no OLE
   * target: ole32 would deliver an Explorer drop to that target, which UIPI blocks.
   */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void anElevatedWindowHasTheClassicDropAndNoDropTarget() {
    assumeTrue("true".equals(System.getenv("GITHUB_ACTIONS")), "a GitHub runner");
    assertTrue(Win32Windows.takesClassicDrop(window.shell()));
    assertNull(window.shell().getData(DND.DROP_TARGET_KEY));
  }

  /** The GitHub runners run elevated, so the window takes the classic drop there. */
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void anElevatedWindowOpensAFileDroppedThroughWmDropfiles() throws Exception {
    assumeTrue(Win32Windows.takesClassicDrop(window.shell()), "elevated");
    Path third = Files.writeString(temp.resolve("third.log"), "z\n");
    Win32Windows.postDrop(window.shell(), third);
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.tabStrip().tabs().getItemCount() == 3;
              }
            }));
    assertEquals("third.log", window.tabStrip().tabs().getItem(2).getText());
  }

  /** A drag gets Copy unless every dragged path is a folder, which gets no drop. */
  @Test
  void aDragOfFoldersOnlyGetsNoDrop() throws Exception {
    final Path folder = Files.createDirectory(temp.resolve("folder"));
    Path log = Files.writeString(temp.resolve("third.log"), "z\n");
    assertEquals(DND.DROP_COPY, window.dropDetail());
    window.checkDragged(new String[] {folder.toString()});
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.dropDetail() == DND.DROP_NONE;
              }
            }));
    window.checkDragged(new String[] {folder.toString(), log.toString()});
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.dropDetail() == DND.DROP_COPY;
              }
            }));
  }

  /** Pressing a tab selects it, so a dragged tab ends selected and its document shown. */
  @Test
  void aDraggedTabStaysSelectedAndShown() throws Exception {
    Path third = Files.writeString(temp.resolve("third.log"), "z\n");
    controller.open(List.of(new FileRequest(third, 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                DocumentController shown = controller.activeDocument();
                return window.tabStrip().tabs().getItemCount() == 3
                    && shown != null
                    && shown.state().title().equals("third.log")
                    && window.canvas() != null;
              }
            }));
    CTabFolder tabs = window.tabStrip().tabs();
    DocumentController dragged = documentOf(tabs.getItem(2));
    drag(tabs, 2, 0);
    assertSame(dragged, documentOf(tabs.getItem(0)));
    assertShown(dragged, 0);
    DocumentController other = documentOf(tabs.getItem(1));
    drag(tabs, 1, 2);
    assertSame(other, documentOf(tabs.getItem(2)));
    assertShown(other, 2);
  }

  private void assertShown(DocumentController document, int index) {
    CTabFolder tabs = window.tabStrip().tabs();
    assertSame(tabs.getItem(index), tabs.getSelection());
    assertSame(document, controller.activeDocument());
    assertSame(document, window.canvas().document());
    assertEquals(document.state().path(), window.pathField().getText());
  }

  private static void drag(CTabFolder tabs, int from, int to) {
    Rectangle source = tabs.getItem(from).getBounds();
    Rectangle target = tabs.getItem(to).getBounds();
    mouse(tabs, SWT.MouseDown, source.x + source.width / 2, source.y + source.height / 2);
    mouse(tabs, SWT.MouseUp, target.x + target.width / 2, target.y + target.height / 2);
  }

  @Test
  void documentItemsAreEnabledWithoutAMenuShow() throws Exception {
    controller.execute(CommandId.CLOSE_ALL);
    Menu view = topMenu(CommandId.RELOAD);
    view.notifyListeners(SWT.Show, new Event());
    view.notifyListeners(SWT.Hide, new Event());
    MenuItem reload = item(view, CommandId.RELOAD);
    MenuItem numbers = item(view, CommandId.TOGGLE_LINE_NUMBERS);
    assertFalse(reload.getEnabled());
    assertFalse(numbers.getEnabled());
    controller.open(List.of(new FileRequest(temp.resolve("first.log"), 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return controller.activeDocument() != null;
              }
            }));
    assertTrue(reload.getEnabled());
    assertTrue(numbers.getEnabled());
  }

  /** The menu bar's menu that holds a command. */
  private Menu topMenu(CommandId command) {
    for (MenuItem header : window.shell().getMenuBar().getItems()) {
      if (item(header.getMenu(), command) != null) {
        return header.getMenu();
      }
    }
    throw new AssertionError("no menu holds " + command);
  }

  private static MenuItem item(Menu menu, CommandId command) {
    for (MenuItem item : menu.getItems()) {
      if (item.getData() == command) {
        return item;
      }
      if (item.getMenu() != null) {
        MenuItem found = item(item.getMenu(), command);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  private static void mouse(CTabFolder tabs, int type, int x, int y) {
    Event event = new Event();
    event.button = 1;
    event.x = x;
    event.y = y;
    tabs.notifyListeners(type, event);
  }
}
