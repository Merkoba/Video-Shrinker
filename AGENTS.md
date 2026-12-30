# Notes for agents

## Signing key

Never commit `signing-key.jks` or APK files. Every release must be signed with the same `signing-key.jks`, or it won't install over the existing app.

The key is in the `video-shrinker` folder of the private repo `madprops/keys`. If `signing-key.jks` isn't in the project root, copy it from there before running `build.sh`, because the script doesn't warn you: it makes a new key instead. If you can't reach that repo, ask the user for access. Never create a new key.
