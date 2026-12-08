# Fieldnotes for Android

Record meetings and create editable Markdown summaries from saved prompts. Fieldnotes transcribes on your phone by default. ElevenLabs Cloud is available for individual recordings. Summaries run on the device. Download model files in your browser.

## Install and use

1. Install `Fieldnotes-2.2.9.apk` on Android 13 or later. If you have 2.0.1 through 2.2.8, install 2.2.9 over it to keep your recordings. If you have 2.0, export recordings and any transcripts or summaries you want to keep before uninstalling. The 2.0 signing key differs. After installing 2.2.9, use **Import Fieldnotes WAV** to recover the exported audio.
2. Record and open a memo or meeting. Long-press its name in the recordings list or detail screen to rename it. Save a blank name to restore the default.
3. Tap **Transcribe audio**. Small English is the default model. Turn on **Separate speakers** for a run if you want attribution. If speaker detection fails, transcription continues with timestamps.
4. Open **Transcript** to search, play from a timestamp, or edit the text. If you opted into separation, you can name speakers and correct individual turns. The transcript and its text export show the recording or entry date, time, and zone above the turns.
5. To set up summaries, open **Prompts**, tap **Download model**, and import the 1.6 GB `.litertlm` file. Then open the recording, tap **Create summary**, and choose **Meeting Notes**, **To-do Voice Memo**, or a custom prompt.
6. Use **Edit** to revise the result and **Export .md** to save it. For a To-do Voice Memo, Fieldnotes includes the entry's local date and, if you named the memo, its current name in the Markdown frontmatter. WAV imports without an original date use their import date in the frontmatter. Fieldnotes leaves relative deadlines unresolved when it lacks the original local date. For Meeting Notes, tap a timestamped **View source** to jump to a transcript turn, then use **Back to summary** to return to the same position.

Tap **Share** beside a task in a **To-do Voice Memo** to send its text to an app from the Android share sheet. Fieldnotes includes a saved due date as a plain-text line. Set the due date in the destination app if it needs a separate date field.

The Meeting Notes preset remains editable and includes an executive summary, key points, main topics, and action items. Open the recording menu to set an optional transcript source filename. The Meeting Notes export then includes an Obsidian wikilink to its filename stem. Longer transcripts are summarized in several passes. Prompts can be up to 6 KB.

## Use ElevenLabs Cloud

1. Open **Settings → ElevenLabs Cloud → Add API key**. Create your own key with Speech to Text access in your ElevenLabs dashboard. Fieldnotes encrypts the key on this device.
2. On a recording, tap **ElevenLabs Cloud**. If you already have a transcript, choose **⋮ → Re-transcribe audio → ElevenLabs Cloud**.
3. Turn on **Separate speakers** if you want labels. Enter optional names or terms one per line. Keywords add to the transcription charge.
4. Tap **Upload and transcribe** to send the recording and entered keywords to ElevenLabs with Scribe v3. Review the transcript and save or discard it. After saving, use the transcript controls to name speakers and correct labels.

You can follow progress and cancel from the recording screen. If a request stops after upload, check your ElevenLabs usage before submitting it again.

## Try other speech models

Open **Settings → Transcription model**. Download and import the original Enhanced or Full English ZIP. Make a model active to use it for new transcriptions. Fieldnotes shows the extracted model size separately from the download size and runtime memory guidance. You can delete the ZIP from Downloads after import.

To run transcription again on a saved recording, choose **Re-transcribe audio**. To try a different model, choose **Try another transcription model**. Both start with **Separate speakers** off. Review the result before accepting it. Accepting replaces the transcript and its speaker assignments. The saved summary stays as written until you edit or regenerate it. You can remove an optional model in Settings to recover its installed storage.

## Build from source

Use Android Studio configured with **JDK 21**, Android SDK Platform 35, Android SDK Build Tools 35.0.0, and the included Gradle 8.9 wrapper. LiteRT-LM 0.18.1 libraries contain Java 21 class files. The source ZIP excludes model binaries, native dependency archives, local SDK paths, and signing keys.

From the `fieldnotes` directory, run:

```sh
bash tools/fetch-model.sh
bash tools/fetch-diarization.sh
bash tools/fetch-mermaid.sh
./gradlew assembleRelease
```

Build phone releases with `assembleRelease`. Release builds are not debuggable, so `adb run-as` and debuggers can't read recordings, transcripts or saved API keys. `assembleDebug` is for development only.

To sign a build that installs over the current app, set `FIELDNOTES_SIGNING_KEYSTORE` to the absolute path of `fieldnotes-release.p12` and `FIELDNOTES_SIGNING_PASSWORD` to its password before running Gradle (alias `fieldnotes`). The signing certificate SHA-256 is `3c19afa1cf037457ebf0654243fd826b6736e5ca71d97853580b475694ed72e6`. The key replaced the 2.0.1 to 2.2.9 key on 2026-12-01 and is never committed to this repository.

On Windows use Git Bash or WSL for the fetch scripts and `gradlew.bat assembleRelease` for Gradle. The fetch scripts verify upstream SHA-256 hashes. The APK is written to `app/build/outputs/apk/release/` (debug builds go to `app/build/outputs/apk/debug/`). Set up the separate pinned [Qwen2.5-1.5B-Instruct model](https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/tree/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b) through Prompts after installation.

## Run the tests

JVM unit tests live in `app/src/test` and run with `./gradlew test` (or `testDebugUnitTest` for one variant). They cover relative deadline resolution, To-do Voice Memo checklist parsing and sharing, Meeting Notes action items, Markdown export frontmatter and ElevenLabs keyterm parsing. Gradle still needs the fetched dependencies above because the build checks for them first. Tests marked `@Ignore("Known bug: …")` record behavior the spec describes that the code doesn't meet yet.

See [SPECIFICATIONS.md](SPECIFICATIONS.md) for release scope, build details, and verification status. Third-party notices accompany the app assets.
