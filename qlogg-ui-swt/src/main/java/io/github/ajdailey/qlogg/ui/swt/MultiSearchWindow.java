package io.github.ajdailey.qlogg.ui.swt;

import io.github.ajdailey.qlogg.app.controller.ApplicationController;
import io.github.ajdailey.qlogg.app.controller.DocumentController;
import io.github.ajdailey.qlogg.app.controller.MultiSearchController;
import io.github.ajdailey.qlogg.app.controller.MultiSearchText;
import io.github.ajdailey.qlogg.app.i18n.Mnemonics;
import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.text.BidiControls;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;

/**
 * Search > Search All Open Files: a modeless window with one row per file group of the {@link
 * MultiSearchController}, its match count and state, under a summary line. Choosing a row shows
 * that file's tab with its search's results in the filtered view, where a row goes to its line.
 * Stop cancels every search of the group.
 */
final class MultiSearchWindow {
  private final Shell shell;
  private final Label summary;
  private final Table groups;
  private final MultiSearchController search;
  private final MultiSearchController.Listener listener =
      new MultiSearchController.Listener() {
        @Override
        public void resultsChanged() {
          sync();
        }
      };

  MultiSearchWindow(Shell parent, final ApplicationController application) {
    this.search = application.multiSearch();
    shell = Dialogs.shell(parent, UiText.MULTI_TITLE.text(), false);
    summary = Dialogs.label(shell, "");
    groups = new Table(shell, SWT.BORDER | SWT.SINGLE | SWT.FULL_SELECTION | SWT.V_SCROLL);
    GridData data = new GridData(SWT.FILL, SWT.FILL, true, true);
    data.widthHint = 420;
    data.heightHint = 200;
    groups.setLayoutData(data);
    groups.addListener(
        SWT.Selection,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            if (event.item instanceof TableItem item
                && item.getData() instanceof DocumentController document
                && !document.isClosed()) {
              application.activate(document);
              document.search().show(-1);
            }
          }
        });
    Composite buttons = Dialogs.buttonRow(shell, 1);
    Dialogs.button(
        buttons,
        UiText.TOOLBAR_STOP.text(),
        new Runnable() {
          @Override
          public void run() {
            search.cancel();
          }
        });
    shell.setDefaultButton(
        Dialogs.button(buttons, UiText.BUTTON_CLOSE.text(), Dialogs.closer(shell)));
    search.addListener(listener);
    shell.addListener(
        SWT.Dispose,
        new Listener() {
          @Override
          public void handleEvent(Event event) {
            search.removeListener(listener);
          }
        });
    sync();
  }

  /** Rewrites the summary and one row per group; the selected row stays on its file. */
  void sync() {
    if (shell.isDisposed()) {
      return;
    }
    int selectedAt = groups.getSelectionIndex();
    Object selected = selectedAt < 0 ? null : groups.getItem(selectedAt).getData();
    List<MultiSearchController.FileResults> results = search.results();
    summary.setText(
        Mnemonics.literal(
            UiText.MULTI_SUMMARY.format(search.text(), search.totalMatches(), results.size())));
    while (groups.getItemCount() > results.size()) {
      groups.getItem(groups.getItemCount() - 1).dispose();
    }
    while (groups.getItemCount() < results.size()) {
      new TableItem(groups, SWT.NONE);
    }
    for (int i = 0; i < results.size(); i++) {
      MultiSearchController.FileResults group = results.get(i);
      TableItem item = groups.getItem(i);
      item.setData(group.document());
      item.setText(
          MultiSearchText.text(
              BidiControls.visible(group.document().state().title()), group.state()));
    }
    groups.deselectAll();
    for (int i = 0; selected != null && i < results.size(); i++) {
      if (results.get(i).document() == selected) {
        groups.select(i);
      }
    }
  }

  Table groups() {
    return groups;
  }

  Label summary() {
    return summary;
  }

  boolean isDisposed() {
    return shell.isDisposed();
  }

  void open() {
    sync();
    if (shell.isVisible()) {
      shell.setActive();
      return;
    }
    Dialogs.open(shell, SWT.DEFAULT, SWT.DEFAULT);
  }

  Shell shell() {
    return shell;
  }
}
