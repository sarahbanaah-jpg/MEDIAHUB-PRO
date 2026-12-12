# MEDIAHUB-PRO security and integration audit

Audit date: 2026-12-12
Baseline: `main` at `41e801353d4eea1d2d2cfdb93aa55ee080ccf852`
Supabase project: `grdiscsxmmhlyoaxjnko`

## Findings requiring remediation

### Critical — device inventory is exposed in more than one path
- The Firestore `device_directory` rule previously allowed public reads. The implementation branch changes that rule to the existing owner-admin predicate.
- Supabase Edge Function `grimy-device-community` has JWT verification disabled. It accepts a public app key and uses a static password hash in function source for owner actions, with an in-memory IP throttle. The function uses a service-role client to read/delete installation inventory. Replace this with verified Supabase JWT authentication plus a server-side owner role/allowlist and durable rate limiting; move all secrets to Supabase secrets. Do not rely on a hidden screen or a password hash embedded in code.
- The Supabase `device_directory` table has RLS enabled, but the Edge Function's service-role client bypasses RLS. The function itself must enforce authorization before privileged queries.

### High — GRIMI AI endpoint is not user-authenticated
- Edge Function `grimi-ai` has JWT verification disabled and validates only a publishable app key plus a caller-supplied device UUID.
- Daily quota is associated with a caller-provided device identifier; it is not a reliable user identity and can be rotated/spoofed. Require a valid Supabase access token, derive the user ID from verified claims, and apply account/device limits server-side.
- The Android source tree on `main` has no GRIMI AI chat Activity/client wired to this Edge Function. The existing `MediaHubIntelligenceActivity` is local deterministic media analysis, not an online assistant. The focused-mode Home screen intentionally exposes only GRIMY BOARD and updates.

### High — split authentication model
- Login and `MainActivity` use the custom Supabase Auth client.
- `AdminActivity` and owner-admin visibility in settings use Firebase Auth/Firestore. The current sign-in flow does not establish a Firebase session, so these admin checks cannot be assumed to work.
- Reconcile on a single identity provider. Prefer Supabase Auth JWTs and server-side owner authorization for the admin API, or explicitly implement a secure Firebase custom-token bridge. Do not accept a client-provided admin boolean or editable user metadata as authorization.

### Medium — Supabase Auth setting
- Supabase security checks report leaked-password protection is disabled. Enable it in Auth password security settings and verify it after change.

### High — release signing and publishing
- The release workflow stopped at keystore restoration before assembling an APK. No release artifact from that run is verified.
- A base64-encoded signing keystore is tracked in the repository and the workflow includes an embedded fallback credential. Treat the credential material as exposed. Remove credential material from source and history, move the verified original signing credential to GitHub Actions secrets, and verify the signing certificate fingerprint against a previously trusted installed/released APK before publishing. Do not generate a replacement key if it would break update compatibility.

## Scope and validation status
- This audit did not deploy Edge Functions, alter Supabase production data, modify the updater, modify GRIMY BOARD, merge the branch, or publish an APK.
- The device-directory Firestore rule fix is staged on the implementation branch only. It requires Firestore Rules Emulator tests before merge.
- The phased feature implementation is not complete. No feature should be described as shipped until code, backend authorization, CI, installation smoke tests, and signing verification pass.
