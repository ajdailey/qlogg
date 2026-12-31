package io.github.ajdailey.qlogg.bootstrap.archfixture;

/** Classes that break a bootstrap architecture rule, so each rule is shown to fail. */
final class BootViolations {
  private BootViolations() {}

  /** Reads the OS name outside {@code Target}. */
  static final class ReadsOsName {
    String os() {
      return System.getProperty("os.name");
    }
  }

  /** Loads classes by name. */
  static final class LoadsClassesByName {
    void load(ClassLoader loader) throws ClassNotFoundException {
      Class.forName("mock.Name");
      Class.forName("mock.Name", false, loader);
    }
  }

  /** Ends the JVM through {@code Runtime}. */
  static final class RuntimeExits {
    void exit() {
      Runtime.getRuntime().exit(1);
    }
  }
}
