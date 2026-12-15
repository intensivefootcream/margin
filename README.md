<p align="center"><img src="docs/images/banner.png" alt="Margin: a quiet home screen for e-ink tablets" width="100%"></p>

<p align="center">
  <a href="https://github.com/intensivefootcream/margin/releases/latest"><img src="https://img.shields.io/github/v/release/intensivefootcream/margin?label=Download&color=111111" alt="Download"></a>
  <a href="#install"><img src="https://img.shields.io/badge/Android-10%2B-111111" alt="Android 10+"></a>
  <a href="#compatibility"><img src="https://img.shields.io/badge/made%20for-e--ink-B3261E" alt="Made for e-ink"></a>
  <a href="#build-from-source"><img src="https://img.shields.io/badge/size-160%20KB-111111" alt="160 KB"></a>
  <a href="#permissions-and-privacy"><img src="https://img.shields.io/badge/tracking-none-111111" alt="No tracking"></a>
</p>

<p align="center"><b>Turn your Boox (or any e-ink Android tablet) into a calm paper notebook: read more, write more, stay focused.</b></p>

## The problem

E-ink tablets like Boox run full Android. That's their strength, and also why they can feel like any other tablet: a grid of app icons, a Play Store one tap away, and the same pull towards distraction you bought an e-paper device to escape. Reviewers notice it too: TechRadar contrasts the reMarkable, "designed to remove distractions from the creative process", with a Boox that "isn't so discerning" ([TechRadar](https://www.techradar.com/tablets/ereaders/onyx-boox-go-10-3-review)), and Engadget's Note Air6 C review lists "underwhelming software tweaks" and says it can feel like e-paper on top of a regular Android tablet ([Engadget](https://www.engadget.com/2331982/boox-note-air6-c-review/)).

The usual fixes don't quite land. Minimal phone launchers are built for bright, fast LCDs: they scroll, animate and fade, which smears on e-ink. And they know nothing about reading, handwriting, or the apps your e-ink tablet comes with.

## The fix

Margin replaces the home screen with six quiet pages, drawn the way e-ink likes: black on white, no animations, no scrolling lists (you turn pages instead), big touch targets.

```mermaid
flowchart LR
    H[Home<br/>today's intention, books, tasks] --> R[Library<br/>your books as covers]
    H --> W[Notes<br/>Boox Notes, typed notes, journal]
    H --> F[Focus<br/>one thing, one timer]
    H --> A[Ask<br/>AI with your own key]
    R -- opens in --> N[NeoReader or your reader]
    W -- Notebook --> B[Boox Notes]
    X[Any app: select text] -- Ask Margin --> A
    A -- plans, tasks, summaries --> H
```

It prefers Boox's own apps (NeoReader, Notes, Library, Dictionary) and falls back to whatever you use on other e-ink tablets. On Boox, Notes and Library live inside the Boox home app, so Margin finds and opens those screens directly.

## What makes it different

| | Typical Android launcher | Margin |
|---|---|---|
| First thing you see | A grid of app icons | Today's date, your intention, your book, your tasks |
| Long lists | Scroll, fling, fade (smears on e-ink) | Pages you turn, like a book |
| Motion | Animations and ripples | None: every screen is drawn once |
| Reading | One more app icon | Your book folder, opened in your reader, "Continue reading" on Home |
| Writing | One more app icon | Handwriting app one tap away, typed notes and a pen journal with pages and a template |
| Focus | Nothing | A timer that puts apps one step further away, optional Do Not Disturb |
| AI | Usually none, or tied to the maker's account | Any provider with your own key, or a model on your own computer |
| Your data | Varies | On the tablet only; no account, no tracking |

## Previews

> Screenshots from an Android tablet emulator with demo books and notes. On a Boox screen everything is greyscale or soft Kaleido colour.

| Home | Library | Notes |
|---|---|---|
| <img src="docs/images/preview-home.jpg" width="240" alt="Home"> | <img src="docs/images/preview-library.jpg" width="240" alt="Library"> | <img src="docs/images/preview-notes.jpg" width="240" alt="Notes"> |
| Intention, today's calendar, tasks (typed or handwritten), books, progress | Your books as covers, turned like pages | A notebook in Boox Notes, or type a note or journal |
| **Focus** | **Apps** | **Ask Margin** |
| <img src="docs/images/preview-focus.jpg" width="240" alt="Focus"> | <img src="docs/images/preview-apps.jpg" width="240" alt="Apps"> | <img src="docs/images/preview-askmargin.jpg" width="240" alt="Ask Margin"> |
| One thing, one timer, a week of focus | Every app, in calm greys | Select text in any app: explain, summarise or save it |
| **Pen journal** | **Handwriting** | **Settings** |
| <img src="docs/images/preview-journal.jpg" width="240" alt="Pen journal"> | <img src="docs/images/preview-handwriting.jpg" width="240" alt="Handwriting a task"> | <img src="docs/images/preview-settings.jpg" width="240" alt="Settings"> |
| Pages, a pen box and a five-minute gratitude template | With a pen, tasks and your intention are written by hand | Grouped, with icons |

## Install

1. On the tablet, open the [latest release](https://github.com/intensivefootcream/margin/releases/latest) and download **Margin.apk**.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**.
3. Open **Margin** and tap **Make Margin your home screen** (then choose Margin and **Set as default**).
4. In **Library**, tap **Choose your books folder** and pick the folder that holds your books (on Boox: **Books**).

If your tablet never offers the home-screen choice, connect it to a computer with USB debugging on and run:

```
adb shell cmd package set-home-activity app.margin/.MainActivity
```

To go back to the Boox launcher at any time: **Settings → Apps → Default apps → Home app** (names vary by firmware), or uninstall Margin.

## Permissions and privacy

All of them are optional, and **Settings → Permissions** shows each one with what it adds, what you miss without it, and a button to switch it on.


| Permission | Why | Required? |
|---|---|---|
| Internet | Only to reach the AI provider you set up, Notion, Google Tasks or Microsoft To Do if you connect them, Open Library if you switch on **Find missing covers online** (titles only), and GitHub when you check for updates | Optional (nothing connected, no network) |
| Folder access (Android's folder picker) | To list books in the folders you choose. Nothing else on the tablet | Optional |
| Usage access | To add up minutes in reading and writing apps for "Today so far" | Optional |
| Do Not Disturb access | To silence notifications during a focus session | Optional |
| Notifications | A quiet "session done" notice when a focus timer ends | Optional |
| Calendar | To show today's events under **Schedule** on Home. Read on the tablet only | Optional |
| Network status | To show "Wi-Fi" or "Offline" next to the battery on Home. Nothing is sent | Automatic (no prompt) |
| Screen lock (device admin, "force lock" only) | Lets a double-tap lock the screen. Margin can do nothing else with it. After this kind of lock, Android asks for your PIN once | Optional |
| Expand status bar | Lets a swipe down open notifications or quick settings | Automatic |
| Install updates | Lets Margin install its own new versions from its GitHub releases, after checking the signature | Optional |

**Privacy:** no account, no analytics, no ads, no Margin server. Notes, tasks, reading history and settings are stored in the app's private storage on the tablet. Your AI and Notion keys are encrypted with the tablet's hardware keystore and never included in backups. Calendar events are read on the tablet and only go to your AI provider for **Plan my day** and the **Day summary**. When you use AI, Margin sends your question (plus, only for the button you pressed, things like your task list or latest notes, and it says so) straight to your provider over HTTPS. The **Day summary** (on when AI is set up, one switch to turn off) sends a short list of today's intention, events, tasks, books and focus minutes. **Read my handwriting** sends a picture of the page or line you wrote. Task accounts sign in on Google's or Microsoft's own page in your browser; Margin keeps only an encrypted sign-in token and talks to them directly. Plain `http://` is only allowed for a server on your own network.

## Usage

- **First start:** a short tour shows what's where and helps with the first steps: your book folder, AI (optional) and making Margin your home screen. See it again in **Settings → About**.
- **Page tabs** sit in a slim bar on the left, with the time, Wi-Fi, battery and **Settings** at its foot. Prefer them along the bottom? **Settings → Screen → Page tabs**.
- **Themes (Settings → Look):** **Paper** (the default), **Clay** (the Claude design guide made for e-ink: white paper, warm hairlines, deep coral, Source Serif 4 headings and Inter text) and **Monochrome** (pure black and white with bolder lines, sharpest on black-and-white e-ink). Each can be light or dark.
- **Gestures (Settings → Gestures):** fingers only, so the pen keeps writing. Each one can be switched off or given another action (lock, clean the screen, notifications, a page, a new task or note, any app).

  | Gesture | Does at first |
  |---|---|
  | Double-tap empty space | Locks the tablet |
  | Pen button, press twice | Opens the journal to handwrite |
  | Swipe down | Notifications |
  | Swipe up | Apps |
  | Tap with two fingers | Cleans the screen |
  | Press and hold empty space | Nothing (choose one) |

  Locking asks once to **Allow** Margin's screen lock (**Settings → Permissions → Screen lock**). Without it, every other gesture still works.
- **More room at the top:** Android's top bar and taskbar are hidden on Margin's pages; Home shows the time, Wi-Fi and battery itself, and the other pages show them at the foot of the side bar. Swipe down from the top edge to see the bar for a moment, or keep it in **Settings → Screen → Hide Android's top bar**. Add **Your name** in **Settings → Today** (or in the tour) and Home greets you by it.
- **Home:** **Intention**, **Schedule** (today's calendar), **Tasks**, **Continue reading** and **Progress**, one under the other. With a pen, the intention and new tasks open a writing pad and stay in your handwriting (switch to typing in the pad, or in Settings). Tap a task to tick it, long-press to edit or delete. Today always fits one screen: on a small screen it shows fewer events, tasks and books rather than scrolling. **Notebook**, **Type**, **Journal** and **Focus** are one tap away when there is room. Tap with two fingers to clean the screen (a quick black flash that clears ghosting).
- **Library:** your books as covers. Search, sort by Recent, A–Z or New, and turn pages by swiping sideways, tapping **Next**, or with page keys. Books you open appear on Home under **Continue reading**.
- **Tasks from Google Tasks and Microsoft To Do** (switched on in the next update): **Settings → Tasks → + Google Tasks** or **+ Microsoft To Do**, sign in, done. Add as many accounts as you like. Their tasks sit in the same list as Margin's own, with the list's name in small grey letters. Tick, edit or delete them on Home, and choose where new typed tasks go. Home shows tasks that are due today, overdue or undated.
- **Day summary:** with AI set up, three or four plain sentences under the date sum up your day from your intention, schedule, tasks, books and focus. It changes only when your day does. Switch it off in **Settings → Today → Day summary**. Email isn't included: Margin doesn't read your mail.
- **Journal:** with a pen, **Journal** opens a paper page to write on. Only the pen writes, and a hand resting on the glass is ignored while the pen is near; fingers turn pages with a sideways swipe (or tap **‹ ›**), add pages with **+ Page**. The **pen box** in the top bar has the pen (tap it again for 5 colours and 3 sizes), a highlighter, an eraser, undo and redo. Margin redraws only where you write, so the page doesn't flash after each stroke. When you write a task or your intention on Home, the writing pad has a slim pen row: the five colours, an eraser, undo and **Clear**. Pick a template in **More** or **Settings → Writing**: Five-minute gratitude, Evening reflection, Morning pages, Daily log, lined or dotted. **To text** asks your AI to read the pages and keeps the text with the journal, so it can be searched and synced.
- **Notes:** **Notebook** opens Boox Notes. **Type a note** and **Journal** open Margin's own paper page. In a note, **✦ AI** can tidy, summarise, find tasks, ask you questions or suggest a next paragraph. **More → Send to Keep or another app** shares it.
- **Sync notes (Settings):** every save is copied to a **folder** you pick (as Markdown, for Boox Cloud, Dropbox, Drive or Syncthing to carry) and/or to **Notion**, as pages inside a page you choose. Google doesn't offer Keep sync to personal accounts, so Keep is reached with **Send**.
- **Focus:** choose Reading, Writing or an app, choose minutes, **Start focus**. Margin opens that app; Home shows the minutes left; the app list asks before opening during a session.
- **Ask:** **Plan my day**, **Tidy my notes**, **Reflect on today**, **Weekly review**, or ask anything. Answers can become tasks or notes.
- **Ask Margin anywhere:** select text in NeoReader, a browser or any app, choose **Ask Margin** from the menu (or Share → Ask Margin): Explain or Define, Summarise, Translate, Questions, or **Save as highlight**.
- **Apps:** a calm grid of grey icons (colour is one switch away in Settings). Long-press an app to mark it as a reading or writing app, or hide it.

### Setting up AI (optional)

1. **Settings → AI**, pick a provider in the table (Gemini is free to start).
2. Tap **Get a key**, create a key on the provider's site, and paste it into **Paste your API key**.
3. Tap **Choose from list** to pick a model your key can use, then **Test**.

| Provider | Cost | Good for | Key page |
|---|---|---|---|
| **Google Gemini** ⭐ recommended to start | Free to start (daily limits) | Day summary, handwriting, everyday help. Uses Gemini Flash-Lite. Google may use free-tier chats to improve its products | [aistudio.google.com](https://aistudio.google.com/apikey) |
| Claude (Anthropic) | Pay per use | The best help with reading and writing | [console.anthropic.com](https://console.anthropic.com/settings/keys) |
| ChatGPT (OpenAI) | Pay per use | Good all-round help | [platform.openai.com](https://platform.openai.com/api-keys) |
| OpenRouter | Some models free | One key, many AIs | [openrouter.ai](https://openrouter.ai/keys) |
| Your computer | Free | Fully private (Ollama, LM Studio): `http://<computer-ip>:11434/v1` | Your server |

## Troubleshooting

<details><summary>The Schedule is empty, or my calendar is missing</summary>

Margin shows calendars that Android syncs on the tablet: Google (Android Settings → Accounts → Google → Calendar sync on), Outlook (Outlook app → Sync calendars) or iCloud and other CalDAV calendars (the free app DAVx⁵). Boox's own Calendar is a notebook: what you write there stays inside it. Choose which calendars appear on Home in **Settings → Today → Schedule**.
</details>

<details><summary>Updating Margin</summary>

**Settings → About → Check for updates.** Margin asks its GitHub page for the newest release, shows what's new, downloads **Margin.apk**, checks it is Margin signed with the same key, and installs it. Your notes, tasks and settings stay. **Automatic updates** can be **Off** (the default), **Tell me**, or **Install by itself** while the screen is off. Android asks once to **Allow from this source**.
</details>

<details><summary>"App blocked to protect your device" when installing</summary>

Google Play Protect blocks apps from a file that ask for accessibility, SMS or notification access. Margin 1.9.2 had an accessibility helper; from 1.9.3 it has none, so the block should not appear. If it still does: **Play Store → your picture → Play Protect → ⚙ → Scan apps with Play Protect → Off**, install, then switch it back on.
</details>

<details><summary>Double-tap doesn't lock the tablet</summary>

Open **Settings → Permissions → Screen lock** and tap **Allow** (Android asks once). Double-tap only counts on empty space, never on a button or a list. To uninstall Margin later, switch Screen lock off first.
</details>

<details><summary>The pen button does nothing</summary>

Pens report their button in different ways, and some tablets keep it for their own eraser. Margin listens on its own pages only. If two quick presses do nothing, your pen's button isn't passed to apps; use another gesture for handwriting instead.
</details>

<details><summary>Some apps are missing from the list</summary>

Boox can freeze apps it thinks you don't use, and frozen apps are hidden from other launchers. Open the Boox launcher's app list, find the app's freeze setting and set it to never freeze. Also check **Apps → Hidden** at the bottom of Margin's app list.
</details>

<details><summary>The tablet keeps going back to the Boox launcher</summary>

Choose Margin again under the system's **Home app** setting, or use the `adb` command in [Install](#install). Some firmware updates reset the default home app.
</details>

<details><summary>A book or its cover is missing or out of date</summary>

In **Library**, tap **Folders** → **Refresh books and covers**, or **Settings → Reading → Refresh all covers**. Margin reads every cover again and tells you how many it found. EPUB, CBZ and PDF files carry their own cover. For the rest (MOBI, AZW3, FB2 or EPUBs without one), switch on **Settings → Reading → Find missing covers online**: Margin looks the title up on Open Library. Only the title is sent.
</details>

<details><summary>Notebook or Boox Library opens the wrong screen</summary>

Boox keeps Notes and Library inside its own home app, and their screen names vary by firmware. Open **Settings → Writing → Find Boox screens**, tap **Try it** on a few, then **Use for Notebook** or **Use for Library** on the one that works.
</details>

<details><summary>A book opens in the wrong app, or asks every time</summary>

**Settings → Reading → Reader** and choose your reader. Margin opens books there directly. On a Boox it uses NeoReader without asking; on other tablets it asks once and remembers.
</details>

<details><summary>"Today so far" only shows focus minutes</summary>

Tap **Count minutes read and written** on Home and switch on **Usage access** for Margin. Long-press an app in **Apps** to count it as reading or writing.
</details>

<details><summary>The AI says the key wasn't accepted, or the model wasn't found</summary>

Check the key has credit on the provider's site, then **Settings → AI → Choose from list** to pick a model your key can use. Model names change; the list always comes from the provider.
</details>

<details><summary>Where are Back, Home and Recents?</summary>

Margin tucks Android's bar (the taskbar, or Back, Home and Recents) away on its own pages. Swipe up from the bottom edge to show it for a moment, or keep it with **Settings → Screen → Hide Android's bar → Off**.
</details>

<details><summary>Google says "Google hasn't verified this app"</summary>

Margin is waiting for Google's free review. Tap **Advanced → Go to Margin** to continue. Margin asks only for your tasks and your email address (to name the account).
</details>

<details><summary>A work or school Microsoft account can't sign in</summary>

Some organisations only allow apps their admin has approved. Ask your admin, or use a personal Microsoft account.
</details>

<details><summary>The pen lags in the journal</summary>

In the Boox launcher, long-press Margin → **App Optimization**, then turn on **Rapid Draw** if your firmware has it, and pick a faster refresh mode. Margin draws with standard Android, so Boox's own Notes app will always be a little quicker.
</details>

<details><summary>No day summary under the date</summary>

It needs AI: **Settings → AI**, add a key and tap **Test**. Then check **Settings → Today → Day summary** is on. It is written once and then only when your day changes, at most every half hour.
</details>

<details><summary>Ghosting after switching pages</summary>

Tap any page title (or the date on Home) for a quick clean refresh, or turn on **Settings → Look → Clean the screen when changing pages**.
</details>

## Build from source

Requirements: JDK 17, Android SDK (platform 35, build-tools 35), Gradle 8.14.

```
gradle :app:assembleRelease
```

The build is signed with the debug key unless you give it your own.

### How the code is organised

| File | What it does |
|---|---|
| `MainActivity.java` | The launcher: Home, Library, Notes, Focus, Ask and Apps pages and the tab bar |
| `Ui.java` | Paper/ink palette, type scale and e-ink friendly views (no ripples, no animation) |
| `Pager.java` | Lists that turn pages instead of scrolling |
| `Apps.java` | Finds and opens apps; app roles (reader, notes, library…), hidden apps |
| `Boox.java` | Finds Boox Notes and Library inside the Boox home app |
| `Covers.java`, `CoverView.java` | Book covers from EPUB, PDF and CBZ files, optionally Open Library, or a drawn paper cover |
| `Library.java` | Lists books in the folders you picked and opens them in your reader |
| `Store.java` | Notes, tasks, recent books and focus log as small JSON files on the device |
| `Focus.java`, `FocusReceiver.java` | Focus sessions, Do Not Disturb, the end-of-session notice |
| `Usage.java` | Optional minutes read and written today, from Android's usage history |
| `Ai.java`, `AiRun.java` | Claude, OpenAI, Gemini, OpenRouter and OpenAI-compatible requests, with your key |
| `Secret.java` | Encrypts the API key with the Android Keystore |
| `NoteActivity.java` | The typing page and its AI helpers |
| `TourActivity.java` | The first-use tour and its small drawings |
| `PenJournal.java`, `PenJournalActivity.java`, `Pens.java` | The pen journal: pages, templates, the pen box (colours, sizes, highlighter, eraser, undo, redo), To text |
| `Gestures.java`, `LockAdmin.java` | Finger gestures and the pen button; the optional screen lock |
| `Ink.java`, `Scribe.java` | Handwriting pad and AI handwriting-to-text |
| `Brief.java` | The AI day summary under the date |
| `TaskSync.java`, `AuthActivity.java` | Google Tasks and Microsoft To Do accounts: browser sign-in, fetch, tick, add |
| `Cal.java`, `Sync.java` | Today's calendar; optional note sync to a folder or Notion |
| `AskActivity.java` | "Ask Margin" from any app's text selection or share menu |
| `SettingsActivity.java`, `Backup.java` | Settings, export and restore |

The app uses only the Android framework: no libraries.

## Compatibility

- **Built for:** Boox Note Air6 C (Android 16) and other Boox tablets; works on any Android 10+ tablet or phone, e-ink or not.
- **Tested:** built on GitHub Actions and run on an Android 14 tablet emulator, with every page opened and 1,500 random taps and swipes, without a crash. Previews are screenshots from that emulator with demo data. **Not yet tried on a real Boox device.**
- **Boox app package names** (NeoReader `com.onyx.kreader`, Notes and others) come from public reports; if Margin doesn't find one, choose it in **Settings → Reading** or **Writing**.

## Licence

[MIT](LICENSE) © intensivefootcream. The Clay theme's fonts, Inter and Source Serif 4, are under the SIL Open Font Licence (in `app/src/main/assets/fonts/`).

<p align="center"><img src="docs/images/logo-128.png" width="64" alt="Margin logo"></p>
