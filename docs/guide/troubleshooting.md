# Troubleshooting

**The PC does not appear on the phone**
Keep both devices on the same network; avoid guest Wi-Fi and access points
with client isolation. Allow the app through the PC firewall (the Linux
installer adds the rules) and check that Bluetooth is on for nearby pairing.

**The consent prompt never appears**
On the PC, open **Settings › Devices** and enable **Remote mouse, keyboard &
Deck** for that phone, then reopen Control PC.

**Input does not move the pointer**
Check the per-device remote-input switch, and that no other app is capturing
the pointer. On Wayland, session input injection depends on the compositor.

**The PC screen stays black**
Check the screen-capture permission and that a video backend is available.
The software H.264 path works without hardware encoders.

**Dictation does nothing**
Grant the Android `RECORD_AUDIO` permission and make sure a speech-recognition
service is installed and selected.

**Pairing fails**
Remove the device from both apps and pair again; the short code is valid only
for a few minutes.
