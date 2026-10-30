# The app uses no reflection or serialization of its own classes; AndroidX and Compose ship their own consumer rules.

# Shizuku (Calls tab) uses reflection internally to reach hidden framework APIs, and the AIDL-generated
# Stub/Proxy classes must keep their exact method signatures for binder transaction codes to line up
# across process boundaries (this app's process and the Shizuku UserService process are built from the
# same APK, but R8 renames/strips independently per build unless told not to).
-keep class rikka.shizuku.** { *; }
-keep class com.osmanit.screenrecorder.calls.ICallRecorderUserService { *; }
-keep class com.osmanit.screenrecorder.calls.ICallRecorderUserService$* { *; }
-keep class com.osmanit.screenrecorder.calls.shizuku.CallRecorderUserService { *; }
