# Deploying Kosh on Render

Kosh runs as **one service**: the Spring Boot app serves both the API and the website.
This guide uses Render for the app and Neon for Postgres; both have free plans that are fine for
a sandbox. For live traffic, use paid plans (no sleeping, backups with point-in-time recovery) and
work through the [production checklist](../README.md#running-in-production).

| What | Where | Free-plan limits |
|---|---|---|
| Postgres database | [Neon](https://neon.tech) | 0.5 GB storage |
| The app | [Render](https://render.com) | 512 MB RAM; **sleeps after 15 minutes idle**, and the first visit after that takes about a minute to wake up |

Sign in to both with your GitHub account. Total time: about 20 minutes.

## 1. Create the database on Neon

1. New project → name it `kosh`, Postgres version **16**, region **Asia Pacific (Singapore)** (closest to India).
2. On the project dashboard, open **Connect**. Turn **off** "Connection pooling" so you get the direct host
   (Flyway migrations need a direct connection).
3. You'll see a connection string like:
   ```
   postgresql://neondb_owner:AbC123xyz@ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require
   ```
   Split it into the three values Kosh needs:

   | Kosh setting | Value from the example |
   |---|---|
   | `KOSH_DB_URL` | `jdbc:postgresql://ep-cool-name-123456.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` |
   | `KOSH_DB_USER` | `neondb_owner` |
   | `KOSH_DB_PASSWORD` | `AbC123xyz` |

   Note the `jdbc:` prefix, and that the user and password are **removed** from the URL.

## 2. Deploy the app on Render

1. Push your latest code to GitHub (`render.yaml` must be in the repo root).
2. In Render: **New → Blueprint** → pick your `kosh` repository.
3. Render reads `render.yaml` and asks for the database values from step 1. Paste them.
   `KOSH_JWT_SECRET` is generated for you, and `KOSH_ENV=production` makes the app refuse to start
   with unsafe settings. Leave `KOSH_MUNIM_URL` empty for now (see step 4).
4. Click **Apply**. The first build takes 5–10 minutes (it builds the website, then the Java app).
5. When the status shows **Live**, open the URL Render gives you, like `https://kosh-xxxx.onrender.com`.

Check it:
```bash
curl https://kosh-xxxx.onrender.com/actuator/health     # {"status":"UP",...}
```
Then open the site, create an account, and take a payment from **Test storefront**.

## 3. Create the first staff user

In the service's **Environment** tab add `KOSH_ADMIN_EMAIL` and a strong `KOSH_ADMIN_PASSWORD`
(`openssl rand -base64 24`). After the redeploy, sign in at `/signin` to reach the staff console,
then delete both variables. The user stays.

## 4. Connect Munim (optional)

Deploy Munim (its README has the steps), then set `KOSH_MUNIM_URL` to its address, for example
`https://munim-xxxx.onrender.com`. The dashboard's **Ask Munim** panel then hands investigations to it.

Render redeploys on every push to `main`.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| Build fails at `npm ci` | `web/package-lock.json` is missing from the repo. Commit it. |
| App starts, then exits with `Connection refused` or `UnknownHost` | `KOSH_DB_URL` is wrong: missing `jdbc:`, or still contains `user:password@` |
| `password authentication failed` | Wrong `KOSH_DB_USER` / `KOSH_DB_PASSWORD`, or you reset the password in Neon |
| `Out of memory` / restarts | Check `JAVA_TOOL_OPTIONS` is set as in `render.yaml` |
| First page load takes ~1 minute | The free plan was asleep. Upgrade the plan to keep it running |
| `Refusing to start with KOSH_ENV=production: …` | The message names the setting. Usually a missing or short `KOSH_JWT_SECRET` |

## Open sign-up

Anyone who can reach the site can create a marketplace account. Sign-up is rate-limited per IP
address. If the deployment is only for your team, put it behind your SSO proxy or network allow-list.
