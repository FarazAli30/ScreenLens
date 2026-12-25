# ScreenLens: Phase 0

1. Copy your **full** LiteParse wheel to `app/libs/liteparse-2.23.3-3-py3-none-any.whl`.
2. Commit and push with git (not the browser uploader). Keep `gradlew` executable.
3. Add secrets KEYSTORE_B64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
4. Actions → Build APK → Run workflow, then install the APK.
5. Run the three buttons. Pass: word boxes line up and the repeat OCR is under 3 s
   (note the first-run time too), both FFmpeg conversions report OK,
   and the plugin prints PLUGIN IMPORT WORKS.
