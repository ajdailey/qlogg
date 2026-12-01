package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

/**
 * A one-line error or message with an OK button; modal, opened without a nested event loop. The
 * message is shown as given: an {@code &} is not a mnemonic marker.
 */
final class ErrorDialog {
  private final Shell shell;

  ErrorDialog(Shell parent, String title, String message) {
    shell = Dialogs.shell(parent, title, true);
    Label label = Dialogs.label(shell, Mnemonics.literal(message));
    GridData data = (GridData) label.getLayoutData();
    data.widthHint = 420;
    Button ok =
        Dialogs.button(Dialogs.buttonRow(shell, 1), UiText.BUTTON_OK.text(), Dialogs.closer(shell));
    shell.setDefaultButton(ok);
  }

  void open() {
    Dialogs.open(shell, SWT.DEFAULT, SWT.DEFAULT);
  }

  Shell shell() {
    return shell;
  }
}
