# Maintaining adb-doctor

## Layout

```text
adb-doctor.sh           the terminal tool (macOS): every check and fix in bash
tests/run.sh            scenario tests for the script, using tests/fake-adb (no real adb or phone needed)
plugin/                 Android Studio plugin (IntelliJ Platform Gradle Plugin 2.x, Kotlin), macOS/Windows/Linux
  engine/Doctor.kt      the plugin's engine: the same checks as the script, in Kotlin
  engine/HostOs.kt      what differs per OS (MacHost, WindowsHost, LinuxHost): adb location, Bonjour, firewall, permission
  engine/Adb.kt         runs adb and other programs with a timeout
  engine/DoctorEngine   runs Doctor commands on a background thread for the panel
  engine/               DoctorEvent (what the doctor found), DoctorReport (folds it into step state), ProblemReport
  ui/                   DoctorPanel (side panel), PairCard, ReportDialog, Widgets
  DoctorToolWindow.kt   tool window factory and Tools menu actions
docs/PROTOCOL.md        the script's --machine format (the same events Doctor emits)
CHANGELOG.md            release notes. The plugin shows its version's section in Settings › Plugins.
```

There are two engines with the same checks, in the same order and with the same wording: the bash script for the
terminal and `Doctor.kt` for the plugin, which has to run on Windows too. **Change both together.** Anything that
differs per OS goes in `HostOs.kt`, never in `Doctor.kt`.

## Day to day

```bash
tests/run.sh
```

```bash
cd plugin && ./gradlew test buildPlugin
```

```bash
cd plugin && ./gradlew runIde
```

The first command runs the script scenarios (about a minute; no phone needed). The second runs the unit tests and
builds the zip into `plugin/build/distributions/`. The third opens a sandboxed Studio with the plugin, leaving your
installed Studio untouched.

`JAVA_HOME` must be a JDK that can read your Studio's class files. Studio 2026.x needs Java 25, so use Studio's own
JBR: `export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. With no local Studio
(CI), the build downloads IntelliJ IDEA `platformVersion` from `plugin/gradle.properties`.

## Adding or changing a check

1. Change the script. Use `step <id> "<title>"` for a new step, and `ok`, `bad`, `warn`, `info`, `fixed`, `next` for
   findings. Use `action <kind> <arg>` for anything the user must do or confirm.
2. Make the same change in `Doctor.kt` (`r.step`, `r.ok`, `r.bad`, … `r.action`). If it depends on the OS, add a
   method to `HostOs` and implement it for all three.
3. For a new step, add it to `StepCatalog` in `DoctorReport.kt`, in the same position. `catalogMatchesTheScript`
   fails until you do.
4. For a new action kind, add it to `ActionKind` and give it a button in `DoctorPanel.fixRow` (settings pages go
   through `HostOs.settingsFix` and `openSettings`), then document it in `docs/PROTOCOL.md`.
5. Add a scenario to `tests/run.sh` and to `DoctorTest`. Extend `tests/fake-adb` or `DoctorTest.FakeAdb` if adb
   needs to answer something new. CI runs `DoctorTest` on Windows, macOS and Linux.
6. To see what the real OS checks find on your machine (read-only):
   `./gradlew test --tests '*HostSmokeTest*' -Psmoke --rerun-tasks`.
7. Add a line under `## [Unreleased]` in `CHANGELOG.md`.

**Rules:**
- Never put the pairing code in an argument, a log, or a file.
- Anything that disrupts other adb users (restarting the server, `adb tcpip`) is either behind `--fix` or behind a
  button that asks first.

## Releasing

1. Bump `pluginVersion` in `plugin/gradle.properties` and `VERSION` in `adb-doctor.sh`. Use semver: a new check or
   button is minor, a fix is patch.
2. Rename `## [Unreleased]` in `CHANGELOG.md` to `## [x.y.z] - YYYY-MM-DD`, add a new empty Unreleased section, and
   update the links at the bottom.
3. Commit, then tag and push:

   ```bash
   git tag vX.Y.Z && git push origin main vX.Y.Z
   ```

   The Release workflow tests, builds, and attaches the zip and the script to a GitHub release, with that version's
   changelog as the notes.
4. To update Studio, use Settings › Plugins › ⚙ › Install Plugin from Disk… and pick the new zip.

## Compatibility

- `pluginSinceBuild` (243, Studio 2024.3) is the oldest IDE the plugin declares. There is no upper bound, so new
  Studio versions keep it enabled.
- CI runs the JetBrains Plugin Verifier (`./gradlew verifyPlugin`) against recommended IDEs. Watch it for
  deprecated or removed APIs after each Studio release.
- The plugin uses only the platform module (no Android plugin APIs), so Studio updates rarely break it.
