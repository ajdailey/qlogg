package io.github.ajdailey.qlogg.ui.swt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.github.ajdailey.qlogg.app.about.UserGuide;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The built user guide in the guide window, with remote resources added after its {@code <body>}:
 * the guide without its content security policy reaches a server on an ephemeral loopback port, and
 * the guide as built makes no request to it before a later page without the policy does. Skips
 * without a browser widget and under GTK 4.
 */
@Tag("swt")
class GuidePolicyTest {
  /** Covers a page load, the first WebView2 start on a CI runner included. */
  private static final Duration BOUND = Duration.ofSeconds(90);

  @TempDir Path temp;

  private final List<Path> fallbacks = new CopyOnWriteArrayList<Path>();
  private Display display;
  private Shell shell;

  @BeforeEach
  void open() {
    display = new Display();
    shell = new Shell(display);
    shell.setSize(400, 300);
  }

  @AfterEach
  void close() {
    MainWindow.awaitClosedBrowsers(display);
    display.dispose();
  }

  @Test
  void theGuideWithRemoteResourcesMakesNoRequest() throws Exception {
    // WebKitGTK 6.0 aborts the JVM, so GTK 4 creates no browser.
    assumeFalse(Gtk4.active(), "GTK 4");
    final List<String> hits = new CopyOnWriteArrayList<String>();
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        new HttpHandler() {
          @Override
          public void handle(HttpExchange exchange) throws IOException {
            hits.add(exchange.getRequestURI().toString());
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
          }
        });
    server.start();
    try {
      String origin = "http://127.0.0.1:" + server.getAddress().getPort();
      String guide =
          Files.readString(UserGuide.writeCopy(temp.resolve("settings")), StandardCharsets.UTF_8);
      String policy =
          "<meta http-equiv=\"Content-Security-Policy\" content=\"" + UserGuide.POLICY + "\">\n";
      assertTrue(guide.contains(policy), "the built guide carries the policy");
      shell.open();
      show(withRemote(guide.replace(policy, ""), origin + "/control"), "control.html");
      assertTrue(
          EventLoop.runUntil(
              display,
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  return !hits.isEmpty();
                }
              },
              BOUND),
          "the control guide reached the server");
      int control = hits.size();
      show(withRemote(guide, origin + "/guide"), "guide.html");
      // A later page without the policy is the marker: its request arrives after any of the
      // guide's.
      show(withRemote(guide.replace(policy, ""), origin + "/marker"), "marker.html");
      assertTrue(
          EventLoop.runUntil(
              display,
              new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                  for (String hit : hits) {
                    if (hit.startsWith("/marker/")) {
                      return true;
                    }
                  }
                  return false;
                }
              },
              BOUND),
          "the marker page reached the server");
      List<String> fromGuide = new ArrayList<String>();
      for (String hit : hits) {
        if (hit.startsWith("/guide/")) {
          fromGuide.add(hit);
        }
      }
      System.out.println(
          "Guide requests on "
              + SWT.getPlatform()
              + ": without the policy "
              + control
              + ", as built "
              + fromGuide.size()
              + " "
              + hits);
      assertEquals(List.of(), fromGuide);
      assertEquals(List.of(), fallbacks);
    } finally {
      server.stop(0);
    }
  }

  /** Writes a page, shows it in a guide window and waits until it has loaded. */
  private void show(String page, String name) throws IOException {
    Path file = Files.writeString(temp.resolve(name), page, StandardCharsets.UTF_8);
    final GuideWindow window =
        GuideWindow.create(
            shell,
            file,
            new Consumer<Path>() {
              @Override
              public void accept(Path failed) {
                fallbacks.add(failed);
              }
            },
            GuideWindow.BROWSER,
            (int) BOUND.toMillis());
    assumeTrue(window != null, "no browser widget");
    window.open();
    assertTrue(
        EventLoop.runUntil(
            display,
            new BooleanSupplier() {
              @Override
              public boolean getAsBoolean() {
                return window.loaded();
              }
            },
            BOUND),
        "location " + window.location());
  }

  /**
   * Returns the page with an image, a stylesheet, a background, a font and a video under a base.
   */
  private static String withRemote(String page, String remote) {
    String resources =
        "<img src=\""
            + remote
            + "/img.png\"><link rel=\"stylesheet\" href=\""
            + remote
            + "/s.css\"><div style=\"background: url('"
            + remote
            + "/bg.png'); width: 9px; height: 9px\"></div><video src=\""
            + remote
            + "/v.mp4\"></video><style>@font-face { font-family: m; src: url('"
            + remote
            + "/f.woff'); } p { font-family: m; }</style><p>text</p>\n";
    int body = page.indexOf("<body>\n");
    assertTrue(body > 0, "the guide's body");
    int at = body + "<body>\n".length();
    return page.substring(0, at) + resources + page.substring(at);
  }
}
