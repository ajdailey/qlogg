package io.github.ajdailey.qlogg.bootstrap;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.EvaluationResult;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BootstrapArchitectureTest {
  private static JavaClasses classes;

  @BeforeAll
  static void importClasses() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("io.github.ajdailey.qlogg.bootstrap");
  }

  @Test
  void dependsOnTheJdkOnly() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideOutsideOfPackages("io.github.ajdailey.qlogg.bootstrap", "java..")
        .check(classes);
  }

  @Test
  void onlyTheMacRelaunchAndLinuxRequirementsStartProcesses() {
    noClasses()
        .that()
        .doNotBelongToAnyOf(MacRelaunch.class, LinuxSystemRequirements.class)
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName(ProcessBuilder.class.getName())
        .orShould()
        .callMethod(Runtime.class, "exec", String.class)
        .check(classes);
  }

  @Test
  void onlyTheStartChainAndTheMessageBoxLoadClassesByName() {
    onlyTheStartChainAndTheMessageBoxLoadClassesByNameRule().check(classes);
  }

  @Test
  void classesByNameRuleFailsOnItsFixture() {
    assertFails(
        onlyTheStartChainAndTheMessageBoxLoadClassesByNameRule(),
        "LoadsClassesByName",
        "forName(java.lang.String)");
    assertFails(
        onlyTheStartChainAndTheMessageBoxLoadClassesByNameRule(),
        "LoadsClassesByName",
        "forName(java.lang.String, boolean, java.lang.ClassLoader)");
  }

  /** {@code Main} and {@code Boot} load the next class; the message box links native code. */
  private static ArchRule onlyTheStartChainAndTheMessageBoxLoadClassesByNameRule() {
    return noClasses()
        .that()
        .doNotBelongToAnyOf(Main.class, Boot.class, WindowsMessageBox.class)
        .should()
        .callMethod(Class.class, "forName", String.class)
        .orShould()
        .callMethod(Class.class, "forName", String.class, boolean.class, ClassLoader.class);
  }

  @Test
  void onlyMainExits() {
    noClasses()
        .that()
        .doNotHaveFullyQualifiedName(Main.class.getName())
        .should()
        .callMethod(System.class, "exit", int.class)
        .check(classes);
  }

  @Test
  void onlyTheParentWatchCallsRuntimeExit() {
    onlyTheParentWatchCallsRuntimeExitRule().check(classes);
  }

  @Test
  void runtimeExitRuleFailsOnItsFixture() {
    assertFails(onlyTheParentWatchCallsRuntimeExitRule(), "RuntimeExits", "Runtime.exit");
  }

  /**
   * {@code Runtime.exit} runs the shutdown hooks like {@code System.exit}; only the relaunched
   * child's parent watch in {@link MacRelaunch} calls it, since that child cannot reach {@link
   * Main}.
   */
  private static ArchRule onlyTheParentWatchCallsRuntimeExitRule() {
    return noClasses()
        .that()
        .doNotBelongToAnyOf(MacRelaunch.class)
        .should()
        .callMethod(Runtime.class, "exit", int.class);
  }

  // Operating system detection.

  @Test
  void osNameOnlyInTarget() {
    osNameOnlyInTargetRule().check(classes);
  }

  @Test
  void osNameRuleFailsOnItsFixture() {
    assertFails(osNameOnlyInTargetRule(), "ReadsOsName", "ReadsOsName holds \"os.name\"");
  }

  /** Checks a rule against one {@code BootViolations} class: the report holds the fragment. */
  private static void assertFails(ArchRule rule, final String fixture, String fragment) {
    JavaClasses imported =
        new ClassFileImporter()
            .withImportOption(
                new ImportOption() {
                  @Override
                  public boolean includes(Location location) {
                    return location.contains("/BootViolations$" + fixture + ".class");
                  }
                })
            .importPackages("io.github.ajdailey.qlogg.bootstrap.archfixture");
    EvaluationResult result = rule.evaluate(imported);
    String report = String.join("\n", result.getFailureReport().getDetails());
    assertTrue(result.hasViolation(), report);
    assertTrue(report.contains(fragment), report);
  }

  private static ArchRule osNameOnlyInTargetRule() {
    return noClasses()
        .that()
        .doNotHaveFullyQualifiedName(Target.class.getName())
        .should(holdTheString("os.name"));
  }

  /** Matches a class whose constant pool holds the text as a {@code CONSTANT_Utf8} entry. */
  private static ArchCondition<JavaClass> holdTheString(final String text) {
    byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
    final byte[] entry = new byte[utf8.length + 3];
    entry[0] = 1;
    entry[1] = (byte) (utf8.length >> 8);
    entry[2] = (byte) utf8.length;
    System.arraycopy(utf8, 0, entry, 3, utf8.length);
    return new ArchCondition<JavaClass>("hold the string \"" + text + "\"") {
      @Override
      public void check(JavaClass type, ConditionEvents events) {
        String file = type.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in =
            BootstrapArchitectureTest.class.getClassLoader().getResourceAsStream(file)) {
          if (in == null) {
            throw new AssertionError("No class file " + file);
          }
          bytes = in.readAllBytes();
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
        boolean holds = false;
        for (int i = 0; !holds && i + entry.length <= bytes.length; i++) {
          holds = Arrays.equals(bytes, i, i + entry.length, entry, 0, entry.length);
        }
        events.add(
            new SimpleConditionEvent(
                type,
                holds,
                type.getName() + (holds ? " holds" : " does not hold") + " \"" + text + "\""));
      }
    };
  }
}
