# Play Store-এ প্রকাশের গাইড — Osmanit Screen Recorder 1.4.0

Google Play-তে অ্যাপটা প্রকাশ করতে যা যা লাগে, সব এই ফোল্ডারে আছে, স্ক্রিনশটসহ। আপনার হাতে বাকি শুধু **প্রাইভেসি পলিসি অনলাইনে প্রকাশ করে লিংক নেওয়া** আর **foreground service-এর ডেমো ভিডিও** আপলোড করা।

**ডেভেলপার:** OsmanIT · সহায়তা: osmanitgr@gmail.com · WhatsApp: +8801625251930

| ফোল্ডার | ভেতরে কী আছে |
|---|---|
| `1. Upload/` | নতুন বিল্ডের AAB এখানে রাখুন (`ScreenRecorder-<versionName>-play.aab`)। Play-তে প্রকাশ হয়ে গেলে এটা মুছে দেওয়া যায়, কারণ Play Console-এর App bundle explorer থেকে আবার নামানো যায়। Play বিল্ডের mapping AAB-এর ভেতরেই থাকে, Play নিজে সেটা পড়ে নেয়, তাই আলাদা করে রাখার দরকার নেই। `mapping-premium-1.3.0.zip`: Premium 1.3.0-এর ক্র্যাশ রিপোর্ট পড়ার ফাইল। Premium Play-তে নেই, তাই এটা রেখে দিন। |
| `2. Store Listing/` | অ্যাপের নাম, সংক্ষিপ্ত ও পূর্ণ বিবরণ (ইংরেজি ও বাংলা), রিলিজ নোট |
| `3. Graphics/` | ৫১২×৫১২ আইকন, ১০২৪×৫০০ feature graphic, আর ৮টা ফোন স্ক্রিনশট (ক্যাপশনসহ, এবং `raw/`-এ ক্যাপশন ছাড়া) |
| `4. Policy/` | প্রাইভেসি পলিসি (HTML), Data safety-র উত্তর, Foreground service declaration, App content-এর বাকি উত্তর |

## এই বিল্ডটা কী
- **প্যাকেজের নাম:** `com.osmanit.screenrecorder`। Play-তে একবার প্রকাশ করলে এটা আর কখনো বদলানো যায় না।
- **Version:** 1.4.0 (versionCode 16)। পরের আপডেটে versionCode অবশ্যই বাড়াতে হবে (`app/build.gradle.kts`)।
- **Play edition:** স্ক্রিন রেকর্ডিং, স্ক্রিনশট, ফেসক্যাম, আঁকা, ওয়াটারমার্ক, এডিটর, GIF আর লাইভ স্ট্রিমিং সবই আছে। **কল রেকর্ডিং (Calls ট্যাব) নেই**, কারণ Google Play সেটা অনুমোদন করে না। সব ফিচারসহ সংস্করণটা আছে পাশের `Premium Release` ফোল্ডারে।
- যাচাই করা হয়েছে:
  - কোনো কল-সংক্রান্ত permission বা Shizuku কোড নেই
  - নেটিভ লাইব্রেরি 16 KB-aligned, যা Play-এর নতুন নিয়ম
  - targetSdk 36
  - সাইনিং ঠিক আছে

## ধাপে ধাপে

**১. অ্যাকাউন্ট ও অ্যাপ তৈরি**
1. play.google.com/console-এ ডেভেলপার অ্যাকাউন্ট খুলুন (একবার ২৫ ডলার) আর পরিচয় যাচাই শেষ করুন।
2. **Create app** চাপুন। Default language বাছুন, অ্যাপের নাম দিন, **App**, **Free**, তারপর ঘোষণাগুলোতে টিক দিন।

**২. App content** (`4. Policy/` ফোল্ডারের ফাইলগুলো দেখে পূরণ করুন)
1. Privacy policy: `privacy-policy.html` অনলাইনে প্রকাশ করে URL দিন (`app-content-answers.md`-এ পদ্ধতি লেখা আছে)। প্রকাশিত ঠিকানা: `https://www.osmanit.online/apps-policy/screen-recorder-privacy.html` (ToS: `.../screen-recorder-terms.html`)। **সাবধান:** একই ফোল্ডারের `privacy-policy.html` অন্য অ্যাপের (Army Age Calculator), তাই `/apps-policy/` বা ওই ফাইলের লিংক এখানে দেবেন না।
2. বাকি অংশ: Ads, App access, Content rating, Target audience, Data safety, Foreground service permissions।
3. Foreground service ঘোষণার জন্য একটা ছোট ডেমো ভিডিও YouTube-এ **Unlisted** করে আপলোড করতে হবে।

**৩. Store listing** (`2. Store Listing/` আর `3. Graphics/` দেখে)
1. নাম, বিবরণ, আইকন, feature graphic আর `3. Graphics/Screenshots/`-এর ৮টা স্ক্রিনশট দিন।
2. বাংলা অনুবাদ যোগ করুন।
3. Category দিন **Video Players & Editors**। Contact details-এ ইমেইল osmanitgr@gmail.com আর ফোন +8801625251930 দিন।

**৪. টেস্টিং ও রিলিজ**
1. **২০২৩ সালের নভেম্বরের পরে খোলা ব্যক্তিগত (personal) অ্যাকাউন্ট হলে:** Production-এ যাওয়ার আগে **Closed testing**-এ অন্তত **১২ জন টেস্টারকে টানা ১৪ দিন** অ্যাপ ইনস্টল রাখতে হয়। তার পরেই "Apply for production" করা যায়। প্রতিষ্ঠানের (organization) অ্যাকাউন্টে এই শর্ত নেই।
2. Testing → Closed testing (বা সরাসরি Production) → **Create new release** করুন।
3. **Play App Signing** চালু রাখুন (ডিফল্ট)।
4. `1. Upload/ScreenRecorder-<versionName>-play.aab` আপলোড করুন।
5. `release-notes.txt` থেকে রিলিজ নোট পেস্ট করে **Review release → Start rollout** চাপুন।
6. রিভিউ সাধারণত কয়েক ঘণ্টা থেকে কয়েক দিন লাগে।

## Facebook সাইন-ইন (1.1.0 থেকে) — আপলোডের পর দুটো কাজ
1. **Play-এর সাইনিং কী Meta-তে যোগ করা:** Play App Signing চালু থাকলে Google অ্যাপটা নিজের কী দিয়ে আবার সাইন করে। তখন Facebook সাইন-ইন সেই কী চিনবে না, যতক্ষণ না এর key hash Meta-তে যোগ হয়। Play Console → Test and release → **App integrity** → App signing key certificate থেকে **SHA-1** কপি করুন। তারপর সেটা base64 key hash-এ বদলে developers.facebook.com → আপনার App → App settings → Basic → Android → **Key hashes**-এ যোগ করুন। আপলোড কী-এর hash `OUGMl4tgWFwIe+y5ZTZ1/V7vgnQ=` আগেই যোগ করা আছে। Play App Signing কী (SHA-1 `3E:B2:80:1E:97:F9:B7:C3:68:2D:DF:FF:59:8C:73:17:6E:88:9E:30`)-এর hash: `PrKAHpf5t8NoLd//WYxzF26InjA=`।
2. **সবার জন্য চালু করা:** Facebook App এখন Development mode-এ, তাই শুধু App Roles-এ যুক্ত মানুষ সাইন-ইন করতে পারেন। অন্যরা "App not active" দেখবেন। হাতে Stream Key বসানো সবার জন্য চলবে। সবার জন্য চালু করতে Meta-তে `publish_video` আর পেজের অনুমতিগুলোর জন্য **App Review** জমা দিন (সাধারণত Business verification লাগে), তারপর App Mode **Live** করুন।
3. `4. Policy/`-এর প্রাইভেসি পলিসি আর Data safety-র উত্তর Facebook সাইন-ইন অনুযায়ী হালনাগাদ করা হয়েছে। প্রাইভেসি পলিসির অনলাইন কপিও নতুনটা দিয়ে বদলে দিন, আর Play Console-এ Data safety ফর্মে **User IDs** যোগ করুন।

## আপলোড কী — খুব গুরুত্বপূর্ণ
- AAB সাইন করা হয়েছে প্রজেক্টের `upload-key.jks` দিয়ে (পাসওয়ার্ড `keystore.properties`-এ)। এর সার্টিফিকেটের SHA-256:
  `3F:4F:8E:06:2E:B1:44:26:FE:01:A4:20:55:B9:0B:AE:64:7F:6D:62:42:35:DD:86:4A:36:82:E5:4E:7A:C3:5A`
- এই দুটো ফাইল **নিরাপদ জায়গায় ব্যাকআপ রাখুন** (যেমন পাসওয়ার্ড ম্যানেজার, অফলাইন ড্রাইভ)। কারো সাথে শেয়ার করবেন না, এই ফোল্ডারেও রাখবেন না।
- কী হারালে আপডেট দেওয়া আটকে যাবে না, কিন্তু Play Console থেকে "upload key reset" চাইতে হবে, যা কয়েক দিন সময় নেয়।

## রিভিউতে আটকানোর সম্ভাব্য কারণ
- **আইকনে "PRO" লেখা:** ফ্রি Play edition-এর আইকনে "PRO" থাকলে রিভিউয়ার একে বিভ্রান্তিকর বলতে পারেন। ঝুঁকি কম, তবে Play edition-এর জন্য "PRO" ছাড়া আইকন রাখা নিরাপদ।
- **হোম স্ক্রিনের টিপ:** WhatsApp/Messenger কল স্পিকারে রেখে রেকর্ড করার একটা টিপ আছে। এটা কল রেকর্ডিং নয়, মাইক দিয়ে সাধারণ রেকর্ডিং, তাই নীতিবিরুদ্ধ নয়। তবে রিভিউয়ার প্রশ্ন তুললে Play edition থেকে টিপটা সরিয়ে দেওয়া যায়।
- Data safety-তে লাইভ স্ট্রিমের ভিডিও/অডিও ঘোষণা না করলে পরে নোটিশ আসতে পারে। তাই `data-safety-answers.md`-এ এগুলো ঘোষণা রাখা হয়েছে।

## পরের আপডেট কীভাবে বানাবেন
1. `app/build.gradle.kts`-এ `versionCode` বাড়ান (যেমন 16 থেকে 17) আর `versionName` বদলান।
2. প্রজেক্ট ফোল্ডারে চালান:
   ```
   JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew.bat :app:bundlePlayRelease
   ```
3. নতুন ফাইল পাবেন এখানে: `app/build/outputs/bundle/playRelease/app-play-release.aab`। এটা `1. Upload/ScreenRecorder-<versionName>-play.aab` নামে কপি করুন। mapping আলাদা করে কপি করার দরকার নেই, ওটা AAB-এর ভেতরেই থাকে। আপলোড শেষ হলে `app/build/` ফোল্ডার মুছে দিতে পারেন।
