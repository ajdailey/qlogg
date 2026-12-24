package io.github.ajdailey.qlogg.ui.swt;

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
import io.github.ajdailey.qlogg.app.theme.ColorSchemes;
import io.github.ajdailey.qlogg.app.theme.Palette;
import io.github.ajdailey.qlogg.app.theme.ThemeListener;
import io.github.ajdailey.qlogg.app.theme.ThemeMode;
import io.github.ajdailey.qlogg.app.theme.ThemeService;
import io.github.ajdailey.qlogg.app.view.WindowGeometry;
import io.github.ajdailey.qlogg.core.concurrent.MemoryBudget;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.index.IndexSettings;
import io.github.ajdailey.qlogg.core.index.Indexer;
import io.github.ajdailey.qlogg.core.io.BlockCache;
import io.github.ajdailey.qlogg.core.model.DocumentServices;
import io.github.ajdailey.qlogg.core.model.Rgb;
import io.github.ajdailey.qlogg.core.search.SearchEngine;
import io.github.ajdailey.qlogg.core.search.SearchSettings;
import io.github.ajdailey.qlogg.core.search.StandardMatchers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tab strip's screen pixels across theme changes, under Xvfb, with focus outside and inside the
 * folder: each tab is readable and the strip follows the palette, which a fixed color scheme sets
 * apart from the theme; the log views' background matches the scheme. With {@code
 * -Dqlogg.qc.shots=<dir>} each step also writes the window as a PNG. Skipped on GTK 4. Where a
 * screen read does not show the windows, win32 reads through {@code Control.print} and other
 * platforms fail.
 */
@Tag("swt")
class TabColorsGuiTest {
  private static final Duration BOUND = Duration.ofSeconds(20);
  private static final Duration STRIP_BOUND = Duration.ofSeconds(5);
  private static final Duration STRIP_READ_INTERVAL = Duration.ofMillis(100);
  private static final double READABLE = 4.5;
  private static final double DARK_LUMINANCE = 0.2;
  private static final double LIGHT_LUMINANCE = 0.5;
  private static final boolean WIN32 = "win32".equals(SWT.getPlatform());
  private static final String NO_SCREEN = "A screen read does not show the main window";
  // The neutral grays of the dark win32 chrome.
  private static final RGB PANEL = new RGB(0x20, 0x20, 0x20);
  private static final RGB FIELD = new RGB(0x2b, 0x2b, 0x2b);
  private static final int TEXT_TOLERANCE = 16;

  @TempDir Path temp;

  private final List<Throwable> failures = new CopyOnWriteArrayList<Throwable>();
  private final List<String> faults = new ArrayList<String>();
  private Display display;
  private Workers workers;
  private MainWindow window;
  private ApplicationController controller;
  private boolean screenShowsWindows;

  private void open(ThemeMode mode) throws Exception {
    open(mode, ColorSchemes.FOLLOW_THEME);
  }

  private void open(ThemeMode mode, String colors) throws Exception {
    assumeFalse(Gtk4.active(), Gtk4.NO_SCREEN_READ);
    display = new Display();
    final SwtThemeService system = SwtThemeService.open(display, mode);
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
            Preferences.DEFAULTS
                .withTheme(mode)
                .withView(Preferences.DEFAULTS.view().withColors(colors)),
            new ThemeService() {
              @Override
              public boolean systemDark() {
                return system.systemDark();
              }

              @Override
              public void addListener(ThemeListener listener) {
                system.addListener(listener);
              }

              @Override
              public void preferDark(boolean dark) {
                system.preferDark(dark);
              }

              /** True, so win32 opens no modal restart notice in the test. */
            });
    window.attach(controller);
    window.place(new WindowGeometry.Request(0, 0, 1100, 700), null);
    window.open();
    Path first = Files.writeString(temp.resolve("first.log"), "a\nb\nc\n");
    Path second = Files.writeString(temp.resolve("second.log"), "x\ny\n");
    controller.open(List.of(new FileRequest(first, 0), new FileRequest(second, 0)));
    assertTrue(
        runUntil(
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.tabStrip().tabs().getItemCount() == 2
                    && window.tabStrip().tabs().getSelection() != null
                    && !controller.documents().get(0).state().indexing()
                    && !controller.documents().get(1).state().indexing();
              }
            }));
    screenShowsWindows = screenShowsWindows();
    assertTrue(screenShowsWindows || WIN32, NO_SCREEN);
  }

  /**
   * Reports whether a screen read shows the main window. The windows-11-arm runner's desktop lies
   * under a full-screen first-run page, so a read there returns that page.
   */
  private boolean screenShowsWindows() {
    window.shell().forceActive();
    settle();
    return ScreenProbe.shows(window.shell());
  }

  @AfterEach
  void close() {
    if (controller != null) {
      controller.shutdown();
      runUntil(
          new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
              return window.shell().isDisposed();
            }
          });
    }
    if (display != null) {
      display.setDarkThemePreferred(false);
      display.dispose();
    }
    assertTrue(failures.isEmpty(), failures.toString());
  }

  private boolean runUntil(BooleanSupplier condition) {
    return EventLoop.runUntil(display, condition, BOUND);
  }

  @Test
  void tabsFollowLightDarkLight() throws Exception {
    open(ThemeMode.LIGHT);
    check("light-start", false);
    controller.setTheme(ThemeMode.DARK);
    settle();
    check("light-then-dark", true);
    controller.setTheme(ThemeMode.LIGHT);
    settle();
    check("light-dark-light", false);
    assertTrue(faults.isEmpty(), faults.toString());
  }

  @Test
  void tabsFollowDarkLightDark() throws Exception {
    open(ThemeMode.DARK);
    check("dark-start", true);
    controller.setTheme(ThemeMode.LIGHT);
    settle();
    check("dark-then-light", false);
    controller.setTheme(ThemeMode.DARK);
    settle();
    check("dark-light-dark", true);
    assertTrue(faults.isEmpty(), faults.toString());
  }

  @Test
  void scratchpadTabsFollowTheTheme() throws Exception {
    open(ThemeMode.LIGHT);
    window.showScratchpad("mock", false);
    settle();
    CTabFolder tabs = window.scratchpad().tabs();
    controller.setTheme(ThemeMode.DARK);
    settle();
    tabs.getShell().forceActive();
    settle();
    tabs.getShell().forceFocus();
    inspectStrip(tabs, "scratchpad-dark-unfocused", true);
    tabs.forceFocus();
    inspectStrip(tabs, "scratchpad-dark-focused", true);
    assertTrue(faults.isEmpty(), faults.toString());
  }

  // View colors.

  @Test
  void aDarkSchemeInLightChromeAndALiveSwitchBothWays() throws Exception {
    open(ThemeMode.LIGHT, "nightwater");
    checkScheme("light-chrome-nightwater", "nightwater");
    setColors("paper");
    checkScheme("light-chrome-then-paper", "paper");
    setColors("graphite");
    checkScheme("light-chrome-then-graphite", "graphite");
    setColors("dark");
    checkScheme("light-chrome-then-dark", "dark");
    setColors(ColorSchemes.FOLLOW_THEME);
    check("light-chrome-then-theme", false);
    assertSame(Palette.LIGHT, window.canvas().palette());
    assertTrue(faults.isEmpty(), faults.toString());
  }

  @Test
  void aLightSchemeInDarkChromeAndALiveSwitchBothWays() throws Exception {
    open(ThemeMode.DARK, "sandstone");
    checkScheme("dark-chrome-sandstone", "sandstone");
    setColors("midnight");
    checkScheme("dark-chrome-then-midnight", "midnight");
    setColors("legal-pad");
    checkScheme("dark-chrome-then-legal-pad", "legal-pad");
    setColors("light");
    checkScheme("dark-chrome-then-light", "light");
    setColors("legal-pad");
    controller.setTheme(ThemeMode.LIGHT);
    settle();
    checkScheme("light-chrome-keeps-legal-pad", "legal-pad");
    assertTrue(faults.isEmpty(), faults.toString());
  }

  /**
   * win32 under Dark: the tool bar, the status bar and the path field keep the neutral grays under
   * two schemes, and the tab strip takes each scheme's colors.
   */
  @Test
  void darkWin32PanelsKeepTheirGraysAndTheTabsFollowTheScheme() throws Exception {
    assumeTrue(WIN32, "the win32 chrome");
    open(ThemeMode.DARK, "graphite");
    checkPanels("graphite");
    setColors("nightwater");
    checkPanels("nightwater");
    assertTrue(faults.isEmpty(), faults.toString());
  }

  private void checkPanels(final String id) throws Exception {
    final Palette palette = ColorSchemes.NONE.find(id).palette();
    window.shell().forceActive();
    settle();
    window.shell().forceFocus();
    final CTabFolder tabs = window.tabStrip().tabs();
    final CTabItem selected = tabs.getSelection();
    poll(
        new Check() {
          @Override
          public List<String> faults() {
            List<String> found = new ArrayList<String>();
            expectGround(found, id + " tool bar", window.toolBar(), PANEL);
            expectGround(found, id + " status bar", window.statusBar(), PANEL);
            expectGround(found, id + " path field", window.pathField(), FIELD);
            ImageData strip = read(tabs);
            Rectangle end = tabs.getItem(tabs.getItemCount() - 1).getBounds();
            expect(
                found,
                id + " strip",
                Pixels.mode(
                    strip, new Rectangle(end.x + end.width + 8, end.y + 3, 24, end.height - 6)),
                rgb(palette.gutter()));
            for (CTabItem item : tabs.getItems()) {
              if (item != selected) {
                Rectangle tab = inset(item.getBounds());
                expect(
                    found, id + " unselected tab", Pixels.mode(strip, tab), rgb(palette.gutter()));
                expectText(found, id + " unselected tab", strip, tab, rgb(palette.text()));
              }
            }
            return found;
          }
        });
    tabs.forceFocus();
    poll(
        new Check() {
          @Override
          public List<String> faults() {
            List<String> found = new ArrayList<String>();
            ImageData strip = read(tabs);
            Rectangle tab = inset(selected.getBounds());
            String step = id + " focused selected tab";
            expect(found, step, Pixels.mode(strip, tab), rgb(palette.background()));
            expectText(found, step, strip, tab, rgb(palette.text()));
            return found;
          }
        });
  }

  /** One screen read's faults. */
  private interface Check {
    List<String> faults();
  }

  /**
   * Repeats a check every {@link #STRIP_READ_INTERVAL} until it passes or {@link #STRIP_BOUND}
   * passes, then records the last read's faults: nothing signals that GTK finished restyling.
   */
  private void poll(final Check check) {
    final List<List<String>> last = new ArrayList<List<String>>();
    final long[] next = new long[1];
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            long now = System.nanoTime();
            if (!last.isEmpty() && now < next[0]) {
              return false;
            }
            next[0] = now + STRIP_READ_INTERVAL.toNanos();
            last.clear();
            last.add(check.faults());
            return last.get(0).isEmpty();
          }
        },
        STRIP_BOUND);
    faults.addAll(last.get(0));
  }

  private void expectGround(List<String> found, String step, Control control, RGB expected) {
    ImageData data = read(control);
    expect(
        found,
        step,
        Pixels.mode(data, inset(new Rectangle(0, 0, data.width, data.height))),
        expected);
  }

  private void expect(List<String> found, String step, RGB seen, RGB expected) {
    if (Math.abs(seen.red - expected.red) > 2
        || Math.abs(seen.green - expected.green) > 2
        || Math.abs(seen.blue - expected.blue) > 2) {
      found.add(step + ": " + seen + ", expected " + expected);
    }
  }

  /** Records a fault unless a pixel of the area is within {@link #TEXT_TOLERANCE} of a color. */
  private void expectText(
      List<String> found, String step, ImageData data, Rectangle area, RGB expected) {
    for (int y = area.y; y < Math.min(data.height, area.y + area.height); y++) {
      for (int x = area.x; x < Math.min(data.width, area.x + area.width); x++) {
        RGB seen = data.palette.getRGB(data.getPixel(x, y));
        if (Math.abs(seen.red - expected.red) <= TEXT_TOLERANCE
            && Math.abs(seen.green - expected.green) <= TEXT_TOLERANCE
            && Math.abs(seen.blue - expected.blue) <= TEXT_TOLERANCE) {
          return;
        }
      }
    }
    found.add(step + ": no text near " + expected);
  }

  private static Rectangle inset(Rectangle area) {
    return new Rectangle(area.x + 3, area.y + 3, area.width - 6, area.height - 6);
  }

  /** Reads a control's pixels from the screen, or through {@code Control.print} on win32. */
  private ImageData read(Control control) {
    control.redraw();
    control.update();
    if (!screenShowsWindows) {
      return print(control);
    }
    Point at = control.toDisplay(0, 0);
    Point size = control.getSize();
    return capture(new Rectangle(at.x, at.y, size.x, size.y));
  }

  private static RGB rgb(Rgb rgb) {
    return new RGB(rgb.red(), rgb.green(), rgb.blue());
  }

  private void setColors(String id) {
    controller.setViewOptions(controller.preferences().view().withColors(id));
    settle();
  }

  /** Checks both strips, the main view and the filtered view against a listed scheme. */
  private void checkScheme(String step, String id) throws Exception {
    Palette palette = ColorSchemes.NONE.find(id).palette();
    assertSame(palette, window.canvas().palette(), step);
    assertSame(palette, window.results().canvas().palette(), step);
    check(step, palette.dark());
    inspectView(step + "-main", window.canvas().control(), palette);
    inspectView(step + "-filtered", window.results().canvas().control(), palette);
  }

  /** Reads the view's lower right corner, below the text, which shows the scheme background. */
  private void inspectView(final String step, final Canvas view, final Palette palette)
      throws Exception {
    poll(
        new Check() {
          @Override
          public List<String> faults() {
            view.redraw();
            view.update();
            Rectangle size = view.getClientArea();
            int x = size.width - 24;
            int y = size.height - 8;
            ImageData data;
            if (screenShowsWindows) {
              Point at = view.toDisplay(x, y);
              data = capture(new Rectangle(at.x, at.y, 1, 1));
              x = 0;
              y = 0;
            } else {
              data = print(view);
            }
            List<String> found = new ArrayList<String>();
            RGB seen = data.palette.getRGB(data.getPixel(x, y));
            RGB expected =
                new RGB(
                    palette.background().red(),
                    palette.background().green(),
                    palette.background().blue());
            if (Math.abs(seen.red - expected.red) > 2
                || Math.abs(seen.green - expected.green) > 2
                || Math.abs(seen.blue - expected.blue) > 2) {
              found.add(step + ": background " + seen + ", expected " + expected);
            }
            return found;
          }
        });
  }

  /** About opened after a live switch either way is as large as its content wants. */
  @Test
  void aboutFitsItsTextAfterASwitchEachWay() throws Exception {
    open(ThemeMode.SYSTEM);
    boolean dark = controller.palette().equals(Palette.DARK);
    controller.setTheme(dark ? ThemeMode.LIGHT : ThemeMode.DARK);
    settle();
    assertAboutFits();
    controller.setTheme(dark ? ThemeMode.DARK : ThemeMode.LIGHT);
    settle();
    assertAboutFits();
  }

  /** Opens About, which collects its details on a worker, and waits for its window to fit. */
  private void assertAboutFits() {
    controller.execute(CommandId.ABOUT);
    final Shell[] about = new Shell[1];
    boolean fits =
        EventLoop.runUntil(
            display,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                for (Shell shell : display.getShells()) {
                  if (shell.getText().equals("About QLogg")) {
                    about[0] = shell;
                  }
                }
                return about[0] != null && fits(about[0]);
              }
            },
            SlotWindows.BOUND);
    assertTrue(about[0] != null, "no About window");
    Point size = about[0].getSize();
    Point wanted = about[0].computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
    about[0].dispose();
    assertTrue(fits, size + " < " + wanted);
  }

  private static boolean fits(Shell shell) {
    Point size = shell.getSize();
    Point wanted = shell.computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
    return size.x >= wanted.x && size.y >= wanted.y;
  }

  /**
   * Drains pending events and paints every visible shell ({@link EventLoop#awaitPaint}); the pixel
   * checks poll for GTK's restyle.
   */
  private void settle() {
    for (Shell shell : display.getShells()) {
      if (shell.isVisible()) {
        EventLoop.awaitPaint(display, shell, BOUND);
      }
    }
  }

  private void check(String step, boolean dark) throws Exception {
    window.shell().forceActive();
    settle();
    window.shell().forceFocus();
    inspectStrip(window.tabStrip().tabs(), step + "-tabs-unfocused", dark);
    inspectStrip(window.results().sets(), step + "-results-unfocused", dark);
    window.tabStrip().tabs().forceFocus();
    inspectStrip(window.tabStrip().tabs(), step + "-tabs-focused", dark);
    window.results().sets().forceFocus();
    inspectStrip(window.results().sets(), step + "-results-focused", dark);
  }

  /**
   * Reads the strip until every tab passes or {@link #STRIP_BOUND} passes, then records the last
   * read's faults.
   */
  private void inspectStrip(final CTabFolder tabs, final String step, final boolean dark)
      throws Exception {
    final StripRead[] last = new StripRead[1];
    final long[] next = new long[1];
    EventLoop.runUntil(
        display,
        new BooleanSupplier() {
          @Override
          public boolean getAsBoolean() {
            long now = System.nanoTime();
            if (last[0] != null && now < next[0]) {
              return false;
            }
            next[0] = now + STRIP_READ_INTERVAL.toNanos();
            last[0] = readStrip(tabs, step, dark);
            return last[0].faults().isEmpty();
          }
        },
        STRIP_BOUND);
    String shots = System.getProperty("qlogg.qc.shots");
    if (shots != null) {
      System.out.println("QC " + step + " read " + (screenShowsWindows ? "screen" : "print"));
      for (String seen : last[0].seen()) {
        System.out.println("QC " + seen);
      }
      save(last[0].data(), shots, step);
    }
    faults.addAll(last[0].faults());
  }

  /** One read of a strip's pixels with each tab's colors and faults. */
  private record StripRead(ImageData data, List<String> seen, List<String> faults) {}

  private StripRead readStrip(CTabFolder tabs, String step, boolean dark) {
    tabs.redraw();
    tabs.update();
    ImageData data;
    int dx = 0;
    int dy = 0;
    if (screenShowsWindows) {
      Rectangle shellArea = tabs.getShell().getBounds();
      data = capture(shellArea);
      Point origin = tabs.toDisplay(0, 0);
      dx = origin.x - shellArea.x;
      dy = origin.y - shellArea.y;
    } else {
      data = print(tabs);
    }
    StripRead read = new StripRead(data, new ArrayList<String>(), new ArrayList<String>());
    CTabItem selected = tabs.getSelection();
    for (CTabItem item : tabs.getItems()) {
      Rectangle bounds = item.getBounds();
      Rectangle area = new Rectangle(bounds.x + dx, bounds.y + dy, bounds.width, bounds.height);
      inspect(step + (item == selected ? " selected" : " unselected"), data, area, dark, read);
    }
    return read;
  }

  private void save(ImageData data, String shots, String name) throws Exception {
    ImageLoader loader = new ImageLoader();
    loader.data = new ImageData[] {data};
    Files.createDirectories(Path.of(shots));
    loader.save(Path.of(shots, name + ".png").toString(), SWT.IMAGE_PNG);
  }

  /** Reads a covered control's pixels on win32, where they equal the screen's (measured). */
  private ImageData print(Control control) {
    Rectangle size = control.getBounds();
    Image image = new Image(display, size.width, size.height);
    GC gc = new GC(image);
    try {
      assertTrue(control.print(gc), "print");
      return Pixels.read(image, control);
    } finally {
      gc.dispose();
      image.dispose();
    }
  }

  /** Reads pixels from the screen: on GTK {@code Control.print} draws what the screen does not. */
  private ImageData capture(Rectangle area) {
    Image image = new Image(display, area.width, area.height);
    GC gc = new GC(display);
    try {
      gc.copyArea(image, area.x, area.y);
      return Pixels.read(image, window.shell());
    } finally {
      gc.dispose();
      image.dispose();
    }
  }

  private static void inspect(
      String label, ImageData data, Rectangle area, boolean dark, StripRead read) {
    Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
    for (int y = area.y + 3; y < area.y + area.height - 3; y++) {
      for (int x = area.x + 3; x < area.x + area.width - 3; x++) {
        counts.merge(data.getPixel(x, y), 1, Integer::sum);
      }
    }
    RGB ground = null;
    int most = 0;
    for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
      if (entry.getValue() > most) {
        most = entry.getValue();
        ground = data.palette.getRGB(entry.getKey());
      }
    }
    double best = 0;
    RGB text = ground;
    for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
      RGB rgb = data.palette.getRGB(entry.getKey());
      double contrast = contrast(rgb, ground);
      if (entry.getValue() >= 3 && contrast > best) {
        best = contrast;
        text = rgb;
      }
    }
    double luminance = luminance(ground);
    String seen = String.format("%s: ground %s text %s contrast %.2f", label, ground, text, best);
    read.seen().add(seen);
    if (best < READABLE) {
      read.faults().add("unreadable " + seen);
    }
    if (dark ? luminance > DARK_LUMINANCE : luminance < LIGHT_LUMINANCE) {
      read.faults().add("wrong theme " + seen);
    }
  }

  private static double contrast(RGB a, RGB b) {
    double high = Math.max(luminance(a), luminance(b));
    double low = Math.min(luminance(a), luminance(b));
    return (high + 0.05) / (low + 0.05);
  }

  private static double luminance(RGB rgb) {
    return 0.2126 * linear(rgb.red) + 0.7152 * linear(rgb.green) + 0.0722 * linear(rgb.blue);
  }

  private static double linear(int channel) {
    double value = channel / 255.0;
    return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
  }
}
