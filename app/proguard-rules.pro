# The app uses no reflection or serialization of its own classes; AndroidX and Compose ship their own consumer rules.

# WorkManager (pulled in by the Play edition's ads SDK) brings Room 2.2.5, whose consumer rule keeps
# RoomDatabase subclasses but not their constructors. Room creates WorkDatabase_Impl by reflection, and R8's
# full mode does not keep a default constructor implicitly, so 1.2.0 (build 9) crashed on every launch with
# "Failed to create an instance of androidx.work.impl.WorkDatabase". Newer Room ships this rule itself.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# Shizuku (Calls tab) uses reflection internally to reach hidden framework APIs, and the AIDL-generated
# Stub/Proxy classes must keep their exact method signatures for binder transaction codes to line up
# across process boundaries (this app's process and the Shizuku UserService process are built from the
# same APK, but R8 renames/strips independently per build unless told not to).
-keep class rikka.shizuku.** { *; }
-keep class com.osmanit.screenrecorder.calls.ICallRecorderUserService { *; }
-keep class com.osmanit.screenrecorder.calls.ICallRecorderUserService$* { *; }
-keep class com.osmanit.screenrecorder.calls.shizuku.CallRecorderUserService { *; }
