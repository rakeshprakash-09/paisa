# Paisa

Paisa is an Android money tracker. It reads your bank SMS, logs each spend and each income, and shows where the money goes.

Paisa is fully offline. The app has no internet permission, no account, and no cloud. Your data stays on the phone.

<p>
<img src="docs/screenshots/01_transactions.png" width="32%" alt="Transactions: the entries of the month on a receipt roll">
<img src="docs/screenshots/02_accounts.png" width="32%" alt="Accounts: month totals and the balance of each account and card">
<img src="docs/screenshots/03_analyse.png" width="32%" alt="Analyse: spend by category with bars and percentages">
</p>
<p>
<img src="docs/screenshots/04_sort_payees.png" width="32%" alt="Sort payees: entries that need a category">
<img src="docs/screenshots/05_category_picker.png" width="32%" alt="Category picker">
<img src="docs/screenshots/06_edit_entry.png" width="32%" alt="Edit entry: amount, payee, note, category, account, date, and the SMS">
</p>

The screenshots use invented SMS on an emulator.

## Features

- **Reads bank SMS.** Paisa scans the inbox and reads each new SMS when it arrives. It finds the amount, the payee, and the account or card. A repeat scan does not add duplicates.
- **Sorts entries into categories.** Paisa uses keywords, your payee rules, and a small Bayes model.
- **Learns from you.** When you sort an entry, Paisa learns from the payee, amount, time, and account. One payee with two purposes (for example, snacks and fees) is told apart by amount.
- **Asks at payment time.** When Paisa is not sure about a new SMS, a notification asks for the category. You can also type a note there.
- **Transactions tab.** The entries of the month, grouped by day. Tap an entry to edit it. Long-press an entry to delete it.
- **Accounts tab.** The month totals (opening, spent, income, net, closing) and the balance of each account and card. Each month opens with the closing balance of the month before. You can set an opening balance, an account type, and a monthly limit per account.
- **Analyse tab.** Spend by category, top payees, a donut chart, a comparison with last month, and a 6-month trend.
- **Ignore category.** Card bill payments and transfers between your own accounts go to "Ignore". They stay out of all totals.
- **More.** Search, a recurring payments view, manual entries, your own categories, limit warnings, a review reminder, and light and dark themes.

## Limits

- The parser reads Indian bank SMS formats only. SMS from other countries may not parse.
- Paisa is not on an app store. Store rules limit the `READ_SMS` permission, so you build the APK and install it yourself.
- Paisa has no backup or export yet. If you uninstall the app, you lose its data.

## Build

The build does not use Gradle. `build.sh` runs aapt2, kotlinc, d8, zipalign, and apksigner directly.

### Requirements

`build.sh` expects these tools at these paths:

| Tool | Path | Version used |
|------|------|--------------|
| JDK | `~/.local/jdk` | 17 |
| Kotlin compiler | `~/.local/kotlinc` | 2.0.21 |
| Android build-tools (`aapt2`, `d8`, `zipalign`, `apksigner`) | `~/.local/android/android-14` | 34.0.0 |
| Android platform `android.jar` | `~/.local/android/android-34-ext12/android.jar` | API 34, extension 12 |
| Python | `python3` on the `PATH` | 3 |

### Steps

1. Clone the repository.
2. For the first build, create a signing key:

   ```bash
   NEWKEY=1 ./build.sh
   ```

   The key goes to `~/.android/paisa.keystore`. Back up this file. An APK signed with a different key cannot update the installed app, and an uninstall deletes all data.
3. For each later build, run:

   ```bash
   ./build.sh
   ```

4. Install the APK on a phone with adb:

   ```bash
   adb install -r Paisa.apk
   ```

5. Open Paisa and allow the SMS permissions.

The app runs on Android 8.0 (API 26) and later.

## Tests

`build.sh` runs two checks before it compiles the app. Any failure stops the build.

- `test/Test.kt`: the SMS parser, the account labels, the Bayes model, the learning memory, and the reminder times. It runs on the plain JVM.
- `test/cat_check.py`: the category SQL in `Db.kt`, on an in-memory SQLite database.

`uitest.py` is a small adb helper for manual UI checks. It dumps the screen, taps by text, and types.

## Project layout

| Path | Contents |
|------|----------|
| `app/src/com/paisa/app/` | Kotlin source: SMS parser, database, learning, notifications, screens, charts |
| `app/res/`, `app/assets/` | Resources and the Space Mono fonts |
| `test/` | Self-checks that `build.sh` runs |
| `hooks/` | Git pre-commit hook that keeps `paisa.md` current |
| `paisa.md` | Technical notes: modules, data flow, open problems |
| `PRODUCT.md`, `DESIGN.md` | Product notes and the "Thermal Roll" design system |
| `docs/` | Screenshots and the font licence |

To use the pre-commit hook, run `git config core.hooksPath hooks`.

## Licences

The code is under the MIT License. See `LICENSE`.

The Space Mono fonts are under the SIL Open Font License 1.1. See `docs/fonts/OFL-SpaceMono.txt`.
