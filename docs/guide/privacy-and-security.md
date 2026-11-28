# Privacy and security

- **No account, no cloud.** Devices find each other on the local network, over
  a USB connection or through an end-to-end encrypted relay if enabled.
- **Device keys.** Pairing exchanges Ed25519 public keys and asks both sides
  to confirm a short code. Only paired devices can open a session.
- **Encrypted sessions.** All traffic uses QUIC with TLS 1.3; relay servers
  cannot read it.
- **Consent for control.** Remote input is disabled until enabled per device
  on the PC. Approving the one-time prompt grants only input and screen
  viewing, and can be revoked in Settings.
- **Local storage.** The trust store and settings stay on the device. There is
  no history of what was typed or shown on screen.
- **Voice dictation** uses the phone's own speech recognizer; its provider may
  process the spoken text.

Report security issues privately as described in
[SECURITY.md](../../SECURITY.md).
