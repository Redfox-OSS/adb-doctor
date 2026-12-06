# Releasing adb-doctor

This is a runbook an AI agent (or a person) can follow end to end. When the maintainer says "release", "ship it",
"cut a release" or "publish a new version", do every step below in order. Stop and ask only where a step says so.

One release ships both parts with the same version:
- the **ADB Wi-Fi Doctor** plugin, published to JetBrains Marketplace (plugin `com.redfox.adbdoctor`, Marketplace id
  `37118`, <https://plugins.jetbrains.com/plugin/37118-adb-wi-fi-doctor>);
- the **adb-doctor.sh** terminal script, attached to the GitHub release.

Pushing a `vX.Y.Z` tag does the publishing: `.github/workflows/release.yml` tests, builds, verifies, signs, uploads
to Marketplace and creates the GitHub release. Nothing is uploaded by hand.

## 0. Pre-flight

Run from the repo root. All must pass before you change anything.

```bash
gh auth switch --user debz-g && gh auth status
```

```bash
git config user.name && git config user.email
```

- `gh` must be on the **debz-g** account; git identity must be **Debayan G &lt;debz.exe@gmail.com&gt;**. If either
  is wrong, stop and ask. Never commit as anyone else, and never add a `Co-Authored-By` or any AI credit line.

```bash
git switch main && git pull --ff-only && git status --short
```

- The tree must be clean (ignore untracked build output). If there are uncommitted changes, ask whether they belong
  in this release.

```bash
gh run list --branch main --workflow ci.yml --limit 1
```

- The latest CI run on `main` must be `success`. If it failed, fix that first (it is not part of the release).

```bash
gh secret list --repo Redfox-OSS/adb-doctor
```

- Must list `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD`, `PUBLISH_TOKEN`. If one is missing, see
  [Secrets](#secrets).

## 1. Pick the version

Read `## [Unreleased]` in `CHANGELOG.md`.

- Empty? There is nothing to release. Tell the maintainer and stop.
- Otherwise use semver against the last tag (`git describe --tags --abbrev=0`):
  - **major**: a removed feature, or a change that breaks the script's `--machine` output (`docs/PROTOCOL.md`);
  - **minor**: anything under `### Added` (a new check, button, OS);
  - **patch**: only `### Fixed` / small `### Changed`.
- If the maintainer named a version, use theirs. It must be higher than the last tag.

Check every merged change since the last tag has a changelog line:

```bash
git log --oneline "$(git describe --tags --abbrev=0)"..HEAD
```

Add missing user-facing lines under Unreleased (write them for users: what changed for them, not code details).

## 2. Bump

Replace `X.Y.Z` with the new version and today's date (`YYYY-MM-DD`):

1. `plugin/gradle.properties`: `pluginVersion=X.Y.Z`
2. `adb-doctor.sh`: `VERSION="X.Y.Z"`
3. `CHANGELOG.md`:
   - under `## [Unreleased]`, insert a blank line and `## [X.Y.Z] - YYYY-MM-DD` so Unreleased stays, empty, on top;
   - at the bottom, point `[Unreleased]` at `compare/vX.Y.Z...HEAD` and add
     `[X.Y.Z]: https://github.com/Redfox-OSS/adb-doctor/compare/vPREV...vX.Y.Z`.

Confirm nothing else holds the old version:

```bash
grep -rn "OLD.VERSION" --include='*.properties' --include='*.sh' --include='*.kts' --include='*.xml' . | grep -v /build/
```

## 3. Test locally

```bash
bash tests/run.sh
```

```bash
cd plugin && ./gradlew test buildPlugin verifyPlugin
```

All script scenarios and unit tests must pass and the verifier must say Compatible. `JAVA_HOME` must be a JDK 21+
(on the maintainer's Mac, Studio's JBR works:
`export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`). Fix failures before going on;
never tag a red build.

## 4. Commit, tag, push

Stage only the release files:

```bash
git add CHANGELOG.md adb-doctor.sh plugin/gradle.properties
```

```bash
git commit -m "chore(release): X.Y.Z" -m "One line on what this release brings."
```

```bash
git tag vX.Y.Z && git push origin main vX.Y.Z
```

No `--no-verify`, no amending, no force-push.

## 5. Watch the Release workflow

```bash
gh run list --workflow release.yml --limit 1
```

```bash
gh run watch <run-id> --exit-status
```

Then confirm each step ran (none skipped):

```bash
gh run view <run-id> --json jobs -q '.jobs[].steps[] | "\(.name): \(.conclusion)"'
```

`Sign` and `Publish to JetBrains Marketplace` must both be `success`. `skipped` means a secret is missing; see
[Secrets](#secrets) and [Recovery](#recovery).

## 6. Verify

GitHub release has the zips and the script:

```bash
gh release view vX.Y.Z --json url,assets -q '.url, .assets[].name'
```

Marketplace received the version (may show `approve: false` for a few hours while JetBrains reviews it):

```bash
curl -s https://plugins.jetbrains.com/api/plugins/37118/updates | head -c 400
```

## 7. Install in the maintainer's Studio (if they want it now)

```bash
ls -d "$HOME/Library/Application Support/Google/AndroidStudio"*/plugins
```

Pick the newest Studio folder, remove its `adb-wifi-doctor` folder, and unzip
`plugin/build/distributions/adb-wifi-doctor-X.Y.Z.zip` into that `plugins` folder. Tell the maintainer to restart
Studio. (Once the version is approved, Studio also offers it as a normal plugin update.)

## 8. Report

Tell the maintainer, briefly: the version, the GitHub release link, that Marketplace received it (and whether it is
approved yet), and anything you skipped or couldn't verify.

## Recovery

- **Tests or verifier fail in CI after the tag is pushed**: nothing was published (publishing runs after the checks).
  Fix on `main`, then release the next patch version. Never move or re-push an existing tag.
- **Publish step failed with 401/403**: the Marketplace token expired or was revoked. Ask the maintainer to make a
  new one (see [Secrets](#secrets)), then re-run the failed job: `gh run rerun <run-id> --failed`.
- **Publish failed with "version already exists"**: that version is already on Marketplace (for example uploaded by
  hand). Nothing to do for Marketplace; check the GitHub release exists, and if not, re-run the job.
- **Sign or Publish was skipped**: a secret was missing when the run started. Add it, then
  `gh run rerun <run-id>`.
- **GitHub release step failed after publishing**: create it by hand from the built artifacts:
  `gh release create vX.Y.Z adb-doctor.sh --title vX.Y.Z --notes-file <notes>` (notes from
  `cd plugin && ./gradlew getChangelog --no-header --no-empty-sections --project-version=X.Y.Z -q`), and attach the
  zip after building it locally.
- **Marketplace rejects the update**: JetBrains emails the maintainer the reason. Fix it and release a new patch.

## Secrets

Already set up (2026-12-06). Agents must **never** print, log, commit or paste any of these values.

| Secret | Where it comes from |
|--------|---------------------|
| `CERTIFICATE_CHAIN` | `~/.adb-doctor-signing/chain.crt` (self-signed, valid until 2036-12) |
| `PRIVATE_KEY` | `~/.adb-doctor-signing/private_encrypted.pem` (RSA 4096, encrypted) |
| `PRIVATE_KEY_PASSWORD` | `~/.adb-doctor-signing/password.txt` |
| `PUBLISH_TOKEN` | a JetBrains Marketplace token named `adb-doctor-ci` |

Re-set a signing secret from the files (values go straight from file to GitHub, never to the terminal):

```bash
gh secret set CERTIFICATE_CHAIN --repo Redfox-OSS/adb-doctor < ~/.adb-doctor-signing/chain.crt
```

```bash
gh secret set PRIVATE_KEY --repo Redfox-OSS/adb-doctor < ~/.adb-doctor-signing/private_encrypted.pem
```

```bash
gh secret set PRIVATE_KEY_PASSWORD --repo Redfox-OSS/adb-doctor < ~/.adb-doctor-signing/password.txt
```

**The token is the one thing an agent cannot do.** Creating it needs the maintainer's JetBrains login. Ask them to:
open <https://plugins.jetbrains.com/author/me/tokens>, generate a token named `adb-doctor-ci`, then run
`gh secret set PUBLISH_TOKEN --repo Redfox-OSS/adb-doctor` and paste it at the prompt.

**Lost or leaked signing key**: regenerate in `~/.adb-doctor-signing` (back up the old folder first, and ask before
replacing it):

```bash
umask 077 && cd ~/.adb-doctor-signing && openssl rand -base64 32 | tr -d '\n' > password.txt
```

```bash
openssl genpkey -aes-256-cbc -algorithm RSA -pkeyopt rsa_keygen_bits:4096 -pass file:password.txt -out private_encrypted.pem
```

```bash
openssl req -new -x509 -days 3650 -key private_encrypted.pem -passin file:password.txt -subj "/CN=ADB Wi-Fi Doctor/O=Redfox OSS" -out chain.crt
```

Then re-set the three signing secrets above. Test signing locally first:
`cd plugin && CERTIFICATE_CHAIN="$(cat ~/.adb-doctor-signing/chain.crt)" PRIVATE_KEY="$(cat ~/.adb-doctor-signing/private_encrypted.pem)" PRIVATE_KEY_PASSWORD="$(cat ~/.adb-doctor-signing/password.txt)" ./gradlew signPlugin`.

## Marketplace listing (rare)

The listing text, name and "What's New" come from the zip (`plugin.xml` and `CHANGELOG.md`), so they update with
each release. Screenshots do not: they live in `docs/marketplace/` and the maintainer uploads them on the plugin
page under **Edit › Media** (Marketplace has no API for media). To refresh them, see `docs/marketplace/README.md`.
