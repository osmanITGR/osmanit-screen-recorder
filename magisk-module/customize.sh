SKIPUNZIP=0

ui_print "- Osmanit Screen Recorder (privileged) installer"
ui_print "- Placing com.osmanit.screenrecorder.premium as a priv-app and whitelisting CAPTURE_AUDIO_OUTPUT"
ui_print "  (this mounts the WHOLE Screen Recorder app, not a separate small app - call recording"
ui_print "  is now a tab inside Screen Recorder itself)"

set_perm_recursive "$MODPATH/system/priv-app" 0 0 0755 0644
set_perm_recursive "$MODPATH/system/etc/permissions" 0 0 0755 0644

ui_print "- IMPORTANT: if com.osmanit.screenrecorder.premium is already installed as a normal app"
ui_print "  (sideloaded), uninstall it first:"
ui_print "    adb uninstall com.osmanit.screenrecorder.premium"
ui_print "  The Play Store edition (com.osmanit.screenrecorder) is a different app and can stay."
ui_print "  A normal install and a priv-app mount of the same package conflict - Android keeps whichever"
ui_print "  it saw first, and since this mounts the entire app, a leftover sideloaded copy would"
ui_print "  conflict with all of Screen Recorder, not just the Calls tab."
ui_print "- Reboot when Magisk finishes, then open the app's Calls tab and grant the requested permissions."
