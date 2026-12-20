# thee.bot site files

Upload these to the thee.bot website root:

- `privacy.html` → `https://thee.bot/privacy` (link it in the Play Console as the privacy policy URL).
- `.well-known/assetlinks.json` → `https://thee.bot/.well-known/assetlinks.json`, so shared task links
  (`https://thee.bot/do?t=...`) open the app directly. Replace the fingerprint with the SHA-256 from
  Play Console › App integrity › App signing.
