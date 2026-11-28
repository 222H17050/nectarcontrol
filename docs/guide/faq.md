# Frequently asked questions

**Does Nectar Control replace NectarLink?**
No. It has a different app id (`app.nectarcontrol`) and installs alongside it. Only
pairing and Control PC are included.

**Why does the phone ask for microphone permission?**
Only for voice dictation. There is no microphone streaming to the PC.

**Is the APK signed for Google Play?**
No. The release APK is signed with the debug key for sideloading unless a
release keystore is configured in CI.

**Can the phone control the PC without approval?**
No. Remote input is off by default and enabled per paired device.

**Does streaming the PC screen go through a server?**
No. It is a direct, encrypted connection between the paired devices.

**Can I still pair over USB?**
Yes; USB remains a connection path.
