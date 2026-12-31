# Installing

Install folders, silent setup and its exit codes, package repository channels
and Homebrew casks. The interactive install on each platform is in the
[user guide](user-guide.md#install-qlogg).

Releases, release candidates and the `continuous` build are signed: the
Windows executables and setups with Authenticode, and the macOS apps and disk
images with Developer ID and notarized by Apple. Every downloaded file
installs without a network connection, a Linux package only where GTK 3 is
installed already; the package repository and Homebrew use the network.

## Install folders

| Download | Installs |
|---|---|
| `.deb` (Debian, Ubuntu), `.rpm` (Fedora, RHEL) | `/opt/qlogg`, `/usr/bin/qlogg`, a desktop entry with the icon at every size, and **Open With** for text and log files. Requires glibc 2.34 or later (Ubuntu 22.04, Debian 12, RHEL 9, Fedora 35 or newer) and GTK 3: `libc6 (>= 2.34)` and `libgtk-3-0t64` or `libgtk-3-0`, or `glibc >= 2.34` and `gtk3` |
| `-setup.exe`, for all users | `C:\Program Files\QLogg`, or another folder under Program Files |
| `-setup.exe`, for me only | `%LOCALAPPDATA%\Programs\QLogg` |
| `-setup.exe`, portable | A folder you choose outside Program Files and Windows, with `portable.txt`, so the settings stay in that folder. Nothing is registered with Windows. Choose a folder only your account can write to; in any other folder QLogg logs a warning at each start |
| `.dmg` (macOS) | `/Applications/QLogg.app`, dragged there from the disk image |

Uninstalling keeps the settings: `%APPDATA%\QLogg` on Windows,
`~/.config/qlogg` on Linux, `~/Library/Application Support/QLogg` on macOS.
A portable folder holds its settings, so deleting it removes them too. If you
ran `register-associations.cmd` in it, run `register-associations /u` before
you delete the folder.

## Windows setup rules

- Setup starts without administrator rights. An install for all users asks for
  administrator approval when **Next** leaves the **Installation Type** page;
  an install for me only or a portable install never asks. The finish page
  starts QLogg without administrator rights.
- The all-users and current-user installs add a Start menu shortcut,
  **Open With** for `.log` and `.txt`, an **Installed apps** entry,
  **Open in QLogg** on the right-click menu of every file unless
  **Add to Explorer right-click menu** is cleared (on Windows 11 under
  **Show more options**), and a desktop shortcut when
  **Create a desktop shortcut** is selected. They never make QLogg the default
  program.
- **Installed apps** lists an all-users install as **QLogg** and a
  current-user install as **QLogg (current user)**.
- Running setup again upgrades in place, release candidates included. Over a
  portable folder it keeps `portable.txt` and the settings.
- A regular install refuses a folder that holds `portable.txt` or
  `qlogg.conf`.
- Every install type refuses a folder whose path holds characters outside the
  Windows code page for non-Unicode programs, such as a profile folder with a
  Japanese user name on an English system, because QLogg cannot start from
  it.
- The Windows zips hold `register-associations.cmd`. It adds **Open With** for
  `.log` and `.txt` and **Open in QLogg** for the current user only (`HKCU`).
  `register-associations /u` removes them.

## Silent setup

Run setup with `/S` and these switches:

| Switch | Effect |
|---|---|
| `/MACHINE`, `/USER`, `/PORTABLE` | Install type. `/MACHINE` requires an administrator command prompt and a folder under Program Files |
| `/DESKTOP` | Desktop shortcut; ignored for portable |
| `/NOEXPLORERMENU` | Leaves out **Open in QLogg** |
| `/D=<folder>` | Install folder; must come last and be unquoted |

For example, from an administrator command prompt:

```text
qlogg-<version>-windows-x86_64-setup.exe /S /MACHINE /DESKTOP
```

- `/S` alone installs for the current user, or upgrades the all-users install
  when run with administrator rights and one exists.
- Silent setup never starts QLogg.
- `"<folder>\uninstall.exe" /S` uninstalls silently. For an all-users install,
  run it from an administrator command prompt.

Silent setup and the silent uninstaller show no UAC prompt. They exit with a
status and write the reason to standard error:

| Exit | Cause |
|---|---|
| 0 | Success |
| 2 | The folder is refused, including an all-users folder outside Program Files or an existing all-users install outside it |
| 3 | Current user only: Windows gives the account no `%LOCALAPPDATA%` |
| 5 | `/MACHINE` without administrator rights, or an all-users uninstall without them |
| 6 | The folder holds characters outside the code page |
| 7 | QLogg runs from the folder; nothing changed |
| 8 | Another program holds open a file that setup or the uninstaller would change; nothing changed |

`uninstall.exe` returns 5, 7 or 8 only when run as
`"<folder>\uninstall.exe" /S _?=<folder>`, which leaves `uninstall.exe` and the
folder in place.

## Package repository channels

| Channel | Debian and Ubuntu file | Fedora and RHEL file |
|---|---|---|
| Releases | `ajdailey.sources` | `ajdailey.repo` |
| Release candidates and releases | `ajdailey-testing.sources` | `ajdailey-testing.repo` |

The install commands are in the user guide. Each testing file is saved under
the release file's local name, so installing one channel's file replaces the
other's. After a switch back to releases, an installed release candidate stays
until the next release upgrades it.

To remove the repository:

1. Remove QLogg: `sudo apt remove qlogg` or `sudo dnf remove qlogg`.
2. Debian and Ubuntu: delete `/etc/apt/sources.list.d/ajdailey.sources` and
   `/etc/apt/keyrings/ajdailey-packages.asc`. Fedora and RHEL: delete
   `/etc/yum.repos.d/ajdailey.repo`. QCaret comes from the same repository, so
   it gets no updates either once these files are gone.

Package versions replace `-` with `~`, so `0.2.0-rc1` is `0.2.0~rc1` and sorts
before `0.2.0`.

## Homebrew casks

| Cask | Installs |
|---|---|
| `ajdailey/tap/qlogg` | Releases |
| `ajdailey/tap/qlogg@beta` | Release candidates and releases |

```sh
brew tap ajdailey/tap && brew trust ajdailey/tap
brew install --cask ajdailey/tap/qlogg
```

- Homebrew 7 loads a cask from a tap outside Homebrew only once it is trusted.
  `brew install --cask` with the full name trusts that one cask, and
  `brew trust ajdailey/tap` trusts every cask in the tap, so that
  `brew upgrade` upgrades QLogg.
- Each cask links `qlogg` on the path to
  `QLogg.app/Contents/Resources/bin/qlogg`, a script that runs the app.
- The two casks conflict; uninstall one before installing the other.
- To remove the app and its settings, run `brew uninstall --zap --cask qlogg`
  (or `qlogg@beta`).
