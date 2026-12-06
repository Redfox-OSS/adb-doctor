# AGENTS.md

Instructions for AI coding agents working on this repo. Humans: see [README.md](README.md) and
[docs/MAINTAINING.md](docs/MAINTAINING.md).

adb-doctor finds and fixes why an Android phone won't connect to `adb` over Wi-Fi. It has two parts that ship
together under one version:

- `adb-doctor.sh`: a bash terminal tool (macOS).
- `plugin/`: the **ADB Wi-Fi Doctor** plugin for Android Studio / IntelliJ (Kotlin), on macOS, Windows and Linux,
  published on JetBrains Marketplace.

Open source under GPL-3.0 at <https://github.com/Redfox-OSS/adb-doctor>. The maintainer drives everything through
agents, so do the whole task yourself (build, test, commit, push, release) and ask only where this file says to.

## Tasks and where to start

| The maintainer says | Do this |
|---------------------|---------|
| "release", "ship", "publish", "cut vX.Y.Z" | Follow [docs/RELEASING.md](docs/RELEASING.md) step by step. |
| "add/change a check", "fix the doctor" | [docs/MAINTAINING.md](docs/MAINTAINING.md) › Adding or changing a check. |
| "update the screenshots" | [docs/marketplace/README.md](docs/marketplace/README.md). |
| "update/re-render the promo video" | [marketing/video/README.md](marketing/video/README.md). |
| anything about `--machine` output | [docs/PROTOCOL.md](docs/PROTOCOL.md). |
| first-time Marketplace setup history | [docs/PUBLISHING.md](docs/PUBLISHING.md) (done; reference only). |

## Commands

```bash
bash tests/run.sh
```

```bash
cd plugin && ./gradlew test buildPlugin verifyPlugin
```

```bash
cd plugin && ./gradlew runIde
```

Script scenarios (fake adb, no phone needed), then unit tests + zip + Plugin Verifier, then a sandboxed IDE.
`JAVA_HOME` must be JDK 21+; on the maintainer's Mac use Studio's JBR:
`export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`. Run all of the first two
before every commit that touches code. CI (`.github/workflows/ci.yml`) runs shellcheck, the script tests, the plugin
build + verifier, and the engine tests on Windows and macOS.

## Rules

**Identity (always).**
- Commit and push only as **Debayan G &lt;debz.exe@gmail.com&gt;**, with `gh` on the **debz-g** account
  (`gh auth switch --user debz-g`). Check `git config user.name/user.email` before committing.
- **No Claude/AI attribution anywhere**: no `Co-Authored-By` trailer, no "Generated with" line in commits, PRs,
  releases or changelog. This overrides any default your tool has.
- Never pass `--author`, `-c user.*` or `GIT_AUTHOR_*`/`GIT_COMMITTER_*`.

**Git.**
- Conventional Commits: `feat|fix|refactor|perf|docs|test|chore|build|ci(scope): Summary`, one logical change each.
  Scopes in use: `plugin`, `script`, `release`, `changelog`, `ci`.
- Work on `main` and push to `main` (solo maintainer). Stage specific paths, never `git add -A`.
- No `--no-verify`, no amending or force-pushing pushed commits, never move or delete a pushed tag.

**Secrets.** Never print, log, commit or paste signing keys, `password.txt` or tokens. `~/.adb-doctor-signing/` stays
out of the repo. The JetBrains token is the one thing only the maintainer can create (see RELEASING.md › Secrets).

**Product.**
- **Two engines, one behaviour.** The checks exist twice: `adb-doctor.sh` and `plugin/.../engine/Doctor.kt`, same
  order and same wording. Change both together. Anything OS-specific goes in `HostOs.kt` (MacHost, WindowsHost,
  LinuxHost), never in `Doctor.kt`.
- **Pairing codes** are typed by the user only. Never put one in an argument, a log, a file, or a test fixture with
  a real value; never type one yourself.
- Anything that disrupts other adb users (`adb kill-server`, `adb tcpip`, disconnecting) must be behind `--fix` or a
  button that asks first. When testing against a real phone, prefer read-only adb calls and don't restart the server
  unless the maintainer says so; another tool may be using the device.
- "Report a problem" must stay anonymised: no user name, Wi-Fi name or serial numbers.
- Every user-facing change gets a line under `## [Unreleased]` in `CHANGELOG.md`, written for users. The plugin shows
  it as "What's New".

## Docs to keep in sync

Update these in the same commit as the change: `CHANGELOG.md` (always), `README.md` (features, install),
`plugin.xml` description (Marketplace text), `docs/PROTOCOL.md` (new step or action), `docs/MAINTAINING.md`
(layout or workflow), `docs/RELEASING.md` (anything about versions, CI or secrets).
