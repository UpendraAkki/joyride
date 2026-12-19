# Notices

This app combines two MIT-licensed projects. Both licenses require keeping their copyright and permission notices.

- **Agent engine, app and providers:** [OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse),
  Copyright (c) 2026 joungminsung. MIT License, see [LICENSE](LICENSE).
- **Quick Settings tile and its icon** (`app/src/main/java/com/phoneuse/tile/VoiceTile.kt`,
  `app/src/main/res/drawable/ic_tile_voice.xml`): [Joyride](https://github.com/fundotinc/joyride),
  Copyright (c) 2026 Thomas Dimson and contributors. MIT License, see [licenses/joyride-LICENSE](licenses/joyride-LICENSE).

This app is not affiliated with OpenAI, Anthropic, Google, fun.inc or the OpenPhoneUse authors.

## On-device voice

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) runs the natural voice. It includes
  [espeak-ng](https://github.com/espeak-ng/espeak-ng), which is GPL-3.0: this app is open source, and a build
  that ships this library must stay under GPL-compatible terms.
- The voice is Piper's `en_US-kristin-medium`, trained on public-domain LibriVox recordings. It is downloaded
  on the user's request, not bundled.
