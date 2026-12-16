# PcClipboard

The clipboard history of LineageOS for PCs: texts, images and links copied recently, one click away
from the desktop status bar.

![The clipboard history open from the status bar.](docs/screenshots/01-clipboard.png)

## Usage

- The clipboard button sits in the status bar, left of the status icons (Ethernet, Wi-Fi, battery).
  A click opens the history under it; a second click, or a click anywhere else, closes it.
- A click on an item copies it again: paste it with Ctrl+V.
- The X of an item removes it, and "Clear all" empties the history.
- The gear sets how many items the history keeps (10, 25, 50 or 100; 25 by default). The oldest ones
  leave when it is full.
- Copying something already in the history moves it to the top instead of adding it twice.
- Copies marked sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`, which password managers and password
  fields set) are never kept.

## Design

- **Capture.** `ClipboardHistoryService` listens to the clipboard (`OnPrimaryClipChangedListener`) and
  reads each copy in the background with `READ_CLIPBOARD_IN_BACKGROUND`; with
  `SUPPRESS_CLIPBOARD_ACCESS_NOTIFICATION` no "pasted from your clipboard" toast shows. Both are
  signature permissions: the app is platform signed (system_ext).
- **Kept running by SystemUI.** The desktop status bar (frameworks/base `pc`,
  `ClipboardHistoryChip`) binds the service in the user on screen while it shows, so it runs as long as
  the desktop does, with no notification of its own. Its button opens and closes the panel through that
  binding (a one way call, `PanelToggle`), on the display it was clicked on. The service only accepts
  callers with `INTERACT_ACROSS_USERS`.
- **History.** `HistoryStore`: newest first in `files/history.json`, images copied into `files/images`
  (the app that copied them may not keep them, and its link may expire). Texts keep 100 000 characters
  at most and images 32 MB. Each user has their own history, since each user has their own clipboard.
- **Copy back.** Texts go back as plain text; images as a `content://` link from the app's
  `FileProvider`, which the clipboard lets the pasting app read.
- **Panel.** `PanelWindow`, a window over the apps and under the bars (an application overlay of the
  system, `SYSTEM_APPLICATION_OVERLAY`), at the button: under the top bar, or above the single bar. It
  is not an activity, so the window in front keeps the focus and its title bar stays active, as with the
  bar's other popups (#346). It takes the keyboard only once it is clicked (Esc then closes it), and
  closes on a click outside it. In the system's wallpaper colors (Material 3, Compose). With
  Transparency and blur on (Settings > System > Taskbar, `pc_ui_blur`) it is frosted like the PC's shade
  panels: the palette's secondary tone, translucent, with only the screen behind the panel blurred
  (`ui/Glass.kt`, a blur region of the window). Reduce blur effects, battery saver and the thermal state
  turn it back to the solid panel. The class lives in `PanelActivity.kt`, the file of the activity it
  replaced.
- **Opening and closing.** The panel moves out of the bar it opens from while it fades in: down from the
  top bar, up from the single bar. It goes back the same way before it closes. The duration, curve and
  distance are the PC's other panels' (`PanelMotion`; SystemUI's `PcPanelMotion`, Launcher3's desktop
  Start menu). The window itself has no animation.

## Tests

`tools/typecheck.sh` compiles the app on the host against the tree's prebuilt androidx and a previous
build's framework jars, without a full build.

## Limits

- Only the first item of a copy is kept (copies of several files keep the first).
- Files other than images are kept as their text or link, not as files.
- Pasting into the app in front after a click (instead of copying) is not done.

## License

Apache License 2.0, see [LICENSE](LICENSE). Copyright 2026 Mateus Seiboth. Third-party code keeps its own
license (see Credits).

## Credits

- [LineageOS](https://lineageos.org) ([GitHub](https://github.com/LineageOS)): the base system and build this is part of.
- [Android Open Source Project](https://source.android.com): the platform, its APIs and build system.
- [Material Symbols](https://fonts.google.com/icons) (Apache License 2.0): the clipboard icon.

Thanks to everyone behind these projects. Files taken from them keep their original licenses and copyright notices.
