# The /screenrecorder/ folder on www.osmanit.online

Everything in this directory is meant to be uploaded to the cPanel host, into
`public_html/screenrecorder/`. Together they are what the premium edition updates itself from, and what a
Play Store user is sent to after asking for premium by WhatsApp or email.

The app reads only `update.json`. The rest is for the people who land on the page.

## What goes up

| File | Required? | What it does |
|---|---|---|
| `update.json` | **Yes** | The only thing the app reads. Its `versionCode` decides whether an update exists. |
| `ScreenRecorder-Premium-<version>.apk` | **Yes** | The build itself, signed with the release key in `keystore.properties`. |
| `index.html` | Recommended | The download page, so the link you send people is a page and not a raw file. |
| `app-icon.jpg` | With the page | The app mark shown at the top of it. A copy of `app_icon.jpg` from the project root. |
| `.htaccess` | Recommended | Stops `update.json` being served from a stale cache; gives `.apk` the right type. |
| `ScreenRecorder-Premium-Magisk-<version>.zip` | Optional | Only for users who flash the Magisk module for the Calls tab. |

Two more files live here but are **not** uploaded: `make-release.ps1`, which fills the folder, and
`notes.txt`, the "what's new" text it puts into `update.json`.

The page carries no icons of its own. It points at the site's existing set — `/assets/favicon.ico`,
`/assets/favicon-16.png`, `-32`, `-192`, `/assets/apple-touch-icon.png` — and at `/assets/og-image.jpg` for
link previews, so the tab icon here is the same OsmanIT mark as every other page. It also loads the site's
Kalpurush font from `/assets/fonts/kalpurush.woff2` and uses the site's own colours, including its light
theme. Nothing in `/assets/` needs changing; if those paths ever move, the five `<link>` tags in the page
head are the only thing to update.

## Release checklist

1. Raise `versionCode` in `app/build.gradle.kts` (and `versionName` if it's a user-visible release).
   Nothing else: the script reads both from there, so they can't disagree with the APK.
2. Write what changed into `notes.txt` — that is what users see in the update dialog.
3. Run it:
   ```
   powershell -ExecutionPolicy Bypass -File "F:\Screen Recorder\Premium Release\website\make-release.ps1"
   ```
   It builds the signed APK, copies it in as `ScreenRecorder-Premium-<versionName>.apk`, hashes it, and
   writes the version, URL and SHA-256 into both `update.json` and `index.html`. Add `-SkipBuild` to reuse
   an APK you have already built.
4. Upload the new APK first, then `update.json`. In that order nobody is ever told about a build that
   isn't there yet. `index.html`, `app-icon.jpg` and `.htaccess` only change when you edit them.
5. Check it with a browser or `curl -I https://www.osmanit.online/screenrecorder/<the apk>` — a `200` and a
   `Content-Length` that matches the file size on disk.

Doing it by hand works too; the script only replaces step 3's typing. What matters is that `versionCode`,
`versionName`, `apkUrl` and `sha256` all describe the same file. A manifest that promises version 8 next to
a version 7 APK makes the app offer an update that then installs nothing new.

`make-release.ps1` must stay saved as **UTF-8 with BOM**. Windows PowerShell 5.1 reads a BOM-less `.ps1` as
ANSI, which mangles the Bengali strings in it and the script dies with parse errors.

It edits exactly three lines of `index.html`: the `href` on `a.btn`, the text inside `p.meta`, and the text
after `SHA-256:` inside `p.hash`. Redesign the page as much as you like, but keep those three class names
and that structure, or the script will quietly stop updating the page.

## Things that bite on shared hosting

- **The folder must be under the document root of `www.osmanit.online`.** For a main domain that is
  `public_html`. For an addon domain or subdomain cPanel gives it its own folder — check *Domains* in cPanel
  if the URL 404s even though the file is there.
- **Some hosts and WAFs block `.apk` downloads** and answer `403`. If that happens, ask the host to allow
  it for this folder; it is a common request.
- **HTTPS has to work on `www.`** The updater refuses a redirect that leaves HTTPS, and `www` and non-`www`
  are separate names to a certificate. cPanel's AutoSSL normally covers both — confirm the padlock shows on
  the `www.` URL specifically, since that is the one in `social.properties`.
- Permissions: files `644`, folders `755`. cPanel's File Manager sets these by itself.

## Usage numbers (how many people use the premium app)

Four more pieces, all uploaded alongside the rest:

| File | What it does |
|---|---|
| `ping.php` | The app reports here at most once a day (from 1.2.1 on): an anonymous id, version, phone model, country and the app that installed it. A copy shared over SHAREit or WhatsApp has its own id, so it is counted as its own user. |
| `download.php` | Counts each APK download, then sends the file. Nothing links to it: `.htaccess` routes every `ScreenRecorder-Premium-*.apk` request through it, so existing links and the in-app updater keep working. Updates are told apart from website downloads; link previews and crawlers are not counted. |
| `stats-lib.php` | Shared by the two above and the dashboard. Never served on its own. |
| `stats/` | The dashboard: **https://www.osmanit.online/screenrecorder/stats/**. Upload the folder with `index.php`, `.htaccess` and `password.php`. |

The dashboard asks for the password in `stats/password.php` (not committed; copy `password.example.php` to
make a new one). Without that file the page refuses to show anything. Adding cPanel → Directory Privacy on
`stats/` as well does no harm.

The numbers live in `stats-data/stats.json`, which the scripts create themselves on the server, together with
an `.htaccess` that refuses every request for it. **Never upload a `stats-data/` folder from this computer**:
it would overwrite the real numbers. To start counting from zero, delete `stats-data/` on the server.

If the dashboard stays empty, check that PHP can write to the `screenrecorder/` folder (permissions `755`),
because that is where `stats-data/` is created. If downloads aren't counted but users are, the host has
`mod_rewrite` off; the APK still downloads, only uncounted.

Users counted are those on 1.2.1 or newer, since older versions don't report. Users on 1.2.0 will appear as
they take the in-app update.

## Automatic sales (`buy/`)

Customers pay by bKash or Nagad and get their unlock code straight away, from the app (Settings → Unlock call
audio) or from **https://www.osmanit.online/screenrecorder/buy/**. Nobody has to be awake to answer them.

How it knows a payment is real: the phone holding the SIMs forwards each incoming SMS to `buy/sms.php`. A
payment SMS from bKash or Nagad is stored by its TrxID. When the customer enters that TrxID and the number they
paid from, `lib.php` checks it arrived, hasn't been used, and is a plan's price (or up to its `extra` above it, for the fee), then returns the code. The same
TrxID asked for again from the same phone returns the same code; from another phone it is refused.

| File | What it does |
|---|---|
| `buy/index.php` | The page people buy from. `buy/?d=7K4M-92XB` fills the device ID in. |
| `buy/claim.php` | The same for the app: GET gives plans and numbers, POST claims a TrxID. |
| `buy/sms.php` | Where the SMS forwarder posts. Needs `?key=` (SMS_KEY). Only believes sender `bKash` / `NAGAD`. |
| `buy/lib.php` | Plans, prices, payment numbers, the SMS reader and the code maker. **Prices are changed here.** |
| `buy/config.php` | Not committed. Copy `config.example.php`, set `SMS_KEY`. Reuses `licence/secret.php`. |
| `buy/data/` | Created by itself on the server: payments, what each phone owns, and `sms.log` of every SMS received. Never served. |

Each sale is also added to `public_html/licence/customers.csv`, so it appears on the customers page next to
codes issued by hand (note starts with "অটো").

### Setting it up

1. Upload `buy/` (with `.htaccess`) to `public_html/screenrecorder/buy/`.
2. On the server, copy `config.example.php` to `config.php`, paste the licence secret into `LICENCE_SECRET`
   and a long random value into `SMS_KEY`. (Earlier versions read the secret from `licence/secret.php`; when
   that folder wasn't on the server every page in `buy/` failed with error 500.)
3. On the phone with the bKash and Nagad SIMs, install our own **OsmanIT SMS Relay** (`tools/sms-relay/`,
   see its README). It sends only bKash and Nagad SMS, to `sms.php?key=<SMS_KEY>`, and catches up on anything
   missed. Keep the phone charged and on data or Wi-Fi.
4. Test: send yourself 50 Tk from another number, check `buy/data/sms.log` in cPanel's File Manager shows the
   SMS, then buy on the page with that TrxID.

If a real payment isn't recognised, its SMS is in `sms.log`: send the wording to whoever maintains
`buy_parse_sms()` in lib.php. Until then, issue the code by hand from the licence page.

Codes issued by hand from the licence page aren't known to `buy/`, so a later automatic renewal for that
phone starts from today rather than from the end of the hand-issued plan.

### Guarding against paying twice

- Before paying, the page and the app show what the phone already has: lifetime (nothing to buy), a plan
  still running (new time is added after it), or a purchase in the last 24 hours.
- Every payment step says to send the money once only, and that a slow code means "try the same TrxID again".
- The app remembers a payment it hasn't confirmed yet. Closing and reopening the screen resumes checking that
  TrxID instead of offering a fresh payment. The web page re-checks by itself for about three minutes.
- The same TrxID asked for again (double tap, dropped connection) returns the same code, never a second sale.
- A second payment within 24 hours (same phone, or same paying number) still counts, but the customer is told
  and offered a refund, and the sale is marked "⚠ সম্ভাব্য ডুপ্লিকেট" in customers.csv.
- A phone that already has lifetime is not charged again: the payment is left unused and flagged for refund.

**`licence/payments.php`** (behind the licence folder's password) lists every payment the server has seen,
with the ones needing you first: *Refund*, *Check* (possible double payment) and *Unused* (money arrived but
nobody entered the TrxID). Refunds are sent by hand from the bKash/Nagad app.
