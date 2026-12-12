# MEDIAHUB-PRO phased implementation

Baseline: `main` at `41e801353d4eea1d2d2cfdb93aa55ee080ccf852`.
Working branch: `implementation/phase-1-foundation`.

## Non-negotiable preservation
- Do not edit, replace, restyle, or disable the existing in-app updater.
- Do not modify Grimy Board / keyboard service while implementing the other phases.
- Keep the original app ID and signing identity; never substitute a debug key.
- Do not merge or publish until CI passes and the release APK signature is verified.

## Phase sequence

### Phase 1 — AI Intelligence 2.0 (implementation complete; device validation pending)
- [x] Add authenticated GRIMI AI chat UI and Supabase session refresh before requests.
- [x] Add local conversation persistence, clear-chat, and text export.
- [x] Require JWT verification at the GRIMI AI Edge Function and validate the caller with Supabase Auth.
- [x] Add per-user daily quota enforcement while retaining device and global caps.
- [x] Add message search to the saved conversation.
- [x] Android debug compilation and unit tests passed on the implementation branch.
- [ ] Add multiple conversation threads, image/document understanding, and automated Android tests.

### Phase 2 — Natural Voice Mode (in progress)
- [x] Add microphone speech-to-text input with runtime permission handling.
- [x] Add speak-latest and stop controls using Android Text-to-Speech.
- [x] Add installed voice selection and transient audio-focus handling.
- [ ] Verify natural voice quality and speech recognition on physical Android devices.

3. **AI Tools**
4. **AI Tools** — document/image input, writing, coding, and research workflows with explicit file consent and upload disclosure.
5. **User Profiles** — profile preferences, usage summaries, chat history/search/export, and account deletion controls.
6. **Smart Notifications** — opt-in product announcements and feature alerts; keep security/update notices separate and preserve the updater's existing behavior.
7. **Community** — feedback and feature requests with abuse controls and privacy-safe public profile fields.
7. **Private Admin Command Center** — server-enforced owner authorization, private installation directory, user moderation, usage analytics, announcements, and immutable audit records.
8. **Security & Privacy** — RLS/Firestore rules audit, session revocation, data retention/deletion, permissions review, and secret hygiene.

## Device directory privacy work completed on implementation branch
- Supabase device-community Edge Function now requires a verified Supabase JWT.
- Owner list/delete actions require the verified owner email; the hard-coded owner password hash was removed.
- Device registration is opt-in, associates the installation with the authenticated user, and is visible only to the owner.
- Users can remove their own installation record.
- Legacy Firestore device-directory reads and writes are denied; public Device Center no longer displays the directory.

## Verified baseline risks to resolve before feature rollout
- Latest main release workflow failed at release-keystore restoration before APK build/signature verification.
- The repository contains a tracked encoded keystore and a workflow fallback credential. Treat the signing material as exposed; do not publish a build from it until the owner verifies the intended original signing identity and secures the credential in GitHub Actions secrets. Never print credentials in logs.
- The legacy Firebase-backed AdminActivity remains in source but is no longer linked from Settings; the active private device-admin screen uses Supabase Auth and server-side owner checks. Full user moderation and announcements still need migration to Supabase.
- The legacy Firestore device directory is now denied for all clients; the active private directory uses the Supabase Edge Function.
- Existing on-device MediaHub Intelligence is deterministic local media analysis, not the cloud Grimy AI assistant. Do not present it as an AI chat implementation.

## Release gate
For each phase: unit/compile tests, relevant backend security checks, Android build, install/smoke test, and signature verification against the known original signing certificate. Publish only after every gate passes.
