# Kist (formerly Budget)

Android WebView wrapper and installable web app for the original budget planner.

- Original budget interface and planner retained.
- Public HTML contains no embedded starter budget figures or bill details.
- Starter budget remains in the private repository `Matty77o/BudgetApp-Private`.
- GitHub OAuth Device Flow is used for sign-in; the configured public Client ID is in the app.
- Shared budget reads/writes `budget.json` in the private repository using GitHub's Contents API.
- Android native code handles the OAuth Device Flow because GitHub's device endpoints do not support browser CORS. From v2.0 the token is kept in the Android app's private storage (not in localStorage, not backed up) so you stay signed in. Sign out under More removes it.
- The OAuth `repo` permission is broad and can authorise access to private repositories on the GitHub account; this app's code targets only `BudgetApp-Private`.
- Local budget is saved on the device. Sync runs automatically on open, on resume and a few seconds after each change. It does a three-way merge against the last synced copy, down to individual bills, so both phones can edit the same payday; only a clash on the very same field prefers this phone. A write that races the other phone is retried.

## v2.6

- Bank accounts per person, daily check-in, Clearpay/Zilch available amounts, landscape fixes.

## v2.2

- Shop alerts (Android): save shops you use; after 4+ minutes inside, leaving asks "Did you spend anything?" and opens a quick-add for the latest payday. Uses Google Play geofencing and needs location "Allow all the time". Shops are shared between phones.
- Emergency fund total on Home: every bill named "Savings" (or containing "emergency"); ticked ones count as saved.

## v2.1

- Bank balance forecast: enter today's balance and see the projected balance on every payday, with the lowest point and an overdrawn warning.
- Payday reminders (Android notifications) on payday morning and a 6pm nudge the next day for unticked bills; rescheduled after reboot.
- Record what a bill actually cost; the difference goes back into spare.
- Whose phone / whose bill (Matt, Sev, Joint) and a shared "Recent changes" list; sync tells you how many changes came from the other phone.
- Repeating bills that fill in future paydays (every payday, or the first each month).
- Buy-now-pay-later grouped by purchase with instalment progress.
- Fingerprint/screen-lock option (Android 10+).
- Swipe a bill right to tick it, left to move it; hold and drag to reorder.
- Text size setting; a colour per income source; Google Fonts cached for offline use.

## v2.0

- New look, new logo and Android adaptive icon; dark/light/system theme.
- Home: next payday, a scrollable row of payday envelopes showing how full each one is, bills to pay, buy-now-pay-later totals, spare-by-month chart.
- Paydays: month strip, category breakdown, mark-all-paid, move a bill to another payday, repeat a payday (weekly/2/4 weeks/monthly), copy bills between paydays, undo for every change.
- Search across all bills; auto-categories (overridable); goals with projected finish date, deadline, link/unlink bills.
- Backup/restore (JSON) and CSV export that save to Downloads in the Android app.
- No client secret, PAT, password, or access token is included in source.

GitHub Actions deploys the web app to Pages and builds a debug APK. Pages URL: https://matty77o.github.io/BudgetApp/ . Download the `budget-app-debug-apk` artifact from the Android workflow after it succeeds.

The private repository is not end-to-end encrypted. Its contents are readable by authorised GitHub account users and apps.
