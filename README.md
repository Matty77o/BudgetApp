# Matt & Sev Budget

Android WebView wrapper and installable web app for the original budget planner.

- Original budget interface and planner retained.
- Public HTML contains no embedded starter budget figures or bill details.
- Starter budget remains in the private repository `Matty77o/BudgetApp-Private`.
- GitHub OAuth Device Flow is used for sign-in; the configured public Client ID is in the app.
- Shared budget reads/writes `budget.json` in the private repository using GitHub's Contents API.
- Android native code handles the OAuth Device Flow because GitHub's device endpoints do not support browser CORS. The access token is passed to the page in memory only and is not saved to localStorage. Sign in again after reload/closing.
- The OAuth `repo` permission is broad and can authorise access to private repositories on the GitHub account; this app's code targets only `BudgetApp-Private`.
- Local budget is saved on the device. Sync merges records by ID against the last common snapshot; conflicting edits to the same record prefer the local device's version.
- No client secret, PAT, password, or access token is included in source.

GitHub Actions deploys the web app to Pages and builds a debug APK. Pages URL: https://matty77o.github.io/BudgetApp/ . Download the `budget-app-debug-apk` artifact from the Android workflow after it succeeds.

The private repository is not end-to-end encrypted. Its contents are readable by authorised GitHub account users and apps.
