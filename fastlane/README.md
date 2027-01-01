fastlane documentation
----

# Installation

Make sure you have the latest version of the Xcode command line tools installed:

```sh
xcode-select --install
```

For _fastlane_ installation instructions, see [Installing _fastlane_](https://docs.fastlane.tools/#installing-fastlane)

# Available Actions

## Android

### android test

```sh
[bundle exec] fastlane android test
```

Run unit tests

### android frame

```sh
[bundle exec] fastlane android frame
```

Frame raw screenshots with localized marketing headlines

### android screenshots

```sh
[bundle exec] fastlane android screenshots
```

Deploy screenshots to Google Play

### android beta

```sh
[bundle exec] fastlane android beta
```

Deploy a new version to the Google Play Internal track

### android betainc

```sh
[bundle exec] fastlane android betainc
```

Deploy a new version with auto-incremented versionCode

### android storetexts

```sh
[bundle exec] fastlane android storetexts
```

Upload Play Store metadata texts

### android store

```sh
[bundle exec] fastlane android store
```

Upload all store metadata, graphics (icon, feature graphic), and screenshots to Google Play

----

This README.md is auto-generated and will be re-generated every time [_fastlane_](https://fastlane.tools) is run.

More information about _fastlane_ can be found on [fastlane.tools](https://fastlane.tools).

The documentation of _fastlane_ can be found on [docs.fastlane.tools](https://docs.fastlane.tools).
