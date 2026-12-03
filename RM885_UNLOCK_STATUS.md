# RM-885 Bootloader Unlock Port — status and blockers

Target: Nokia Lumia 720, RM-885, platform ID `Nokia.MSM8227.P6012.1.2`.

## Current implementation status

The Android app in this repository is still a USB diagnostic probe. It does **not** unlock the bootloader or write flash.

A reviewed public implementation reference is WPinternals. Its unlock process is not a single FlashApp command: it depends on collecting device identity/security facts, validating a matching stock FFU and Root Key Hash, locating a device-matching signed Qualcomm emergency loader, and then applying a model-specific boot-chain procedure.

The newer `lp-externals` research implementation explicitly targets Lumia 520 RM-914 / platform `Nokia.MSM8227.P6036.1.2`. Its own unlocking notes say it fails closed for other device classes. Those artifacts and offsets must not be reused on RM-885.

## RM-885 prerequisites (must be verified before any write)

- Exact product identity: RM-885 and product code (CTR).
- FlashApp protocol/app version and transfer limits.
- Platform ID and Root Key Hash (RRKH).
- Flash security status (SS), security flags (FCS), and firmware version (FVER).
- GPT layout and partition boundaries.
- A signed emergency loader whose certificate chain Root Key Hash matches this exact phone.
- Stock RM-885 FFU whose platform and SBL1 Root Key Hash match the phone.
- Verified RM-885-specific boot-chain patch support, including engineering SBL3 compatibility.

## Why no unlock button is enabled yet

The RM-914 research project is not a safe substitute for RM-885. A wrong emergency loader, FFU, partition map, or boot-chain patch can leave the phone unable to boot. This repository will not transmit guessed commands or write any partition until the RM-885 prerequisites above are implemented and validated.

## Next engineering milestone

Implement Android USB transport discovery and read-only device identification first. Then port the relevant WPinternals protocol/parser pieces and add an explicit RM-885 compatibility gate. Only after a complete, reproducible RM-885 manifest is available should a destructive unlock stage be considered.

## Reference projects

- WPinternals: https://github.com/ReneLergner/WPinternals
- lp-externals research notes: https://github.com/samcday/lp-externals/blob/main/UNLOCKING.md
