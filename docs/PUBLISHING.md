# Publishing to JetBrains Marketplace

The plugin is listed on JetBrains Marketplace, so people install it from **Settings › Plugins › Marketplace** in
Android Studio or any IntelliJ IDE. The first version must be uploaded by hand. After that, pushing a `vX.Y.Z` tag
publishes it automatically.

## One-time setup

### 1. First upload (by hand)

1. Sign in at <https://plugins.jetbrains.com> with your JetBrains account. Accept the developer agreement if it asks.
2. Build the zip:

   ```bash
   cd plugin && ./gradlew buildPlugin verifyPlugin
   ```

3. Go to <https://plugins.jetbrains.com/plugin/add> and fill in the form:
   - **Plugin file**: `plugin/build/distributions/adb-wifi-doctor-<version>.zip`
   - **License**: GPL-3.0 (the license in this repo). If the source moves to a private repo, pick a license that
     matches how you want to distribute it.
   - **Tags**: Android, Tools Integration
   - **Source code / Issue tracker URL**: the public repo
4. Submit. JetBrains reviews the first version by hand, usually within 2 working days. You get an email when it's
   approved.
5. On the plugin's page, under **Edit › Media**, add the screenshots from `docs/images/`.

The plugin ID (`com.redfox.adbdoctor`) and the name are permanent once approved.

### 2. Signing key

Marketplace wants signed plugins. Create a key pair once and keep the private key out of git:

```bash
mkdir -p ~/.adb-doctor-signing && cd ~/.adb-doctor-signing
```

```bash
openssl genpkey -aes-256-cbc -algorithm RSA -out private_encrypted.pem -pkeyopt rsa_keygen_bits:4096
```

```bash
openssl rsa -in private_encrypted.pem -out private.pem
```

```bash
openssl req -key private.pem -new -x509 -days 3650 -out chain.crt
```

The first command asks for a password: that is `PRIVATE_KEY_PASSWORD`.

### 3. Marketplace token

At <https://plugins.jetbrains.com/author/me/tokens>, create a token named `adb-doctor-ci`.

### 4. GitHub secrets

In the source repo, go to **Settings › Secrets and variables › Actions** and add these secrets:

| Secret | Value |
|--------|-------|
| `CERTIFICATE_CHAIN` | contents of `chain.crt` |
| `PRIVATE_KEY` | contents of `private.pem` |
| `PRIVATE_KEY_PASSWORD` | the password from step 2 |
| `PUBLISH_TOKEN` | the token from step 3 |

Or set them from a terminal:

```bash
gh secret set CERTIFICATE_CHAIN < ~/.adb-doctor-signing/chain.crt
```

```bash
gh secret set PRIVATE_KEY < ~/.adb-doctor-signing/private.pem
```

```bash
gh secret set PRIVATE_KEY_PASSWORD
```

```bash
gh secret set PUBLISH_TOKEN
```

The last two prompt for the value, so it never lands in your shell history.

## Every release

Follow **Releasing** in [MAINTAINING.md](MAINTAINING.md): bump the version, update `CHANGELOG.md`, then tag
`vX.Y.Z` and push. The Release workflow then:
- tests and verifies the plugin,
- signs it and uploads it to Marketplace,
- creates a GitHub release with the zip and the script.

Updates after the first one are usually approved automatically within hours. Installed copies update through the
IDE's normal plugin updates.

## Before each upload, check

- `./gradlew verifyPlugin` passes. Marketplace rejects internal API usage, and CI runs the same check against the
  IDEs JetBrains recommends.
- The "What's New" text comes from `CHANGELOG.md`, so write it for users.
