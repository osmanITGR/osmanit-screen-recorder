# Data safety ফর্মের উত্তর

Play Console → Policy → App content → **Data safety**। কোড দেখে এই উত্তরগুলো ঠিক করা হয়েছে। তবে চূড়ান্ত দায় ডেভেলপারের, তাই জমা দেওয়ার আগে একবার পড়ে নিন।

## কেন কিছু ডেটা "collected" দেখাতে হবে
Google-এর সংজ্ঞায় অ্যাপ থেকে ফোনের বাইরে কোনো ডেটা গেলেই সেটা "collection"। লাইভ স্ট্রিম চালু করলে অ্যাপ স্ক্রিনের ভিডিও আর অডিও ইউজারের দেওয়া সার্ভারে পাঠায়। ডেটা ডেভেলপারের কাছে আসে না, তবুও এটা ঘোষণা করা নিরাপদ। কম ঘোষণা করলে অ্যাপ সরিয়ে দেওয়া হতে পারে, বেশি ঘোষণায় সেই ঝুঁকি নেই।

## প্রশ্ন ও উত্তর

| প্রশ্ন | উত্তর |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **No** (সাধারণ `rtmp://` ঠিকানা এনক্রিপ্টেড নয়; শুধু `rtmps://` এনক্রিপ্টেড) |
| Do you provide a way for users to request that their data is deleted? | ডেভেলপারের কাছে কোনো ডেটা থাকে না। "No"-এর ব্যাখ্যায় লিখুন যে সব ডেটা ইউজারের ফোনেই থাকে, আর অ্যাপ বা গ্যালারি থেকে মোছা যায়। |

### যে ধরনের ডেটা ঘোষণা করবেন

| Data type | Collected | Shared | Ephemeral? | Required/Optional | Purpose |
|---|---|---|---|---|---|
| **Photos and videos → Videos** | হ্যাঁ | না* | না | **Optional** (শুধু লাইভ চালু করলে) | App functionality |
| **Audio → Voice or sound recordings** | হ্যাঁ | না* | না | **Optional** | App functionality |
| **Personal info → User IDs** | হ্যাঁ | না* | না | **Optional** (শুধু "Sign in with Facebook" চাপলে) | App functionality, Account management |
| **Device or other IDs** | হ্যাঁ | **হ্যাঁ** | না | **Required** | **Advertising or marketing** |
| **App activity → Other actions** | হ্যাঁ | **হ্যাঁ** | না | **Required** | **Advertising or marketing** |

\* ইউজার নিজে যে সার্ভার বেছে নেন সেখানে নিজের নির্দেশে পাঠানো ডেটা Google-এর নিয়মে "sharing" নয় ("user-initiated transfer")।

**বাকি সব ধরন: Not collected।** এর মধ্যে আছে precise location, বাকি personal info, financial info, contacts, messages, web history, crash logs ও diagnostics। অ্যাপে নিজস্ব কোনো analytics বা crash-reporting লাইব্রেরি নেই।

## বিজ্ঞাপন (1.2.0 থেকে, শুধু Play edition) — নতুন

Play edition ফ্রি, আর খরচ ওঠে Google AdMob-এর বিজ্ঞাপন থেকে। **প্রিমিয়াম edition-এ বিজ্ঞাপন নেই, SDK-ও নেই** — কিন্তু Data safety ফর্ম শুধু Play-তে জমা দেওয়া বিল্ডের কথা বলে, তাই নিচের উত্তরগুলোই প্রযোজ্য।

| Play Console-এ যা করতে হবে | উত্তর |
|---|---|
| App content → **Ads** → "Does your app contain ads?" | **Yes** (লিস্টিংয়ে "Contains ads" ব্যাজ উঠবে) |
| Data safety → Device or other IDs | **Collected + Shared**, purpose **Advertising or marketing** |
| Data safety → App activity → Other actions | **Collected + Shared**, purpose **Advertising or marketing** |

কেন "Shared": বিজ্ঞাপন দেখাতে AdMob SDK **advertising ID** আর অনুরোধের সাধারণ কারিগরি তথ্য (IP থেকে আনুমানিক এলাকা, ডিভাইস মডেল, ভাষা) সরাসরি Google-এ পাঠায়। ডেভেলপারের কাছে কিছুই আসে না, কিন্তু Google-এর সংজ্ঞায় তৃতীয় পক্ষে যাওয়া মানেই sharing।

`com.google.android.gms.permission.AD_ID` পারমিশনটা Play edition-এর ম্যানিফেস্টে স্পষ্ট করে দেওয়া আছে (`app/src/play/AndroidManifest.xml`)। এটা না দিলে Android 13+ এ advertising ID শূন্য আসে আর সব বিজ্ঞাপন non-personalised হয়ে যায়, আয় অনেক কমে।

ইউরোপ (EEA) ও যুক্তরাজ্যের ইউজারদের জন্য অ্যাপ প্রথমবার চালুর সময় Google-এর **User Messaging Platform** দিয়ে সম্মতি চায়। সম্মতির ফর্মটি **AdMob কনসোলে** একবার তৈরি করে নিতে হবে (Privacy & messaging → GDPR), নইলে ওই অঞ্চলে বিজ্ঞাপন বন্ধ থাকবে।

## Facebook সাইন-ইন (1.1.0 থেকে)
লাইভ সেটআপে ইউজার চাইলে "Sign in with Facebook" দিয়ে Stream Key স্বয়ংক্রিয়ভাবে আনতে পারেন। তখন Facebook Login-এর মাধ্যমে ফোন থেকে সরাসরি Facebook-এ যায়:
- ইউজারের Facebook অ্যাকাউন্ট আইডি আর access token
- কোন Page-এ বা প্রোফাইলে লাইভ হবে, আর লাইভের শিরোনাম

এজন্যই উপরে **User IDs** ঘোষণা করা হয়েছে। ডেটা ডেভেলপারের কাছে আসে না।

অ্যাপের Facebook SDK থেকে analytics (App Events) আর advertising ID সংগ্রহ বন্ধ করা আছে। Facebook-এর আনা ad-services permission চূড়ান্ত বিল্ড থেকে সরানো। `AD_ID` এখন শুধু AdMob-এর জন্য Play edition-এ আছে, তাই উপরের **Device or other IDs** ঘোষণা (Advertising or marketing) বিজ্ঞাপনের কারণে, Facebook-এর কারণে নয়।

**Play Console → App content → Advertising ID:** "Does your app use an advertising ID?" → **Yes**; কারণ → শুধু **Advertising or marketing**। "Turn off release errors" বক্সে টিক দেবেন না।

**Account creation প্রশ্ন:** অ্যাপের নিজের কোনো অ্যাকাউন্ট নেই। Facebook সাইন-ইন শুধু ইউজারের নিজের Facebook অ্যাকাউন্টকে লাইভ তৈরির জন্য যুক্ত করে, আর "Disconnect" চাপলে বিচ্ছিন্ন হয়।

ফোনে সেভ হওয়া রেকর্ডিং ও স্ক্রিনশট "collection" নয়, কারণ সেগুলো ফোন থেকে বের হয় না।

## Play edition নিয়ে
Play edition-এ কল রেকর্ডিং নেই। তাই phone state, call log বা call audio-র মতো কোনো ডেটা এখানে প্রযোজ্য নয়।
