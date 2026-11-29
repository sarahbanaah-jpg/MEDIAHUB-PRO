# MEDIAHUB-PRO: Firebase-to-Supabase cutover

## Target architecture

Supabase is the target system of record for:
- Authentication and sessions (Supabase Auth)
- Profiles, one-to-one chats, messages, read state, call signalling records
- Chat media (private Supabase Storage bucket)
- Device directory, bans, announcements, admin audit and AI usage accounting

The hosted Supabase project is `MEDIAHUB-PRO`:
- Project ref: `grdiscsxmmhlyoaxjnko`
- Region: `ap-south-1` (Mumbai)
- API URL: `https://grdiscsxmmhlyoaxjnko.supabase.co`

The database foundation is applied and verified. The matching SQL migration is in `supabase/migrations/`.

## Important cutover constraints

This commit is a backend foundation, **not a completed Android client cutover**. The currently published Android app still uses Firebase Auth, Firestore, Firebase Storage and Firebase Functions. Do not remove those SDKs or disable the Firebase project until the replacement client has been implemented, tested and distributed.

Firebase Authentication passwords are not readable/exportable in plaintext. Existing accounts cannot be silently copied into Supabase Auth with their passwords intact. A production migration needs either:
1. a carefully validated Firebase password-hash export/import using Firebase Admin credentials and the exact Firebase hash parameters supported by Supabase; or
2. a planned account recovery/password-reset flow so each user establishes a new Supabase password.

Do not ask users to send passwords or service-account files through chat. Keep Admin credentials in a trusted local environment or secret manager.

## Push notification boundary

Firebase Cloud Messaging (FCM) is a delivery transport, not the database. The Android app currently registers FCM tokens and receives chat/developer notifications through an Android FirebaseMessagingService. FCM may remain as the push transport after Firebase Auth/Firestore/Storage/Functions are replaced. If the goal is to remove every Google Firebase component, a separate push provider and Android notification migration is required.

## Android client work required before cutover

1. Add the pinned Supabase Kotlin SDK modules (Auth, Postgrest, Realtime, Storage) and Ktor Android engine; configure the Kotlin serialization plugin compatible with the repository's Kotlin version.
2. Read only the Supabase project URL and publishable key from local/CI configuration. Never embed a Supabase secret/service-role key in the APK.
3. Replace `LoginActivity` with Supabase Auth sign-up, sign-in, password reset and session restore. Add a migration notice/account recovery flow for existing Firebase users.
4. Replace all Firestore profile/chat/message/call/device/ban/announcement reads and writes with typed Postgrest queries and Realtime subscriptions. Use canonical sorted UUID pairs for one-to-one chats.
5. Replace Firebase Storage chat uploads/downloads with the private `chat-media` bucket. Object paths must start with the chat UUID, e.g. `<chat-uuid>/<object-name>`.
6. Replace callable Firebase Functions for AI and developer announcements with authenticated Supabase Edge Functions. Keep any third-party API credentials as Edge Function secrets.
7. Retain FCM only if selected as the push transport; register tokens in `device_tokens` after Supabase authentication and move privileged sending into an Edge Function or trusted push worker.
8. Add an admin role only through Supabase `app_metadata` managed by a trusted server. Never trust user-editable metadata for admin authorization.
9. Test registration, login, password recovery, chat isolation, attachments, deletion/view limits, bans, admin actions, announcement delivery, notification permission and offline behavior on at least two devices.
10. Release a new signed APK and keep Firebase available for rollback until telemetry confirms successful migration.

## Schema and security

The migration enables RLS on every application table. Chat and message access is participant-scoped. Chat media is private and guarded by membership policies. Admin checks use `app_metadata.admin`, not user-editable metadata.

The current database schema intentionally contains no imported users or chat records. The old Firebase records have not been deleted or modified. A data export/import must preserve a mapping from old Firebase UIDs to new Supabase Auth UUIDs before importing profiles, chats, messages, bans or device registrations.

## Validation performed

- Supabase project status: `ACTIVE_HEALTHY`
- Migration applied successfully.
- All ten application tables are present with RLS enabled.
- Security and performance advisors were run; the mutable function search path and missing foreign-key indexes were addressed. Remaining advisor notices should be rechecked after real app traffic is introduced.
