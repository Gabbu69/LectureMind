# LectureMind privacy notice

Effective 13 December 2026 · Version 1.1.0 early access

LectureMind records lectures only after you confirm you have permission and Android grants microphone access. Obtain permission from your instructor and other participants before recording.

## Data on your phone

Lecture titles, subjects, recordings, bookmarks, transcripts, notes, reviewers and quiz attempts are stored in the app's private Android storage. Audio is not separately encrypted by LectureMind; protection depends on Android's app sandbox and device encryption. Provider API keys are encrypted using AES-GCM with an Android Keystore key. The Settings screen prevents screenshots of key entry. Android cloud backup is disabled.

LectureMind has no account system, ads, analytics or application server. It does not upload lectures automatically for AI processing.

## Optional AI processing

Pasting text, correcting transcripts and building an offline reviewer run locally. Copy actions place text on the system clipboard. Other apps, keyboards and clipboard sync may have access to it.

**Send & transcribe** sends pending audio sections, language and spelling hints and up to 240 characters of the preceding transcript for context to your selected provider. **Send & generate** also sends the title and transcript, including corrections or pasted text, to Gemini or OpenAI. The app reuses saved transcript sections. A temporary server failure can trigger one retry. [Google's free tier](https://aistudio.google.com/docs/pricing) may use submitted content to improve products. Avoid sending sensitive information. The provider receives your API credential to authorize the request. Internet access, model access, quota and provider charges may be required.

The app requests `store=false` for Gemini Interactions and OpenAI Responses. This does not guarantee zero provider retention. Review the selected provider's current terms and data policies before sending sensitive content. Cancellation stops local work/network requests where possible; a request already received by a provider may still be processed or billed.

## Deletion and exports

Deleting a lecture removes its local recordings, generated content, quiz attempts and temporary job files. You can remove saved provider keys in Settings. Uninstalling removes the app's local library and keys. Files exported to another app or shared with others are separate copies and must be managed there. Provider-side data is governed by the provider's policies.

## Questions or reports

Use the repository's issue tracker for general questions. GitHub issues are public: do not attach API keys, private audio, personal information or confidential lecture content. This notice describes the current source implementation; device and provider verification limits are listed in [VERIFICATION.md](VERIFICATION.md).
