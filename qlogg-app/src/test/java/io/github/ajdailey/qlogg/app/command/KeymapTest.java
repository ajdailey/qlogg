package io.github.ajdailey.qlogg.app.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ajdailey.qlogg.app.i18n.UiText;
import io.github.ajdailey.qlogg.core.util.os.OsTraits;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class KeymapTest {
  private final Keymap keymap = Keymap.defaults();

  /** Returns the macOS or the Linux defaults. */
  private static Keymap defaults(boolean mac) {
    return Keymap.defaults(OsTraits.of(mac ? "Mac OS X" : "Linux"));
  }

  @Test
  void noStrokeOrSequenceIsBoundTwice() {
    Set<String> seen = new HashSet<String>();
    for (Binding binding : keymap.bindings()) {
      assertTrue(seen.add(binding.text(false)), "bound twice: " + binding.text(false));
    }
  }

  @Test
  void noSingleStrokeIsAlsoASequencePrefix() {
    for (Binding sequence : keymap.bindings()) {
      if (sequence.second() == null) {
        continue;
      }
      for (Binding single : keymap.bindings()) {
        if (single.second() == null) {
          assertFalse(single.first().equals(sequence.first()), single.text(false));
        }
      }
    }
  }

  @Test
  void everyMenuCommandHasALabelAndEveryBindingACommandInTheTable() {
    for (CommandId command : CommandId.values()) {
      assertFalse(command.title().isEmpty());
      if (command.group() == CommandGroup.LOG_VIEW) {
        assertFalse(keymap.bindingsFor(command).isEmpty(), command + " has no key");
      }
      KeyStroke accelerator = keymap.accelerator(command);
      if (accelerator != null) {
        assertTrue(command.group().menu(), command + " has an accelerator but no menu");
      }
    }
  }

  @Test
  void toggleColumnsIsCtrlEControlKAndTheColumnCommandsSitInViewAndTheLogViewMenu() {
    List<Binding> toggle = keymap.bindingsFor(CommandId.TOGGLE_COLUMNS);
    assertEquals(1, toggle.size());
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'e'), toggle.get(0).first());
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'k'), toggle.get(0).second());
    assertEquals(List.of(), keymap.conflicts(toggle.get(0)));
    List<CommandId> columns =
        List.of(
            CommandId.TOGGLE_COLUMNS,
            CommandId.COPY_RAW_LINES,
            CommandId.COPY_CELL,
            CommandId.SHOW_RECORD);
    for (CommandId command : columns) {
      assertEquals(CommandGroup.VIEW, command.group(), command.name());
      assertEquals(UiText.MENU_COLUMNS.text(), command.submenu(), command.name());
      assertTrue(MenuTable.LOG_VIEW_MENU.contains(command), command.name());
      assertEquals(UiText.MENU_COLUMNS, MenuTable.logViewCascade(command), command.name());
    }
    assertTrue(CommandId.TOGGLE_COLUMNS.check());
    for (CommandId command : columns.subList(1, columns.size())) {
      assertTrue(keymap.bindingsFor(command).isEmpty(), command.name());
    }
  }

  @Test
  void goToTimeHasCtrlShiftLAloneInEveryScope() {
    KeyStroke stroke = new KeyStroke(KeyStroke.PRIMARY | KeyStroke.SHIFT, 'l');
    assertEquals(stroke, keymap.accelerator(CommandId.GO_TO_TIME));
    for (Binding binding : keymap.bindings()) {
      if (binding.first().equals(stroke) || stroke.equals(binding.second())) {
        assertEquals(CommandId.GO_TO_TIME, binding.command(), binding.text(false));
      }
    }
    assertEquals(List.of(), keymap.conflicts(keymap.bindingsFor(CommandId.GO_TO_TIME).get(0)));
  }

  @Test
  void clearColorLabelsShowsCtrlShiftDFirstAndKeepsCtrlShiftZeroOutsideWindows() {
    KeyStroke d = new KeyStroke(KeyStroke.PRIMARY | KeyStroke.SHIFT, 'd');
    KeyStroke zero = new KeyStroke(KeyStroke.PRIMARY | KeyStroke.SHIFT, '0');
    for (String os : List.of("Linux", "Mac OS X", "Windows 11")) {
      Keymap map = Keymap.defaults(OsTraits.of(os));
      boolean mac = os.startsWith("Mac");
      List<Binding> bindings = map.bindingsFor(CommandId.CLEAR_COLOR_LABELS);
      assertEquals(d, bindings.get(0).first(), os);
      assertEquals(d.text(mac), map.menuKeyText(CommandId.CLEAR_COLOR_LABELS, mac), os);
      if (os.startsWith("Windows")) {
        assertEquals(1, bindings.size());
      } else {
        assertEquals(2, bindings.size(), os);
        assertEquals(zero, bindings.get(1).first(), os);
      }
      for (Binding binding : bindings) {
        assertEquals(List.of(), map.conflicts(binding), os + " " + binding.text(mac));
      }
    }
    assertEquals(
        "Ctrl+Shift+D, Ctrl+Shift+0",
        defaults(false).keysText(CommandId.CLEAR_COLOR_LABELS, false));
    assertEquals(
        "Ctrl+Shift+D",
        Keymap.defaults(OsTraits.of("Windows 11")).keysText(CommandId.CLEAR_COLOR_LABELS, false));
  }

  @Test
  void aSavedCtrlShiftZeroOverrideStillLoadsOnWindows() {
    Properties saved = new Properties();
    saved.setProperty("shortcut.CLEAR_COLOR_LABELS.count", "2");
    saved.setProperty("shortcut.CLEAR_COLOR_LABELS.0", "view Ctrl+Shift+0");
    saved.setProperty("shortcut.CLEAR_COLOR_LABELS.1", "view Ctrl+Shift+D");
    Keymap map =
        Keymap.defaults(OsTraits.of("Windows 11")).withOverrides(ShortcutOverrides.load(saved));
    assertEquals("Ctrl+Shift+0, Ctrl+Shift+D", map.keysText(CommandId.CLEAR_COLOR_LABELS, false));
  }

  @Test
  void kloggBindingsWinCollisions() {
    assertEquals(new KeyStroke(KeyStroke.PRIMARY, 'l'), keymap.accelerator(CommandId.GO_TO_LINE));
    assertEquals("Shift+G", keymap.bindingsFor(CommandId.GO_TO_BOTTOM).get(1).text(false));
    assertEquals("Ctrl+End, Shift+G", keymap.keysText(CommandId.GO_TO_BOTTOM, false));
    assertEquals("Cmd+E Cmd+T", keymap.keysText(CommandId.TOGGLE_LINE_NUMBERS, true));
    assertEquals("$", keymap.keysText(CommandId.LINE_END, false));
    assertEquals("End", keymap.keysText(CommandId.RIGHT_EDGE, false));
    assertEquals("Home, ^, 0", keymap.keysText(CommandId.LINE_START, false));
  }

  @Test
  void aMenuShowsTheFirstSingleStroke() {
    assertEquals("F3", defaults(false).menuKeyText(CommandId.FIND_NEXT, false));
    assertEquals("Ctrl+End", keymap.menuKeyText(CommandId.GO_TO_BOTTOM, false));
    assertEquals("M", keymap.menuKeyText(CommandId.TOGGLE_MARK, false));
    assertEquals("", keymap.menuKeyText(CommandId.TOGGLE_LINE_NUMBERS, false));
    assertEquals("Cmd+=", keymap.menuKeyText(CommandId.ZOOM_IN, true));
  }

  @Test
  void searchKeysFollowKlogg() {
    Keymap keymap = defaults(false);
    assertEquals("F3, N, Ctrl+G", keymap.keysText(CommandId.FIND_NEXT, false));
    assertEquals(
        "Shift+F3, Shift+N, Ctrl+Shift+G", keymap.keysText(CommandId.FIND_PREVIOUS, false));
    assertEquals("Ctrl+S", keymap.keysText(CommandId.FOCUS_SEARCH, false));
    assertEquals(new KeyStroke(0, KeyStroke.F3), keymap.accelerator(CommandId.FIND_NEXT));
    KeySequencer sequencer = new KeySequencer(keymap);
    assertEquals(new KeySequencer.Run(CommandId.FIND_NEXT), sequencer.press(KeyStroke.of(0, 'n')));
    assertEquals(
        new KeySequencer.Run(CommandId.FIND_PREVIOUS), sequencer.press(KeyStroke.of(0, 'N')));
  }

  @Test
  void macosFindNextAndPreviousTakeCmdGInEveryControl() {
    Keymap mac = defaults(true);
    assertEquals("Cmd+G", mac.menuKeyText(CommandId.FIND_NEXT, true));
    assertEquals("Cmd+Shift+G", mac.menuKeyText(CommandId.FIND_PREVIOUS, true));
    assertEquals("Cmd+G, F3, N", mac.keysText(CommandId.FIND_NEXT, true));
    assertEquals("Cmd+Shift+G, Shift+F3, Shift+N", mac.keysText(CommandId.FIND_PREVIOUS, true));
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'g'), mac.accelerator(CommandId.FIND_NEXT));
    assertEquals(CommandId.FIND_NEXT, mac.windowCommand(new KeyStroke(0, KeyStroke.F3)));
    for (Binding binding : mac.bindingsFor(CommandId.FIND_NEXT)) {
      assertEquals(List.of(), mac.conflicts(binding), binding.text(true));
    }
  }

  @Test
  void minimizeTakesCmdMOnMacosOnly() {
    Keymap mac = defaults(true);
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'm'), mac.accelerator(CommandId.MINIMIZE));
    assertEquals("Cmd+M", mac.keysText(CommandId.MINIMIZE, true));
    for (Binding binding : mac.bindingsFor(CommandId.MINIMIZE)) {
      assertEquals(List.of(), mac.conflicts(binding), binding.text(true));
    }
    assertEquals(List.of(), defaults(false).bindingsFor(CommandId.MINIMIZE));
  }

  @Test
  void zoomWindowHasNoKey() {
    for (boolean mac : new boolean[] {false, true}) {
      assertEquals(List.of(), defaults(mac).bindingsFor(CommandId.ZOOM_WINDOW));
    }
  }

  @Test
  void closeAllAndPreferencesHaveKeysOnEveryPlatform() {
    for (boolean mac : new boolean[] {false, true}) {
      Keymap map = defaults(mac);
      assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'W'), map.accelerator(CommandId.CLOSE_ALL));
      assertEquals(KeyStroke.of(KeyStroke.PRIMARY, ','), map.accelerator(CommandId.PREFERENCES));
      for (CommandId command : List.of(CommandId.CLOSE_ALL, CommandId.PREFERENCES)) {
        for (Binding binding : map.bindingsFor(command)) {
          assertEquals(List.of(), map.conflicts(binding), binding.text(mac));
        }
      }
    }
    assertEquals("Ctrl+Shift+W", defaults(false).menuKeyText(CommandId.CLOSE_ALL, false));
    assertEquals("Cmd+,", defaults(true).keysText(CommandId.PREFERENCES, true));
  }

  @Test
  void filteredViewMarkAndQuickFindKeys() {
    assertEquals("1", keymap.keysText(CommandId.SHOW_MARKS_AND_MATCHES, false));
    assertEquals("V", keymap.keysText(CommandId.NEXT_VISIBILITY, false));
    assertEquals("Shift+V", keymap.keysText(CommandId.PREVIOUS_VISIBILITY, false));
    assertEquals("9", keymap.keysText(CommandId.TOGGLE_KEEP_RESULTS, false));
    assertEquals("M, Ctrl+E Ctrl+M", keymap.keysText(CommandId.TOGGLE_MARK, false));
    assertEquals("], Ctrl+E Ctrl+.", keymap.keysText(CommandId.NEXT_MARK, false));
    assertEquals("*, .", keymap.keysText(CommandId.FIND_SELECTION_FORWARD, false));
    assertEquals("Shift+A", keymap.keysText(CommandId.ADD_TO_SEARCH, false));
    assertEquals("Space", keymap.keysText(CommandId.RELEASE_FOCUS, false));
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'f'), keymap.accelerator(CommandId.FIND));
    KeySequencer sequencer = new KeySequencer(keymap);
    assertEquals(
        new KeySequencer.Run(CommandId.QUICK_FIND_BACKWARD), sequencer.press(KeyStroke.of(0, '"')));
    assertEquals(
        new KeySequencer.Run(CommandId.RELEASE_FOCUS),
        sequencer.press(new KeyStroke(0, KeyStroke.SPACE)));
    sequencer.press(KeyStroke.of(KeyStroke.PRIMARY, 'e'));
    assertEquals(
        new KeySequencer.Run(CommandId.PREVIOUS_MARK),
        sequencer.press(KeyStroke.of(KeyStroke.PRIMARY, ',')));
  }

  @Test
  void rejectsMalformedBindings() {
    assertThrows(
        IllegalArgumentException.class,
        new Executable() {
          @Override
          public void execute() {
            new Binding(null, KeyStroke.of(0, 'x'), null, Binding.Scope.LOG_VIEW);
          }
        });
    assertThrows(
        IllegalArgumentException.class,
        new Executable() {
          @Override
          public void execute() {
            new Binding(
                CommandId.OPEN, KeyStroke.of(0, 'x'), KeyStroke.of(0, 'y'), Binding.Scope.WINDOW);
          }
        });
    assertThrows(
        IllegalArgumentException.class,
        new Executable() {
          @Override
          public void execute() {
            new KeyStroke(0, 'A');
          }
        });
  }

  @Test
  void sequencerRunsSingleStrokesAndSequences() {
    KeySequencer sequencer = new KeySequencer(keymap);
    assertEquals(new KeySequencer.Run(CommandId.LINE_DOWN), sequencer.press(KeyStroke.of(0, 'j')));
    assertEquals(new KeySequencer.Run(CommandId.LINE_START), sequencer.press(KeyStroke.of(0, '0')));
    assertEquals(
        new KeySequencer.Run(CommandId.RIGHT_EDGE),
        sequencer.press(new KeyStroke(0, KeyStroke.END)));
    KeyStroke ctrlE = KeyStroke.of(KeyStroke.PRIMARY, 'e');
    assertEquals(new KeySequencer.Pending(ctrlE), sequencer.press(ctrlE));
    assertEquals(ctrlE, sequencer.prefix());
    assertEquals(
        new KeySequencer.Run(CommandId.TOGGLE_LINE_NUMBERS),
        sequencer.press(KeyStroke.of(KeyStroke.PRIMARY, 't')));
    assertNull(sequencer.prefix());
  }

  @Test
  void escapeOrAnUnboundKeyCancelsAPrefix() {
    KeySequencer sequencer = new KeySequencer(keymap);
    KeyStroke ctrlE = KeyStroke.of(KeyStroke.PRIMARY, 'e');
    sequencer.press(ctrlE);
    assertEquals(new KeySequencer.Unbound(), sequencer.press(new KeyStroke(0, KeyStroke.ESCAPE)));
    sequencer.press(ctrlE);
    assertEquals(new KeySequencer.Unbound(), sequencer.press(KeyStroke.of(0, 'j')));
    assertEquals(new KeySequencer.Run(CommandId.LINE_DOWN), sequencer.press(KeyStroke.of(0, 'j')));
  }

  @Test
  void windowStrokesAreLeftToTheMenu() {
    KeySequencer sequencer = new KeySequencer(keymap);
    assertEquals(new KeySequencer.Unbound(), sequencer.press(KeyStroke.of(KeyStroke.PRIMARY, 'o')));
  }

  @Test
  void referenceGroupsAndFilters() {
    String all = keymap.reference(false, "");
    assertTrue(all.startsWith("File\n  Open\tCtrl+O\n"), all);
    assertTrue(all.contains("Log view keys\n"));
    String filtered = keymap.reference(false, "line numbers");
    assertEquals(List.of("View", "  Line Numbers\tCtrl+E Ctrl+T"), List.of(filtered.split("\n")));
  }

  @Test
  void theDefaultsFollowThisJvm() {
    assertEquals(
        Keymap.defaults(OsTraits.of(System.getProperty("os.name"))).bindings(),
        Keymap.defaults().bindings());
  }

  // Navigation history and command palette.

  @Test
  void goBackAndForwardTakeAltArrowsOrControlCommandArrows() {
    Keymap others = defaults(false);
    assertEquals(
        new KeyStroke(KeyStroke.ALT, KeyStroke.LEFT), others.accelerator(CommandId.GO_BACK));
    assertEquals(
        new KeyStroke(KeyStroke.ALT, KeyStroke.RIGHT), others.accelerator(CommandId.GO_FORWARD));
    Keymap mac = defaults(true);
    int controlCommand = KeyStroke.CONTROL | KeyStroke.PRIMARY;
    assertEquals(new KeyStroke(controlCommand, KeyStroke.LEFT), mac.accelerator(CommandId.GO_BACK));
    assertEquals(
        new KeyStroke(controlCommand, KeyStroke.RIGHT), mac.accelerator(CommandId.GO_FORWARD));
    assertEquals("Ctrl+Cmd+Left", mac.keysText(CommandId.GO_BACK, true));
    assertEquals("Alt+Right", others.keysText(CommandId.GO_FORWARD, false));
    for (Keymap map : List.of(others, mac)) {
      for (CommandId command :
          List.of(
              CommandId.GO_BACK,
              CommandId.GO_FORWARD,
              CommandId.GO_TO_RESULT,
              CommandId.COMMAND_PALETTE)) {
        for (Binding binding : map.bindingsFor(command)) {
          assertEquals(List.of(), map.conflicts(binding), binding.text(false));
        }
      }
    }
    assertEquals(
        KeyStroke.of(KeyStroke.PRIMARY, 'P'), others.accelerator(CommandId.COMMAND_PALETTE));
    assertEquals(
        new KeyStroke(0, KeyStroke.ENTER),
        others.bindingsFor(CommandId.GO_TO_RESULT).get(0).first());
  }

  // Control modifier.

  @Test
  void noStrokeIsBoundTwiceOnEitherPlatform() {
    for (boolean mac : new boolean[] {false, true}) {
      Set<String> seen = new HashSet<String>();
      for (Binding binding : defaults(mac).bindings()) {
        assertTrue(seen.add(binding.text(mac)), "bound twice: " + binding.text(mac));
      }
    }
  }

  @Test
  void controlFoldsIntoPrimaryOutsideMacos() {
    KeyStroke controlCommand =
        new KeyStroke(KeyStroke.CONTROL | KeyStroke.PRIMARY | KeyStroke.SHIFT, KeyStroke.LEFT);
    assertEquals("Ctrl+Cmd+Shift+Left", controlCommand.text(true));
    assertEquals("Control+Ctrl+Shift+Left", controlCommand.text(false));
    assertEquals(controlCommand, KeyStroke.parse("Control+Ctrl+Shift+Left"));
    assertEquals(controlCommand, controlCommand.forPlatform(true));
    assertEquals(
        new KeyStroke(KeyStroke.PRIMARY | KeyStroke.SHIFT, KeyStroke.LEFT),
        controlCommand.forPlatform(false));
    KeyStroke control = KeyStroke.parse("Control+K");
    assertEquals(new KeyStroke(KeyStroke.CONTROL, 'k'), control);
    assertEquals("Ctrl+K", control.text(true));
    assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'k'), control.forPlatform(false));
  }

  @Test
  void aKeymapOutsideMacosHoldsNoControlStrokeAndNoRepeatTheFoldMade() {
    Binding control =
        new Binding(CommandId.RELOAD, KeyStroke.parse("Control+Alt+R"), null, Binding.Scope.WINDOW);
    Binding primary =
        new Binding(CommandId.RELOAD, KeyStroke.parse("Ctrl+Alt+R"), null, Binding.Scope.WINDOW);
    Keymap others = new Keymap(List.of(primary, control), false);
    assertEquals(List.of(primary), others.bindings());
    Keymap mac = new Keymap(List.of(primary, control), true);
    assertEquals(List.of(primary, control), mac.bindings());
    assertEquals("Ctrl+Option+R", mac.bindings().get(1).text(true));
    ShortcutOverrides overrides = ShortcutOverrides.NONE.with(CommandId.RELOAD, List.of(control));
    assertEquals(
        primary.first(), defaults(false).withOverrides(overrides).accelerator(CommandId.RELOAD));
    assertEquals(
        control.first(), defaults(true).withOverrides(overrides).accelerator(CommandId.RELOAD));
  }

  /**
   * Off macOS {@code Control+S} folds into {@code Ctrl+S}, and the {@code Ctrl+S} after it is an
   * exact repeat, so it is dropped; macOS keeps all three.
   */
  @Test
  void aControlKeyFoldsIntoCtrlOffMacOs() {
    List<Binding> keys = new ArrayList<Binding>();
    for (String key : List.of("Control+S", "Ctrl+S", "F2")) {
      keys.add(new Binding(CommandId.RELOAD, KeyStroke.parse(key), null, Binding.Scope.WINDOW));
    }
    assertEquals("Ctrl+S, F2", new Keymap(keys, false).keysText(CommandId.RELOAD, false));
    assertEquals("Ctrl+S, Cmd+S, F2", new Keymap(keys, true).keysText(CommandId.RELOAD, true));
  }

  // Reopen Closed Tab.

  @Test
  void reopenClosedTabTakesCtrlShiftTOnEveryPlatform() {
    for (boolean mac : new boolean[] {false, true}) {
      Keymap map = defaults(mac);
      assertEquals(KeyStroke.of(KeyStroke.PRIMARY, 'T'), map.accelerator(CommandId.REOPEN_CLOSED));
      for (Binding binding : map.bindingsFor(CommandId.REOPEN_CLOSED)) {
        assertEquals(List.of(), map.conflicts(binding), binding.text(mac));
      }
    }
    assertEquals("Cmd+Shift+T", defaults(true).keysText(CommandId.REOPEN_CLOSED, true));
    assertEquals("Ctrl+Shift+T", defaults(false).keysText(CommandId.REOPEN_CLOSED, false));
  }

  // Search in Folder keys.

  @Test
  void searchInFolderAndItsStepKeysAreFreeOnEveryPlatform() {
    for (boolean mac : new boolean[] {false, true}) {
      Keymap map = defaults(mac);
      assertEquals(
          new KeyStroke(KeyStroke.PRIMARY | KeyStroke.SHIFT, 'f'),
          map.accelerator(CommandId.SEARCH_FOLDER));
      assertEquals(new KeyStroke(0, KeyStroke.F4), map.accelerator(CommandId.NEXT_FOLDER_MATCH));
      assertEquals(
          new KeyStroke(KeyStroke.SHIFT, KeyStroke.F4),
          map.accelerator(CommandId.PREVIOUS_FOLDER_MATCH));
      for (CommandId command :
          List.of(
              CommandId.SEARCH_FOLDER,
              CommandId.NEXT_FOLDER_MATCH,
              CommandId.PREVIOUS_FOLDER_MATCH)) {
        for (Binding binding : map.bindingsFor(command)) {
          assertEquals(List.of(), map.conflicts(binding), binding.text(mac));
        }
      }
    }
    assertEquals(
        "Cmd+Shift+F, Cmd+E Cmd+D", defaults(true).keysText(CommandId.SEARCH_FOLDER, true));
    assertEquals(
        "Ctrl+Shift+F, Ctrl+E Ctrl+D", defaults(false).keysText(CommandId.SEARCH_FOLDER, false));
    assertEquals("Shift+F4", defaults(true).keysText(CommandId.PREVIOUS_FOLDER_MATCH, true));
  }

  // Focus regions.

  @Test
  void focusRegionsTakeF6AndShiftF6AndCollideWithNothing() {
    for (boolean mac : new boolean[] {false, true}) {
      Keymap map = defaults(mac);
      assertEquals(new KeyStroke(0, KeyStroke.F6), map.accelerator(CommandId.FOCUS_NEXT_REGION));
      assertEquals("Shift+F6", map.keysText(CommandId.FOCUS_PREVIOUS_REGION, mac));
      for (CommandId command :
          List.of(CommandId.FOCUS_NEXT_REGION, CommandId.FOCUS_PREVIOUS_REGION)) {
        for (Binding binding : map.bindingsFor(command)) {
          assertEquals(List.of(), map.conflicts(binding), binding.text(mac));
        }
      }
    }
  }

  // Full Screen.

  @Test
  void fullScreenTakesF11OrControlCommandFAndCollidesWithNothing() {
    Keymap others = defaults(false);
    assertEquals(new KeyStroke(0, KeyStroke.F11), others.accelerator(CommandId.FULL_SCREEN));
    assertEquals("F11", others.keysText(CommandId.FULL_SCREEN, false));
    Keymap mac = defaults(true);
    assertEquals(
        new KeyStroke(KeyStroke.CONTROL | KeyStroke.PRIMARY, 'f'),
        mac.accelerator(CommandId.FULL_SCREEN));
    assertEquals("Ctrl+Cmd+F", mac.keysText(CommandId.FULL_SCREEN, true));
    for (Keymap map : List.of(others, mac)) {
      for (Binding binding : map.bindingsFor(CommandId.FULL_SCREEN)) {
        assertEquals(List.of(), map.conflicts(binding), binding.text(false));
      }
    }
  }
}
