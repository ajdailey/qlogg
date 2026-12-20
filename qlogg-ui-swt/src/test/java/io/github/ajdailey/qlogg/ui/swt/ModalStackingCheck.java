package io.github.ajdailey.qlogg.ui.swt;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Fails a test in which a shell shows while a modal shell it is not owned by is visible: on GTK
 * that shell or the modal can end up out of reach with input blocked. Covers the test method on the
 * Display current on the test thread once its {@code @BeforeEach} methods ran; a test that creates
 * its Display in the method itself is not covered. Checks only tests tagged {@code swt}: the first
 * use of {@code Display} loads the SWT natives, and SWT exits the JVM when the class path holds
 * another platform's fragment, as in a {@code -Dqlogg.target} build. Registered for every test in
 * this module through {@code META-INF/services/org.junit.jupiter.api.extension.Extension}.
 */
public final class ModalStackingCheck
    implements BeforeTestExecutionCallback, AfterTestExecutionCallback {
  private static final ExtensionContext.Namespace NAMESPACE =
      ExtensionContext.Namespace.create(ModalStackingCheck.class);

  /** Marks a test that opens several dialogs at once to inspect them; the check skips it. */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.METHOD)
  public @interface Stacks {}

  /** The filter on one test's Display and what it found. */
  private static final class Watch implements Listener {
    final Display display;
    final List<String> found = new ArrayList<String>();

    Watch(Display display) {
      this.display = display;
    }

    @Override
    public void handleEvent(Event event) {
      if (event.widget instanceof Shell shell) {
        String violation = violation(shell);
        if (violation != null) {
          found.add(violation);
        }
      }
    }
  }

  @Override
  public void beforeTestExecution(ExtensionContext context) {
    Optional<Method> method = context.getTestMethod();
    if (!context.getTags().contains("swt")
        || method.isPresent() && method.get().isAnnotationPresent(Stacks.class)) {
      return;
    }
    Display display = Display.getCurrent();
    if (display != null && !display.isDisposed()) {
      Watch watch = new Watch(display);
      display.addFilter(SWT.Show, watch);
      context.getStore(NAMESPACE).put(Watch.class, watch);
    }
  }

  @Override
  public void afterTestExecution(ExtensionContext context) {
    Watch watch = context.getStore(NAMESPACE).remove(Watch.class, Watch.class);
    if (watch == null) {
      return;
    }
    if (!watch.display.isDisposed()) {
      watch.display.removeFilter(SWT.Show, watch);
    }
    if (!watch.found.isEmpty() && context.getExecutionException().isEmpty()) {
      throw new AssertionError("A shell showed over a modal it is not owned by: " + watch.found);
    }
  }

  /**
   * Describes a visible modal shell a shell about to show is not owned by.
   *
   * @param shown the shell
   * @return the two titles, or null when every visible modal shell owns {@code shown}
   */
  static String violation(Shell shown) {
    for (Shell shell : shown.getDisplay().getShells()) {
      if (shell != shown && ModalShells.modal(shell) && !ModalShells.inside(shown, shell)) {
        return "'" + shown.getText() + "' over '" + shell.getText() + "'";
      }
    }
    return null;
  }
}
