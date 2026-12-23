package io.github.ajdailey.qlogg.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

/**
 * A launcher built with the default open-document events loads no toolkit until a handoff waits for
 * the events. The launch runs in its own class loader, which records each class it defines: a class
 * never defined was never initialized, and the JDK has no public way to ask whether a class is
 * initialized without initializing it. {@code PlatformTraits} initializes {@code LoadedToolkit},
 * which loads SWT's GTK library through {@code Display} before {@code PlatformSetup} runs.
 */
class HandoffDocumentsTest {
  private static final String PLATFORM_PACKAGE = "io.github.ajdailey.qlogg.ui.swt.platform.";

  /** Defines every class-path class itself and records its name. */
  private static final class RecordingLoader extends URLClassLoader {
    private final Set<String> defined = ConcurrentHashMap.newKeySet();

    RecordingLoader(URL[] urls) {
      super(urls, ClassLoader.getPlatformClassLoader());
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
      Class<?> type = super.findClass(name);
      defined.add(name);
      return type;
    }
  }

  private static URL[] classPath() throws Exception {
    List<URL> urls = new ArrayList<URL>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      if (!entry.isEmpty()) {
        urls.add(Path.of(entry).toUri().toURL());
      }
    }
    return urls.toArray(new URL[0]);
  }

  private static int run(Class<?> launcher, String... args) throws Exception {
    PrintStream sink = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
    Constructor<?> create = launcher.getConstructor(PrintStream.class, PrintStream.class);
    Method run = launcher.getMethod("run", String[].class);
    return (Integer) run.invoke(create.newInstance(sink, sink), (Object) args);
  }

  @Test
  void helpVersionAndAUsageErrorLoadNoToolkit() throws Exception {
    try (RecordingLoader loader = new RecordingLoader(classPath())) {
      Class<?> launcher = Class.forName(Launcher.class.getName(), true, loader);
      assertEquals(0, run(launcher, "--help"));
      assertEquals(0, run(launcher, "--version"));
      assertEquals(Launcher.EXIT_USAGE, run(launcher, "--no-such-option"));
      assertTrue(loader.defined.contains(Launcher.class.getName()), loader.defined.toString());
      assertFalse(
          loader.defined.contains(PLATFORM_PACKAGE + "PlatformTraits"), loader.defined.toString());
      assertFalse(
          loader.defined.contains(PLATFORM_PACKAGE + "LoadedToolkit"), loader.defined.toString());
      assertFalse(
          loader.defined.contains("org.eclipse.swt.widgets.Display"), loader.defined.toString());
    }
  }
}
