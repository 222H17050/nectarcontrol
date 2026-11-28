# Known limitations

- Only Linux is supported for the PC app in this fork; the Windows and macOS
  packaging paths were removed.
- Voice dictation depends on the phone's installed speech recognizer and may
  need a network connection.
- Air mouse needs a gyroscope; not every phone has one.
- PC screen capture and hardware encoding depend on the Linux session and
  available FFmpeg/GPU drivers. Software H.264 is the fallback.
- Native pointer injection on Wayland depends on compositor support.
- The APK is sideload-only unless a release keystore is configured.
