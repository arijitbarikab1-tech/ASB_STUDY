# Samsung Galaxy Store Submission & ASO Kit — ASB Focus

Use this ready-to-paste kit to publish **ASB Focus: Study Tracker & App Blocker** on the **Samsung Galaxy Store** (`https://seller.samsungapps.com/`) with trending-app search optimization and smooth QA approval.

## 1. Store Listing Copy (ASO-Optimized for Search)

### App Name (Max 50 characters)
`ASB Focus: Study Tracker & App Blocker`

### Short Description / Tagline (Max 80 characters)
`Track study hours, build heatmap streaks & block distracting apps and Shorts.`

### Full Description (Copy-Paste into Seller Portal)
Stay consistent, crush your exam goals, and take back control of your screen time with **ASB Focus** — an all-in-one Study Tracker, Focus Mode App Blocker, and Exam Preparation Dashboard built with a clean Samsung One UI design.

**Why Students & Exam Aspirants Choose ASB Focus:**
- **Smart Study Logger & Live Stopwatch:** Track daily study sessions by subject or custom activity, with automatic background syncing for your favorite study apps.
- **Visual Study Streak & Ratio Heatmap:** Watch your daily study consistency grow on a color-coded monthly calendar heatmap with customizable minimum daily study targets and milestone tracking.
- **Strict Focus Mode & Focus Vault:** Lock distracting social media, games, or all non-study apps for custom durations. Built-in unlock challenges (timer + cognitive puzzle) stop impulsive quitting.
- **YouTube Shorts & Reels Limiter:** Set a daily Short/Reel limit with an unobtrusive on-screen counter and automatic exit when your limit is reached.
- **Mock Test & Error Notebook:** Log mock test scores, accuracy, and primary mistake types so you can review recurring weak areas before exam day.
- **Spaced Revision Planner (1-3-7-15):** Schedule automatic revision reminders using proven spaced repetition intervals.
- **Cross-Device Cloud Sync:** Sign in with your account to sync study logs, streaks, and goals across Android, Web, Windows, and Chrome/Edge.
- **Customizable One UI Interface:** Switch between Dark and Light modes, choose from 6 accent color palettes, and adjust UI scale (`-` / `+`) to fit your screen comfortably.

**Privacy First:**
Your study data belongs to you. Accessibility and Usage Access permissions are strictly opt-in, used solely on-device to detect active study apps and enforce your chosen Focus Mode blocks. ASB Focus never reads personal messages, passwords, or private screen content.

### Search Keywords / Tags (Comma-Separated)
`study tracker, focus mode, app blocker, shorts blocker, exam prep, study timer, screen time, habit heatmap, digital wellbeing, pomodoro, student planner, distraction blocker`

### Category & Content Rating
- **Primary Category:** Education (or Productivity)
- **Age Rating:** All Ages / 3+ (No violence, gambling, or mature content)
- **Price:** Free (No In-App Purchases, No Ads)

---

## 2. Samsung Seller Portal — Data Safety Tab Answers

When filling out the **Data Safety** tab in Seller Portal, use these exact settings:

| Question | Recommended Answer |
| :--- | :--- |
| Does your app collect or share user data? | **Yes** (Account email & user-created study logs synced to Firebase) |
| Is all user data encrypted in transit? | **Yes** (HTTPS / TLS via Firebase) |
| Do you provide a way for users to request data deletion? | **Yes** (Provide your Privacy Policy URL + support email) |
| **Personal Info → Email address** | Collected · App functionality & Account management · Not shared with third parties |
| **App Activity → In-app study logs & preferences** | Collected · App functionality (cloud sync across user devices) · Not shared with third parties |
| **Financial, Location, Contacts, Photos, Messages** | **Not collected** |

---

## 3. Reviewer Notes for Samsung QA (Copy-Paste into "Comments for Review")

Samsung's review team checks sensitive permissions closely. Paste this note into the **Review Comments** field so reviewers approve your build on the first pass:

> **Important Notes for Galaxy Store Review Team:**
>
> 1. **Optional Permissions (User-Initiated Only):** All advanced permissions (Usage Access, Accessibility Service, Display Over Apps, and Device Admin) are strictly optional and explained inside our in-app Permissions bottom sheet before requesting system access. The core Study Tracker, Heatmap, To-Do Planner, and Mock Test Log work without granting them.
> 2. **AccessibilityService (`FocusBlockerService`) Disclosure:** Used solely when the user enables Focus Mode to (a) detect when a user-selected distracting app or short-form video feed (YouTube Shorts / Reels) is opened and display a Focus Vault block screen, and (b) enforce user-scheduled Overnight Sleep Lock. Zero personal messages, keystrokes, passwords, or private text are collected, stored, or transmitted.
> 3. **Usage Access (`PACKAGE_USAGE_STATS`):** Used solely on-device to calculate the user's daily study app vs. distraction app screen time breakdown inside the Study Dashboard.
> 4. **Device Admin (`AntiUninstallAdminReceiver`):** Optional anti-uninstall guard that the user can toggle on/off inside Focus Mode settings to prevent impulsive uninstallation during an active exam study session.
> 5. **Test Account:** You may create a fresh account directly on the Sign-Up screen using any email and password, or test offline mode.

---

## 4. Step-by-Step: Build Your Signed Release APK & Submit

### Step 1 — Generate Your Release Signing Key (One-Time Setup)
Run this command on your laptop (requires Java/JDK installed, or run inside Android Studio Terminal):

```bash
keytool -genkeypair -v -keystore asb-release-key.jks -alias asb-release -keyalg RSA -keysize 2048 -validity 10000
```

Save your **keystore password**, **key alias** (`asb-release`), and **key password** in a safe place (never lose `asb-release-key.jks` — you need the exact same key for all future app updates).

Next, convert `asb-release-key.jks` to Base64:
- **Windows (PowerShell):**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("asb-release-key.jks")) | Set-Clipboard
  ```
- **Mac / Linux:**
  ```bash
  base64 -i asb-release-key.jks | tr -d '\n'
  ```

### Step 2 — Add the 4 Signing Secrets to GitHub
1. Unzip `asb_focus_android_apk_project.zip` and push all files (including `.github/` and `docs/`) to your GitHub repository.
2. Go to **Repository → Settings → Secrets and variables → Actions → New repository secret** and add:
   - `KEYSTORE_BASE64` → paste the Base64 string from Step 1
   - `KEYSTORE_PASSWORD` → your keystore password
   - `KEY_ALIAS` → `asb-release`
   - `KEY_PASSWORD` → your key password
3. Open the **Actions** tab → **Build ASB Study Tracker APK** → **Run workflow**.
4. Download **`ASB-Study-Tracker-Release-APK`** (`app-release.apk`) from the completed run's Artifacts.

### Step 3 — Host Your Free Privacy Policy URL via GitHub Pages
1. Open `docs/privacy-policy.html` in your GitHub repo and replace `[Your Support Email]` with your real email address.
2. Go to **Repository → Settings → Pages**.
3. Under **Build and deployment**, set **Source: Deploy from a branch**, **Branch: `main`**, **Folder: `/docs`**, and click **Save**.
4. Within 1–2 minutes, your live Privacy Policy URL will be:
   `https://<your-github-username>.github.io/<your-repo-name>/privacy-policy.html`

### Step 4 — Upload to Samsung Galaxy Store Seller Portal
1. Sign in at `https://seller.samsungapps.com/` with your Samsung account and request **Commercial Seller Status** (Private Seller, free).
2. Click **Add New App → Android**.
3. Fill in **App Information** using Section 1 above, paste your live Privacy Policy URL, and complete the **Data Safety** tab using Section 2.
4. Upload **`store_assets/galaxy_store_icon_512x512.png`** (512×512 icon), **`store_assets/galaxy_store_banner_1024x500.png`** (1024×500 feature banner), and 4–6 clean screenshots captured from your Samsung phone (Dashboard + Heatmap, Focus Mode + Vault, Deep Analytics, Mock Test Error Notebook).
5. In the **Binary** tab, upload your signed **`app-release.apk`**.
6. Paste Section 3 into **Comments for Review**, select **Free** + distribution countries (e.g., India + Worldwide), and click **Submit**.

---

## 5. Security Note Before Public Launch
Before opening the app to thousands of public Galaxy Store users, verify your **Firebase Realtime Database Rules** in the Firebase Console so each user can only read/write their own `uid` folder:

```json
{
  "rules": {
    "asb_users": {
      "$uid": {
        ".read": "auth != null && auth.uid == $uid",
        ".write": "auth != null && auth.uid == $uid"
      }
    }
  }
}
```
