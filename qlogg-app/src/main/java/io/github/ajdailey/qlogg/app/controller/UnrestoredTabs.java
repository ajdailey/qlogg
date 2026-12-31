package io.github.ajdailey.qlogg.app.controller;

import io.github.ajdailey.qlogg.app.config.Session;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The entries of the restored session whose file has not opened yet, because the restore still runs
 * or the file does not answer. A save writes each one as it was, in its place among the open tabs,
 * so a quit or an error exit meanwhile loses no tab and no mark. Confined to the UI thread except
 * {@link #ranges}, {@link #comments} and {@link #entry}.
 */
final class UnrestoredTabs {
  private final SessionFilterTabs sessions;
  // By identity: two entries of one file can be equal.
  private final Set<Session.Tab> restored =
      Collections.newSetFromMap(new IdentityHashMap<Session.Tab, Boolean>());

  private final Set<Session.Tab> kept =
      Collections.newSetFromMap(new IdentityHashMap<Session.Tab, Boolean>());

  UnrestoredTabs(SessionFilterTabs sessions) {
    this.sessions = sessions;
  }

  /**
   * Records a file entry as opened, failed or skipped, so saves write it only while its tab is
   * open.
   *
   * @param tab the entry
   */
  void restored(Session.Tab tab) {
    restored.add(tab);
    kept.remove(tab);
  }

  /**
   * Returns the entry kept for a file the user opens, whose parts its tab then takes.
   *
   * @param path the file
   * @param rotated true when it opens as its rotated set
   * @param window the window that opens it, whose own entry comes first
   * @param windows the open windows
   * @return the entry, or null; an entry of the other kind stays kept
   */
  Session.Tab keptEntry(
      Path path,
      boolean rotated,
      ApplicationController window,
      List<ApplicationController> windows) {
    Path absolute = path.toAbsolutePath().normalize();
    List<Session.Tab> candidates = unreachable(List.of(window));
    candidates.addAll(unreachable(windows));
    for (Session.Tab tab : candidates) {
      if (tab.rotated() == rotated && sessions.samePath(tab.path(), absolute)) {
        return tab;
      }
    }
    return null;
  }

  /** Reports whether an entry's file could not be opened, so no tab stands for it. */
  boolean isKept(Session.Tab tab) {
    return kept.contains(tab);
  }

  /** Returns the kept entries of the open windows, in session order. */
  List<Session.Tab> unreachable(List<ApplicationController> windows) {
    List<Session.Tab> found = new ArrayList<Session.Tab>();
    for (SessionFilterTabs.Restoring started : sessions.started()) {
      for (Session.Tab tab : started.session().tabs()) {
        if (windows.contains(started.window()) && kept.contains(tab)) {
          found.add(tab);
        }
      }
    }
    return found;
  }

  /** Drops kept entries, with their marks and filter tabs, from later saves. */
  void forget(List<Session.Tab> entries) {
    for (Session.Tab tab : entries) {
      restored(tab);
      sessions.forget(tab);
    }
  }

  /**
   * Keeps an entry in every save of this run although no window waits for it: its file did not open
   * and may still be there, or its marks reached no tab.
   *
   * @param tab the entry
   */
  void keep(Session.Tab tab) {
    if (!restored.contains(tab)) {
      kept.add(tab);
    }
  }

  /**
   * Adds the waiting entries to the captured windows.
   *
   * @param linked the windows' open tabs, filter tabs with their parent's position
   * @param windows the windows, in the same order
   * @return the windows to save
   */
  List<WindowSet.WindowDraft> add(
      List<WindowSet.WindowDraft> linked, List<ApplicationController> windows) {
    boolean opened = false;
    for (ApplicationController window : windows) {
      opened |= !window.openedAndWaiting().isEmpty();
    }
    if (!opened && !waiting(windows, true)) {
      return linked;
    }
    Merge merge = new Merge(linked);
    Map<String, WindowSet.DraftTab> entries = new HashMap<String, WindowSet.DraftTab>();
    for (SessionFilterTabs.Restoring started : sessions.started()) {
      int w = windows.indexOf(started.window());
      if (w >= 0) {
        addFiles(merge, w, started, entries);
      }
    }
    addFilterTabs(merge, windows, entries);
    for (int w = 0; w < windows.size(); w++) {
      addOpened(merge, w, windows.get(w).openedAndWaiting());
    }
    for (SessionFilterTabs.Restoring started : sessions.started()) {
      int w = windows.indexOf(started.window());
      if (w < 0) {
        continue;
      }
      WindowSet.DraftTab active = entries.get(started.number() + "." + started.session().active());
      boolean due = started.window().restoring() || (active != null && active.kept() != null);
      if (due && started.window().showsRestored()) {
        merge.activate(w, active);
      }
      if (started.window().restoring()) {
        merge.dropped[w] = started.session().droppedComments();
      }
    }
    return merge.windows();
  }

  /**
   * Reports whether a file of the restored session is still to open in a window.
   *
   * @param window the window
   * @return true while its restore runs or a file has not answered
   */
  boolean waiting(ApplicationController window) {
    return waiting(List.of(window), false);
  }

  private boolean waiting(List<ApplicationController> windows, boolean withKept) {
    for (SessionFilterTabs.Restoring started : sessions.started()) {
      if (!windows.contains(started.window())) {
        continue;
      }
      if (started.window().restoring()) {
        return true;
      }
      for (Session.Tab tab : started.session().tabs()) {
        if (tab.derived() == null && !restored.contains(tab) && (withKept || !kept.contains(tab))) {
          return true;
        }
      }
    }
    return false;
  }

  /** Puts each waiting file entry of a window right of the entry before it. */
  private void addFiles(
      Merge merge,
      int w,
      SessionFilterTabs.Restoring started,
      Map<String, WindowSet.DraftTab> entries) {
    WindowSet.DraftTab before = null;
    List<Session.Tab> tabs = started.session().tabs();
    for (int n = 0; n < tabs.size(); n++) {
      Session.Tab tab = tabs.get(n);
      String key = started.number() + "." + n;
      if (tab.derived() != null) {
        WindowSet.DraftTab open = merge.find(sessions.restoredTab(key));
        if (open != null) {
          entries.put(key, open);
        }
        continue;
      }
      WindowSet.DraftTab draft;
      if (restored.contains(tab)) {
        draft = merge.find(sessions.restoredTab(key));
        if (draft == null) {
          draft = merge.find(sessions.fileTab(started.window(), tab.path()));
        }
      } else {
        // Also when the user opened the file again meanwhile: that tab lacks the entry's marks.
        draft = kept(tab);
        merge.insertAfter(w, before, draft);
      }
      if (draft != null) {
        entries.put(key, draft);
        before = merge.in(w, draft) ? draft : before;
      }
    }
  }

  /** Puts the files the user opened and QLogg waits for in the places their tabs will take. */
  private static void addOpened(Merge merge, int w, List<DocumentOpener.WaitingTab> opened) {
    for (int i = opened.size() - 1; i >= 0; i--) {
      // Backwards: each goes directly right of the same tab, before the ones added already.
      DocumentOpener.WaitingTab tab = opened.get(i);
      WindowSet.DraftTab earlier = merge.find(tab.earlier());
      if (earlier != null && !merge.holds(w, tab.entry())) {
        merge.insertAfter(w, earlier, kept(tab.entry()));
      }
    }
    for (DocumentOpener.WaitingTab tab : opened) {
      if (merge.find(tab.earlier()) == null && !merge.holds(w, tab.entry())) {
        merge.insertBefore(w, merge.find(tab.later()), kept(tab.entry()));
      }
    }
  }

  /** Adds the filter tabs whose parent is saved and still being restored, parents first. */
  private void addFilterTabs(
      Merge merge, List<ApplicationController> windows, Map<String, WindowSet.DraftTab> entries) {
    List<SessionFilterTabs.Pending> left =
        new ArrayList<SessionFilterTabs.Pending>(sessions.pending());
    boolean progressed = true;
    while (progressed) {
      progressed = false;
      for (SessionFilterTabs.Pending entry : new ArrayList<SessionFilterTabs.Pending>(left)) {
        Session.Derived derived = entry.tab().derived();
        WindowSet.DraftTab parent = entries.get(derived.parentWindow() + "." + derived.parentTab());
        int w = windows.indexOf(entry.window());
        if (parent == null || w < 0) {
          continue;
        }
        left.remove(entry);
        progressed = true;
        if (parent.kept() != null || restoring(derived.parentWindow())) {
          WindowSet.DraftTab draft = kept(entry.tab());
          merge.insertAfter(w, parent, draft);
          merge.parents.put(draft, parent);
          entries.put(entry.key(), draft);
        }
      }
    }
  }

  private boolean restoring(int number) {
    return number < sessions.started().size()
        && sessions.started().get(number).window().restoring();
  }

  private static WindowSet.DraftTab kept(Session.Tab tab) {
    return new WindowSet.DraftTab(
        tab.path(),
        tab.name(),
        tab.follow(),
        tab.timeOffset(),
        tab.syncGroup(),
        null,
        null,
        tab.derived(),
        tab);
  }

  // Write.

  /** Counts the mark ranges of the waiting entries; callable from any thread. */
  static int ranges(List<WindowSet.WindowDraft> windows) {
    int count = 0;
    for (WindowSet.WindowDraft window : windows) {
      for (WindowSet.DraftTab draft : window.tabs()) {
        if (draft.kept() != null) {
          count += draft.kept().marks().length / 2;
          for (Session.MemberMarks member : draft.kept().members()) {
            count += member.marks().length / 2;
          }
        }
      }
    }
    return count;
  }

  /** Counts the mark comments of the waiting entries; callable from any thread. */
  static int comments(List<WindowSet.WindowDraft> windows) {
    int count = 0;
    for (WindowSet.WindowDraft window : windows) {
      for (WindowSet.DraftTab draft : window.tabs()) {
        if (draft.kept() != null) {
          count += draft.kept().comments().size();
          for (Session.MemberMarks member : draft.kept().members()) {
            count += member.comments().size();
          }
        }
      }
    }
    return count;
  }

  /**
   * Returns a waiting entry as it was, with its parent's position now; callable from any thread.
   */
  static Session.Tab entry(WindowSet.DraftTab draft) {
    Session.Tab kept = draft.kept();
    return new Session.Tab(
        kept.path(),
        kept.name(),
        kept.follow(),
        kept.marks(),
        kept.comments(),
        kept.timeOffset(),
        kept.syncGroup(),
        kept.rotated(),
        kept.members(),
        draft.derived());
  }

  /** The windows' tabs while entries go in; positions are taken once all are in. */
  private static final class Merge {
    private final List<WindowSet.WindowDraft> linked;
    private final List<List<WindowSet.DraftTab>> tabs = new ArrayList<List<WindowSet.DraftTab>>();
    private final Map<WindowSet.DraftTab, WindowSet.DraftTab> parents =
        new IdentityHashMap<WindowSet.DraftTab, WindowSet.DraftTab>();
    private final WindowSet.DraftTab[] active;
    private final long[] dropped;

    Merge(List<WindowSet.WindowDraft> linked) {
      this.linked = linked;
      this.active = new WindowSet.DraftTab[linked.size()];
      this.dropped = new long[linked.size()];
      for (int w = 0; w < linked.size(); w++) {
        WindowSet.WindowDraft window = linked.get(w);
        tabs.add(new ArrayList<WindowSet.DraftTab>(window.tabs()));
        active[w] = window.active() < 0 ? null : window.tabs().get(window.active());
        for (WindowSet.DraftTab draft : window.tabs()) {
          Session.Derived derived = draft.derived();
          if (derived != null) {
            parents.put(draft, linked.get(derived.parentWindow()).tabs().get(derived.parentTab()));
          }
        }
      }
    }

    /** Returns an open tab's draft, or null. */
    WindowSet.DraftTab find(DocumentController tab) {
      for (List<WindowSet.DraftTab> window : tabs) {
        for (WindowSet.DraftTab draft : window) {
          if (tab != null && draft.tab() == tab) {
            return draft;
          }
        }
      }
      return null;
    }

    /** Inserts right of a tab and its filter tabs; first when null, last when not in the window. */
    void insertAfter(int w, WindowSet.DraftTab before, WindowSet.DraftTab draft) {
      List<WindowSet.DraftTab> window = tabs.get(w);
      int at = 0;
      if (before != null) {
        at = indexOf(window, before) + 1;
        if (at == 0) {
          at = window.size();
        }
        while (at < window.size() && window.get(at).derived() != null) {
          at++;
        }
      }
      window.add(at, draft);
    }

    /** Reports whether a window has a file tab of an entry's path. */
    boolean holds(int w, Session.Tab entry) {
      for (WindowSet.DraftTab other : tabs.get(w)) {
        if (other.derived() == null && other.path().equals(entry.path())) {
          return true;
        }
      }
      return false;
    }

    /** Inserts left of a tab; last when null or not in the window. */
    void insertBefore(int w, WindowSet.DraftTab later, WindowSet.DraftTab draft) {
      int at = later == null ? -1 : indexOf(tabs.get(w), later);
      tabs.get(w).add(at < 0 ? tabs.get(w).size() : at, draft);
    }

    /** Reports whether a tab is in a window. */
    boolean in(int w, WindowSet.DraftTab draft) {
      return indexOf(tabs.get(w), draft) >= 0;
    }

    /** Makes a tab the window's shown one when it is in the window. */
    void activate(int w, WindowSet.DraftTab draft) {
      if (draft != null && indexOf(tabs.get(w), draft) >= 0) {
        active[w] = draft;
      }
    }

    /** By identity: a record compares its parts. */
    private static int indexOf(List<WindowSet.DraftTab> window, WindowSet.DraftTab draft) {
      for (int n = 0; n < window.size(); n++) {
        if (window.get(n) == draft) {
          return n;
        }
      }
      return -1;
    }

    List<WindowSet.WindowDraft> windows() {
      List<WindowSet.WindowDraft> merged = new ArrayList<WindowSet.WindowDraft>();
      for (int w = 0; w < linked.size(); w++) {
        List<WindowSet.DraftTab> window = new ArrayList<WindowSet.DraftTab>();
        for (WindowSet.DraftTab draft : tabs.get(w)) {
          WindowSet.DraftTab parent = parents.get(draft);
          window.add(parent == null ? draft : draft.withDerived(moved(draft.derived(), parent)));
        }
        merged.add(
            new WindowSet.WindowDraft(
                window,
                indexOf(tabs.get(w), active[w]),
                linked.get(w).onTop(),
                linked.get(w).window(),
                dropped[w]));
      }
      return merged;
    }

    private Session.Derived moved(Session.Derived derived, WindowSet.DraftTab parent) {
      for (int w = 0; w < tabs.size(); w++) {
        int n = indexOf(tabs.get(w), parent);
        if (n >= 0) {
          return new Session.Derived(
              w,
              n,
              derived.text(),
              derived.toggles(),
              derived.scopeFirst(),
              derived.scopeEnd(),
              derived.column());
        }
      }
      return derived;
    }
  }
}
