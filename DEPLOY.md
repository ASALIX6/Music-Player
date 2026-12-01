# Deploying Asali Player

This project was created with [AppMuse](https://appmuse.dev) and exported as a
self-hostable bundle. Follow the steps below to run it on your own infrastructure.

> **Quick check before deploying**
>
> Open `backend/.env.example` to see every secret/URL you must set when
> you deploy. The hosted version of these values has been redacted —
> generate fresh secrets with `openssl rand -base64 48` for each
> JWT_SECRET / API_KEY field. **Never commit a real `.env` to GitHub.**

## Archetype: CRUD content

This app uses a standard backend + Android app stack with auth, list/detail
screens, and Postgres-backed persistence. Both halves are required.


## Backend

### Vercel / Railway / Render

1. Create a new project pointing at this repo
2. Set the build command to `cd backend && npm install && npx prisma generate && npm run build`
3. Set the start command to `cd backend && npx prisma db push && npm start`
4. Copy every key from `backend/.env.example` into the platform's env-var UI

### Database

You need a Postgres instance. [Supabase](https://supabase.com),
[Neon](https://neon.tech), and AWS RDS all work. Set `DATABASE_URL` to its
connection string. The first `prisma db push` creates the tables; subsequent
deploys re-apply schema changes non-destructively (pass `--accept-data-loss`
only if you understand it WILL drop columns with data).

### Redis (optional)

Cache + rate-limit storage. If you skip Redis, both fall back to in-memory
mode — fine for a single backend instance, problematic at scale. Use
[Upstash](https://upstash.com) for a free hosted Redis if you want it.


## Android app (Kotlin)

This is a native Android app (Jetpack Compose). The Gradle project is rooted
at `app/`. You need JDK 17 + the Android SDK (Android Studio bundles both).

### Backend URL + API key

AppMuse injects `API_URL` / `API_KEY` as `BuildConfig` fields at build time.
For a self-host build, set them yourself — either hardcode the `buildConfigField`
values in `app/build.gradle.kts`, or read them from `gradle.properties`
(`API_URL=...`, `API_KEY=...`) and reference them in the `buildConfigField` lines.

### Run on a device / emulator

```bash
cd app
./gradlew installDebug
# or open the `app/` folder in Android Studio and press Run
```

### Build a release APK

```bash
cd app
./gradlew assembleRelease
# output: app/build/outputs/apk/release/app-release.apk
```

### Build an app bundle (.aab — required for Play Store)

```bash
cd app
./gradlew bundleRelease
# output: app/build/outputs/bundle/release/app-release.aab
```

For Play Store distribution you must configure signing — generate a keystore
and add a `signingConfigs` block in `app/build.gradle.kts`.
[Android docs: sign your app](https://developer.android.com/studio/publish/app-signing)
is the canonical guide.


## CORS for production

Set `CORS_ORIGIN` on the backend to your app's actual origin (eg.
`https://yourapp.example.com` or the Android `appmuse://` scheme). The
hosted version uses a permissive default that does NOT match your domain;
update it before exposing the API publicly.

## Connectors / integrations

If your app uses third-party services (Firebase, Cloudinary, Stripe, etc.),
each has its own credentials. `backend/.env.example` lists which env vars
to set; obtain the actual values from each provider's dashboard.

## Need help?

The original AppMuse-built version of this app is still available at
[appmuse.dev](https://appmuse.dev) — you can iterate there and re-export
whenever you want a fresh self-host bundle.
