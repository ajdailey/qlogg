package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.view.MainView;
import java.nio.file.Path;
import org.eclipse.swt.program.Program;

/** Launches through SWT's {@link Program}. */
final class SwtSystemPrograms implements SystemPrograms {
  @Override
  public boolean launch(String target) {
    return Program.launch(target);
  }

  @Override
  public MainView.TextLaunch launchAsText(Path file) {
    Program program = NativePrograms.text();
    if (program == null) {
      return MainView.TextLaunch.NO_PROGRAM;
    }
    return program.execute(file.toString())
        ? MainView.TextLaunch.OPENED
        : MainView.TextLaunch.FAILED;
  }
}
