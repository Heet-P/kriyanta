# Connect Kriyanta (Android) to Google Sheets

Kriyanta can copy every order, expense and registration it writes into a real Google Sheet. Google only lets an Android app use the Sheets API when the app is registered in a Google Cloud project. You need to do this once. It takes about 5 minutes and costs nothing.

Until it's done, the app's **Google Sheet** card shows "Setup needed", and everything else works as normal (rows are still saved in Kriyanta's own sheet).

**What you need**

- The Google account (Gmail) you want the sheet to live in.
- These values, which the app is built with:

| Field | Value |
|---|---|
| Package name | `com.naanstop.kriyanta` |
| SHA-1 certificate fingerprint (debug key on this PC) | `15:B2:75:E7:36:1D:46:4C:30:CC:A4:14:01:68:C0:C2:24:FC:D9:C0` |

The SHA-1 belongs to the debug keystore on this computer (`C:\Users\heet1\.android\debug.keystore`). Every debug APK built on this PC is signed with it, so the phone and the emulator both use the same SHA-1. If you ever build on another computer or sign a release APK, add a second Android client with that key's SHA-1 (see "Checking the SHA-1" at the end).

---

## 1. Create a Google Cloud project

1. Open https://console.cloud.google.com/ and sign in with your Gmail.
2. If it asks, accept the Terms of Service (pick your country, tick the box, **Agree and continue**).
3. Click the project picker at the top left, next to the "Google Cloud" logo. It says "Select a project" or shows a project name.
4. Click **New project** (top right of the dialog).
5. Project name: `Kriyanta`. Leave Organization as "No organization", then click **Create**.
6. Wait for the notification "Create Project: Kriyanta". Then open the project picker again and select **Kriyanta**. Check that the top bar now shows "Kriyanta".

## 2. Turn on the Google Sheets API

1. Open https://console.cloud.google.com/apis/library/sheets.googleapis.com and check that the top bar still shows **Kriyanta**.
2. Click **Enable**. You land on "Google Sheets API · API/Service details", which shows a **Disable API** button. That means it's on.

## 3. Set up the OAuth consent screen (Google Auth Platform)

1. Open https://console.cloud.google.com/auth/overview (menu ☰ → **APIs & Services** → **OAuth consent screen**).
2. If you see "Google Auth Platform not configured yet", click **Get started**.
   - **App Information**: App name `Kriyanta`. User support email: your Gmail. Click **Next**.
   - **Audience**: choose **External**. Click **Next**.
   - **Contact Information**: your Gmail. Click **Next**.
   - **Finish**: tick "I agree to the Google API Services: User Data Policy". Click **Continue**, then **Create**.
3. In the left menu, click **Audience**.
   - Publishing status should be **Testing**. Leave it that way: Testing mode needs no Google review.
   - Under **Test users**, click **+ Add users**, type your Gmail (plus any teammate's Gmail that will sign in on the demo phone), and click **Save**.
4. In the left menu, click **Data Access** → **Add or remove scopes**.
   - In "Manually add scopes", paste `https://www.googleapis.com/auth/spreadsheets`, then click **Add to table**.
   - Make sure it's ticked, click **Update**, then **Save** at the bottom of the page.
   - This step is optional in Testing mode, because the app asks for the scope at runtime anyway, but it makes the consent screen list the permission clearly.

> **Older console layout?** If you see "OAuth consent screen" with a 4-step wizard (OAuth consent screen → Scopes → Test users → Summary), do the same things: User type **External** → app name and emails → add the spreadsheets scope → add your Gmail as a test user → **Back to dashboard**.

## 4. Create the Android OAuth client

1. In the left menu, click **Clients** (older layout: **APIs & Services** → **Credentials** → **+ Create credentials** → **OAuth client ID**).
2. Click **+ Create client**.
3. **Application type**: **Android**.
4. **Name**: `Kriyanta Android (debug)`.
5. **Package name**: `com.naanstop.kriyanta`
6. **SHA-1 certificate fingerprint**: `15:B2:75:E7:36:1D:46:4C:30:CC:A4:14:01:68:C0:C2:24:FC:D9:C0`
7. Leave "Custom URI scheme" off, then click **Create**.

You don't need to download anything or copy a client ID into the app. Google recognises the app by its package name and signing key. It can take **a few minutes** (occasionally up to an hour) before a new client works.

## 5. Connect from the app

1. On the phone, make sure the Gmail you added as a test user is signed in: **Settings → Passwords & accounts → Add account → Google**. On the emulator, use an image with Google Play.
2. Open Kriyanta → **Sheet** (or Settings) → the **Google Sheet** card.
3. Tap **Create a new sheet**, or tap **Use mine** and paste a Google Sheets link from the browser's address bar (`https://docs.google.com/spreadsheets/d/…/edit`).
4. Pick your account. Google warns "Google hasn't verified this app", because the app is in Testing mode. Tap **Continue**, then allow **See, edit, create and delete all your Google Sheets spreadsheets**.
5. The card shows **Connected to Kriyanta – Sharma Fashion House**, with **Open in Sheets**. The sheet has the tabs **Orders**, **Expenses** and **Participants**, each with a bold header row.

From now on, every row a workflow writes, for example Priya's `Priya Nair | Black T-shirt | 3 | 499 | 1497`, is appended to the matching tab within a second or two. If you link an existing sheet, Kriyanta adds any missing tab and header row and never changes your other tabs.

---

## If something goes wrong

| What the card says | What to do |
|---|---|
| **Setup needed**: "Google Sheets isn't set up for this app yet…" | Google doesn't recognise the app (error 10 / DEVELOPER_ERROR). Check step 4: the package name and SHA-1 must match exactly, and the client must be in the same project as step 2. Wait a few minutes after creating it, then try again. |
| "Google sign-in was closed. If no Google consent screen appeared…" | Same as above, or you pressed Back. Try again. |
| "Access blocked: Kriyanta has not completed the Google verification process" (in the Google window) | The Gmail you picked isn't a test user. Add it in step 3.3. |
| "The Google Sheets API is turned off…" | Do step 2 in the **same** project as the Android client. |
| "This Google account can't edit that sheet" | The pasted sheet belongs to someone else. Share it with your Gmail as an Editor, or use **Create a new sheet**. |
| "Add a Google account to this phone first" | Add the Gmail on the phone (step 5.1). |

Rows that fail to reach Google are still saved in Kriyanta. The failure is only logged (`adb logcat -s KriyantaSheets FileWorld`).

**Testing mode limits:** only the test users can sign in, and Google may ask them to sign in again after 7 days. That's fine for the demo. Publishing the app for everyone would need Google's verification, because spreadsheets is a sensitive scope.

## Checking the SHA-1

```bash
"C:/Users/heet1/.jdks/ms-17.0.20/bin/keytool" -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

Look for the `SHA1:` line. Alternatively, from `android/`, run `./gradlew :app:signingReport` and use the "Variant: debug" SHA1.
