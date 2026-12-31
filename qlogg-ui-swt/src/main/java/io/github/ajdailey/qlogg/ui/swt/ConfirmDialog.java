package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

/** A question with an action button and Cancel, the default. */
final class ConfirmDialog {
  private final Shell shell;
  private final Button accept;

  ConfirmDialog(
      Shell parent, String title, String message, String action, final Runnable accepted) {
    shell = Dialogs.shell(parent, title, true);
    Label label = Dialogs.label(shell, Mnemonics.literal(message));
    GridData data = (GridData) label.getLayoutData();
    data.widthHint = 420;
    Composite row = Dialogs.buttonRow(shell, 1);
    accept =
        Dialogs.button(
            row,
            action,
            new Runnable() {
              @Override
              public void run() {
                shell.close();
                accepted.run();
              }
            });
    Button cancel = Dialogs.button(row, UiText.BUTTON_CANCEL.text(), Dialogs.closer(shell));
    shell.setDefaultButton(cancel);
    cancel.setFocus();
  }

  void open() {
    Dialogs.open(shell, SWT.DEFAULT, SWT.DEFAULT);
  }

  Shell shell() {
    return shell;
  }

  Button accept() {
    return accept;
  }
}
