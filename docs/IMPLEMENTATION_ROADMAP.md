# MEDIAHUB-PRO phased implementation

Baseline: `main` at `41e801353d4eea1d2d2cfdb93aa55ee080ccf852`.
Working branch: `implementation/phase-1-foundation`.

## Non-negotiable preservation
- Do not edit, replace, restyle, or disable the existing in-app updater.
- Do not modify Grimy Board / keyboard service while implementing the other phases.
- Keep the original app ID and signing identity; never substitute a debug key.
- Do not merge or publish until CI passes and the release APK signature is verified.

## Phase sequence

### Phase 1 — AI Intelligence 2.0 (in progress)
- [x] Add authenticated GRIMI AI chat UI and Supabase session refresh before requests.
- [x] Add local conversation persistence, clear-chat, and text export.
- [x] Require JWT verification at the GRIMI AI Edge Function and validate the caller with Supabase Auth.
- [x] Add per-user daily quota enforcement while retaining device and global caps.
- [ ] Add searchable multiple conversation threads, image/document understanding, and automated Android tests.

3. **Natural Voice Mode** — repair the existing AI entry point and ANR/crash path; use authenticated server-side AI proxy, bounded inputs, per-user quotas, conversation history, safe error states, and explicit loading/cancel behavior. Never embed provider secrets in the APK.
2. **Natural Voice Mode** — add speech input/output, selectable natural voices, interruption/cancel, lifecycle-safe audio focus, and permission handling.
4. **AI Tools** — document/image input, writing, coding, and research workflows with explicit file consent and upload disclosure.
5. **User Profiles** — profile preferences, usage summaries, chat history/search/export, and account deletion controls.
6. **Smart Notifications** — opt-in product announcements and feature alerts; keep security/update notices separate and preserve the updater's existing behavior.
7. **Community** — feedback and feature requests with abuse controls and privacy-safe public profile fields.
8. **Private Admin Command Center** — server-enforced owner authorization, private installation directory, user moderation, usage analytics, announcements, and immutable audit records.
9. **Security & Privacy** — RLS/Firestore rules audit, session revocation, data retention/deletion, permissions review, and secret hygiene.

## Device directory privacy work completed on implementation branch
- Supabase device-community Edge Function now requires a verified Supabase JWT.
- Owner list/delete actions require the verified owner email; the hard-coded owner password hash was removed.
- Device registration is opt-in, associates the installation with the authenticated user, and is visible only to the owner.
- Users can remove their own installation record.
- Legacy Firestore device-directory reads and writes are denied; public Device Center no longer displays the directory.

## Verified baseline risks to resolve before feature rollout
- Latest main release workflow failed at release-keystore restoration before APK build/signature verification.
- The repository contains a tracked encoded keystore and a workflow fallback credential. Treat the signing material as exposed; do not publish a build from it until the owner verifies the intended original signing identity and secures the credential in GitHub Actions secrets. Never print credentials in logs.
- The Android client uses Supabase Auth, while the admin activity currently uses Firebase Auth/Firestore. This split must be reconciled before admin features are relied on.
- The Firestore device directory had public read access. This branch changes it to owner-admin-only read access; owner identity remains the existing Firestore rule predicate pending a full Firebase/Supabase identity integration.
- Existing on-device MediaHub Intelligence is deterministic local media analysis, not the cloud Grimy AI assistant. Do not present it as an AI chat implementation.

## Release gate
For each phase: unit/compile tests, relevant backend security checks, Android build, install/smoke test, and signature verification against the known original signing certificate. Publish only after every gate passes.
