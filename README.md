# Lumia Flash Probe 0.2 (read-only)

Android USB-host diagnostic project for investigating the Nokia Lumia 720 RM-885.

## Current state
- Enumerates USB devices through Android UsbManager.
- Displays VID/PID, USB interface descriptors, endpoint direction/type/packet size.
- Requests Android USB permission.
- Includes hex/ASCII helpers for later analysis of verified protocol captures.
- Does not send guessed FlashApp commands, unlock the bootloader, or write firmware.

## Build
GitHub Actions builds the debug APK on pushes to main. Open in Android Studio with Android Gradle Plugin 8.6.1 and Android SDK 35 to build locally.

## Safety
This is a diagnostic probe, not a flasher or unlocker. No FFU, SBL3, GPT, partition, bootloader, or firmware writes are implemented.
