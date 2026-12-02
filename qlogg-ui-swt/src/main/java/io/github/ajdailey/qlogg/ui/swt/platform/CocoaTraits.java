package io.github.ajdailey.qlogg.ui.swt.platform;

import io.github.ajdailey.qlogg.app.view.UiDispatcher;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;

/** The cocoa answers of {@link PlatformTraits}. */
final class CocoaTraits implements PlatformTraits {
  @Override
  public String name() {
    return "cocoa";
  }

  @Override
  public String toolkitVersion() {
    return "";
  }

  @Override
  public String monospaceFamily() {
    return "Menlo";
  }

  @Override
  public int monospaceSize() {
    return 12;
  }

  @Override
  public boolean macKeys() {
    return true;
  }

  @Override
  public int busyCursor() {
    return SWT.CURSOR_WAIT;
  }

  @Override
  public DialogColors dialogColors() {
    return NativeDialogColors.INSTANCE;
  }

  @Override
  public ChromeColors chromeColors(Display display) {
    return new NativeChromeColors();
  }

  @Override
  public DialogTabs dialogTabs(Composite parent) {
    return new CocoaDialogTabs(parent);
  }

  @Override
  public CellImages cellImages(Table table, int column) {
    return new NativeCellImages(column);
  }

  @Override
  public WindowStacking stacking() {
    return new CocoaStacking();
  }

  @Override
  public WindowRaise windowRaise() {
    return new NativeRaise();
  }

  @Override
  public ToolItemSizing toolItemSizing() {
    return NativeToolItemSizing.INSTANCE;
  }

  @Override
  public NativeNames nativeNames() {
    return new NoNativeNames();
  }

  @Override
  public ThemeFollow themeFollow(Display display) {
    return new CocoaThemeFollow(display);
  }

  @Override
  public FullScreen fullScreen(Shell shell, UiDispatcher ui) {
    return new CocoaFullScreen(shell, ui);
  }

  @Override
  public MenuBehavior menuBehavior() {
    return new CocoaMenuBehavior();
  }

  @Override
  public KeyBehavior keyBehavior() {
    return new CocoaKeyBehavior();
  }

  @Override
  public LaunchDocuments launchDocuments() {
    return new CocoaLaunchDocuments();
  }

  @Override
  public ElevatedDrop elevatedDrop() {
    return new NativeElevatedDrop();
  }

  @Override
  public AccessibleLabels accessibleLabels() {
    return new CocoaAccessibleLabels();
  }

  @Override
  public ComboListSelection comboListSelection() {
    return new NativeComboListSelection();
  }

  @Override
  public ListSelection listSelection() {
    return new NativeListSelection();
  }

  @Override
  public WindowPlacement windowPlacement() {
    return new NativeWindowPlacement();
  }

  @Override
  public GuideDisplay guideDisplay() {
    return new BrowserGuideDisplay();
  }

  @Override
  public Color shownBackground(Control source) {
    return source.getBackground();
  }
}
