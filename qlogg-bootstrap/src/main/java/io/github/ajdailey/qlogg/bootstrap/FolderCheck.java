package io.github.ajdailey.qlogg.bootstrap;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;

/** Decides whether SWT's natives may go under a {@code --settings} or portable folder. */
interface FolderCheck {
  /**
   * Checks a folder.
   *
   * @param folder the existing folder
   * @return false when another account can change it
   * @throws ReflectiveOperationException when the check is missing from the jar
   */
  boolean accepts(Path folder) throws ReflectiveOperationException;

  /**
   * The settings folder check of {@code qlogg-core}, {@code SafePaths.settingsDirectory}, called by
   * reflection because this module depends on the JDK only.
   */
  final class Core implements FolderCheck {
    private static final String CLASS = "io.github.ajdailey.qlogg.core.io.SafePaths";

    private final ClassLoader loader;

    /**
     * Creates the check.
     *
     * @param loader loads {@code qlogg-core}
     */
    Core(ClassLoader loader) {
      this.loader = loader;
    }

    @Override
    public boolean accepts(Path folder) throws ReflectiveOperationException {
      Method check = Class.forName(CLASS, true, loader).getMethod("settingsDirectory", Path.class);
      try {
        check.invoke(null, folder);
        return true;
      } catch (InvocationTargetException e) {
        if (e.getCause() instanceof IOException) {
          return false;
        }
        throw e;
      }
    }
  }
}
