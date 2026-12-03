# RM-885 unlock research update (2026-12-03)

Target: Nokia Lumia 720, RM-885, platform `Nokia.MSM8227.P6012.1.2`.

## Newly found RM-885 recovery files

A LumiaFirmware RM-885 product-code page now lists an emergency-files pair:

- `FAST8930_ZEAL_ROW.hex`
- `RM885_msimage_v1.0.mbn`

Example RM-885 product-code pages:
- https://lumiafirmware.com/guid/059S3N2
- https://lumiafirmware.com/model/RM-885/hwid/059S5V1

This is materially better than the earlier state: the existence of RM-885-specific emergency files is now evidenced. It is still NOT proof that the loader certificate Root Key Hash matches this handset. The actual files must be obtained, parsed, and checked against the phone's RRKH before any emergency-loader attempt.

LumiaDB's June 27, 2026 changelog also says it added Engineering SBL3 entries for Lumia 720 (RM-885). The known shared filename is:

`https://api.lumiadb.com/SBL3/Engineering-SBL3-Lumia-520-620-625-720-1320.bin`

The filename alone does NOT prove the binary is valid for this particular RM-885, has the expected size, or is safe to flash. It must be parsed and checked against the device partition constraints.

## What the public Spec A research establishes

The lp-externals research implementation documents the older Lumia Spec A path as Qualcomm DLOAD / ARMPRG, not modern Sahara/Firehose. Its tested target is Lumia 520 RM-914, platform `Nokia.MSM8227.P6036.1.2`, not RM-885. Do not reuse RM-914 platform IDs, RRKH values, FFU, or patch offsets on RM-885.

Reference: https://github.com/samcday/lp-externals/blob/main/UNLOCKING.md

## Remaining hard blockers

1. Exact RM-885 product code (CTR) from this phone.
2. Read-only capture from this exact phone: RRKH, SS, FCS, FVER, platform ID, eMMC/GPT and FlashApp protocol details.
3. Download and parse the RM-885 emergency files; prove a loader certificate root hash matches this phone's RRKH.
4. Validate the stock RM-885 FFU SBL1 Root Key Hash against the phone's RRKH.
5. A reproducible RM-885-specific boot-chain patch manifest and a tested recovery/restore path.
6. A real Android implementation of Nokia FlashApp transport plus Qualcomm DLOAD/ARMPRG transport. The current app has neither.

## Compatibility warning

The public 2021 WP8.1 guide explicitly lists Lumia 720 as unsupported by its then-documented WPInternals procedure and warns it can brick. New RM-885 emergency-file listings and the new SBL3 index entry resolve missing research leads, but do not establish that the complete unlock procedure works on RM-885.

References:
- https://allaboutwindowsphone.com/features/item/24245_Aguideforunlockingthebootloade.php
- https://github.com/ReneLergner/WPinternals
- https://github.com/samcday/lp-externals/blob/main/UNLOCKING.md
- https://forum.gsmhosting.com/vbb/10990058-post1.html

## Implementation decision

Do not expose an active Unlock/Flash button and do not send guessed commands. The app must fail closed until the exact device identity, matching signed loader, firmware Root Key Hash, partition map, and RM-885-specific patch path are all verified.

The current APK remains a USB diagnostic prototype, not an unlocker. No claim of a successful RM-885 unlock is made.
