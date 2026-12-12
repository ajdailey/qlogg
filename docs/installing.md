# Installing

Install detail behind the commands in the [README](../README.md#installing):
each download, the Windows setup, silent setup and its exit codes, the
Homebrew trust and switching package repositories.

## Downloads

| Download | Installs |
|---|---|
| `.deb` (Debian, Ubuntu), `.rpm` (Fedora, RHEL) | `/opt/qlogg`, `/usr/bin/qlogg`, a desktop entry with the icon at every size, and Open With for text and log files. Needs GTK 3: `libgtk-3-0t64` or `libgtk-3-0`, or `gtk3`. Removing the package removes them and keeps the settings in `~/.config/qlogg` |
| `-setup.exe`, for all users | `C:\Program Files\QLogg`, or another folder under Program Files; Windows asks for administrator approval when Next leaves the type page |
| `-setup.exe`, for me only | `%LOCALAPPDATA%\Programs\QLogg` |
| `-setup.exe`, portable | A folder you choose and can write to, outside Program Files and Windows, with `portable.txt`, so the settings stay in that folder. Nothing is registered with Windows; delete the folder to remove it |
| `.dmg` (macOS) | Open it and drag `QLogg.app` onto the `Applications` link beside it. Delete `/Applications/QLogg.app` to remove it; the settings stay in `~/Library/Application Support/QLogg`. For `qlogg` on the command line: `sudo ln -s /Applications/QLogg.app/Contents/Resources/bin/qlogg /usr/local/bin/qlogg` |

## Windows setup

- The all-users and current-user installs add a Start menu shortcut, Open
  With for `.log` and `.txt` (never the default program), an Installed apps
  entry, Open in QLogg on the Explorer right-click menu of every file unless
  the components page clears it (on Windows 11 under Show more options), and
  a desktop shortcut when chosen on the finish page. Installed apps lists an
  all-users install as QLogg and a current-user install as QLogg (current
  user).
- Uninstalling removes them and keeps the settings in `%APPDATA%\QLogg`.
- Running setup again upgrades in place, release candidates included; over a
  portable folder it keeps `portable.txt` and the settings.
- A regular install refuses a folder holding `portable.txt` or `qlogg.conf`.
- Every choice refuses a folder whose path holds characters outside the
  Windows code page for non-Unicode programs, such as a profile folder with a
  Japanese user name on an English system, because QLogg cannot start from
  it.
- Setup starts without administrator rights, and per-user and portable
  installs never ask for them. The finish page starts QLogg as the signed-in
  user, without administrator rights.
- The Windows zips hold `register-associations.cmd`: it adds Open With for
  `.log` and `.txt` and Open in QLogg for the current user (`HKCU` only), and
  `register-associations /u` removes them, with the `*\shell` and `*` keys
  when nothing else is under them.

The pages are shown in the [user guide](user-guide.md#installing); how setup
works is in [Windows setup](../qlogg-dist/docs/windows-setup.md).

## Silent setup

Silent setup takes `/S` and these switches:

| Switch | Effect |
|---|---|
| `/MACHINE`, `/USER`, `/PORTABLE` | Install type. `/MACHINE` needs an elevated caller, such as an administrator command prompt, and a folder under Program Files |
| `/DESKTOP` | Desktop shortcut; ignored for portable |
| `/NOEXPLORERMENU` | Leaves out Open in QLogg |
| `/D=<folder>` | Install folder; last and unquoted |

`/S` alone installs for the current user, or upgrades the all-users install
when the caller is elevated and one exists. Silent setup never starts QLogg.
`"<folder>\uninstall.exe" /S` uninstalls silently, with the same rule for an
all-users install.

Silent setup and the silent uninstaller exit with a status and the reason on
standard error, without a UAC prompt:

| Exit | Cause |
|---|---|
| 2 | The folder is refused, including an all-users folder outside Program Files or an existing all-users install outside it |
| 3 | Current user only: Windows gives the account no `%LOCALAPPDATA%` |
| 5 | `/MACHINE` from a caller that is not elevated |
| 6 | The folder holds characters outside the code page |
| 7 | QLogg runs from the folder; nothing changed |
| 8 | Another program holds open a file setup or the uninstaller would change; nothing changed |

`uninstall.exe` returns 7 or 8 only when run as
`"<folder>\uninstall.exe" /S _?=<folder>`.

## Package repository

Each testing file is saved under the release file's local name, so running
one command replaces the other's repository. After a switch back to
releases, an installed release candidate stays until the next release
upgrades it. To remove the repository, remove `qlogg`, then delete
`/etc/apt/sources.list.d/ajdailey.sources` and
`/etc/apt/keyrings/ajdailey-packages.asc`, or `/etc/yum.repos.d/ajdailey.repo`.

## Homebrew

Releases:

```sh
brew tap ajdailey/tap && brew trust ajdailey/tap
brew install --cask ajdailey/tap/qlogg
```

Release candidates and releases:

```sh
brew tap ajdailey/tap && brew trust ajdailey/tap
brew install --cask ajdailey/tap/qlogg@beta
```

Homebrew 7 loads a cask from a tap outside Homebrew only once it is trusted:
`brew install --cask` with the full name trusts that one cask, and `brew trust
ajdailey/tap` trusts every cask in the tap. Each cask links `qlogg` on the path
to `QLogg.app/Contents/Resources/bin/qlogg`, a script that runs the app. The
two casks conflict, and `brew uninstall --zap --cask qlogg` (or `qlogg@beta`)
removes the app and its settings.

## Package versions

Package versions replace `-` with `~`, so `0.2.0-rc1` is `0.2.0~rc1` and sorts
before `0.2.0`.
