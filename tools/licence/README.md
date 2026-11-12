# Issuing unlock codes

The premium edition records **2 minutes of call audio per recording** until it is unlocked. Everything else —
screen recording, sound, length, the editor, live streaming — is unlimited whether or not it is unlocked, and
the Play edition has no limit and nothing to unlock at all.

Each phone shows its own **device ID**. You turn that into an **unlock code** that works on that phone and no
other. Nothing is checked over the internet, so a customer can unlock with no signal.

## How a sale goes

1. Customer installs the premium APK and opens **Settings → Audio → Unlock call audio**.
2. They tap the device ID to copy it and send it to you: `7K4M-92XB`.
3. You take the payment, then generate the code with either tool below.
4. They type the code into the same screen. Done, permanently, on that phone.

## Two ways to generate

### On the computer — `Make-Code.cmd`

Double-click it. Type the device ID, the customer's name, phone, amount paid, and it prints the code and
copies it to the clipboard. Every code goes into `customers.csv` beside the script. If that phone already
bought once, it says so before you record a second sale.

The secret sits in `secret.txt` next to the script and never leaves your computer. This is the safer of the
two, and the one to use when you are at your desk.

To check one code without being asked anything:

```
powershell -ExecutionPolicy Bypass -File ".\tools\licence\Make-Code.ps1" -DeviceId 7K4M-92XB
```

Add `-Name`, `-Phone`, `-Paid` and `-Note` to record the sale at the same time; without `-Name` nothing is
written to the ledger.

**The script is plain ASCII on purpose.** Windows PowerShell reads a `.ps1` with no byte-order mark as ANSI,
so a stray em dash or box-drawing character becomes bytes it cannot parse — and the window closes before you
can read the error. If you edit it, keep every character plain. It also checks itself on startup against the
same known answer the app's unit test pins, and refuses to issue anything if that check fails.

### From your phone — the web page

Upload `web/` to cPanel as `public_html/licence/`, then **put a password on it**:

> cPanel → **Directory Privacy** → select `licence` → tick "Password protect this directory" → add a user.

Without that password anyone who finds the address can issue codes for free. The `.htaccess` in the folder
blocks the secret and the customer list from being downloaded, and keeps the page out of search engines, but
the password is what actually protects it.

Needs PHP, which cPanel hosts have. The page checks itself on every load: if this server would produce codes
that differ from the app, it says so in red instead of issuing them.

Its records go to `customers.csv` in the same folder. That is a **different file** from the one on your
computer — if you use both tools, download the server's copy now and then and keep the two together, or you
will not have one complete customer list.

## The customer list

Both tools record: date, name, phone, device ID, code, amount paid, note.

Keep it. When someone factory-resets their phone or buys a new one, their device ID changes and the old code
stops working. The list is how you check they really bought it before issuing a replacement — and it is the
only record you have, since nothing is stored on any server of ours.

### The customers page

`web/customers.php` shows the lot as a page — newest first, with how many customers you have, how many this
month and what they paid. It reads the very file the generator writes, so a code issued on the other page is
already there when this one loads. There is nothing to press to keep it up to date.

- **Search** across name, phone, device ID, code and note at once. Filtering happens in the browser, so it
  answers as you type.
- **Tap a code** to copy it, ready to paste into a reply.
- **Tap a phone number** to open that WhatsApp chat.
- **Download CSV** takes the whole list away as a backup. Do this now and then: it is the only copy.

The two pages link to each other, and both sit behind the folder's password.

### Keeping one list, not two

The desktop tool writes to `tools/licence/customers.csv` on your computer; the web page writes to
`customers.csv` on the server. They are different files.

The simplest habit is to **issue from the web page whenever you can**, so the server's list stays the
complete one. When you have issued from the computer, open the customers page, expand *Merge the list from
the computer* and upload the local CSV: the sales it holds are added, and anything already there is skipped,
so uploading the same file twice does no harm.

## The secret

One value, in three places, and they must match:

| Where | File |
|---|---|
| The app | `premium.licenceSecret` in `social.properties` (gitignored) |
| The computer tool | `tools/licence/secret.txt` (gitignored) |
| The web page | `web/secret.php` on the server |

Anyone holding it can mint codes for any phone. Never put it in a chat, a screenshot, or a page people can
read. **If you change it, every code already issued stops working** and every customer has to be re-issued,
so change it only if you believe it has leaked.

## If you change how codes are made

The same three steps live in `app/src/premium/.../licence/Licence.kt`, `Make-Code.ps1` and `web/index.php`.
Change one and you must change all three. `app/src/testPremium/.../LicenceTest.kt` pins a known answer, and
the web page checks itself against that same answer, so a mismatch shows up as a failing test or a red banner
rather than as a customer who paid and still cannot unlock.

## Plans (timed codes)

Since 1.2.3 most sales happen by themselves through the website's `buy/` page and the app (see
`Premium Release/website/README.md`). Both tools here still issue codes by hand, now with a plan:

- **Lifetime**: the original 10-character code. Every code sold before plans existed is one of these.
- **Timed**: 12 characters. Pick 30, 60, 90 or 180 days (web page: *Plan*; desktop: the *Days* question or
  `-Days 30`). The code works up to and including the last day and stops by itself afterwards. The first three
  characters carry that day, and the signature covers it, so it can't be edited.

The ledger has no column for the end date, so it is added to the note ("until 11/12/2026").
