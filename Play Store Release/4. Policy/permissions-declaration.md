# Foreground service permissions declaration

Android 14 থেকে প্রতিটা foreground service type-এর জন্য Play Console-এ আলাদা ঘোষণা লাগে। এটা না দিলে রিলিজ রিভিউ পাস হবে না।
জায়গা: **Policy → App content → Foreground service permissions**

প্রতিটা type-এর জন্য দুটো জিনিস লাগে:
- ইংরেজিতে বিবরণ (নিচে দেওয়া আছে)
- একটা **ভিডিও লিংক**, যেমন YouTube-এ "Unlisted" ভিডিও, যাতে ফিচারটা ব্যবহার করে দেখানো আছে

একটা ভিডিওতেই সব দেখানো যায়: রেকর্ড শুরু → মাইক্রোফোনসহ রেকর্ডিং → বাবল থেকে facecam চালু → রেকর্ডিং থামানো। মোটামুটি ৩০-৬০ সেকেন্ডের হলেই চলবে।

---

## FOREGROUND_SERVICE_MEDIA_PROJECTION
**Task:** Screen recording / screenshots (user-initiated)
```
The app records the user's screen to a video file, takes screenshots, and optionally live-streams the screen. Recording starts only when the user taps Record and accepts Android's screen-capture prompt, and it continues while the user uses other apps, which is the whole purpose of a screen recorder. The service shows an ongoing notification with Pause and Stop controls and stops as soon as the user stops recording.
```

## FOREGROUND_SERVICE_MICROPHONE
**Task:** Recording audio into the screen recording (user-initiated)
```
When the user chooses to record their voice, the microphone is captured into the screen recording they started, so tutorials and gameplay videos include narration. The microphone is used only while that user-started recording is running, including while the user is in other apps, and stops when the recording stops.
```

## FOREGROUND_SERVICE_CAMERA
**Task:** Facecam overlay during screen recording (user-initiated)
```
The user can show a small facecam bubble from the front or back camera on top of the screen while recording, so their face appears in the video. The camera is used only while a user-started recording is running and the user has turned the facecam on; it continues while the user switches to other apps, because those apps are what is being recorded.
```

---

## অন্য permission
- **SYSTEM_ALERT_WINDOW** (ভাসমান কন্ট্রোল): আলাদা ঘোষণা লাগে না।
- **RECORD_AUDIO, CAMERA**: রানটাইমে ইউজারের কাছে চাওয়া হয়। শুধু প্রাইভেসি পলিসিতে ব্যাখ্যা থাকা দরকার, সেটা আছে।
- Play edition-এ **কোনো sensitive permission নেই**: SMS, call log, location, all-files access, accessibility, QUERY_ALL_PACKAGES কিছুই নয়। তাই "Sensitive permissions" ফর্মে কিছু পূরণ করতে হবে না।
