# Security

This project is private during qualification. Report suspected exposure to the repository owner privately; do not attach keys, recordings, or user details to issues. Rotate a stream key in the provider dashboard if it is disclosed.

- No system root, shell service, device modification, accounts, history import, telemetry or credential storage.
- No stream key snapshots/autofill or callback URL logging in application code; do not inspect or copy production credentials. Review upstream RTMP logging and verify no leaks using a disposable lab key before release.
- Public publishing is explicitly confirmed and uses RTMPS with certificate hostname verification explicitly enabled and platform URL checks; lab cleartext is private-IPv4/localhost and debug only.
- The app requires an actual camera frame and uses generation-scoped callbacks. No automatic public reconnection or fallback to the phone camera. Listen only on a trusted LAN for bounded private tests.
- OAuth secrets, webhook enrollment and hosted infrastructure need independent scope and review. No platform credentials in APKs or public repos.
