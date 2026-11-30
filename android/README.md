# VibeSSH

An accessible SSH terminal, SFTP file manager and command runner for Android, built for screen reader
(TalkBack, braille displays), low-vision and keyboard users.

## Features

- **Terminal**: xterm-256color emulation, colors, full-screen programs (vim, htop, less), scrollback,
  multiple sessions, resizes with the text size.
- **Speech and braille**: new output is announced through the active screen reader with escape codes
  stripped, progress bars collapsed and your own typing not echoed back. Left/Right speak the character
  under the cursor, Backspace speaks what it deleted. Every terminal line is a separate screen reader
  stop, and *Review output* opens the whole scrollback as text you can read by character, word or line.
- **Input**: direct mode (every key goes straight to the server) or line mode (edit locally, send with
  Enter). Hardware keyboards get arrows, Home/End, PgUp/PgDn, F1–F12, Ctrl and Alt combinations.
  An on-screen row adds Esc, Tab, Ctrl, Alt and arrows when no hardware keyboard is attached.
- **Stays connected**: a foreground service with optional wake and Wi-Fi locks keeps sessions alive when
  the app is in the background or the screen is locked. Keep-alive pings, and automatic reconnects with
  backoff when the network drops. Use `tmux` for programs that must survive reconnects.
- **Files**: browse, upload files or whole folders, download files or folders, rename, delete, share to
  other apps. VibeSSH also appears in the system share menu to upload files from any app.
- **Macros**: saved commands that run on a server and report the exit code and output, with a
  notification when they finish in the background (failures use a high-priority channel). Each macro can
  optionally run with a terminal (TTY), for `sudo` with `requiretty` or programs that need one; terminal
  codes are stripped from the captured output.
- **Servers and keys**: saved servers, password or public key login, Ed25519 key generation, import of
  OpenSSH, PEM, PKCS#8 and PuTTY keys, trust-on-first-use host key verification.
- **Import from OpenSSH**: pick a zip of your `.ssh` folder (or the folder itself). Hosts in `config`
  become servers (HostName, User, Port, IdentityFile, `Host *` defaults, Include), key paths from any OS
  are mapped to the files in the zip, all private keys are imported (encrypted ones via their `.pub`),
  and plain `known_hosts` entries are trusted. A preview shows everything before saving; ProxyJump and
  other unsupported options are flagged.
- **Privacy**: servers, passwords, keys and known hosts are encrypted at rest with an Android Keystore key.
  Password-protected backups (PBKDF2 + AES-GCM) move them to another device.
- **Visual accessibility**: high contrast themes (also picked automatically from Android 14's contrast
  setting), high contrast terminal colors, an option to ignore program colors, text size up to 40 sp on
  top of the system font scale, 48 dp touch targets.

## Keyboard shortcuts

| Keys | Action |
|---|---|
| Ctrl+Shift+1…5 | Servers, Terminal, Files, Macros, Settings |
| Ctrl+Shift+N | Add a server |
| Ctrl+Tab / Ctrl+Shift+Tab | Next / previous session |
| Ctrl+Shift+C / V | Copy screen / paste |
| Ctrl+Shift+L / S | Read current line / whole screen |
| Ctrl+Shift+R | Repeat last announcement |
| Ctrl+Shift+M | Mute or unmute output announcements |
| Ctrl+Shift+O | Review output as text |
| Ctrl+Shift+I | Switch direct / line input |
| Ctrl+Shift+Plus / Minus / 0 | Text size |
| Shift+PgUp / PgDn | Scroll back |
| Ctrl+Shift+F / W | Browse files / disconnect |
| Backspace, F2, Delete (Files) | Parent folder, rename, delete |

Meta+/ shows the list in Android's keyboard shortcut helper.

## Architecture

Single-module app, manual dependency injection through `AppContainer` (created by `VibeSshApp`).

| Package | Responsibility |
|---|---|
| `data` | Models, encrypted list stores (DataStore + Keystore AES-GCM), settings, backups |
| `ssh` | Connecting and authenticating (SSHJ), host key verification, sessions with reconnect, key generation |
| `terminal` | Emulator wrapper (Termux `terminal-emulator`), output-to-speech pipeline, key mapping, palettes |
| `sftp` | Remote listing helpers and the transfer manager |
| `macros` | Running macros over non-interactive exec channels |
| `service` | Foreground service that keeps the process and network alive |
| `system` | Screen reader announcements, notifications, network and visibility helpers |
| `ui` | Jetpack Compose screens and view models, one package per tab |

Notable choices:

- The terminal is drawn by Compose as one `Text` per line (not a canvas), so screen readers and braille
  displays can read it. Termux's emulator handles VT parsing; its native library is excluded from the APK.
- Sessions live in the application container, not in the service. The service only keeps the process alive
  and stops itself when no session, transfer or macro is active.
- Hardware keys are handled before the input method, so an active soft keyboard cannot reorder keystrokes.

## Building

Requirements: JDK 17+ and the Android SDK (AGP downloads platform 37.1 automatically).

```sh
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleRelease     # minified; sign it with your own key
```

Stack: AGP 9.5, Kotlin 2.4, Compose BOM 2026.11, Material 3 adaptive navigation, SSHJ 0.41, BouncyCastle,
Termux terminal-emulator, DataStore, Navigation Compose. Min SDK 29 (Android 10).
