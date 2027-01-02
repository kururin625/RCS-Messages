> [!CAUTION]
> Google will turn Android into a locked-down platform, restricting your essential freedom to install apps of your choice. Make your voice heard – [**Keep Android Open**](https://keepandroidopen.org/).


<h1 align="center">RCS Messages</h1>

<p align="center">
  <img src="docs/app-icon.png"  alt="Messages icon" width="150"><br>
  <b>Finally, a degoogled RCS messaging app.</b>
</p>

<p align="center">
  <a href="#about"><b>About</b></a> ·
  <a href="#installation"><b>Installation</b></a> ·
  <a href="#building"><b>Building</b></a> ·
  <a href="#credits"><b>Credits</b></a>
</p>

<a name="about"></a>

## 🐱 About

RCS Messages is a texting app for Android that gives you RCS without Google Messages or Google Play services. It signs in to RCS directly, so phones running GrapheneOS or other degoogled systems can finally have chats with typing indicators, read receipts, reactions, high-quality photos and end-to-end encryption with Google Messages and iOS users. When RCS isn't available, you have the option to fall back to regular SMS and MMS.

It's built on a clean Material You design that follows your wallpaper colors, with light, dark and pitch black themes. Folders, stickers, scheduled messages and birthday reminders are included too.

RCS Messages is a fork of [JivingJibe](https://oddbyte.dev/git/oddbyte/jivingjibe) by oddbyte, who did the hard work of making RCS possible outside Google's apps. This project wouldn't exist without them.

## 🧩 Compatibility

This app works best with the GrapheneOS + Cape Cellular combo. There are known issues with other carriers not working, such as Tracfone.
- RCS does not currently work with IMSI Rotation enabled. Please turn it off until it is fixed.

## 🖼️ Screenshots

<p align="center">
  <img src="docs/screenshots/1-chats.png" width="250" alt="Chat list with texts and RCS chats">
  <img src="docs/screenshots/2-encrypted.png" width="250" alt="End-to-end encrypted RCS chat with a picture">
  <img src="docs/screenshots/3-sms-to-rcs.png" width="250" alt="A chat switching from SMS to RCS, dark mode">
  <img src="docs/screenshots/4-new-group.png" width="250" alt="Picking people for a new group">
  <img src="docs/screenshots/5-appearance.png" width="250" alt="Message bubble styles and colors">
  <img src="docs/screenshots/6-settings.png" width="250" alt="Settings in the colors of the wallpaper">
</p>

<a name="installation"></a>

## 📲 Installation

<a href="https://github.com/kururin625/RCS-Messages/releases"><img src="https://raw.githubusercontent.com/machiav3lli/oandbackupx/034b226cea5c1b30eb4f6a6f313e4dadcbb0ece4/badge_github.png" alt="Get it on GitHub" height="80"></a> <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/kururin625/RCS-Messages"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a><br>

<details>
  <summary>APK verification</summary>
  
> To verify you have the correct installation of Messages, use an app like AppVerifier (or a trusted fork like AppVerifier BG) to compare the SHA-256 signing key hash with the .txt file in the releases. You can also get the hash from my [Mastodon](https://mastodon.social/@kururin/117858730895874797).

</details>

<a name="building"></a>

## 🛠️ Building

RCS Messages doesn't use Gradle or Android Studio. One script, `build.sh`, builds everything and packs one signed APK for every phone (arm64-v8a, armeabi-v7a, x86_64, x86) into `out/`. This adds some caveats to the build process:
1. `git`, `cmake`, `make`, `zip`, a JDK (17 or newer) and Rust must be installed before building the project.
2. The first build downloads droidbard and Unicorn, so it needs an internet connection and takes a while.
3. You are **unable** to build this project on Windows, as the build scripts only work on Unix-based systems.

### Droidbard

DroidGuard is required by Jibe to register. In RCS Messages, DG runs inside oddbyte's [droidbard](https://oddbyte.dev/git/oddbyte/droidbard) project. `build.sh` downloads it, pins it to a reviewed commit and builds it for you, along with the MLS engine in `mls/` (Rust, mls-rs 0.58.0).

### Set up the build tools

#### Install the system packages and Java:

```bash
sudo dnf install git cmake make zip java-21-openjdk-devel
```

#### Install the Android SDK and NDK:

Use the SDK from Android Studio, or the [command-line tools](https://developer.android.com/studio#command-tools) unpacked to `~/Android/Sdk/cmdline-tools/latest`. Then install:

```bash
~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "build-tools;37.0.0" "platforms;android-36" "ndk;29.0.14206865" "platform-tools"
```

#### Install Rust and the Android targets:

```bash
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
```

#### Create a signing key (once):

`build.sh` signs the APK, so it needs a keystore. Keep it outside the project folder and back it up.

```bash
keytool -genkeypair -v -keystore ~/keys/messages.jks -alias messages -keyalg RSA -keysize 4096 -validity 10000
```

### Build the app

Set `ANDROID_HOME`, `ANDROID_NDK` and your signing key (`KS`, `KS_PASS`, and `KS_ALIAS` if your alias isn't `a`). Then run `build.sh`:

```bash
export ANDROID_HOME=~/Android/Sdk
export ANDROID_NDK=$ANDROID_HOME/ndk/29.0.14206865
export KS=~/keys/messages.jks KS_ALIAS=messages
read -s -p "Keystore password: " KS_PASS; export KS_PASS; echo
./build.sh
```

The signed APK lands in `out/`. It works on every phone with Android 12 or newer. Install it with:

```bash
~/Android/Sdk/platform-tools/adb install out/messages-universal.apk
```

<a name="credits"></a>

## 📜 Credits and license

- Based on [JivingJibe](https://oddbyte.dev/git/oddbyte/jivingjibe) by oddbyte
  and its contributors. RCS Messages is an
  independent fork and isn't affiliated with or endorsed by oddbyte.

License: GPL-3.0-or-later (see [`COPYING.GPL-3.0`](COPYING.GPL-3.0) and [`NOTICE.md`](NOTICE.md)). JivingJibe's own files stay GPL-2.0-or-later (see [`COPYING`](COPYING)).

## 💛 Support

Before you support RCS Messages, you should be aware **this app is vibecoded**. JivingJibe (what this app is based on) is not a vibe-coded project and deserves the support instead.

If you do want to support this app, please consider using my Cape referral code if you decide to switch to Cape Cellular. This app works best with GrapheneOS on Cape!

Cape Referral:
```
PAJ3Z5A0
```
