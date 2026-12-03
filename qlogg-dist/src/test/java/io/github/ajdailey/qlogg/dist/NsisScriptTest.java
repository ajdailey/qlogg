package io.github.ajdailey.qlogg.dist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Checks the text of {@code src/windows/qlogg.nsi} where no Windows host runs the setup. */
class NsisScriptTest {
  private static final Path SCRIPT = Path.of("src", "windows", "qlogg.nsi");
  private static final Path CHECK = Path.of("..", ".github", "scripts", "check-installer.ps1");

  @Test
  void checkDirRunsTheProgramFilesCheckForAnAllUsersInstall() throws Exception {
    String body = between(read(SCRIPT), "Function CheckDir\n", "FunctionEnd\n");
    assertTrue(
        body.contains("  ${If} $Mode == machine\n    Call CheckProgramFiles\n"),
        "CheckDir:\n" + body);
  }

  @Test
  void installSectionRunsTheProgramFilesCheckBeforeWriting() throws Exception {
    String body = between(read(SCRIPT), "Section \"-QLogg\"\n", "SectionEnd\n");
    int check = body.indexOf("Call CheckProgramFiles\n");
    assertTrue(check >= 0, "Section -QLogg:\n" + body);
    String before = body.substring(0, check);
    assertTrue(!before.contains("Write") && !before.contains("File "), before);
  }

  @Test
  void installerCheckExpectsTheScriptsExitCode() throws Exception {
    String define = match(read(SCRIPT), "(?m)^!define OUTSIDE_PROGRAM_FILES_EXIT (\\d+)$");
    String expected = match(read(CHECK), "(?m)^\\$outsideProgramFilesExit = (\\d+)$");
    assertEquals(define, expected);
  }

  private static String read(Path path) throws Exception {
    return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  private static String between(String text, String start, String end) {
    int from = text.indexOf(start);
    assertTrue(from >= 0, start);
    int to = text.indexOf(end, from);
    assertTrue(to > from, end);
    return text.substring(from, to);
  }

  private static String match(String text, String regex) {
    Matcher matcher = Pattern.compile(regex).matcher(text);
    assertTrue(matcher.find(), regex);
    return matcher.group(1);
  }
}
