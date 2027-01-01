# qlogg-bootstrap

The entry point of the universal `qlogg.jar`. It depends on the JDK only and
loads every other QLogg class, and SWT, through its own class loader.

---

## Map

| Class | Role |
|---|---|
| `Main` | Java 8 entry point and version check |
| `Boot` | Startup sequence |
| `Target` | `os.name` and `os.arch` to a target; the only bootstrap reader of `os.name` |
| `BootIndex` | `META-INF/qlogg/index.properties` |
| `Natives`, `NativesLocation` | Native library verification and extraction |
| `NestedJarClassLoader` | Classes and resources from nested jars |
| `MacRelaunch` | Relaunch with `-XstartOnFirstThread` |
| `SystemRequirements` | Platform checks before SWT loads: `LinuxSystemRequirements`, `WindowsSystemRequirements`, `MacSystemRequirements` |
| `CmdArguments` | The arguments `qlogg.cmd` passes in `QLOGG_CMDLINE` |

## Startup

`Main` is compiled for Java 8 so an older runtime prints
`QLogg requires Java 21 or later; <java.home> is Java <version>.` and exits 2
instead of failing with `UnsupportedClassVersionError`. It reaches `Boot`
through reflection, because a Java 8 compilation cannot link to Java 21
bytecode. Under `qlogg.cmd` (`-Dqlogg.launcher=cmd` and no arguments)
`Boot.start` takes the arguments from `QLOGG_CMDLINE`, split by the C runtime
rules (`CmdArguments`), and every later step and the launcher see those. It
then:

1. Maps `os.name` and `os.arch` to a `Target` (`Target.current`); any other
   platform prints one line and exits 2. `NativesLocation` and `MacRelaunch`
   branch on that `Target`.
2. Checks the target's `SystemRequirements` (`SystemRequirements.of`).
   Its `report` also shows a failure of step 4
   ([Start failure reports](#start-failure-reports)).
   `WindowsSystemRequirements` and `MacSystemRequirements` check nothing.
   `LinuxSystemRequirements` requires glibc 2.34, the floor of the SWT
   natives:
   - It reads `getconf GNU_LIBC_VERSION`, bounded at 5 seconds. No `getconf`,
     or output other than `glibc <major>.<minor>`, as on musl, passes.
   - Below 2.34 it prints `QLogg needs glibc 2.34 or later (Ubuntu 22.04,
     Debian 12, RHEL 9 or newer). This system has glibc <major>.<minor>.`
     and exits 5.
   - No command runs through a shell.

   `src/bin/qlogg` in qlogg-dist makes the same check; change both together.
3. On macOS without `-XstartOnFirstThread`, relaunches (`MacRelaunch`).
4. Reads `META-INF/qlogg/index.properties` and prepares the natives
   (`Natives`).
5. Sets `swt.library.path` and `qlogg.home`, builds a `NestedJarClassLoader`
   over the target's SWT fragment and the application jars, makes it the
   context class loader, and runs `io.github.ajdailey.qlogg.launcher.Main`.

`Boot` locates `qlogg.jar` through its own code source and never reads
`java.class.path`, so it runs under any class loader over the jar: the
application class loader under `java -jar` and `qlogg.cmd`, and the
`URLClassLoader` that `qlogg.exe` builds. `qlogg.home` is the parent of `lib/`
when the jar sits in one, else the jar's directory. Exit status 3 means the
natives could not be prepared.

## Start failure reports

`SystemRequirements.report` shows a failed requirement (exit 5) or natives that
cannot be prepared (exit 3) before SWT is there to show anything. Every
platform writes the message to standard error.

| Platform | Dialog |
|---|---|
| Linux | The first of `zenity`, `kdialog` and `xmessage` that starts, each given the text so that a path shows as written, when `DISPLAY` or `WAYLAND_DISPLAY` is set; the exit does not wait for it |
| Windows | A message box, not from a terminal (`LaunchTerminal`) and not with `CI` set; the exit waits until the user closes it. javaw and `qlogg.exe` have no console, so without the box the start ends with no sign. `WindowsMessageBox` uses `java.lang.foreign` by reflection: the API is a preview in Java 21 |
| macOS | None |

## Universal jar

| Entry | Contents |
|---|---|
| `io/github/ajdailey/qlogg/bootstrap/` | This module |
| `META-INF/qlogg/index.properties` | `swt.version`, `lib` (nested jar names), `natives.<target>` (library names) |
| `META-INF/qlogg/lib/*.jar` | Application jars, slf4j-api, slf4j-jdk14 |
| `META-INF/qlogg/swt/<target>.jar` | The six SWT fragments, unmodified |
| `META-INF/qlogg/natives/<target>/<library>.sha256` | SHA-256 of each native, hex |
| `META-INF/LICENSE`, `NOTICE`, `THIRD-PARTY.txt` | License notices |

Every name in the index must match `[A-Za-z0-9._-]+`; the bootstrap refuses
the jar otherwise.

## Nested-jar class loader

`NestedJarClassLoader` reads classes and resources from nested jars in place
through the JDK zip file system (`jdk.zipfs`); nothing is extracted to disk.
`URLClassLoader` cannot do this: a `jar:` URL cannot name an entry inside a
nested jar. The parent is the platform class loader, so no QLogg or SWT class
is visible through the application class loader.

- Resources resolve to `qlogg-nested:` URLs. SWT calls `getResource` on its own
  classes while loading natives and fails without one.
- `findResources` returns every root's match, which `ServiceLoader` needs for
  the SLF4J provider.
- The loader is the main thread's context class loader. `LogManager` loads the
  launcher's `RetainingLogManager` through it after the application class
  loader fails.
- The zip file systems must stay open for the life of the process.

## Natives

The OS loads a native library only from a file. The bootstrap supplies
`swt.library.path` with every library in place, so SWT never extracts one
itself (its own extraction runs `chmod` through `Runtime.exec`).

| Case | Directory | Action |
|---|---|---|
| Universal zip: `<qlogg.home>/lib/swt/<target>/` exists | `<qlogg.home>/lib/swt/<target>/` | Verify; never write |
| Linux or Windows bundle: `<qlogg.home>/lib/swt/` exists and holds no target's folder | `<qlogg.home>/lib/swt/` | Verify; never write |
| Linux | `${XDG_CACHE_HOME:-~/.cache}/qlogg/swt/<swt version>-<target>/` | Verify; extract when missing or mismatched |
| Windows | `%LOCALAPPDATA%\QLogg\cache\swt\<swt version>-<target>\` | Verify; extract |
| macOS | `~/Library/Caches/io.github.ajdailey.qlogg/swt/<swt version>-<target>/` | Verify; extract |

The per-user cache serves the jar without its `lib/swt` and the macOS app. It
must allow executing files: on a file system mounted `noexec` the system refuses
to load a library. `XDG_CACHE_HOME` moves it on Linux. Natives never go into the
settings folder: another account may be able to write a `--settings` or portable
folder, and could then replace a library between its check and its load.

A `--settings` value that cannot be a folder exits 1 before any natives are
prepared, with the launcher's line: `qlogg: --settings is not a valid path` and
`Try 'qlogg --help'.` for an empty value or one that is not a path, else
`qlogg: --settings: <reason>`, such as `<path> is not a folder`.

Every start checks the SHA-256 of every library against the jar's digest.
Extraction creates the directory owner-only (POSIX `rwx------`) or sets an
existing one owner-only, writes to a temp file in it, checks the digest, then
moves it into place with `ATOMIC_MOVE`. A failed move over a matching library
counts as success, because on Windows a second first start cannot replace a
library the first has loaded. A library that still mismatches after one
extraction, or any mismatch in a bundle, prints `SWT native <name> in <dir>
does not match this QLogg build.` and exits 3.

## macOS relaunch

SWT on macOS must create its Display on the process main thread, which needs
`-XstartOnFirstThread`. The JDK launcher sets
`JAVA_STARTED_ON_FIRST_THREAD_<pid>=1` with the flag. Without it, the
bootstrap runs this JVM's own binary again with `-XstartOnFirstThread
--enable-native-access=ALL-UNNAMED -Dqlogg.relaunched=true
-Dqlogg.terminal=<true|false> -jar <qlogg.jar>`
and the original arguments as separate list elements, without a shell, and
exits with the child's status. A relaunched process that is still off the main thread prints
`QLogg could not start on the macOS main thread.` and exits 2. JVM options of
the first process are not carried over.

The child ends with the parent:

| Parent ends by | Child |
|---|---|
| SIGTERM or SIGINT | The parent's shutdown hook, registered before the child starts, sends the child SIGTERM and waits up to 5 s for it |
| SIGKILL or a crash | The child's standard input, a pipe the parent holds and never writes, reaches end of file; a daemon thread in the child then exits 143, running the shutdown hooks |

The child's standard input is never the terminal, so the parent passes its own
answer in `qlogg.terminal`: the property when set, else whether
`System.console()` is present. The launcher reads it to decide whether a start
failure also shows a message box. Standard output and error are inherited.

## Testing

| Class | Covers |
|---|---|
| `MainTest` | `Main` is Java 8 bytecode and accepts Java 21 and later only; one test runs it under the Java 8 binary `-Dqlogg.test.java8=<path to java>` names and skips without it |
| `SystemRequirementsTest` | The macOS and Windows failure reports, with no box from a terminal or under `CI`; the message box text |
| `LinuxSystemRequirementsTest` | The glibc check, its message, and the dialog order |
| `BootTest` | `--settings` found and its folder created owner-only, the reason a natives failure shows, the natives location, never the settings folder, and the macOS relaunch decision and command |
| `CmdArgumentsTest` | The C runtime's splitting rules, and `QLOGG_CMDLINE` read only under `qlogg.cmd` with no arguments |
| `RelaunchTest` | The relaunched child ends when its parent is stopped or killed |
| `ChildStopTest` | A stop during a child's start stops the child |
| `TargetTest` | The supported `os.name` and `os.arch` pairs |
| `NativesTest` | Extraction and verification: a tampered library is extracted again, a bundle directory is never written, no name leaves the directory; a link to a matching library is refused |
| `NestedJarClassLoaderTest` | Classes and resources from nested jars |
| `BootstrapArchitectureTest` | The module depends on the JDK only, process creation only in `MacRelaunch` and `LinuxSystemRequirements`, `System.exit` only in `Main`, `Runtime.exit` only in `MacRelaunch`'s parent watch, the string `os.name` only in `Target`, `Class.forName` only in `Main`, `Boot` and `WindowsMessageBox` (the last three shown to fail on `archfixture.BootViolations`) |
