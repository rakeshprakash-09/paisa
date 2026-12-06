# Product

## Platform

android

## Users

One person in India who uses a smartphone and gets bank SMS for every card, UPI and account transaction. They want to know where their money goes each month without typing entries by hand. Inferred from the README and code, not from an interview.

## Product Purpose

Paisa reads bank SMS, logs each spend and each income, sorts them into categories, and shows where the money goes. Success: the user opens the app, sees this month's spent, income and net, and sorts any unknown payee once.

## Positioning

Fully offline and private: no network permission, no account, no cloud. The phone's own SMS inbox is the only data source. Paisa learns from each entry the user sorts (payee, amount, time, account), so the work gets smaller every month.

## Operating Context

- The user opens the app for short checks: after a payment, at the end of a day, at the end of a month.
- Transactions tab: only the month's entries, grouped by day, and the sort box; tap a row to edit it; long-press to delete.
- Accounts tab: the month's totals (opening, spent, income, net, closing), then the balance of each account and card.
- Analyse tab: donut by category, percent bars, top payees, compare with last month, 6-month trend.
- A banner asks the user to sort payees that have no category.
- One FAB adds a manual entry. Search, recurring and settings are in the top bar.
- Card bill payments and own-account transfers go to "Ignore" and stay out of all totals.

## Capabilities and Constraints

- Kotlin, no libraries, no Gradle (`build.sh`). Custom views for charts (`Charts.kt`). Bundled variable fonts in `app/assets/`.
- Expense categories: Food, Groceries, Transport, Shopping, Bills, Health, Fun, Rent, Cash, Investment, Ignore, Other. Income: Salary, Interest, Refund, Ignore, Other income.
- Theme setting: System, Light, Dark. Both schemes must work.
- Amounts in rupees with Indian digit grouping (₹1,00,000). Fonts must contain the ₹ glyph and tabular digits, and must be OFL so they can ship in the APK.
- Android 12+ system splash shows one centred icon on a flat colour; a full-screen splash needs an in-app view.

## Brand Commitments

- The name "paisa" stays (confirmed by the user, 2026-11-19).
- Everything else can change, including layout and the money-in green / money-out red rule (confirmed 2026-11-19).
- Current world: "Thermal Roll" (approved 2026-12-05): a receipt roll, one ink, highlighter yellow, receipt-slip logo. It replaced "Passbook" (2026-11-19).
- Rejected worlds, do not offer again: "bahi-khata" cloth ledger (cream paper, vermilion, marigold; 2026-11-11) and "Neel Sky" cobalt fintech with yellow FAB (generic fintech, weak ₹-on-coin icon).
- Treat all Indian languages equally: no one script's lettering in the brand mark.

## Evidence on Hand

- Fake SMS demo data: `docs/screenshots/*.png`, made on an emulator with `uitest.py`. No real user data, testimonials or metrics exist; do not invent them.

## Product Principles

- Private by default: nothing leaves the phone.
- Zero typing: the SMS does the data entry; the user only corrects.
- One glance answers "how much did I spend this month".
- Teach once, remember forever. One payee with two purposes (snacks and fees) is told apart by amount.
