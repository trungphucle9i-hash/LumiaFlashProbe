# RM-885 unlock research update (2026-12-03)

Target: Nokia Lumia 720, RM-885, platform `Nokia.MSM8227.P6012.1.2`.

## Important correction: an Engineering SBL3 is now indexed

LumiaDB's June 27, 2026 changelog says it added Engineering SBL3 entries for Lumia 720 (RM-885). Its credits identify the Engineering SBL3 archive as an Internet Archive contribution from Fire Thing 1481. This supersedes older 2021 guides that said no Lumia 720 SBL3 existed.

Reference: https://lumiadb.com/hp.php

The known shared filename in the LumiaDB / lp-externals documentation is:

`https://api.lumiadb.com/SBL3/Engineering-SBL3-Lumia-520-620-625-720-1320.bin`

This filename alone does NOT prove the binary is valid for this particular RM-885, has the expected size, or is safe to flash. It must be parsed and checked against the device partition constraints before use.

## Remaining hard blockers

1. Exact RM-885 product code (CTR) from this phone.
2. Read-only capture from this exact phone: RRKH, SS, FCS, FVER, platform ID, eMMC/GPT and FlashApp protocol details.
3. A signed Qualcomm emergency loader package specifically accepted by this phone's Root Key Hash. The RM-885 service log proves a service tool communicated over FlashApp 1.15 and reports Secure Boot enabled; it does not provide a usable Android-compatible loader or prove an unlock path.
4. A reproducible RM-885-specific boot-chain patch manifest and a tested recovery/restore path.
5. A real Android implementation of Nokia FlashApp transport plus the emergency-download transport. The current app has neither.

## Compatibility warning

The public 2021 WP8.1 guide explicitly lists Lumia 720 as unsupported by its documented WPInternals procedure and warns it can brick. The new SBL3 index entry only resolves one missing prerequisite; it does not establish that the complete WPinternals Spec A procedure works on RM-885.

References:
- https://allaboutwindowsphone.com/features/item/24245_Aguideforunlockingthebootloade.php
- https://github.com/ReneLergner/WPinternals
- https://github.com/samcday/lp-externals/blob/main/UNLOCKING.md
- https://forum.gsmhosting.com/vbb/10990058-post1.html

## Implementation decision

Do not expose an active Unlock/Flash button and do not send guessed commands. The app must fail closed until the exact device identity, matching signed loader, firmware Root Key Hash, partition map, and RM-885-specific patch path are all verified.

The current APK remains a USB diagnostic prototype, not an unlocker. No claim of a successful RM-885 unlock is made.
