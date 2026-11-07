# Connecting a phone for visual and touch testing

Connect the Android phone to the laptop running this workspace. A screenshot attachment alone does not provide live device access. No remote-control account or uploaded credentials are needed.

1. On the phone, enable Developer options. Usually this means opening Settings → About phone and tapping Build number seven times; some manufacturers use their OS version entry instead.
2. Open Developer options and enable **USB debugging**.
3. Connect the phone to this laptop with a USB cable that supports data. Unlock it and accept **Allow USB debugging?** for this computer. If needed, choose File transfer in the phone's USB notification.
4. In PowerShell, from `D:\Kevin\mihon`, run:

   ```powershell
   .\.gradle\android-sdk\platform-tools\adb.exe devices -l
   ```

   The phone should appear with status `device`. `unauthorized` means its authorization prompt still needs to be accepted. An empty list usually means a cable/USB connection or Windows device-driver issue. Use the manufacturer's Android USB driver if Windows does not recognize the device.
5. Keep the phone unlocked and tell the assistant it is connected. App testing can then use ADB to install the debug update, launch the app, capture screenshots, inspect UI structure, send taps/swipes/text, and read app logs. Log in to Jellyfin/Torbox and select the intended library on the phone yourself before testing their authenticated content.

If screenshots are blocked by the app's configured security settings, report that before changing those settings. If the phone rejects simulated taps, check whether its Developer options include a separate USB debugging security/input permission. Manufacturer settings vary.

Install updates over the existing debug app so its data is retained. Do not uninstall or clear app data as a troubleshooting step without deciding how to preserve the video database and extension settings. Video data is not currently included in Mihon's comic backup.

The first test pass should cover:

- Status bar spacing and a long detail title; swipe the title horizontally.
- Homepage source selection, Search, search submission from the keyboard, pagination, and returning to the previous feed/scroll position.
- Jellyfin library setup, returning from source settings, and retrying catalogs.
- Episode and season refresh for a non-adult title from each configured source.
- Browse's Sources/Extensions lists, repository settings, pinning, install/update, and source preferences.
- Both Updates tabs, including the original comic filters and selection controls.
- Playback, subtitle/quality selection, background/resume, and progress retention.

Official references: [Enable Developer options and USB debugging](https://developer.android.com/studio/debug/dev-options), [ADB connection and commands](https://developer.android.com/tools/adb), and [Windows USB drivers](https://developer.android.com/studio/run/oem-usb).
