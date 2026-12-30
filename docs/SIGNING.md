# Signing OmniFile

Every release up to 0.10.0 is signed with `keystore/sideload.p12`. Its private key and password are public, so anyone could sign an app that Android accepts as an OmniFile update. That is fine for test builds and wrong for anything you share widely.

The fix keeps installed copies working. Android lets the old key vouch for a new one, and the build is ready to do that. Only you should ever hold the new key, so you have to make it yourself.

## Steps

1. **Make the key** on your own computer. You need Java installed.
   `./scripts/new-signing-key.sh`
   This creates `omnifile-signing.p12` (the key) and `omnifile-signing.txt` (the same key as text).
2. **Give it to GitHub.** Open the repository on github.com, then Settings, Secrets and variables, Actions, New repository secret. Add two:
   - `OMNIFILE_SIGNING_KEY`: the whole contents of `omnifile-signing.txt`
   - `OMNIFILE_SIGNING_PASSWORD`: the password you chose
3. **Back up** `omnifile-signing.p12` and the password somewhere safe and offline. If you lose them, you can never update the app again.
4. **Delete** `omnifile-signing.txt`.

The next release is then signed with your key. Copies that were installed with the old key update normally.

## Why the old key stays in the repository

It is already public, so deleting it protects nothing. The build needs it for the handover, because the old key has to sign the note that names the new one. A phone that has taken the new version refuses anything signed only with the old key.

## What is tested

Every build makes a throwaway key, performs the whole handover on the real APK and checks the result with Google's `apksigner`. See `scripts/test-key-handover.sh`. Installing such an update over an old copy on a phone has not been tested.

## Google Play

Play has its own signing service. Use your new key as the upload key.
