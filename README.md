# Glass Center
Plain Java, no libraries. `app/` holds the source. `signing.jks` is the update key. It is not in this repo, because the repo is public: put your copy next to `build.sh`. Every version must be signed with it, or it will not install over the app.
To build: run `gradle get_aapt get_r8 get_sig get_fw` in `tools/`, unzip the aapt2 jar in `tools/lib/aapt`, then run `./build.sh` (Linux, JDK 17+).
targetSdk is 28 on purpose. Higher targets may not switch Wi-Fi or Bluetooth directly.

Icons: Phosphor (MIT licence, https://phosphoricons.com), converted by `icons.py`.

## Direct controls (2.2)
`Power.java` is a small helper process that the one ADB command starts through `start.sh` (written by `Link.java`).
It runs with ADB's rights until the phone restarts, only answers Glass Center, and only knows a fixed list of actions.
No control opens the phone's own quick panel. `stop.sh` undoes the command.

## Controls of other apps (2.7)
`Ext.java` finds apps whose content provider has the intent action `com.glasscenter.controls.PROVIDER` and the meta-data
`com.glasscenter.controls` = 1. It calls `list`, `tap` and `set` on them. Kinds: button, toggle, open. `AddActivity.java` is the searchable list.

## Updates
The app reads `release/update.json` from this repo's main branch (`Updater.java`). To publish a version, raise `versionCode` and
`versionName` in `app/AndroidManifest.xml`, run `./publish.sh`, then commit and push `release/`.

## Customising (2.11, 2.12)
`Anim.java` holds the hand-made opening and closing animations and their easing, `AnimActivity.java` makes them. The clock can be a control (Edit layout), and the
notification screen's clock is moved or removed by holding an empty spot there.
