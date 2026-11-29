# Background developer announcements

MEDIAHUB-PRO installations subscribe to the Firebase Cloud Messaging topic
`mediahub_developer_announcements` when the app starts. The app's existing
`ChatNotificationService` displays data-only announcement pushes while the
app is in the background or not currently open.

## Publish an announcement

The callable Cloud Function `publishDeveloperAnnouncement` sends an
announcement to that topic. It accepts:

```json
{
  "title": "The next beta project",
  "body": "Developer Grimy will announce the next beta-testing project soon."
}
```

The caller must be signed in and have the server-managed Firebase custom claim
`admin: true`. Do not accept an admin flag from the app or expose a service
account key in the APK.

An authorized operator must assign the claim from a trusted environment using
the Firebase Admin SDK, for example:

```js
await getAuth().setCustomUserClaims(UID, { admin: true });
```

Then deploy the Cloud Function from the repository's configured Firebase
project:

```bash
cd functions
npm ci
npm run lint
cd ..
firebase deploy --only functions
```

## Device requirements and limitations

- Each existing installation must receive an app update and launch it once to
  subscribe to the announcement topic. New installations subscribe on first
  launch.
- Android 13+ users must grant the app notification permission. Users can
  disable the announcement notification channel at any time.
- Android/OEM battery restrictions, connectivity, force-stop state, and FCM
  delivery conditions can delay or prevent display. No app can guarantee
  delivery when the operating system or user blocks notifications.
- This channel is independent of chat authentication and does not require
  users to open the app after the topic subscription has been established.
