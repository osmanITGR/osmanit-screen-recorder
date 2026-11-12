# OsmanIT SMS Relay

A tiny app for **one phone only**: the one holding the bKash (01869368065) and bKash merchant / Nagad
(01625251930) SIMs. It passes each incoming bKash or Nagad SMS to the website's `screenrecorder/buy/sms.php`, so a
customer's TrxID is checked by itself and their unlock code comes back in seconds.

Our own app instead of a store "SMS forwarder", because those can read every SMS on the phone, OTPs included,
and send them anywhere. This one sends only messages whose sender is `bKash` or `NAGAD`, and only to our site.

## How it stays reliable

- **Instant:** an SMS receiver hears each message as it arrives, on either SIM, and sends it straight away.
- **Nothing lost:** every SMS is written to a queue first and leaves it only after the website answers 200.
- **Safety net:** every 15 minutes (and each time the app is opened) it re-reads the last 3 days of the
  inbox and sends anything missed, e.g. while the phone was off line or the app was killed. Survives reboots.
- Sending the same SMS twice is harmless: the website keeps each TrxID once.

## Build

The forwarding address, with its key, comes from `smsRelay.url` in `social.properties` (gitignored). It must
match `SMS_KEY` in the server's `buy/config.php`.

```
gradlew :smsrelay:assembleRelease
```

The signed APK is `tools/sms-relay/build/outputs/apk/release/smsrelay-release.apk`. The APK contains the key:
install it on that one phone and don't share or upload it. To change the key, change both `SMS_KEY` and
`smsRelay.url` and rebuild, or paste the new address on the app's screen (*বদলান*).

## Set up on the phone

1. Install the APK (allow "install unknown apps" for the file manager once).
2. Open it and tap **অনুমতি দিন** for SMS. If Android greys it out ("restricted setting"): App info → ⋮ →
   *Allow restricted settings*, then try again.
3. **মুক্ত করুন** for the battery saver.
4. On Xiaomi / Oppo / Vivo / Realme / Samsung: in App settings turn on *Autostart* and set Battery to
   *No restrictions*. Locking it in Recent apps helps too.
5. **সংযোগ পরীক্ষা** should say the website accepted the key.
6. Send 50 Tk to yourself from another number: within seconds the screen shows "পাঠানো হয়েছে" with the TrxID,
   and `licence/payments.php` on the site lists it.
