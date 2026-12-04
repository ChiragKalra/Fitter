# Fitter web — local dev harness

Runs the read-only dashboard in `web/functions/site/app/` against the **Firebase emulators**, with a
realistic fixture of `/fitter/{uid}` (shaped per `docs/cloud-sync.md`). Nothing here touches the real
project: `demo-*` projects need no credentials and cannot reach production.

## Files

| File | What |
|---|---|
| `firebase.emulator.json` | Auth (9099) + Database (9000) emulators. Separate from the repo's `firebase.json`. |
| `database.rules.dev.json` | Dev rules: `fitter/$uid` is readable only by `auth.uid === $uid`, and only for `dev-owner-uid` / `dev-empty-uid`. Writes are refused (the seed loads with the emulator's admin token). |
| `make-seed.mjs` | Generates `seed.json`: 43 days of day archives and 20 weeks of the weekly Coach, ending today (Asia/Kolkata). The Coach's minutes and cardio load are summed from per-session heart-rate zone minutes, not hand-written. |
| `seed.json` | The fixture (committed, generated for 2026-12-05: archives 2026-10-24 … 2026-12-05, Coach weeks from 2026-07-20). |
| `load-seed.mjs` | Creates the three dev users in the Auth emulator and PUTs `seed.json` into the database emulator. |
| `serve.mjs` | Static server for the app **with the production CSP** (plus the emulator origins in `connect-src`). |
| `shots.mjs` | Headless-Chrome screenshots of every view at 390×844 and 1280×800, reporting console errors, CSP violations, failed requests, horizontal overflow and injected elements. |

## Run it

Needs Node 22+, Java 11+ (for the emulators) and the Firebase CLI.

```sh
# 1. emulators (from the repo root; leave running)
firebase emulators:start --config web/dev/firebase.emulator.json --project demo-fitter

# 2. users + data (another terminal)
node web/dev/load-seed.mjs            # or: node web/dev/load-seed.mjs --empty
#    optional: regenerate so the fixture ends today
node web/dev/make-seed.mjs && node web/dev/load-seed.mjs

# 3. serve the app with the production CSP
node web/dev/serve.mjs 8080           # (python3 -m http.server also works, without the CSP)

# 4. open
open "http://127.0.0.1:8080/#/coach"
```

### Dev sign-in

When — and only when — the page's hostname is `localhost` or `127.0.0.1`, `app.js` imports `dev.js`,
which connects Auth and the Database to the emulators and signs in with the Auth emulator's fake
custom token (`signInWithCustomToken(auth, '{"uid":"dev-owner-uid"}')`). No password or key exists.
Pick the user with a query parameter:

| URL | User | Shows |
|---|---|---|
| `/?#/coach` or `/?dev=owner#/coach` | `dev-owner-uid` (`dev-owner@fitter.test`) | the seeded data |
| `/?dev=empty#/coach` | `dev-empty-uid` | "Nothing synced yet" in every view |
| `/?dev=denied#/coach` | `dev-stranger-uid` | "Access denied — this account isn't allowed" |

`load-seed.mjs --empty` empties the whole database instead, if you want the owner to see empty states.
In production none of this can run: the check is on `location.hostname` only, and the CSP would block
the emulator hosts anyway.

### Screenshots

```sh
node web/dev/shots.mjs /path/to/out http://127.0.0.1:8080/
node web/dev/shots.mjs /path/to/out http://127.0.0.1:8080/ --only coach,health
```

`TODAY=2026-12-05` pins the dates the script opens. A line starting `WARN` lists what went wrong on
that page (the `journal-xss` page always prints its check: `0:true` means no injected elements and
the `<img onerror>` food name shown as text).

## What's in the seed

`uid = dev-owner-uid`, timezone `Asia/Kolkata`, generated for 2026-12-05 (a Saturday):

- **Coach (`coach`):** two weekly minimums, hypertrophy 2 h and cardio load 6 h (360 weighted
  minutes), stretch 2×; fixed heart-rate zones Z0 <100 … Z5 180+ bpm weighted ×¼ ×½ ×1 ×2 ×3 ×4;
  20 weeks (2026-07-20 … 2026-11-30). This week: hypertrophy met, cardio load short, 12 min of a
  run without heart rate (`noHr`, counted as zone 0). The three weeks before it meet both
  (`streakWeeks = 3`); 2026-11-02 passes 2× on hypertrophy; 2026-10-26 had three days off sick;
  2026-09-28 is a holiday week (two walks); two weeks have a Sunday walk with no heart rate.
  Google Fit's mirror of each Garmin run shows up as a duplicate (`counted 0`, `overlap` = its
  length). No `days/*/coach`, `coach/summary`, `coach/rules` or `coach/plan`.
- **Sessions (`hc/sessions`, last 43 days):** Hevy "Push Day", "Pull Day" and "Leg Day" (with
  segments), Garmin easy and tempo runs with distance, pace and laps plus the Google Fit mirror of
  each (no distance of its own), Garmin long rides, ellipticals, spin sessions and intervals, Google
  Fit automatic walks, and Fitter's phantom 9-minute rowing session. Each carries its `coach` share
  (`kind`, `counted`, and `strength` or `load` + `zones[6]` + `noHr`), except Fitter's own
  sessions, which the Coach ignores.
- **Hourly:** `all` plus `bySource` for Garmin, Google Fit and the phone (which overlap on purpose).
- **Journal:** Fitter-logged foods (oats in grams, milk in cups, banana, whey, dark chocolate) and
  imported MyFitnessPal meals, including one named `<img src=x onerror=alert(1)> "Protein" bar & co`
  for XSS testing; `healthConnect` activity rows plus the three `estimate` rows; weights (Fitter and
  Garmin), scores with notes, `journal/totals`.
- **Other:** `meta`, `settings` (goals, the Coach's two targets, reminder and behind-pace check
  time), `foods`, `routines`.

## Stop

`Ctrl-C` the emulators and the server. The emulators keep nothing on disk.
