# CtrlKB

Android keyboard with on-screen Ctrl/Alt/Shift, Esc, Tab, arrows, nav keys and F1-F12. Works on phone and Android TV (D-pad navigable).

Grab the APK from the `latest` release.

Enable on TV:

```
adb shell ime enable com.alanbutidk.ctrlkb/.KbService
adb shell ime set com.alanbutidk.ctrlkb/.KbService
```

## Remote typing

Tap `Rmt` on the keyboard (D-pad to it, press OK). A line appears with the TV's address and a 6-digit PIN. Open that address from a phone or PC on the same network, enter the PIN, and type: text goes into whatever field is focused on the TV. The page also has Ctrl/Alt/Shift, Esc, Tab, arrows, nav keys and F1-F12, and a real keyboard's Ctrl/Alt combos are forwarded.

Off by default, plain HTTP on the LAN, new PIN every time it is switched on, locked out after 5 wrong PINs until toggled again.
