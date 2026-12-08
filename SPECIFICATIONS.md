# Fieldnotes 2.3.2 Specification

**Status:** Built and signed on 2026-12-02 after Jeff tested the 2.3.2-test build on his phone.  
**Target:** Version 2.3.2, versionCode 19, package `com.jeff.fieldnotes`, min SDK 33, compile and target SDK 35. Signed with the same key as 2.3.0 and 2.3.1, so it installs over them.

## Multiple summaries per recording (2.3.3 build 26)

- A recording keeps every summary made from it, one per template run. Summaries are made only when you ask: **+ New** next to the Summaries heading (or **⋮ → New summary**) opens the prompt picker, and the result is added beside the others.
- With two or more summaries, tabs under the heading show one each, labeled by the template that wrote it (for example "Meeting Notes", "Mind Map"). A template run twice gets numbered tabs ("Meeting Notes 1", "Meeting Notes 2"). The recording reopens on the tab last viewed; a new summary opens on its own tab.
- Each summary has **Edit**, **Share** (the same Markdown as Export, as text for another app), **Export .md**, and **⋮ → Regenerate** (preselects its template; replaces only that summary) and **⋮ → Delete** (removes only that summary).
- The recording's title comes from its first summary, so adding a mind map or slides later doesn't rename it. The home list shows "N summaries".
- Storage: `summaries/<created millis>--<template>.md` in the recording folder. An existing `summary.md` (or its `.bak` after an interrupted save) is moved there by a same-disk rename the first time the recording is listed, labeled To-do Voice Memo, Doctor Visit Notes or Meeting Notes from its content, else "Summary". Deleting a recording removes the folder.
- Wherever this document says **⋮ → Regenerate summary**, read **⋮ (next to the summary) → Regenerate**.

## Changes since 2.3.1

- **Cloud summaries with your own key.** Settings has a **Summaries** section: **On-device Qwen**, **Anthropic Claude** (default model `claude-opus-5-5`) or **OpenAI** (default model `gpt-6.2-astra`). The choice applies to every prompt, built-in or custom. Each cloud engine has **Add/Replace API key**, **Remove API key** and **Change model** (with **Use default**). Removing the key of the selected engine switches back to On-device. Picking a cloud engine with no key opens the key dialog. The prompt picker says which engine will write the summary.
- **Keys are stored like the ElevenLabs key.** The same hidden, no-autofill, screenshot-blocked entry dialog; a separate AES-GCM key per service in the Android Keystore; ciphertext in the no-backup directory; never in exports, logs or the APK. The ElevenLabs key's alias and file are unchanged.
- **What is sent.** The prompt, the recording date and the whole transcript go in one request with the same instructions the on-device model gets (no condensation), and the reply gets the same per-prompt formatting (Meeting Notes action items, To-do checklists, Doctor Visit Notes tasks and dates). Anthropic: Java SDK, streaming, effort high, refusal and out-of-room handling. OpenAI: Responses API with `store: false`. A bad key, unknown model, rate limit or lost connection shows a plain message.
- **On-device visit checks.** When the provider never examines, assesses or plans, on-device Doctor Visit Notes replace exam, findings, orders, instructions, next steps and tasks with “Not covered in the recording.”
- **Recall scoring.** Two simulated visits (ER low back pain, chest pain) are test fixtures. With OpenAI `gpt-6.2-astra`, Doctor Visit Notes and Meeting Notes both score 100% recall with no contradictions on each; on-device Qwen scores 75% (Visit) and 44% (Meeting Notes) on the first.

# Fieldnotes 2.3.1 Specification

**Status:** Merged 2026-12-02; shipped as part of 2.3.2.  
**Target:** Version 2.3.1, versionCode 18, package `com.jeff.fieldnotes`, min SDK 33, compile and target SDK 35. Signed with the same key as 2.3.0, so it installs over it.

## Changes since 2.3.0

- **Import audio: WAV, MP3 and M4A.** The home screen button is now **Import audio**. A Fieldnotes WAV is copied as before. Any other WAV, MP3, M4A/AAC (and other formats the phone can decode) is decoded with Android MediaCodec, mixed to mono and resampled to 16 kHz 16-bit WAV, the format both engines read. When the file's metadata has a full creation date and time (MP4/M4A `creation_time`), the recording uses that as its entry time, is labeled **Recorded (imported)**, and relative task dates resolve against it. Otherwise it is labeled **Imported** with the import time, as before.
- **Version in Settings.** Settings ends with an **About** section showing `Fieldnotes <versionName> (build <versionCode>)` from the installed package.
- **Share on every task.** Every checkbox task in any summary (To-do Voice Memo, Meeting Notes action items, Doctor Visit Notes tasks, custom prompts) has a **Share** button. The shared text is the same `text/plain` format as before: the task without Obsidian Tasks fields (➕, 📅, ⏫, `#needs-date`, `#verify-date`) or transcript source markers, plus a separate `Due YYYY-MM-DD` line when it has a valid due date. Other tags such as `#owner/patient` are kept.
- **ElevenLabs is the default transcription engine.** Settings has a **Transcription engine** choice: **ElevenLabs Cloud (default)** or **On-device**. **Transcribe audio** uses the chosen engine; the note page says which one it will use and offers the other engine (and ElevenLabs with keywords) as secondary buttons. **Re-transcribe audio** lists the chosen engine first.
- **No key, no silent failure.** If ElevenLabs is the engine but no API key is saved, Settings says so in red, the note page says the transcript will be made on the phone, and **Transcribe audio** transcribes on device and leaves a visible notice on the recording.
- **Visible fallback on ElevenLabs limits.** When ElevenLabs answers with a usage limit (HTTP 402 or 429, or an error status mentioning quota, credits, limit or concurrency, such as `quota_exceeded` on HTTP 401), Fieldnotes transcribes the same recording on the phone with the selected on-device model in the same foreground job. The status line, notification and toast say so, and a **Transcription notice** card on the recording explains why (for example “ElevenLabs hit a usage limit (quota exceeded, HTTP 401), so this recording was transcribed on your phone with Small English instead.”) until dismissed or the next transcription. A bad key, a rejected file or a network failure still shows its own error and does not fall back. Only the short error status is read from the response; bodies are never logged or shown.

# Fieldnotes 2.3.0 Specification

**Status:** Built and signed on 2026-12-02. Galaxy verification is pending.  
**Target:** Version 2.3.0, versionCode 17, package `com.jeff.fieldnotes`, min SDK 33, compile and target SDK 35.

2.3.0 is the first release built from the GitHub repository. It installs over the 2.2.9 new-key build without uninstalling, because both are signed with the same key.

## Changes since 2.2.9

- **Doctor Visit Notes**, a third built-in summary prompt (details below).
- **Shared Obsidian Tasks date rules** for To-do Voice Memo, Meeting Notes and Doctor Visit Notes: ➕ created dates, more 📅 due-date phrases, ⏫ for urgent wording, and `#needs-date` / `#verify-date` tags (details below).
- **Meeting Notes sentence splits.** Initials and dotted abbreviations such as “U.S.” no longer cut a sentence, and “plan B. We will meet Friday.” no longer merges two commitments. Titles such as Mr. and Dr. stay with the name.
- **Microphone permission check.** Recording checks RECORD_AUDIO before opening the microphone and shows the existing permission message if it is missing.
- **Prompt picker.** The selected prompt is found by its position, fixing a lint error in the radio-button lookup.
- **JVM test suite** of 113 tests for deadlines, task dates, checklists, action items, sentence splitting, Markdown export and keyterms.

## Build and verification

- `./gradlew test lint` on JDK 21, Gradle 8.9, AGP 8.7.3, Android SDK and Build Tools 35: 113 tests passed, lint 0 errors and 5 warnings.
- `./gradlew assembleDebug` with `FIELDNOTES_SIGNING_KEYSTORE` and `FIELDNOTES_SIGNING_PASSWORD` set. APK Signature Scheme v2 verified; 16 KiB alignment passed.
- **APK SHA-256:** `d926dfd84549b578ec60d8f884e29b0dfefb0d8d03242ac23044e7bfc4751e8e`
- **Signing certificate SHA-256:** `3c19afa1cf037457ebf0654243fd826b6736e5ca71d97853580b475694ed72e6`, matching the 2.2.9 new-key APK.

## Shared Obsidian Tasks date rules

To-do Voice Memo, Meeting Notes and Doctor Visit Notes now share one resolver (`TaskDates`), resolved against the original local recording date. Each task ends with `[#needs-date] [#verify-date] [⏫] ➕ YYYY-MM-DD [📅 YYYY-MM-DD]`. Tags come before the emoji fields.

- **➕ created date:** the recording date. Visit notes fall back to the entry date when the recording date is unknown. To-do and Meeting Notes leave ➕ out in that case.
- **📅 due date, in order of precedence:**
  1. Today, tomorrow, the day after tomorrow, and tonight. A bare weekday is its next occurrence, counting the recording day itself. “Next <weekday>” is that day in the following Monday-to-Sunday week. These must come at the end of the task, as before.
  2. “In/within N days, weeks or months”. A couple counts as 2 and a few as 3, so “a couple of weeks” is 14 days and “a few weeks” is 21.
  3. “N business days” skips weekends.
  4. “End of the month” is the month's last day, and “end of next month” is the last day of the following month.
  5. “Before your next visit” is the day before a `next-appointment` date. This applies to visit notes only.
  6. A calendar date that the model wrote with 📅.
- **⏫:** “right away”, “as soon as possible”, “ASAP”, “immediately” and “today”. These fall due on the recording date unless another rule applied first.
- **#verify-date:** ambiguous wording such as “soon”, “at some point”, “next week”, “next month”, “end of the week” and ranges like “2-3 months”. Visit notes also list these under Open Questions.
- **#needs-date:** any task left without a due date.
- When the recording date is unknown, relative wording stays in the task without a 📅 date.
- Dates or fields the model wrote itself are replaced by the app's fields. Sharing a task drops these fields and keeps the due date as “Due YYYY-MM-DD”.

## Doctor Visit Notes prompt

A third built-in prompt, **Doctor Visit Notes**, appears in the summary prompt picker and in **⋮ → Regenerate summary**. It turns a speaker-labeled appointment transcript into a plain-language visit note with the frontmatter `type: visit-summary`, `date`, `provider`, `specialty`, `facility`, `patient`, `attendees`, `visit-type`, `next-appointment` and `tags: [health/visit]`, and the sections At a Glance through Glossary. Existing installs get the prompt the next time Prompts or the picker opens; it can be edited like the others.

- **Prompt size.** Jeff's full prompt (5.3 KB, roughly 1,300 to 1,400 tokens) fits the 6 KB prompt limit but not the 4,096-token window of the on-device Qwen2.5-1.5B model together with a full transcript chunk and a 14-section note. The seeded prompt keeps the structure, ground rules and Tasks format in 3.4 KB and moves date math to the app. Visit notes get 1,800 output tokens instead of 1,650.
- **Long visits.** Transcripts over 3,400 characters (about 4 to 5 minutes of talk) are condensed in passes first. The visit evidence pass is told to keep medication names, doses, frequencies, vitals, lab values and deadline wording verbatim, but detail can still be lost on long visits.
- **Dates.** Visit notes use the shared task-date rules below. The model keeps the spoken timeframe at the end of each task; Fieldnotes adds the fields.
- **Action items** are rebuilt as `- [ ] Task #owner/<patient|caregiver|provider|staff|unresolved> [#needs-date] [#verify-date] [⏫] ➕ YYYY-MM-DD [📅 YYYY-MM-DD]`, grouped under Patient, Caregiver, Provider / Office and Unassigned; empty groups are omitted.
- **Export .md** keeps the note as saved, named `Visit Summary - <Provider> - <date>.md`.

# Fieldnotes signing key change (2026-12-01)

Starting with the cloud build of 2.2.9, Fieldnotes is signed with a new key managed in the Claude project workspace. The 2.0.1 to 2.2.9 key (`e226a4be…`) is retired.

- **New signing certificate SHA-256:** `3c19afa1cf037457ebf0654243fd826b6736e5ca71d97853580b475694ed72e6` (CN=Fieldnotes, O=Jeff, RSA 4096, valid until 2056-11-23).
- Android treats this as a different signer, so the first install with the new key requires uninstalling the old app. Uninstalling deletes recordings, transcripts and summaries; export them first. Later releases install over it as usual.
- Build: set `FIELDNOTES_SIGNING_KEYSTORE` to the keystore path and `FIELDNOTES_SIGNING_PASSWORD` to its password (alias `fieldnotes`, override with `FIELDNOTES_SIGNING_ALIAS`). Without a password variable, the legacy key defaults still apply. The key is excluded from the source.
- Cloud build of 2.2.9 with the new key: `./gradlew assembleDebug` on JDK 21, Gradle 8.9, AGP 8.7.3, SDK and Build Tools 35. APK SHA-256 `0737c57dda8b00907a63da995e6820230066c7f714da4218aa89102c2e4b0c02`. APK Signature Scheme v2 verified; 16 KiB alignment passed.
- At import, the source had no host test suite and `lintDebug` reported 2 errors. Both were fixed before 2.3.0.

# Fieldnotes 2.2.9 Specification

**Status:** Built and signed on 2026-12-01. Galaxy verification is pending.  
**Target:** Version 2.2.9, versionCode 16, package `com.jeff.fieldnotes`, min SDK 33, compile and target SDK 35.

## Resolve Meeting Notes action-item deadlines

Meeting Notes uses the To-do Voice Memo resolver for clear relative deadlines in extracted commitments. Resolution uses the original local recording date. For example, on a December 1 recording, “I’ll send the draft by next Monday” produces an action item with `📅 2026-12-07`. The action text, speaker assignment and **View source** link are preserved. **Export .md** retains the date and removes the app’s internal source-link comment.

Phrases such as “next week” remain text. If the original recording date is unknown, the action item keeps its relative deadline wording. To update a saved Meeting Notes summary, use **⋮ → Regenerate summary → Meeting Notes**. Export first if you want a copy of your edits.

## Build and verification

- Host tests passed for Meeting Notes date resolution, speaker assignment, source links, Markdown export, unknown recording dates, ambiguous wording and To-do date handling.
- Compiled with JDK 21, Android SDK and Build Tools 35, and D8 9.1.31. Reused the verified 2.2.8 resources, dependencies and models. The source package retains the Gradle build configuration.
- Archive integrity and alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.8.
- **APK SHA-256:** `d0de2221f40ee64c6535627ba01a8a792723676494c01d1857de8e6b23f84e88`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.8 specification](https://chatgpt.com/library?file_id=libfile_2354ea8b61188191b346980d1d67a801&account_id=personal)

## Earlier releases

## Resolve next weekday deadlines

Fieldnotes resolves “next” followed by any weekday to that weekday in the following Monday-to-Sunday calendar week, using the recording's original local date. For a December 1, 2026 recording, “next Monday” becomes December 7 and “next Thursday” becomes December 10. The app keeps time-of-day wording and adds `📅 YYYY-MM-DD`. A weekday without “next” still means its next occurrence, including the recording day itself. The phrase “next week” stays in the task text because it does not specify a day.

To update a saved checklist, use **⋮ → Regenerate summary → To-do Voice Memo** with the saved transcript. Export the existing checklist first if you want to retain edits or checked items.

## Build and verification

- Host tests passed for all seven weekdays, bare weekdays, relative days, week boundaries, year rollover, missing recording dates, and “next week.”
- Compiled with JDK 21, Android SDK and Build Tools 35, and D8 9.1.31. Reused the verified 2.2.7 resources, dependencies and models. The source package retains the Gradle build configuration.
- Archive integrity and alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.7.
- **APK SHA-256:** `206a47dfeac30a9bad46151e6b420f8a5ee516150ae320611efd774256efb796`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.7 specification](https://chatgpt.com/library?file_id=libfile_10cb9a5b6e048191b10d2fcc20c6f7c8&account_id=personal)

## Earlier releases

## Resolve relative To-do Voice Memo due dates

- The model keeps the spoken wording of relative deadlines at the end of the task. Fieldnotes resolves supported phrases against the recording's original local date and appends the Obsidian Tasks marker `📅 YYYY-MM-DD`. The app preserves the wording, including time-of-day details such as “Thursday night.” The same date is available when sharing the task.
- Fieldnotes resolves today, tonight, tomorrow, the day after tomorrow, and bare weekdays. A bare weekday means the next occurrence, including the recording day itself. This rule does not infer a deadline from phrases such as “for Thursday” or “next Friday.” Fieldnotes preserves valid explicit-date markers when no supported relative deadline applies. If the original recording date is unknown, it leaves supported relative deadlines as text.
- To update a saved checklist, use **⋮ → Regenerate summary → To-do Voice Memo** with the saved transcript. Export your existing checklist first if you want to keep edits or completed items.

## Build and verification

- Host regression checks passed for the reported December 1 example, export and sharing, explicit dates, unknown recording dates, ambiguous phrases, year rollover and wrapped tasks. The new patterns compile under ICU.
- Compiled with JDK 21, Android SDK and Build Tools 35, and D8 9.1.31. Reused the verified 2.2.6 resources, dependencies and models. Updated the bundled To-do prompt and kept the standard Gradle configuration in the source package.
- Archive integrity and APK alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.6.
- **APK SHA-256:** `1b1bf65980a072528387563f5858a076d68eb68875a5ca008a3b1fdc9d1f3087`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.6 specification](https://chatgpt.com/library?file_id=libfile_003e1d16a47881919b2b7626897fa1c4&account_id=personal)

## Earlier releases

## To-do Voice Memo failure handling

The reported summary failure also occurred on a build before 2.2.5. The prior message covered multiple failure stages, so it did not identify the original error. The previous parser could reject a nonempty response before writing any file.

- The To-do preset reiterates its checklist format when the model generates the final response. The parser accepts numbered and bare checkboxes, keeps wrapped descriptions and dates, and recognizes the no-task message with or without a period. It saves recognized open tasks as standard Markdown checkboxes.
- When a first run produces meaningful text with no recognized checklist, Fieldnotes saves the text for review. Use **Edit** to fix its format. A regeneration with unrecognized output leaves the prior summary intact.
- Summary generation reports known empty-output and context-limit errors. Other runtime errors identify the current stage and exception class. File-access errors distinguish reading recording details from saving. Diagnostic messages exclude transcript text, prompt text, and model output.

## Build and verification

- Host tests with a stubbed model passed for alternate checkbox styles, wrapped text and dates, fallback draft saving, preservation on failed regeneration, empty-output handling, runtime-stage feedback and simulated file-write failure. Both new regex patterns compile under ICU.
- Compiled with JDK 21, Android SDK and Build Tools 35, and D8 9.1.31. Reused the verified 2.2.5 resources, dependencies and models. The source package retains the Gradle build configuration.
- Archive integrity and APK alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.5.
- **APK SHA-256:** `f19e845a9dbd2d2235d1d43cf740b6ea2c40aa9b0764ded8a9ddc3625e29e9f8`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.5 specification](https://chatgpt.com/library?file_id=libfile_5144442aa2f08191a5f36a699486c8e9&account_id=personal)

## Earlier releases

## Preserve wrapped To-do Voice Memo tasks

Fieldnotes joins consecutive description lines belonging to an open checkbox before validating its due date or checking for duplicates. The saved checklist uses one Markdown line per task, so display, sharing and Obsidian export use the same complete description. A blank line, new list item, heading or other Markdown block ends the task. A date marker and its ISO date can appear on separate lines.

To repair a previously generated checklist with missing text, use **⋮ → Regenerate summary → To-do Voice Memo** from the saved transcript. Export the current checklist first if you want to retain edits or completed checkboxes.

## Build and verification

- Host regression checks passed for wrapped descriptions and dates, line endings, honorifics and decimals, completed task boundaries, deduplication, invalid dates, the no-task result, share text and Markdown export.
- Built with JDK 21, Android SDK 35, Build Tools 35.0.0 and D8 9.1.31. Updated the manifest and app dex and reused the verified 2.2.4 resources, dependencies, and models. The source archive retains the Gradle build configuration.
- Archive integrity and APK alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.4.
- **APK SHA-256:** `4d78399af6027d598062a62ce94865df6a93a6bfdc111fe76442de7729451a23`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.4 specification](https://chatgpt.com/library?file_id=libfile_ec52cca4b86481919946d06687168ae6&account_id=personal)

## Earlier releases

## Preserve the full executive summary

The Meeting Notes Markdown formatter extracted the first sentence of the first nonblank line of the executive summary. The sentence detector could treat the period in a title such as `Mr.` as the end of that sentence. The formatter now keeps the generated executive-summary text, including subsequent lines and sentences. The prompt still asks for one concise sentence. The action-item extractor keeps its abbreviation handling and source links from 2.2.3.

To repair a previously generated Meeting Notes summary, use **⋮ → Regenerate summary → Meeting Notes** from the saved transcript. Use **Export .md** first if you want to keep your edits.

## Build and verification

- Host regression checks passed for the full executive summary, Key Points, Main Topics, Decisions, and the two previously reported Action Items with their source links. The only sentence splitter in the summary path is in the action-item extractor.
- Built with JDK 21, Android SDK 35, Build Tools 35.0.0 and D8 9.1.31. Updated the manifest and app dex and reused the verified 2.2.3 resources, dependencies, and models. The source archive retains the Gradle build configuration.
- Archive integrity and APK alignment checks passed. APK Signature Scheme v2 and the signing certificate match 2.2.3.
- **APK SHA-256:** `2fef3837e45bec4032c8f6471e1db05a9f865c787c3b01f3aaa4ecd51c8df54d`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.3 specification](https://chatgpt.com/library?file_id=libfile_235210d52e388191ae8a0b24ab73035b&account_id=personal)

## Earlier releases

## Meeting Notes action item punctuation

A sentence boundary after an honorific such as `Mr.` could cut a commitment short even when the transcript held the entire sentence. Action item extraction now hides periods after recognized titles and initials followed by a capital letter while finding sentence boundaries. It uses the same offsets to extract the original text with punctuation intact. Commitments in separate sentences still produce separate action items. Speaker assignment and **View source** use the original transcript turn.

To repair previously generated Meeting Notes, open the recording, choose **⋮ → Regenerate summary**, and select **Meeting Notes**. This uses the saved transcript and replaces the existing summary, including any saved edits. Use **Export .md** first if you want a copy of those edits.

## Build and verification

- Host tests recovered both complete action items from the reported examples. Additional checks covered initials, decimal numbers, separate commitments, questions, negation, source links, and preservation of the following section. ICU reproduced the original false sentence breaks and confirmed that both example titles stay with their names.
- Compiled Java and dex with JDK 21, Android SDK 35, Build Tools 35.0.0 and D8 9.1.31. Rebuilt the manifest and reused the verified 2.2.2 resources, native libraries, model assets, and dependency dex. The source archive retains the Gradle build configuration.
- The APK passed archive integrity and alignment checks and uses the same APK Signature Scheme v2 and signing certificate as 2.2.2.
- **APK SHA-256:** `f09ddedea0e36514659afd4d1b36e6ad21ee95802ad87b5d788f8757b6882f66`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`

[Fieldnotes 2.2.2 specification](https://chatgpt.com/library?file_id=libfile_aca5dfd1821c8191b97a945d8a1f8794&account_id=personal)

## Earlier releases

## ElevenLabs keyword parser crash fix

Both the first cloud transcription and cloud re-transcription parse the keywords field before uploading. Android's ICU regex engine rejects the JVM-style inline `(?U)` flag used by 2.2.1. A blank keyword field also reached that code. Fieldnotes now uses an explicit whitespace and separator class after Unicode normalization. Blank keywords produce an empty list, and the API request omits the field. Duplicate removal and input validation still apply.

- Host ICU reproduced the previous regex compilation error and accepted the replacement. JVM regression checks passed for blank input, Unicode spaces, accented names, duplicates, and invalid terms. Final APK bytecode contains the replacement pattern.
- Compiled app Java and dex with JDK 21, Android SDK and Build Tools 35.0.0, and D8 9.1.31. Rebuilt the manifest and reused the verified 2.2.1 resources, native libraries, model assets, and dependency dex. The source archive retains the Gradle build configuration.
- The APK passed archive integrity and 16 KiB APK alignment checks. It uses APK Signature Scheme v2 and the same signing certificate as 2.2.1.
- **APK SHA-256:** `d06c16dbb8d01953112428607c860e6b17a3d6dbf482ecb6f148d6646cd61404`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`
- **Device check:** Update over the existing installation. Test a new ElevenLabs transcription with the keywords blank. Then try re-transcribing an existing transcript with optional keywords. Confirm the new result opens in preview and the saved transcript remains available until replacement is accepted.

[Fieldnotes 2.2.1 specification](https://chatgpt.com/library?file_id=libfile_3e14e44f31308191b6426acd17872f9f&account_id=personal)

## 2.2.1 installation rebuild

The Galaxy installer reported a problem with the 2.2.0 app file. The archived 2.2.0 APK passed ZIP integrity, signing and alignment checks. It differed from 2.1.1 in APK signing schemes and in the native-library extraction setting. The screenshot did not contain an Android installer error code.

- The 2.2.1 package restores the 2.1.1 APK Signature Scheme v2 and native-library packaging. The manifest specifies `extractNativeLibs=false`. The uncompressed native libraries pass the 16 KiB APK alignment check.
- The update uses the same signing key and package name as 2.1.1 and 2.2.0. The version code increases to 8.
- Application logic is identical to 2.2.0. This release changes the APK build and version metadata.
- **Build:** Rebuilt and linked the manifest with Android Build Tools 35.0.0 and the existing resource IDs. Preserved the verified 2.2.0 app dex and assets, then aligned and signed the resulting APK with the 2.1.1 signing scheme. The standard Gradle build could not finish because the execution environment blocked a dependency request. The source archive retains the usual Gradle build.
- **APK SHA-256:** `8e1f81194d604e6f31d011f9e4b797c4054ae770c31b9c12d911a0e8c5017af6`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`
- **Device check:** Install 2.2.1 while the prior build remains installed. Open an existing recording and confirm cloud transcription is available. If installation fails, obtain the Android installer error code before changing application data.

[Fieldnotes 2.2.0 source](https://chatgpt.com/library?file_id=libfile_e1e21e960084819188796d22cbe38038&account_id=personal) · [Fieldnotes 2.2.0 specification](https://chatgpt.com/library?file_id=libfile_318937310d088191a4338e2167528c2f&account_id=personal)

## ElevenLabs batch transcription

- Fieldnotes presents **ElevenLabs Cloud** beside the on-device action for audio without a transcript. **Re-transcribe audio** offers an engine choice for recordings with a transcript. A pending transcript stays available for review.
- **Separate speakers** starts off on each run. Keywords are optional and stay in the current dialog. Fieldnotes accepts a single word or phrase per line, normalizes whitespace, removes duplicate entries, and validates the documented limits before upload.
- Add, replace, or remove your own ElevenLabs key in Settings. The key is encrypted with an Android Keystore AES key and its ciphertext resides in the app's no-backup directory. The APK, source archive, diagnostics, and exports contain no credential.
- **Upload and transcribe** authorizes a single request containing the recording and entered keywords. The client streams the saved WAV once over HTTPS to `POST /v1/speech-to-text` with `xi-api-key` and a fixed-length multipart body. It sends `model_id=scribe_v3`, `timestamps_granularity=word`, `diarize=true/false` and `tag_audio_events=false`. Terms use repeated `keyterms` fields. Blank terms omit the field. The client uses the direct response and disables redirects and automatic app-level retries. Provider retention and billing apply to submissions.
- A private Android data-sync foreground service runs the upload and reads the result. The recording screen shows upload and processing status. Cancellation stops the local request. A timed-out or cancelled upload may already have reached ElevenLabs. The app retains the audio, current transcript and summary.
- Fieldnotes groups timed words into existing transcript turns using speaker changes, gaps and turn length. Speaker IDs map to local labels in first-appearance order. Missing labels are unassigned when separation was requested. Missing word timing falls back to plain transcript text when available. Provider labels do not identify people. You can rename speakers after accepting the preview.
- The cloud result uses the existing preview file. Accepting a first run saves the transcript. Accepting a re-transcription replaces the transcript and its speaker assignments. The recording timestamp header, playback, on-device summaries, To-do list sharing and Markdown export use the existing flows.

[ElevenLabs batch endpoint](https://elevenlabs.io/docs/api-reference/speech-to-text/convert) · [Scribe v3 models](https://elevenlabs.io/docs/overview/models) · [Keyterms](https://elevenlabs.io/docs/eleven-api/guides/how-to/speech-to-text/batch/keyterm-prompting)

## 2.2.0 build and verification

- **APK SHA-256:** `e2ff1192a309a351e124af8482a86190d83b30ebc62e0b746c4821dc8857842f`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`, verified against the 2.1.1 APK.
- **Build:** Compiled all app Java sources with JDK 21 against Android SDK 35. Used AAPT2 from Android Build Tools 35.0.0 and D8 9.1.31 to rebuild the manifest and app dex. Packaged them with the verified 2.1.1 APK's unchanged dependency dex, resources, and model assets, then aligned and signed the result. The source archive retains the standard Gradle build and model-fetch scripts.
- **Host checks:** Passed for keyword validation and multipart request fields, exact upload length, word timestamps, speaker mapping, omitted optional keywords, unlabeled fallback, rate-limit handling, and cancellation before upload. Verified the APK signature, version, SDKs, service type and payload.
- **Device checks pending:** Install over 2.1.1, enter a restricted key, and transcribe a short recording with and without diarization and keywords. Review playback and labels. Start a longer job, background Fieldnotes, and check cancellation and preview recovery. Verify that accepted results work with local summaries. Live provider and Android Keystore behavior require a device test.

[Fieldnotes 2.1.1 source](https://chatgpt.com/library?file_id=libfile_5730971b59d48191b612ce0a41bb7072&account_id=personal) · [Fieldnotes 2.1.1 specification](https://chatgpt.com/library?file_id=libfile_c0de3507d1688191a76538e6a72e286e&account_id=personal)

## Earlier release behavior and verification

## Share a task from a To-do Voice Memo

- Tap **Share** beside an individual checklist item. Fieldnotes opens the Android share sheet so you can select Samsung Reminder or any app that accepts plain-text sharing.
- Share the displayed task description as `text/plain`, with a valid saved due date on a separate `Due YYYY-MM-DD` line. The receiving app decides how to use the text. Enter the date in its date field if it needs one.
- Share sends one task per tap. The saved checklist, its completion state, the recording, and the Markdown export are independent of sharing. Dismissing the share sheet leaves the task as it was.

### 2.1.1 build and verification

- **Build:** Passed with `./gradlew --offline assembleDebug` on JDK 21, Gradle 8.9, Android Gradle Plugin 8.7.3, Build Tools 35.0.0 and D8 9.1.31. The build used a local copy of the Maven dependencies. The source ZIP points to the public repositories.
- **APK SHA-256:** `f84ff13f9df1c8bdca997e7cbd5d5e8ab6f41b40cca6b76d57f57494f29faae2`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`. The certificate matches the 2.1.0 APK.
- **Host checks:** Passed for dated, undated, edited and malformed-date task text. The 2.1.0 transcription, metadata and Markdown smoke checks passed again.
- **Pending device checks:** Install over 2.1.0, open an existing To-do Voice Memo, and share a dated and an undated task. Confirm Samsung Reminder and another installed text-sharing app receive the expected text. Cancel the share sheet and verify the checklist and its export. The prior Android checks below also remain open.

## Start here


- [Fieldnotes 2.1.0 source ZIP](https://chatgpt.com/library?file_id=libfile_5030ecdfd70481918ff5ddb8db0fec8a&account_id=personal)
- [Fieldnotes 2.1.0 specification](https://chatgpt.com/library?file_id=libfile_e3b34f2a095881919865bea9119f73a5&account_id=personal)
- [Fieldnotes 2.0.1 source ZIP](https://chatgpt.com/library?file_id=libfile_091113641718819199c481ec2ddd89d3&account_id=personal)
- [Fieldnotes 2.0.1 specification and test history](https://chatgpt.com/library?file_id=libfile_79e9bc5ebed08191acfe4cda1a915b01&account_id=personal)
- [Fieldnotes 2.0.1 APK](https://chatgpt.com/library?file_id=libfile_3899111711a08191b04db86c6eaa61e3&account_id=personal)
- [Approved recording workflow mockups](https://chatgpt.com/library?file_id=libfile_e497f7fc73b881918cbc27735c38a417&account_id=personal)
- [Private signing-key archive for in-place upgrades](https://chatgpt.com/library?file_id=libfile_282aa44ba1b08191aceb7a20e65cd19e&account_id=personal)


The 2.0.1 specification covers the existing app. This revision takes precedence for the changes below. The approved transcript header and Tasks frontmatter were added after the visual mockups. Use this document for those details.


## Rename a recording


- Long-press the recording name in the recordings list or the title at the top of its detail screen. Open a **Rename recording** dialog with an editable name field and **Cancel** and **Save** actions.
- Save the custom display name with the recording. Show it in both locations immediately and after reopening the app. Keep ordinary taps and existing date/detail information in the list.
- Treat a blank or whitespace-only saved name as clearing the custom name. Use the existing display fallback when a custom name is absent. Earlier recordings should open without migration work from the user.
- Keep the recording ID, WAV, transcript, and saved summary content associated with the same recording. Read the current custom name when exporting a To-do Voice Memo.


## Make speaker separation opt-in


- Place **Separate speakers** directly above **Transcribe audio**, as shown in the mockup. Offer the same choice before any re-transcription, including trials with a different Vosk model.
- Start the switch **off** for each new run. Capture the selection when the user starts the job. A prior run with separation on must not turn it on for the next run.
- Off runs Vosk only. Do not bind the speaker detection service or initialize its models. Generate timestamped transcript text and omit speaker labels, speaker counts, and speaker-failure messages for this intentional skip.
- On runs the callback-free sherpa-onnx flow in the separate `:speakers` process introduced in 2.0.1. Keep speaker naming and per-turn corrections available when separation produces labels. If the worker fails, continue with timestamped transcription and show the existing attribution-failure state.
- Preserve the saved transcript, speaker assignments, and saved summary during a trial, failed run, or cancelled run. Keep the existing preview and acceptance flow for replacements. Existing labeled transcripts should retain their labels until the user explicitly replaces them.


## Put the recording timestamp at the top of transcripts


- Show the recording date and time immediately before the first transcript turn, both on screen and in the exported transcript text. Use the same header for transcript previews. Include the time zone. Example: `Recorded Nov 28, 2026 at 3:08 PM EST`.
- Base the header on the recording's original stored date/time, independent of the time the transcript was generated or exported. Preserve the original local zone when available. For legacy dates with no saved zone, format the stored instant using the app's existing local-zone convention. If an older WAV import has only an import timestamp, identify it as such rather than claiming it came from the audio.
- Keep the per-turn elapsed timecodes and playback seeking. Render and serialize the recording timestamp as a header outside the spoken turns.


## Add the To-do Voice Memo prompt


Add **To-do Voice Memo** to the existing summary prompt picker alongside **Meeting Notes**. The prompt generates an editable checklist that can be exported through **Export .md**. Provide the model with the memo's local recording date as context for relative deadlines.


~~~text
Turn this voice memo into a Markdown checklist for the Obsidian Tasks plugin.


- Capture each concrete action the speaker wants to take or remember.
- Start each task with an action verb. Keep enough detail to act on it later.
- Give each independently completable action its own checkbox. Merge duplicates.
- Preserve stated names, quantities, and conditions. Leave out completed actions,
  background commentary, and ideas the speaker hasn't decided to act on.
- Use - [ ] Task description for each open task.
- When the speaker gives a clear deadline, append 📅 YYYY-MM-DD.
  Resolve relative dates such as “tomorrow” from the recording's local date.
  Omit the due-date marker if the deadline is missing or ambiguous.
- Return a ## Tasks heading followed by the checklist. If the memo contains no
  actionable tasks, write “No actionable tasks found.” under the heading.
~~~


### Markdown export


Fieldnotes adds YAML frontmatter from the saved recording. The model generates the checklist body. Always emit `recording_date` in ISO `YYYY-MM-DD` format using the date stored for the recording entry. Emit `title` only when the user saved a custom name. Quote and escape it as a YAML string. A display fallback or model-generated title does not populate this field. For WAV imports with no known original date, the entry date is the import date. Leave relative deadlines unresolved when the original local recording date is unknown.


~~~markdown
---
recording_date: 2026-11-28
title: "Weekend errands"
---


## Tasks


- [ ] Call the vet 📅 2026-11-30
- [ ] Pick up the prescription
~~~


For the same unnamed memo, export the same frontmatter with only `recording_date`. Keep task checkboxes and due-date markers in plain Markdown. Export the edited checklist when the user has made changes. [Obsidian Tasks date syntax](https://github.com/obsidian-tasks-group/obsidian-tasks/blob/main/docs/Getting%20Started/Dates.md)


## Acceptance checks


| Check | Expected result |
| --- | --- |
| Rename in list and detail | Long-press opens the dialog in both places. Save syncs the names, Cancel preserves the prior name, and reopening the app retains it. Clearing restores the fallback. |
| New transcription with switch off | No speaker worker launch. Timestamped lines are available without attribution. |
| New transcription with switch on | Worker launches on demand. Success enables speaker review. Worker failure leaves Vosk transcription usable. |
| Re-transcribe after an opted-in job | The new choice starts off. Cancelling or failing a trial preserves the current saved transcript and summary. |
| Transcript header | Screen, preview, and text export show a recording date, time, and zone above the first turn. Turn timecodes and playback seeking still work. |
| To-do Voice Memo named and unnamed | Both exports have `recording_date`. Only the named memo has `title`. Test a memo title with quotes and an export after renaming. |
| To-do Voice Memo due dates | Explicit dates and clear relative deadlines make valid Tasks markers. Undated, ambiguous, completed, and duplicate actions follow the prompt. Check the no-task result. |
| Regression and upgrade | Verify Meeting Notes, saved summaries, playback, WAV import, Vosk model settings and reprocessing. Confirm an in-place install over 2.0.1 keeps existing recordings. |


## 2.1.1 build and handoff


- The 2.1.1 changes build on the linked 2.1.0 ZIP. Keep offline recognition and summarization. The baseline uses Vosk Android 0.3.75, sherpa-onnx 1.13.2 with Pyannote Segmentation 3.0 INT8 and 3D-Speaker ERes2Net Base 16 kHz, and LiteRT-LM Android 0.18.1 with the existing Qwen2.5-1.5B-Instruct model.
- Follow the source README. The verified 2.0.1 toolchain used JDK 21, Gradle 8.9, Android Gradle Plugin 8.7.3, Build Tools 35.0.0 and D8 9.1.31. Run the existing asset scripts if necessary, then `./gradlew assembleDebug`.
- Extract the private signing-key archive and set `FIELDNOTES_SIGNING_KEYSTORE` to the absolute path of `fieldnotes-debug.p12` before building. Preserve package `com.jeff.fieldnotes` and verify the signing certificate SHA-256 is `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`, matching 2.0.1. Keep the private key out of the source ZIP.
- Deliver `Fieldnotes-2.1.1.apk`, `Fieldnotes-2.1.1-Source.zip`, and a versioned specification. Include this specification in the source ZIP as `fieldnotes/SPECIFICATIONS.md`. Update it with the APK hash, signing verification, build results, and any checks still unverified on Android.

## 2.1.0 release verification

- **APK:** `Fieldnotes-2.1.0.apk`
- **APK SHA-256:** `547231f6961b6d51c98d6ecb66d6f7dffb4e2635651ba7adabd3a99e1b3af6a9`
- **Signing certificate SHA-256:** `e226a4be2e44041f54c53ddd4b22faeb97575d704fbf2905610c53ecaeb7d3c3`. Android Build Tools verified the APK signature and confirmed that it matches the 2.0.1 APK.
- **Package:** `com.jeff.fieldnotes`, versionName `2.1.0`, versionCode `5`, minimum SDK 33, target and compile SDK 35.
- **Build result:** Passed with `./gradlew --offline assembleDebug` using JDK 21, Gradle 8.9, Android Gradle Plugin 8.7.3, Android Build Tools 35.0.0 and D8 9.1.31. A temporary local Maven proxy populated the dependency cache. The source ZIP uses the public Maven repositories.
- **Package checks:** The APK contains the To-do Voice Memo prompt and the speech and speaker-separation assets. The manifest keeps the speaker worker in the private `:speakers` process. The source archive includes this specification and excludes the signing key, SDK paths, caches, native archives and model binaries.

### Compatibility decisions

- `display-name.txt` stores the custom name alongside the recording. An empty file restores the existing list and detail fallbacks. `entry-time.txt` stores the original zone and distinguishes a new on-device recording from a new WAV import. The numeric timestamp in the recording directory remains the stored entry instant.
- Prior versions used the same directory and WAV formats for microphone recordings and imports. When the source of a legacy timestamp is unknown, the header says **Recording entry** and formats the stored instant in the device's current zone. New WAV imports display **Imported** and use their import zone. Relative deadlines lack a reliable anchor in both cases.
- Structured transcripts still use schema 1. A missing `separateSpeakers` field retains the existing speaker UI and labels. Replacement previews remain separate files until the user accepts them. The recording timestamp is rendered from entry metadata without becoming a transcript turn.
- The app saves the To-do checklist and its prompt identity together. On Markdown export it rebuilds the frontmatter from the recording, reads the current custom name and preserves the edited body.

### Checks run

| Check | Result |
| --- | --- |
| Build and package inspection | Full Java compilation and dexing passed. Android Build Tools verified the signature, package, SDKs and worker manifest. |
| Transcription control flow | JVM fixture with stubbed Android, Vosk and diarization APIs passed for worker bypass, opt-in alignment, timed transcript output, simulated worker failure, explicit preview acceptance, and preservation during cancellation and no-speech trials. |
| Recording metadata and upgrade compatibility | JVM fixture passed for original-zone retention after a device-zone change, import and legacy headers, preservation of 2.0.1 transcript labels, prompt seeding on an existing install, and preservation of a customized Meeting Notes prompt. |
| Obsidian Tasks Markdown | JVM fixture passed for edited checklist export, a renamed memo, clearing a name, duplicate tasks, invalid calendar dates, and the no-task result. Named and unnamed exports parsed as YAML, including a quoted title with a colon and backslash. |

### Pending Android checks

The APK was not installed on an Android device in this session. Run the acceptance checks above on Android, including an in-place upgrade from 2.0.1 with saved recordings, list and detail long-press behavior, switch defaults and worker behavior during real transcription, playback seeking, WAV import, alternate Vosk models, Meeting Notes, and Qwen's checklist generation and relative-date interpretation.
