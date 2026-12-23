package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.about.UserGuide;
import io.github.ajdailey.qlogg.app.cli.SessionMode;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.app.command.CommandId;
import io.github.ajdailey.qlogg.app.config.ConfigStore;
import io.github.ajdailey.qlogg.app.config.SettingsLocation;
import io.github.ajdailey.qlogg.app.config.SettingsMode;
import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.concurrent.Workers;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import io.github.ajdailey.qlogg.ui.swt.MainWindow;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.ProgressAdapter;
import org.eclipse.swt.browser.ProgressEvent;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;

/**
 * A child process for {@code PortableGuideTest}: a run over the settings directory given, in
 * portable ({@code portable}) or {@code --settings} mode ({@code settings}), which opens Help >
 * User Guide unless the third argument is {@code false}, then quits. Prints {@link #GUIDE} and
 * whether the guide opened, then {@link #EXIT} and the status. The guide counts as open only when
 * the browser in a {@link UiText#GUIDE_TITLE} shell completed a load of a {@code file:} page: a
 * guide window that falls back before its page loads does not count.
 */
public final class PortableGuideMain {
  static final String GUIDE = "guide ";
  static final String EXIT = "exit ";

  private static final long BOUND_NANOS = TimeUnit.SECONDS.toNanos(30);

  /** How long the run stays open after the guide's copy appears, for any writer to start. */
  private static final long SETTLE_NANOS = TimeUnit.SECONDS.toNanos(3);

  private PortableGuideMain() {}

  /**
   * Runs once.
   *
   * @param args the settings directory, {@code portable} or {@code settings}, and whether to open
   *     the guide
   */
  public static void main(String[] args) {
    Path dir = Path.of(args[0]);
    SettingsMode mode = "portable".equals(args[1]) ? SettingsMode.PORTABLE : SettingsMode.EXPLICIT;
    final boolean open = args.length < 3 || Boolean.parseBoolean(args[2]);
    SettingsLocation location = new SettingsLocation(mode, dir);
    boolean browserData = PlatformSetup.apply(OsTraits.of("Linux"), location);
    ConfigStore config = new ConfigStore(location);
    StartupRequest request =
        new StartupRequest(
            List.of(), false, SessionMode.DEFAULT, 800, 500, null, null, null, false);
    final Path copy = dir.resolve(UserGuide.FOLDER).resolve(UserGuide.FILE);
    final boolean[] shown = new boolean[1];
    Gui.Observer observer =
        new Gui.Observer() {
          @Override
          public void opened(
              MainWindow window, final ApplicationController controller, Workers workers) {
            final Display display = window.shell().getDisplay();
            final long deadline = System.nanoTime() + BOUND_NANOS;
            final long[] settled = {0};
            // A Show filter runs inside the guide window's open, before its page can load.
            display.addFilter(
                SWT.Show,
                new Listener() {
                  @Override
                  public void handleEvent(Event event) {
                    if (event.widget instanceof Shell shell
                        && UiText.GUIDE_TITLE.text().equals(shell.getText())) {
                      watchLoads(shell, shown);
                    }
                  }
                });
            if (open) {
              controller.execute(CommandId.USER_GUIDE);
            }
            display.timerExec(
                50,
                new Runnable() {
                  @Override
                  public void run() {
                    long now = System.nanoTime();
                    if (settled[0] == 0 && (!open || Files.isRegularFile(copy))) {
                      settled[0] = now + SETTLE_NANOS;
                    }
                    if ((settled[0] != 0 && now > settled[0]) || now > deadline) {
                      controller.shutdown();
                    } else {
                      display.timerExec(50, this);
                    }
                  }
                });
          }
        };
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    int status =
        new Gui(request, config, config.load(), err, observer, new RecordingPrograms())
            .withBrowserData(browserData)
            .run();
    System.out.println(GUIDE + shown[0]);
    System.out.println(EXIT + status);
  }

  /** Sets {@code shown[0]} once a browser in the composite completes a {@code file:} load. */
  private static void watchLoads(Composite parent, final boolean[] shown) {
    for (Control child : parent.getChildren()) {
      if (child instanceof Browser browser) {
        browser.addProgressListener(
            new ProgressAdapter() {
              @Override
              public void completed(ProgressEvent event) {
                shown[0] |= browser.getUrl().startsWith("file:");
              }
            });
      } else if (child instanceof Composite composite) {
        watchLoads(composite, shown);
      }
    }
  }
}
