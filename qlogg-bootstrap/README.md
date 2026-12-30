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
| `FolderCheck` | Whether the natives may go under a `--settings` or portable folder |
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
   `WindowsSystemRequirements` and `MacSystemRequirements` check nothing.
   `LinuxSystemRequirements` requires glibc 2.34, the floor of the SWT
   natives:
   - It reads `getconf GNU_LIBC_VERSION`, bounded at 5 seconds. No `getconf`,
     or output other than `glibc <major>.<minor>`, as on musl, passes.
   - Below 2.34 it prints `QLogg needs glibc 2.34 or later (Ubuntu 22.04,
     Debian 12, RHEL 9 or newer). This system has glibc <major>.<minor>.`,
     starts the first of `zenity`, `kdialog` and `xmessage` that starts, with
     the message, when `DISPLAY` or `WAYLAND_DISPLAY` is set, and exits 5
     without waiting for the dialog.
   - No command runs through a shell.
3. On macOS without `-XstartOnFirstThread`, relaunches (`MacRelaunch`).
4. Reads `META-INF/qlogg/index.properties` and builds a `NestedJarClassLoader`
   over the target's SWT fragment and the application jars.
5. Prepares the natives (`Natives`), checking a `--settings` or portable folder
   through the loader (`FolderCheck`).
6. Sets `swt.library.path` and `qlogg.home`, makes the loader the context class
   loader, and runs `io.github.ajdailey.qlogg.launcher.Main`.

`Boot` locates `qlogg.jar` through its own code source and never reads
`java.class.path`, so it runs under any class loader over the jar: the
application class loader under `java -jar` and `qlogg.cmd`, and the
`URLClassLoader` that `qlogg.exe` builds. `qlogg.home` is the parent of `lib/`
when the jar sits in one, else the jar's directory. Exit status 3 means the
natives could not be prepared.

## Universal jar

| Entry | Contents |
|---|---|
| `io/github/ajdailey/qlogg/bootstrap/` | This module |
| `META-INF/qlogg/index.properties` | `swt.version`, `lib` (nested jar names), `natives.<target>` (library names) |
| `META-INF/qlogg/lib/*.jar` | Application jars, slf4j-api, slf4j-jdk14 |
| `META-INF/qlogg/swt/<target>.jar` | The six SWT fragments, unmodified |
| `META-INF/qlogg/natives/<target>/<library>.sha256` | SHA-256 of each native, hex |

Every name in the index must match `[A-Za-z0-9._-]+`; the bootstrap refuses
the jar otherwise.

## Nested-jar class loader

`NestedJarClassLoader` reads classes and resources from nested jars in place
through the JDK zip file system (`jdk.zipfs`); nothing is extracted to disk.
`URLClassLoader` cannot do this: a `jar:` URL cannot name an entry inside a
nested jar. The parent is the platform class loader, so no QLogg or SWT class
is visible through the application class loader.

- Resources resolve to `qlogg-nested:` URLs. SWT calls `getResource` on its own
  classes while loading natives and throws `NullPointerException` without one.
- `findResources` returns every root's match, which `ServiceLoader` needs for
  the SLF4J provider.
- The loader is the main thread's context class loader. `LogManager` loads the
  launcher's `RetainingLogManager` through it after the application class
  loader fails.
- Each package is defined from its jar's manifest, so
  `Package.getImplementationVersion()` works for `-v`.
- The zip file systems stay open for the life of the process.

## Natives

The OS loads a native library only from a file. The bootstrap supplies
`swt.library.path` with every library in place, so SWT never extracts one
itself (its own extraction runs `chmod` through `Runtime.exec`).

| Case | Directory | Action |
|---|---|---|
| Linux or Windows bundle: `<qlogg.home>/lib/swt/` exists | `<qlogg.home>/lib/swt/` | Verify; never write |
| `--settings <dir>` | `<dir>/cache/swt/<swt version>-<target>/` | Verify; extract when missing or mismatched |
| Portable, settings in `<qlogg.home>` | `<qlogg.home>/cache/swt/<swt version>-<target>/` | Verify; extract |
| Portable, settings in `<qlogg.home>/bin` (Linux) | `<qlogg.home>/bin/cache/swt/<swt version>-<target>/` | Verify; extract |
| Linux | `${XDG_CACHE_HOME:-~/.cache}/qlogg/swt/<swt version>-<target>/` | Verify; extract |
| Windows | `%LOCALAPPDATA%\QLogg\cache\swt\<swt version>-<target>\` | Verify; extract |
| macOS | `~/Library/Caches/io.github.ajdailey.qlogg/swt/<swt version>-<target>/` | Verify; extract |

A `--settings` or portable folder that `SafePaths.settingsDirectory` in
`qlogg-core` refuses is passed over for the per-user cache in the last three
rows: an account that can change the folder could replace a library between its
check and its load. `FolderCheck.Core` calls that method by reflection, so the
launcher and the bootstrap run one check.

`NativesLocation` treats `portable.txt` and `qlogg.conf` alike; the portable
marker rule is in [Settings
directory](../qlogg-app/docs/settings.md#settings-directory).

A `--settings` value that cannot be a folder exits 1 before any natives are
prepared, with the launcher's line: `qlogg: --settings is not a valid path` and
`Try 'qlogg --help'.` for an empty value or one that is not a path, else
`qlogg: --settings: <reason>`, such as `<path> is not a folder`.

Every start checks the SHA-256 of every library against the jar's digest.
Extraction creates the directory owner-only (POSIX `rwx------`) or sets an
existing one owner-only, writes to a temp file in it, checks the digest, then
moves it into place with `ATOMIC_MOVE`. When the move fails and the name already holds a matching
library, extraction succeeds: on Windows, two first starts both extract, and
the second's replace fails while the first has the library loaded. A library
that still mismatches after one extraction, or any mismatch in a bundle, prints
`SWT native <name> in <dir> does not match this QLogg build.` and exits 3.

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
| SIGTERM or SIGINT | The parent's shutdown hook, registered before the child starts, sends the child SIGTERM and waits up to 5 s for it. A signal during the child's start stops the child once it has started; a signal before the start means no child starts |
| SIGKILL or a crash | The child's standard input, a pipe the parent holds and never writes, reaches end of file; a daemon thread in the child then exits 143, running the shutdown hooks |

The child's standard input is never the terminal, so the parent passes its own
answer in `qlogg.terminal`: the property when set, else whether
`System.console()` is present. The launcher reads it to decide whether a start
failure also shows a message box. Standard output and error are inherited.

## Testing

| Class | Covers |
|---|---|
| `MainTest` | Java 21 and later accepted, the message naming the running Java, `Main` compiled as Java 8 bytecode; `java8PrintsMessageAndExits2` runs `Main` under the Java 8 binary named by `-Dqlogg.test.java8=<path to java>` and is skipped without it |
| `SystemRequirementsTest` | One class chosen per target; the Windows and macOS classes pass and report nothing |
| `LinuxSystemRequirementsTest` | `getconf` output parsed or refused, the comparison with 2.34, the message, the dialog order and the display condition against recorded commands; on Linux, the real `getconf` and a missing program |
| `BootTest` | `--settings` found before `--`, `qlogg.home` as the parent of `lib/`, the settings directory created owner-only, an existing one keeping its mode or being a symbolic link, a file or empty `--settings` value printing the launcher's line, the natives location precedence with either portable marker, a relative `XDG_CACHE_HOME` ignored, a refused `--settings` or portable folder passed over for the per-user cache, the relaunch decision, each argument kept as one and `qlogg.terminal` passed |
| `CmdArgumentsTest` | Microsoft's examples of the C runtime rules, empty quoted arguments, wildcards and CJK passed unchanged, the variable read only under `qlogg.cmd` with no arguments |
| `RelaunchTest` | A relaunch parent killed with `Process.destroy` (SIGTERM; the child gone when the parent has exited) and `destroyForcibly` (SIGKILL; the child gone within a bound). On macOS the parent runs the real relaunch with `-XstartOnFirstThread` over a generated jar; elsewhere it runs the child through `MacRelaunch.run`. On Windows both kills end the parent without hooks, so both take the standard input path |
| `ChildStopTest` | A stop during a child's start, held until the stop waits on it, stops the child; a start after a stop starts nothing |
| `TargetTest` | Supported `os.name` and `os.arch` pairs, other pairs refused with a message naming both, `current` matching this JVM |
| `NativesTest` | Extraction into an owner-only directory, an existing cache directory set owner-only, a tampered library extracted again, a failed move over a matching library succeeding and over a mismatched one failing, a bundle directory verified and never written, names outside the directory refused |
| `NestedJarClassLoaderTest` | Classes and resources from nested jars |
| `BootstrapArchitectureTest` | The module depends on the JDK only, process creation only in `MacRelaunch` and `LinuxSystemRequirements`, `System.exit` only in `Main`, `Runtime.exit` only in `MacRelaunch`'s parent watch, the string `os.name` only in `Target` (the last two shown to fail on `archfixture.BootViolations`) |
