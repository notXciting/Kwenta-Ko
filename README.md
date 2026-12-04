# KwentaKo

*Your store, simplified.*

KwentaKo is an offline Android app for running a small resale business, such as selling rice by the sack or by the kilo. It tracks stock, sales, purchases, utang (money owed to you and money you owe) and expenses, including the gas and other costs of deliveries and pickups. It is designed for a non-technical store owner, so it uses big buttons, large text, and as few steps as possible.

> **Status: complete.** Store records, delivery and pickup costs, reminders, reports with export, receipts, backup and restore (including automatic backup to a chosen folder), the app lock, five color themes, and the Soft Cards design with a bottom bar and smooth page and button animations.

## Build and run

Requirements:

- **JDK 17** (Android Studio's bundled JBR works). Gradle 8.13 cannot run on JDK 25.
- **Android SDK** with platform 35 installed.

```bash
# Windows (Git Bash) example: point Gradle at JDK 17
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-17.0.21.10002-hotspot"

./gradlew assembleDebug          # build app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # run the 108 tests (~40 s; logic, workers, UI flows; no device needed)
./gradlew installDebug           # install on a connected phone or emulator
```

You can also open the folder in Android Studio and press **Run**.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · MVVM + Repository · Coroutines/Flow · Room · Hilt · WorkManager · DataStore · min SDK 26.

The library versions in `gradle/libs.versions.toml` are pinned to a set that builds against compile SDK 35. Before release, raise `compileSdk` and `targetSdk` to the latest stable SDK and update the libraries together.

## Project structure

```
com.kwentako.app
├── data
│   ├── local
│   │   ├── db          KwentaKoDatabase (kwentako.db), Converters, Migrations
│   │   ├── dao         Flow-based DAOs
│   │   ├── entity      Room entities and enums
│   │   └── relation    Joined/summary query results
│   └── repository      Read-side repositories for the UI, SettingsRepository (DataStore)
├── domain
│   ├── model           SaveResult, ValidationError, SaveWarning
│   ├── logic           Pure calculators (WAC, profit, chart buckets, recurrence, reminders, allocation…)
│   └── usecase         All writes: RecordSale, RecordPurchase, AddPayment, AdjustStock,
│                       AddExpense, ManageExpenseCategory, ApplyTransportCost, SaveItem, ManageParty,
│                       BuildReport, PlanReminders…
├── data/export         Report CSV/PDF, sale receipts (PDF/PNG), FileProvider sharing
├── data/backup         Backup, automatic backup to a chosen folder, checked restore with a safety copy, app restart
├── di                  Hilt modules
├── worker              Daily check + end-of-day workers, ReminderScheduler, Notifier, reboot receiver
├── ui
│   ├── components      Big buttons, money/date fields, pickers, payment dialog, UiText, UserMessenger (undo)
│   ├── lock            PIN / fingerprint app lock (lock screen, AppLock state)
│   ├── navigation      Routes and NavHost (one sale/purchase editor and detail, shared by mode)
│   ├── screens         home, more, onboarding, inventory, transaction, party, balances, expense, reports, settings
│   └── theme           KwentaKoTheme (green + amber, large-text scale)
└── util                Money/Quantity formatting, AppClock, StringResolver
```

## Key design decisions

- **Money is stored as `Long` centavos** (₱1.00 = 100), so there are no floating-point rounding errors. Quantities are `Double` rounded to 4 decimals, which allows amounts like 2.5 sacks.
- **Stock is kept in the base unit** (for example kg). Each unit (Sack 50kg, Kilo) has a conversion factor. Sale and purchase lines store a snapshot of that factor, so reversing a line later is exact even if the unit is edited.
- **Every stock change goes through `StockLedger`**, which writes a `StockMovement` row. The movements always add up to `Item.currentStock`, and the tests check this.
- **Weighted average cost** is stored on each item in centavos per base unit. Purchases update it, and reversing a purchase removes exactly the value that purchase added. Sales and stock adjustments never change it. Each sale line stores its own `costAtSale`.
- **Delivery and pickup costs are ordinary expenses.** An expense (usually gas) can be linked to the sale it delivered or the purchase it picked up. The `expenses` table is the only source for expense totals, so nothing is counted twice; the linked part is shown separately as "for deliveries & pickups".
- **Soft delete with undo.** A delete stamps a `deletedAt` time on the row. Rows removed together (a sale and its payments) share the same time, so undo restores exactly those rows.
- **Warnings and errors are separate.** Negative stock is returned as a warning, and the save still happens. Invalid input is refused before anything is written.
- **Transport cost in item cost.** `ApplyTransportCostUseCase` spreads the expenses linked to a purchase (its pickup costs) over the purchase's lines, by value or by quantity. It records how much went to each line, so running it again only applies the difference.
- **Categories are found by `systemKey`, not by name.** The owner can rename the seeded categories (for example "Transport") and the app still finds them. Duplicate category names are rejected even when only the capital letters differ: there is a NOCASE unique index and a friendly check in the use case.

## Before release

- Raise `compileSdk`/`targetSdk` to the latest stable SDK and update the libraries together.
- Set up release signing. `isMinifyEnabled` is on, so test a release build on a phone.
- Try the reminders on the owner's actual phone. Some brands delay background work to save battery.
- Translate: copy `res/values/strings*.xml` to `res/values-tl/`.

## Translations

English is in `app/src/main/res/values/strings*.xml`; Filipino/Tagalog is in `app/src/main/res/values-b+fil/strings.xml`. When you add or change an English string, add it to the Filipino file too: `TranslationTest` fails if a string is missing or its `%1$s`-style placeholders differ. The chosen language is applied by `util/AppLocale.kt` (in `attachBaseContext` of the app and the activity), so it also covers notifications, receipts and PDF reports.

## Database migrations

The schemas are exported to `app/schemas/`. Version 2 removed the vehicle tables: `MIGRATION_1_2` keeps every expense (gas that came from vehicles stays linked to its sale or purchase), drops the five vehicle tables, and adds a "Gas" category. Version 3 changes no tables: `MIGRATION_2_3` moves Gas and Transport to the top of the expense categories. `MigrationTest` checks both against the exported schemas. To change the schema:

1. Increase `KwentaKoDatabase.VERSION`.
2. Add a `Migration` in `Migrations.kt`.
3. Add a `MigrationTestHelper` test. The schemas are already on the test asset path.

The app never uses destructive migration.

## Roadmap

| Phase | Scope | Status |
|---|---|---|
| 1 | Project setup, entities, DAOs, repositories, use cases, unit tests | ✅ Done |
| 2 | Home, sales, purchases, inventory, customers, suppliers, balances, expense screens, onboarding | ✅ Done |
| 3 | Vehicles and trips (later removed: delivery/pickup costs are now expenses) | ✅ Replaced |
| 4 | Reminders and notifications (WorkManager, channels, reboot) | ✅ Done |
| 5 | Reports, PDF/CSV export, receipts, backup/restore, PIN/biometric lock | ✅ Done |

## Testing notes

Screen tests keep their in-memory database open after each test, and every test opens its database right away. Closing a database while a screen still queries it made errors land on the next test, and an open/close race once hung the run. Each test has a 20-minute limit, so a hang fails instead of running forever.

UI tests run on the JVM with Robolectric (`app/src/test/.../ui/UiFlowTest.kt` and `PhaseFiveUiTest.kt`). They record a real sale through the editor, add an expense with a new category, complete onboarding, and open every screen with data. Two Robolectric limits are worked around there and explained in comments: tests that open dialogs use the default test screen size, and the Sales/Purchases toggle is tapped through its accessibility action. Please still try the app on a real phone before handing it over.

## User guide

### First time
1. Type your **business name** and tap **Next**.
2. Add your first item, for example *Dinorado Rice*: the sack size (50 kg), the buying and selling prices, and how many sacks you have now. You can tap **Skip for now** and add items later.
3. Tap **Start using KwentaKo**.

### Every day
- **New Sale**: choose the customer (or leave it as *Walk-in*) and choose the item. The price fills in by itself, but you can change it. Under the price you can see your cost and profit. Then tap **Fully paid** or **Utang**, or type how much was paid. If not everything was paid, you can set a due date. Tap **Save**.
- **New Purchase**: the same steps, for stock you buy from a supplier. Your stock goes up by itself.
- **Add Payment**: opens **Utang / Balances**. Tap the person, then tap **Receive Payment** (customer) or **Pay Supplier**. The payment goes to the oldest unpaid one first, or you can choose a specific sale.
- **Add Expense**: type what it was for, type the amount, pick a category, and tap **Save**. Names you used before show up as buttons: tap one to fill in its category and last amount. To make a new category, tap **+ New category**.

### Fixing mistakes
- Open a sale or purchase and tap the pencil to edit it, or the trash can to delete it. Stock and balances fix themselves.
- After deleting something, tap **UNDO** at the bottom of the screen to bring it back.
- To correct stock (damaged, spilled, or after a recount), go to **Items**, open the item, and tap **Adjust stock**.

### Checking how the store is doing
- The **Home** screen shows today's sales and profit, money to receive, money to pay, this month's expenses, items running low, and payments that are due.
- **Transactions** lists every sale and purchase. You can filter by date, status (Paid, Partial, Utang), or item.
- **Expenses** shows totals per category. Tap a category to see what is inside it.

### Finding your way
Four buttons are always at the bottom: **Home**, **Sales** (sales and purchases, with a big New Sale button), **Expenses**, and **More** (items, customers, suppliers, utang, reports, settings).

### Gas, deliveries and pickups
- Record gas like any expense: **Add Expense**, type the amount, choose **Gas**. **Gas** and **Transport** are always the first two categories.
- If the gas was for a delivery or a pickup, open **More options** and answer **Was this for a delivery or a pickup?** Then choose the sale or purchase.
- Quicker: open the sale or purchase and tap **Add delivery cost** or **Add pickup cost**. The expense opens already linked, with **Gas** chosen.
- On a sale, the Delivery box lists those costs and shows them minus the delivery fee you charged.
- On the Expenses tab, tap **Deliveries & pickups** to see only those costs.

### Reminders
- The first time Home opens after setup, KwentaKo asks to send notifications. Tap **Allow**. If you said no, Home shows "Reminders are off": tap it, then **Turn on notifications**.
- Once a day at the reminder time (8:00 AM unless you change it in **Settings → Reminders**), KwentaKo reminds you about:
  - customers who owe you and suppliers you owe, starting one day before the due date
  - bills marked "Repeats", such as rent ("Rent is due today. Add it?"). Tap **Add it** to open a filled-in copy, then check it and save. Nothing is ever added without you.
  - items running low
- Tap a reminder to open the right screen. A reminder goes away once the balance is paid or the bill is recorded.
- Optional: an evening reminder to log the day's expenses, including gas.
- **Send reminder** on a customer who owes you: it opens a polite message with your store name and the balance. Send it as a text message, or through Messenger, Viber, or other apps.

### Reports
**More → Reports.** Choose a period (Today, This week, This month, Last month, This year, All time, or your own dates). You see:
- total sales, and the profit worked out step by step: item sales, minus cost of items sold, = **gross profit**; plus delivery fees, minus other business expenses, minus delivery & pickup costs, = **net profit**
- a chart of sales and expenses over time. Tap a bar to see its numbers, or tap **Show numbers** for a list.
- expenses by category. Tap a category to see the expense names inside it.
- delivery and pickup costs for each customer and supplier (which routes cost the most), best-selling items, and top customers

Tap **Preview report** to see the report pages on screen first (use the zoom buttons for small print). From the preview, **Share PDF** sends a printable report and **Share CSV** a spreadsheet, through the share sheet (Messenger, Gmail, Google Drive…). Nothing is saved until you share.

### Receipts
Open a sale and tap **Share receipt**. The receipt appears on screen first. Then tap **Send picture** (best for Messenger and Viber) or **Send PDF** (best for printing). The receipt shows your business name, the items, delivery fee, total, paid and balance.

### Backup and restore
**More → Settings → Backup & restore.**
- **Save backup to phone**: pick a folder, for example Downloads.
- **Send backup**: send it to Google Drive or email it to yourself. The file is named like *KwentaKo_Backup_2026-12-01.db*.
- KwentaKo reminds you every week if you haven't made a backup.
- **Automatic backup**: tap **Choose folder** and pick a folder (an SD card or a Google Drive folder is safest). KwentaKo saves a backup there right away, then every day or every week at about 9 PM, named like *KwentaKo_AutoBackup_2026-12-01.db*. It keeps the newest 3, 7, 14 or 30 and removes older ones; other files in the folder are never touched. If the folder can't be reached (moved, SD card removed), you get a notification and a warning on the Backup screen.
- The backups in that folder are listed on the Backup screen; tap **Restore** next to one to restore it.
- **Restore**: choose a backup file. KwentaKo checks the file first and tells you what is inside, then replaces the records on this phone and restarts. A safety copy of what was there before is kept.
- Not included in a backup: receipt photos, and settings like your business name and PIN.

### App lock
**More → Settings → App lock → Turn on PIN lock.** Choose a 4-digit PIN and enter it twice. KwentaKo then asks for the PIN when it opens, and again if it was in the background for more than 30 seconds. You can also turn on **Unlock with fingerprint**, which allows the phone's own screen lock too. That is also how you get in if you forget the PIN. After 5 wrong tries you have to wait 30 seconds.

### Settings
Business name, **language** (English or Filipino/Tagalog; the app restarts in the new language, and default category names that you never renamed switch language too), colors (Palay Green, Bigas Gold, Dagat Blue, Ube Purple, or High Contrast for the easiest reading), light or dark, large text, *Include transport cost in item cost*, and managing expense categories (rename, reorder, archive).
