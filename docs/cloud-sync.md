# Fitter cloud copy

Fitter backs up everything to **Firebase Realtime Database** in the **Fit App** project
(`fit-app-319912`), under the signed-in Google account. Other apps can read it by signing into that
same Firebase project with the same Google account.

- Database: `https://fit-app-319912-default-rtdb.asia-southeast1.firebasedatabase.app`
- Root: `/fitter/{uid}`, where `uid` is the Firebase Auth uid of your Google account.
- Access: only that uid can read or write it (`database.rules.json`).
- Direction: the phone is the source of truth and uploads its changes. On the first sign-in on a new
  install, Fitter downloads this copy and merges it into the phone before it uploads anything.
  Treat the data as **read-only** from other apps.

## Layout

```
/fitter/{uid}/
  meta/                      schemaVersion, email, displayName, lastUploadAt (server ms), timezone,
                             device, androidSdk, appVersion
  settings/                  backed-up app settings, each as { type, value }
  coach/                     weekly training minimums: targets, zones and every week (see below)
  days/{yyyy-MM-dd}/         one node per LOCAL calendar day (see meta/timezone)
    hc/                      Health Connect archive
    journal/                 Fitter's journal (see "Journal")
      food/                  food entries
      activity/              workouts, energy rows and the day aggregate
      weight/                weights and body measurements
      score/                 the daily score
      totals/                food and activity day aggregates
  foods/                     food catalogue
  routines/                  auto-add food routines
```

Day keys are local dates in the phone's timezone (`meta/timezone`, e.g. `Asia/Kolkata`), so a 23:30
workout lands on the day it happened. Times are epoch milliseconds, with an ISO-8601 twin (`…Iso`)
that carries the offset. Units are in the field names: `…M` metres, `…Km` kilometres, `…Kcal`
kilocalories, `…G` grams, `…Min` minutes, `…SecPerKm` pace.

## `days/{date}/hc`: Health Connect archive

Everything Fitter can read from Health Connect, from every app that writes to it (Garmin, Hevy,
Google Fit, Strava, Fitter itself).

| Path | Content |
|---|---|
| `sessions/{id}` | Every exercise session in full. `start`, `end`, `startIso`, `endIso`, `durationMin`, `exerciseType` (androidx int), `type` (e.g. `running`, `strength_training`, `walking`), `source` (package), `title`, `notes`, `recordingMethod` (`active` / `automatic` / `manual` / `unknown`), `segments[]`, `laps[]`. For runs only: `distanceM` and `paceSecPerKm`. Plus `coach`, how the weekly Coach counted it in minutes: `{ kind: strength\|cardio, counted, strength?, load?, zones?[6], noHr? }`; absent for sessions the Coach ignores (Fitter's own). |
| `nutrition/{id}` | Every nutrition record in full: `time`, `iso`, `end`, `name`, `mealType`, `source`, and `nutrients` with every nutrient Health Connect holds (e.g. `energyKcal`, `proteinG`, `totalCarbohydrateG`, `totalFatG`, `sugarG`, `sodiumG`…). |
| `weight/{id}` | `time`, `iso`, `kg`, `source`. |
| `hourly/{HH}/all` | Health Connect's own **de-duplicated** totals for that local hour: `steps`, `distanceM`, `totalKcal`, `activeKcal`. This is the best single "real" number, because Health Connect resolves overlaps between apps by your data-source priority. |
| `hourly/{HH}/bySource/{source}` | The same, as each app reported it. |
| `totals/all`, `totals/bySource/{source}` | Daily sums of the hourly values. |

`{id}` is the Health Connect record id and `{source}` is the package name, both made key-safe
(`.` → `%2E`, etc.; decode by percent-decoding).

**Don't add sources together.** Garmin, Google Fit and the phone count the same steps, and Google
Fit mirrors Garmin's distance, so summing `bySource` roughly doubles or triples the real figure. Use
`all`, or the maximum single source.

The archive is append-and-update. A day is replaced when Health Connect returns fresh data for it,
and it is **never deleted** because Health Connect stops returning old history, so it outlives what
Health Connect itself keeps. The first upload covers 120 days; later syncs refresh the last 21.
Steps, distance and calories are hourly, not the raw ~1,500 intervals a day.

## `coach`: weekly training minimums

Two weekly minimums: hypertrophy (strength) training, and zone-weighted cardio load. Up to
`targets.stretch` × each minimum still adds benefit. Weeks run Monday to Sunday, local time, and a
workout counts toward the week it started in. Cardio load is time in fixed heart-rate zones during
non-strength workouts, each minute weighted by its zone: Z0 < 100 bpm ×0.25, Z1 100–119 ×0.5,
Z2 120–139 ×1, Z3 140–159 ×2, Z4 160–179 ×3, Z5 ≥ 180 ×4. Cardio time with no heart rate counts as
Z0. Overlapping workouts from different apps are counted once. Durations are minutes, one decimal;
zone arrays have six entries, index = zone.

| Path | Content |
|---|---|
| `updatedAt`, `today` | When Health Connect was last read (ms), and the phone's date at upload. |
| `enabled`, `hrAccess` | Coach switched on; whether heart rate could be read (if not, all cardio counts as Z0). |
| `targets` | `strength`, `cardio` (minutes per week; cardio is weighted load), `stretch` (2). |
| `zones` | `floors` `[100,120,140,160,180]` (zone *i* > 0 starts at `floors[i-1]`), `weights` `[0.25,0.5,1,2,3,4]`. |
| `streakWeeks` | Weeks in a row with both minimums met; the current week joins once met. |
| `currentWeek` | Monday of the current week, `yyyy-MM-dd`. |
| `weeks/{monday}` | `start`, `end`, `inProgress`, `strength`, `cardio` (load), `zones` (clock minutes per zone, heart rate known), `zoneLoad` (load per zone; `zoneLoad[0]` includes no-HR time; sums to `cardio`), `noHr`, `met` `{ strength, cardio }`, `allMet`, and `sessions/{id}`: `start`, `end`, `startIso`, `day`, `exerciseType`, `type`, `source`, `title`, `kind`, `counted`, `overlap`, `strength` or `load`/`zones`/`noHr`, `avgBpm`, `peakBpm`, `hrSource`. |

Up to 26 weeks are kept.

## Journal

What the user logged in Fitter, plus what Fitter imported into its journal from Health Connect.

| Path | Content |
|---|---|
| `days/{date}/journal/food` | Every food entry that day. |
| `days/{date}/journal/activity` | Every activity-journal row that day, and the day aggregate. |
| `days/{date}/journal/weight` | Weights and body measurements. |
| `days/{date}/journal/score` | The daily score. |
| `days/{date}/journal/totals` | The food and activity day aggregates. |
| `foods/{key}` | The food catalogue. |
| `routines/{key}` | Auto-add food routines. |

The journal differs from the rest of the copy in a few ways:

- Epoch-ms fields end in `Ms` (`timeMs`, `startMs`), and their ISO-8601 twin drops the suffix
  (`time`, `start`). `durationMs` is a length in milliseconds. Energy is plain `kcal`, weight plain
  `kg`.
- Enums are stored by NAME, case-sensitive (`Running`, `Gram`), never as numbers. Maps keyed by an
  enum use the same names (`{ "Protein": 31.5 }`).
- `source` is `fitter` (logged in Fitter) or `healthConnect` (imported from Health Connect).
  Activity rows can also be `estimate`.
- Optional fields are left out, never null. Empty maps and lists are left out too.
- Firebase returns whole numbers as integers, so a decimal field such as `quantity` can come back as
  `2`, not `2.0`.

Item keys (`entries/{key}`) are built from the item itself, so an item keeps its key across syncs
and reinstalls:

- `hc-{safe(hcId)}` for an item that came from Health Connect.
- `t{epochMs}` for an item logged in Fitter, where `epochMs` is its `timeMs` or `startMs`. Editing
  its time changes its key.
- `-2`, `-3`, … are appended when items would share a key, e.g. two meals logged in the same
  millisecond.

`safe()` percent-encodes `.` `#` `$` `[` `]` `/` `%` and control characters as `%XX` (uppercase
hex), and turns an empty string into `%00`. The hcId `id/with.dots` gives the key
`hc-id%2Fwith%2Edots`. Read the id from the `hcId` field rather than decoding the key.

Each section's node for a day is rewritten whole when anything in it changes, and removed when the
phone has nothing left for that day, except where a section below says days are kept.

### `days/{date}/journal/food`: food entries

Every food entry of the day, at `entries/{key}`. An entry with `source: "fitter"` was logged in
Fitter (entries a routine added included) and has a `t{timeMs}` key. One with
`source: "healthConnect"` is a Health Connect nutrition record that Fitter imported. It has an
`hcId` and an `hc-{safe(hcId)}` key.

| Path | Content |
|---|---|
| `name` | Display name: the food's `title` if it has one, otherwise its `key`. |
| `meal` | `MealType` name, derived from the entry's local time (Fitter doesn't store a meal): `Breakfast` 05:00–10:59, `Brunch` 11:00–12:59, `Lunch` 13:00–15:59, `EveningSnack` 16:00–18:59, `Dinner` 19:00–22:59, `LateNightSnack` 23:00–23:59, `Other` 00:00–04:59. |
| `quantity`, `unit` | The amount, in `unit`, a `QuantityType` name: `Whole`, `Serving`, `Slice`, `Cup`, `Can`, `Gram`, `Milliliter`, `Kilogram`, `Liter`, `Gallon`, `Tablespoon`, `Teaspoon`, `Pound`, `Pint`. |
| `kcal` | Energy of the entry in whole kcal, as logged. |
| `nutrientsG` | `NutrientType` name → grams in the entry, rounded to 3 decimals. Names: `Carbs`, `Fat`, `Protein`, `AddedSugar`, `SaturatedFat`, `Sodium`, `Thc`, `Alcohol`. All in grams, sodium included. Missing when the food has no definition for `unit`. |
| `timeMs`, `time` | The entry's time: epoch ms, and ISO-8601 with offset. |
| `source` | `fitter` or `healthConnect`. |
| `hcId` | The Health Connect record id. Imported entries only. |
| `food` | The food's definition (below). |

A food is defined per base amount: 1 g for foods from the nutrition database, one unit of the
chosen quantity for custom foods, and the whole meal for an imported one. The same definition is
used by `food` on entries and routine items, and by `foods/{key}`:

| Path | Content |
|---|---|
| `key` | The food's unique name in Fitter. `hc:{hcId}` for an imported meal. |
| `title` | Optional display title, e.g. an imported meal's name. |
| `kcalPerBase` | kcal per base amount. |
| `basePerUnit` | `QuantityType` name → base amounts in one unit. |
| `gPerBase` | `NutrientType` name → grams per base amount. |

Grams of a nutrient in an entry are `gPerBase[n] × basePerUnit[unit] × quantity`, which is how
`nutrientsG` is computed. An imported meal is logged as `quantity` 1 of `Gram` with `basePerUnit`
`{ "Gram": 1 }`, so there `Gram` means the whole meal, not one gram. Its nutrients are at most
`Carbs`, `Fat` and `Protein`, the only ones Fitter imports.

`food` is the food's current definition, shared by every entry of that food. If the food is later
logged with a changed definition, older entries show the new `food` and `nutrientsG` but keep their
own `kcal`.

**Don't add `journal/food` to `hc/nutrition`.** An imported entry is the same Health Connect record
as `days/{date}/hc/nutrition/{id}`: its key is `hc-` plus that `{id}`. Fitter also writes its own
entries to Health Connect when it has permission, so those appear in `hc/nutrition` too, with
Fitter's package as the `source`.

Days older than the phone's oldest entry are never deleted, so the cloud can hold more history than
the phone. A full Health Connect nutrition re-import (for example the first sync of an install)
erases the phone's food journal. When Fitter detects that, it stops updating every day up to and
including the day of its last sync before the wipe, for as long as that install lasts. Those days
keep the journal as it was; later days update as usual.

### `days/{date}/journal/activity`: activity journal

Every row of the day's activity journal, at `entries/{key}`, and the day aggregate, at `totals`.

Each `entries/{key}`:

| Path | Content |
|---|---|
| `type` | `ActivityType` name, e.g. `Running`, `StrengthTraining`, `Walking`, `Yoga`, `Other`. All 103 are listed in `db/src/main/java/com/bruhascended/db/activity/types/ActivityType.kt`. Not the same names as `type` in `hc/sessions` (`running`). |
| `kcal` | Energy in whole kcal. What it covers depends on `source` (below). |
| `startMs`, `start` | Start: epoch ms, and ISO-8601. |
| `durationMs`, `end` | Length in ms, and the ISO-8601 end. Missing when the row has no duration, as on `estimate` rows. |
| `distanceKm`, `steps`, `intensity` | Distance, step count, and intensity 1–5 as the user set it. Only on workouts logged in Fitter, and optional there. |
| `source` | `fitter`, `healthConnect` or `estimate`. |
| `hcId` | Id of a row made from Health Connect data (`healthConnect` and `estimate` rows). |

What each `source` means:

- `fitter`: a workout logged in Fitter. Key `t{startMs}`.
- `healthConnect`: one day's part of a Health Connect exercise session, from any app. `hcId` is
  `{id}:{sliceStartMs}`, where `{id}` is the session's record id (as in `hc/sessions/{id}`) and
  `sliceStartMs` is where this part starts. A session over midnight gives one row per day. `kcal`
  is the active energy Fitter attributes to it, not total energy. `type` is Fitter's mapping of the
  Health Connect exercise type, which loses detail (stretching becomes `Pilates`, soccer
  `Football`, anything unmapped `Other`); `hc/sessions/{id}` has the original.
- `estimate`: Fitter's energy breakdown of a Health Connect day. At most one row of each type,
  starting at local midnight, with no duration:
  - `ActiveEnergy`: Health Connect active energy not attributed to any session. `hcId`
    `fitter-active-energy:{dayStartMs}`.
  - `PassiveEnergy`: resting energy, from the BMR and NEET set in Fitter's settings. `hcId`
    `fitter-passive-energy:{dayStartMs}`.
  - `ThermicEffectOfFood`: energy spent digesting food, estimated from that day's food macros.
    `hcId` `fitter-tef:{dayStartMs}`.

  Their keys are `hc-` plus the `hcId`, e.g. `hc-fitter-passive-energy:1727289000000`.

On a Health Connect day the rows add up to Fitter's estimate of total energy out: the
`healthConnect` rows plus `ActiveEnergy` are the active energy, and `PassiveEnergy` plus
`ThermicEffectOfFood` the passive energy. For active energy only, leave out `PassiveEnergy` and
`ThermicEffectOfFood`. For exercise only, leave out every `estimate` row.

`totals` (missing when all four are zero):

| Path | Content |
|---|---|
| `kcal` | Sum of the rows' `kcal`, to within 1 kcal; may have decimals. On a Health Connect day that is total energy out, passive included. On a day with only workouts logged in Fitter, it is just those. |
| `durationMs` | Sum of the rows' `durationMs`. |
| `distanceKm`, `steps` | On a Health Connect day, Health Connect's de-duplicated daily distance and steps (no row holds them), plus those of workouts logged in Fitter. Otherwise, the sum of the rows'. |

**Don't add `totals` to the rows**: it is their sum. **Don't add `journal/activity` to `hc`.** The
`healthConnect` rows are the sessions in `hc/sessions`, their energy and `ActiveEnergy` come from
the same Health Connect calorie data as `activeKcal` and `totalKcal`, and on a Health Connect day
`totals.steps` and `totals.distanceKm` are the same Health Connect figures as `steps` and
`distanceM` in `hc/totals/all`. `totals.kcal` and `hc/totals/all/totalKcal` are two estimates of
the same day's energy: use one. Fitter also writes its own workouts to Health Connect when it has permission, so
they appear in `hc/sessions` too.

Before the phone has imported activity from Health Connect, every day updates, and days older than
its oldest row are never deleted. After an import, only days from the day after its earliest
imported row onward update. The import covers about the last 120 days, so each day stops changing
about 120 days after it. Older days keep what was last uploaded.

A full Health Connect re-import, which Fitter runs often, rebuilds the phone's activity journal from
Health Connect and drops workouts logged in Fitter. Within the days that still update, such a
workout then remains only as the `healthConnect` row of Fitter's own export, without `distanceKm`,
`steps` or `intensity`, or disappears if it was never exported.

### `days/{date}/journal/weight`: weights

Every weight of the day, at `entries/{key}`. The key is `t{timeMs}` for a weight logged in Fitter
and `hc-{safe(hcId)}` for one imported from Health Connect.

| Path | Content |
|---|---|
| `kg` | Weight in kilograms, converted from `value` when `unit` is `Pound`. |
| `value`, `unit` | The weight as entered, and its `WeightType` name: `Kilogram` or `Pound`. |
| `timeMs`, `time` | Epoch ms, and ISO-8601. |
| `chest`, `waist` | Optional body measurements, in `bodyUnit`. |
| `bodyUnit` | `in` or `cm`, only when `chest` or `waist` is present. Fitter stores measurements as typed and labels them with its current unit setting, so this is that setting at upload time, not necessarily the unit they were typed in. |
| `source` | `fitter` or `healthConnect`. |
| `hcId` | The Health Connect record id. Imported weights only. |

Imported weights are the same records as `days/{date}/hc/weight/{id}`, so don't count both. Fitter
never writes weight to Health Connect, so weights logged in Fitter are only here.

Days older than the phone's oldest weight are never deleted. A full Health Connect weight re-import
(for example the first sync of an install) keeps only the last 120 days of Health Connect weights on
the phone. When Fitter sees older ones go, every day up to and including the day of the phone's new
earliest Health Connect weight stops updating and keeps what was last uploaded. If every Health
Connect weight goes, every day before today stops updating.

### `days/{date}/journal/score`: daily score

The day's score, if the user gave one. A missing node means the day wasn't scored. Scores are never
frozen.

| Path | Content |
|---|---|
| `fitness`, `diet`, `productivity`, `passion`, `wellness` | 0–4 each. |
| `total` | 0–100: the sum of the five × 5. |
| `note` | Optional free text. |
| `dateMs` | The local midnight Fitter stored for the day. Place the score by its date key instead: after a time-zone change, `dateMs` is midnight in the old zone. |

### `days/{date}/journal/totals`: day aggregates

The day's food and activity aggregates in one place. Either part can be missing.

| Path | Content |
|---|---|
| `food` | `{ kcal, nutrientsG }`: the day's food energy in whole kcal (the sum of the entries' `kcal`), and grams per `NutrientType` name, rounded to 3 decimals, zeros left out. Missing when the day nets to nothing. |
| `activity` | The same as `journal/activity/totals`. |

It repeats the other two sections, so don't add it to them. Fitter keeps `food` up to date as
entries are added and removed, so its `nutrientsG` can differ slightly from the sum of the entries'
when a food's definition changed after it was logged. It updates only for days both journals still
update: from the later of the food freeze and the activity window.

### `foods/{key}`: food catalogue

Every food the user has logged or created in Fitter, custom foods included. Each value is a food
definition (see the food journal) plus `name`, the display name. Imported Health Connect meals
(`hc:` keys) are not here; each lives only in its entry.

`{key}` is `safe(key)`. A name whose encoded form is over 700 bytes is cut to its first 80
characters, encoded, then followed by `~` and 12 hex characters of a hash of the full name. The
exact name is always in `key`.

Foods are added and updated here, never removed, even when the phone loses them.

### `routines/{key}`: auto-add food routines

Routines that log a set of foods automatically at a time of day, on chosen weekdays, between two
dates. The foods they log are ordinary `fitter` entries in `journal/food`, so don't add routines to
the food journal.

`{key}` is `safe("HHmm name")`, e.g. `0805 Breakfast oats`, with `-2`, `-3`, … when two routines
would share one.

| Path | Content |
|---|---|
| `name` | The routine's name. |
| `hour`, `minute`, `time` | When it runs, in local time: 0–23, 0–59, and `HH:mm`. |
| `daysMask` | Weekdays as bits: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64. |
| `days` | The same weekdays by name, e.g. `["Mon", "Wed", "Sun"]`. |
| `startMs`, `startDate` | First day it runs: epoch ms, and `yyyy-MM-dd`. |
| `endMs`, `endDate` | Last day it runs, inclusive. |
| `enabled` | Boolean. |
| `items` | List of the foods it logs, in order, each `{ name, quantity, unit, kcal, food }` as in a food entry. `kcal` is the energy the item logs. |

A routine deleted on the phone is deleted here.

## Reading it from another app

The other app must be registered in the Fit App Firebase project. Add its Android package with
SHA-1, or add a web app, in the Firebase console. It must sign in with the **same Google account**;
security rules match on the Firebase uid, not the email.

**Android (Kotlin):**
```kotlin
val uid = FirebaseAuth.getInstance().currentUser!!.uid
FirebaseDatabase.getInstance("https://fit-app-319912-default-rtdb.asia-southeast1.firebasedatabase.app")
    .getReference("fitter/$uid/coach/streakWeeks")
    .get().addOnSuccessListener { snap -> println(snap.value) }
```

**Web (JavaScript):**
```js
import { getAuth } from "firebase/auth";
import { getDatabase, ref, get, query, orderByKey, startAt, endAt } from "firebase/database";

const db = getDatabase(app, "https://fit-app-319912-default-rtdb.asia-southeast1.firebasedatabase.app");
const uid = getAuth(app).currentUser.uid;

const targets = (await get(ref(db, `fitter/${uid}/coach/targets`))).val();
// a range of days, by date key:
const sept = (await get(query(ref(db, `fitter/${uid}/days`),
  orderByKey(), startAt("2026-09-01"), endAt("2026-09-30")))).val();
```

**REST** (e.g. a script), with a Firebase ID token for that user:
```
GET https://fit-app-319912-default-rtdb.asia-southeast1.firebasedatabase.app/fitter/{uid}/coach/targets.json?auth={ID_TOKEN}
```
Use `?shallow=true` to list day keys without downloading them.

A server you control can use the Admin SDK with a service-account key instead. That bypasses the
rules, so keep the key private.
