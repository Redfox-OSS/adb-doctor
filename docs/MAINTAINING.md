# Maintaining adb-doctor

## Layout

```text
adb-doctor.sh           the engine: every check and fix (terminal tool, and bundled into the plugin)
tests/run.sh            scenario tests for the script, using tests/fake-adb (no real adb or phone needed)
plugin/                 Android Studio plugin (IntelliJ Platform Gradle Plugin 2.x, Kotlin)
  engine/               DoctorEvent (parses --machine output), DoctorReport (folds it into step state), DoctorScript (runs it)
  ui/                   DoctorPanel (side panel), PairCard, Widgets
  DoctorToolWindow.kt   tool window factory and Tools menu actions
docs/PROTOCOL.md        the --machine format shared by the script and the plugin
CHANGELOG.md            release notes. The plugin shows its version's section in Settings › Plugins.
```

The plugin does no adb work itself. It runs the script and draws what the script reports, so a check is fixed once
and the terminal and the IDE stay identical.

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
2. For a new step, add it to `StepCatalog` in `DoctorReport.kt`, in the same position. `catalogMatchesTheScript`
   fails until you do.
3. For a new action kind, add it to `ActionKind` and give it a button in `DoctorPanel.fixRow`, then document it in
   `docs/PROTOCOL.md`. Older plugins ignore unknown kinds.
4. Add a scenario to `tests/run.sh`. Extend `tests/fake-adb` if adb needs to answer something new.
5. Add a line under `## [Unreleased]` in `CHANGELOG.md`.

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
