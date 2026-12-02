package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs {@code NsisFiles.java} with the source launcher on a small bundle tree. */
class NsisFilesTest {
  private static final long BOUND_SECONDS = 60;

  @TempDir Path temp;

  @Test
  void ownedNameMatchesEachTopLevelEntryOnce() throws Exception {
    String nsh = generate();
    int start = nsh.indexOf("!macro QLOGG_OWNED_NAME\n");
    assertTrue(start >= 0, nsh);
    String expected =
        "!macro QLOGG_OWNED_NAME\n"
            + "  StrCpy $R1 0\n"
            + owned("$$mock.txt")
            + owned("lib")
            + owned("qlogg.exe")
            + owned("runtime")
            + "!macroend\n";
    assertEquals(expected, nsh.substring(start));
  }

  @Test
  void uninstallListDeletesEachFileThenEachFolderDeepestFirstWithRebootFallback() throws Exception {
    String nsh = generate();
    int start = nsh.indexOf("!macro QLOGG_UNINSTALL_FILES\n");
    assertTrue(start >= 0, nsh);
    String expected =
        "!macro QLOGG_UNINSTALL_FILES\n"
            + "  Delete /REBOOTOK \"$INSTDIR\\$$mock.txt\"\n"
            + "  Delete /REBOOTOK \"$INSTDIR\\lib\\qlogg.jar\"\n"
            + "  Delete /REBOOTOK \"$INSTDIR\\qlogg.exe\"\n"
            + "  Delete /REBOOTOK \"$INSTDIR\\runtime\\bin\\java.exe\"\n"
            + "  RMDir /REBOOTOK \"$INSTDIR\\runtime\\bin\"\n"
            + "  RMDir /REBOOTOK \"$INSTDIR\\runtime\"\n"
            + "  RMDir /REBOOTOK \"$INSTDIR\\lib\"\n"
            + "!macroend\n";
    assertEquals(expected, nsh.substring(start, nsh.indexOf("!macroend\n", start) + 10));
  }

  @Test
  void findHeldCallsTheFunctionForEachFileByRelativePath() throws Exception {
    String nsh = generate();
    int start = nsh.indexOf("!macro QLOGG_FIND_HELD FUNC\n");
    assertTrue(start >= 0, nsh);
    String expected =
        "!macro QLOGG_FIND_HELD FUNC\n"
            + held("$$mock.txt")
            + held("lib\\qlogg.jar")
            + held("qlogg.exe")
            + held("runtime\\bin\\java.exe")
            + "!macroend\n";
    assertEquals(expected, nsh.substring(start, nsh.indexOf("!macroend\n", start) + 10));
  }

  /** Runs NsisFiles on a mock bundle tree and returns the include it writes. */
  private String generate() throws Exception {
    Path bundle = Files.createDirectory(temp.resolve("bundle"));
    Files.createDirectories(bundle.resolve("runtime").resolve("bin"));
    Files.writeString(bundle.resolve("runtime").resolve("bin").resolve("java.exe"), "mock");
    Files.createDirectory(bundle.resolve("lib"));
    Files.writeString(bundle.resolve("lib").resolve("qlogg.jar"), "mock");
    Files.writeString(bundle.resolve("qlogg.exe"), "mock");
    Files.writeString(bundle.resolve("$mock.txt"), "mock");
    Path out = temp.resolve("files.nsh");

    List<String> command = new ArrayList<String>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add(Path.of("src", "build", "NsisFiles.java").toString());
    command.add(bundle.toString());
    command.add(out.toString());
    File log = temp.resolve("nsisfiles.log").toFile();
    Process process =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start();
    assertTrue(process.waitFor(BOUND_SECONDS, TimeUnit.SECONDS), command.toString());
    assertEquals(0, process.exitValue(), Files.readString(log.toPath()));
    return Files.readString(out, StandardCharsets.UTF_8);
  }

  private static String held(String path) {
    return "  Push \"" + path + "\"\n" + "  Call ${FUNC}\n";
  }

  private static String owned(String name) {
    return "  ${If} $R0 == \"" + name + "\"\n" + "    StrCpy $R1 1\n" + "  ${EndIf}\n";
  }
}
