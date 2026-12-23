package io.github.ajdailey.qlogg.launcher;

import io.github.ajdailey.qlogg.app.cli.FileRequest;
import io.github.ajdailey.qlogg.app.cli.StartupRequest;
import io.github.ajdailey.qlogg.core.text.LogText;
import io.github.ajdailey.qlogg.ui.swt.OpenDocuments;
import io.github.ajdailey.qlogg.ui.swt.platform.LaunchDocuments;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.SWTException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The files the system hands a launch that names none as open-document events. On macOS a Finder
 * Open With can start a second copy with no file arguments while another instance is the primary;
 * {@link #beforeHandoff} collects the events through {@link OpenDocuments}, so the handoff carries
 * the files.
 */
final class HandoffDocuments {
  private static final Logger LOG = LoggerFactory.getLogger(HandoffDocuments.class);

  private HandoffDocuments() {}

  /**
   * The running platform's open-document events, resolved at the first wait, so a launch that does
   * not wait loads no toolkit.
   */
  static final LaunchDocuments PLATFORM =
      new LaunchDocuments() {
        @Override
        public List<String> await(Wait wait) {
          return LaunchDocuments.PLATFORM.await(wait);
        }
      };

  /**
   * Returns the request to hand to the running primary: a launch that names no file waits for
   * open-document events and carries their files. A Display that fails to start gives none.
   *
   * @param request the command line
   * @param events the open-document events, {@link #PLATFORM} outside tests
   * @return the request with the events' files, or the command line itself
   */
  static StartupRequest beforeHandoff(StartupRequest request, LaunchDocuments events) {
    if (!request.files().isEmpty()) {
      return request;
    }
    List<String> texts;
    try {
      texts = OpenDocuments.await(events);
    } catch (SWTError | SWTException | LinkageError e) {
      LOG.warn("Open-document events not read: {}", LogText.oneLine(String.valueOf(e)));
      return request;
    }
    List<FileRequest> files = new ArrayList<FileRequest>();
    for (String text : texts) {
      try {
        files.add(new FileRequest(Path.of(text), 0));
      } catch (InvalidPathException e) {
        LOG.warn("Cannot open {}: {}", LogText.oneLine(text), LogText.oneLine(e.getMessage()));
      }
    }
    return withFiles(request, files);
  }

  /** Returns the request with the given files, or the request itself when there are none. */
  private static StartupRequest withFiles(StartupRequest request, List<FileRequest> files) {
    if (files.isEmpty()) {
      return request;
    }
    return new StartupRequest(
        files,
        request.follow(),
        request.session(),
        request.width(),
        request.height(),
        request.x(),
        request.y(),
        request.settingsDirectory(),
        request.multi());
  }
}
