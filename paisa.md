# Paisa

## Purpose

Paisa is an Android money tracker. It reads bank SMS. It logs each spend and each income. It sorts them into categories. It shows where the money goes.

The app is fully offline. It has no network permission, no account, and no cloud.

## Users

One person in India. The person gets a bank SMS for each card, UPI, and account transaction. The person wants a monthly view of spending without typing entries by hand.

## Tech stack

- Language: Kotlin. No libraries. No Gradle.
- Platform: Android. Plain `Activity` and custom views. No XML layouts for screens.
- Storage: SQLite through `SQLiteOpenHelper`. Settings in `SharedPreferences`.
- Charts: custom views in `Charts.kt`.
- Fonts: Space Mono Regular and Bold (OFL) in `app/assets/` (`mono.ttf`, `mono-bold.ttf`); licence in `docs/fonts/`.
- Build: `build.sh`. It runs aapt2, kotlinc, d8, zipalign, and apksigner.
- Tests: `test/Test.kt` (parser, Bayes, and Memory), `test/cat_check.py` (category SQL). Both run inside `build.sh`.
- UI tests: `uitest.py` drives an emulator or phone over adb (dump the screen, tap by text, type).

## Main modules

- `SmsParse.kt`: turns an SMS into kind, amount, payee, and category. Holds the skip words.
- `SmsStore.kt`: scans the inbox. `SmsReceiver` parses each new SMS at once. Builds a unique signature per SMS.
- `Db.kt`: schema (including the `acct` table of opening balances, account type, and monthly limit), migrations, category rules, month queries, totals, search, review groups.
- `Learn.kt`: `Memory` compares a new entry with the entries the user sorted (payee, amount, time, day, account).
- `Tag.kt`: tag-at-payment notification (one short vibration) with category buttons and a Note button (inline text box); `TagReceiver` saves a tap or a note. `Tag.limit` sends the spending limit warnings.
- `Remind.kt`, `Reminder.kt`: review reminder (Off, Daily, Weekly, Monthly, with time and day, set in Settings). `Remind.next` computes the next time. `Reminder` sets an inexact `AlarmManager` alarm and posts the notification. `ReminderReceiver` also reschedules after boot.
- `Bayes.kt`: guesses a category for a payee that the user never sorted and that has no rule.
- `MainActivity.kt`: screens (Transactions, Accounts, Analyse, Review, Settings, Add entry), splash, navigation.
- `Ui.kt`, `Theme.kt`: shared views, dialogs, colours, fonts, light and dark themes.
- `Charts.kt`: donut, bars, and trend views.

## Data flow

1. An SMS arrives, or the user opens the app and starts an inbox scan.
2. `SmsStore.add` drops SMS older than the start date.
3. `parseSms` extracts amount, kind, and payee. SMS that match a skip word are dropped.
4. `Db.decide` sets the category. First `Memory`: if all of the user's sorted entries for this payee agree, it uses that category. If they differ, the closest amount (then time, day, account) gives a guess. If no guess is clear, the row stays in Other. Then a saved payee rule, then the keyword guess, then `Bayes`. A guess marks the row `auto`.
5. `Db.add` inserts the row. The UNIQUE `sig` column makes repeat scans safe.
6. For a live SMS only: if the row is in Other or only guessed, `Tag.notify` shows a notification. Its buttons come from `Db.suggest`: the guess, the categories the user gave this payee, then the most used. A tap calls `setCategory`, the same as a save in the app. Note saves `txn.note` and shows the notification again with three categories. A tap on the text opens the edit dialog. For every new expense, `Tag.limit` also checks the account's monthly limit. It sends one warning at the "Warn at" percent (Settings) and one when the limit is reached. The same check runs for manual entries.
7. The screen reads month totals and lists from `Db` and draws them.
8. When the user changes a category, `Db` marks that one row `taught` (an example) and `edited`. Then `relearn` re-decides every row that is not `taught`. Other `taught` rows never change. A payee rule is still saved as a fallback, but not for gateway or bank payees (`GENERIC`). A rescan does not change edited rows.
9. Category "Ignore" keeps card bills and own-account transfers out of all totals.

## Facts from the source tree

<!-- AUTO:BEGIN (written by hooks/gen_paisa_facts.py; do not edit) -->
- Database version: 12
- Tables: txn, acct, skip_pat, rule, cat, cat_alias, acct_alias
- Permissions: READ_SMS, RECEIVE_SMS, POST_NOTIFICATIONS, VIBRATE, RECEIVE_BOOT_COMPLETED
- Min SDK: 26. Target SDK: 34.
- `app/src/com/paisa/app/Bayes.kt`: 64 lines
- `app/src/com/paisa/app/Charts.kt`: 147 lines
- `app/src/com/paisa/app/Db.kt`: 519 lines
- `app/src/com/paisa/app/Learn.kt`: 78 lines
- `app/src/com/paisa/app/MainActivity.kt`: 680 lines
- `app/src/com/paisa/app/Remind.kt`: 31 lines
- `app/src/com/paisa/app/Reminder.kt`: 44 lines
- `app/src/com/paisa/app/SmsParse.kt`: 161 lines
- `app/src/com/paisa/app/SmsStore.kt`: 74 lines
- `app/src/com/paisa/app/Tag.kt`: 112 lines
- `app/src/com/paisa/app/Theme.kt`: 88 lines
- `app/src/com/paisa/app/Ui.kt`: 422 lines
- `test/Test.kt`: 112 lines
- `test/cat_check.py`: 182 lines
<!-- AUTO:END -->

## Current status

- The app works on Android 8+ (SDK 26).
- Features done: account and card per entry, opening balances carried forward month to month, inbox scan, live receiver, Transactions, Accounts tab (opening balance, type, monthly limit, rename), limit warning notifications, Analyse, search, recurring view, manual entry, category rename and delete, payee review banner, tag-at-payment notification, theme setting, start-date setting, review reminder (daily, weekly, or monthly, with a chosen time).
- The "Thermal Roll" UI (2026-12-05) replaced "Passbook": a receipt roll printed from a slot, Space Mono, receipt-slip logo and launcher icon, slip splash, paper-feed and print motion, dialogs as paper sheets.
- Transactions shows only entries and the sort box. The month totals (opening, spent, income, net, transfers, closing) are at the top of Accounts.
- The last audit fixed data loss, parser skip words, and threading.
- The build is local only. There is no CI.
- The test SMS in `test/Test.kt` and the screenshots use invented names, account numbers, and amounts.

## Open problems

- A repeat SMS can be lost. If the live receiver misses the second copy of an identical SMS on one day, a later scan can skip it. See the `shortcut:` comment in `SmsStore.kt`.
- Bump `PV` in `MainActivity.kt` with every parser change. Without it, a phone that already scanned never re-reads old SMS with the new parser.
- The parser targets Indian bank SMS formats. Other formats may not parse.
- The Bayes guess has high thresholds. Many payees stay uncategorised until the user sorts them.
- `relearn` checks every unsorted row against all examples on the UI thread. See the `shortcut:` comment in `Db.kt`.
- Labels made before v9 can be wrong: the old save moved every entry of a payee, including entries the user had sorted another way.
- The signing key lives in `~/.android/`. If the key is lost, the user cannot update the installed app without wiping its data.
- There is no data export and no backup. A reinstall loses all data.
- Tests do not cover the UI in CI. UI checks are manual adb scripts.

## Next steps

1. Add the inbox `_id` to the SMS signature. This closes the lost-repeat problem.
2. Add CSV export and import for backup.
3. Add parser samples for more banks. Add each sample to `test/Test.kt`.
4. Add budgets per category. Account limits exist already.
5. Run `build.sh` and the unit tests in CI.
6. Decide how to distribute the app. Check the store rules for `READ_SMS` first.
