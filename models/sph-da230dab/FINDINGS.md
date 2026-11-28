# Pioneer SPH-DA230DAB — findings

2-DIN 6.8" WVGA AV receiver (DAB+, Bluetooth, Apple CarPlay, Android Auto, AppRadio).
Built on the Panasonic **Gerda** platform — see [`platforms/gerda`](../../platforms/gerda/)
for the shared SoC / OS / `.avh`-format detail. This file covers what is specific to this
model and the shared `CVJ2392`/`CVJ4842` image family.

## Summary

- Runs a dual-OS AMP design on one Gerda SoC: a **uITRON** core draws the native HMI and
  handles audio/BT/radio, and a **Linux** core handles the smartphone link (CarPlay/Android
  Auto/AppRadio). They talk over an on-chip FIFO (ISC).
- Update images are a single raw `.avh` flash image (56,409,088 bytes) with **no encryption
  and no signature** — see [`firmware-sources.md`](firmware-sources.md) for files + hashes.
- **The native menu UI is the uITRON core, not Linux** — relevant to anyone chasing the
  sluggish UI (see "Performance" below).

## Firmware family & variant diff

- Latest firmware **8.24 / 18.24 / 28.01** (Feb 2020); no newer exists; downgrade blocked.
- 8.24 = `CVJ2392-K.avh`, 18.24 = `CVJ4842-B.avh`.
- A 64 KB block-diff of 8.24 vs 18.24: **only the first ~13 MB differs** (the uITRON
  main-app partition). Kernel + device tree + SquashFS rootfs are **byte-identical**.
  So "8.xx" vs "18.xx" is a main-app (market/trim) variant over one shared Linux image.
- The same images are shared across the 2017 Pioneer AV line (the AU **MVH-Z5050BT** ships
  the identical `CVJ2392-*` + `CVJ4842-B`).

## Image layout (CVJ2392-K, 8.24)

```
0x00000000  uITRON "BS_ARM" main app   (HMI/menus, LCD + display layers, audio, BT, iAP, radio)
0x01F02C00  Linux kernel  (ARM zImage, LZO piggy)
0x0225EA00  flattened device tree (gerda, 2520 bytes)
0x0225F400  SquashFS 4.0 rootfs (gzip, 128 KB blocks, ~19 MB, 1072 inodes) — the Linux core
0x0354B07F  trailer (~500 KB)
0x035CBC00  EOF
```
Reproduce with `python3 tools/unpack_avh.py CVJ2392-K.avh -o out`.

## Linux rootfs highlights

- Buildroot 2014.11 / BusyBox / glibc 2.19, kernel 3.14.19, built 2019-11-10.
- Connectivity middleware: `libaapsink.so` (Android Auto), Apple iAP (`libiap_middleware`,
  `libiPodiAP1`), Bluetooth stack (`libbt_stack`/`libbt_util`), GStreamer 0.10, ALSA,
  SQLite, OpenSSL 1.0.0; Broadcom BCM4339 Wi-Fi firmware + wpa_supplicant.
- `/opt/revision/revision.txt`: Spotify apl r87, iAP apl r522, Pandora apl r207.

## Security posture (Linux core)

- `/etc/shadow`: **`root::...`** → empty root password.
- `/etc/inittab`: getty on `ttyS0`; `/etc/securetty` includes `ttyS0`; kernel `debug
  user_debug=31 rw`.
- → the Linux core's **UART is an unauthenticated root shell** (115200 8N1). This is the
  *connectivity* core; it does not render or control the native menus.

## Performance (the slow native UI)

The laggy menus are rendered by the **uITRON core** (closed ARM binary, the first ~31 MB of
the image) on a ~2015 Cortex-A9, drawing a bitmap/HW-layer UI from NOR flash. So:

- The image is unsigned and therefore modifiable in principle, **but** speeding up the native
  menus means patching that closed uITRON binary — very high effort, high brick risk, and the
  bottleneck is largely hardware/asset-bound, so expected gain is low. Poor ROI.
- The Linux side (which we can read freely) renders none of the native UI — it only affects
  phone-projection smoothness (CarPlay/Android Auto/AppRadio), not the Pioneer menus.

## Update mechanism, signing & versioning

- **Updates are unsigned.** The `.avh` has no appended signature (tail is zero-padded, no
  PKCS#7/ASN.1/RSA), and the image stores **no checksum of itself** that the device could
  verify against. The only hash Pioneer ships is an MD5 inside the zip, checked by a Windows
  `.bat` on the PC before copying to USB — it never reaches the unit. (The `RSA`/`PKCS`/
  `verify` strings in the image are in the CarPlay/iAP auth libraries, not the updater.)
- **What the unit checks is model + version**, stored as plain ASCII in a 44-byte metadata
  header between the app and the kernel:
  ```
  0x01F01910  "CVJ2392-K"       file/model code (null-padded 16 bytes)
  0x01F01920  "GERDAVER:08.24"  version tag (then 0xFF flash-erase padding — no CRC field)
  ```
  A second ASCII copy of the version sits in the app's build-info table right after the
  string `0123456789ABCDEF` (at 0x0059B1B0 in this image). Confirmed across versions:
  `CVJ2392-J`/`08.23`, `CVJ4842-B`/`18.24`, `CVJ2392-H`/`08.21`.
- **Signing trajectory (context):** the DA230/Gerda generation predates Pioneer adding update
  authentication. Pioneer's own change history for the newer **SPH-EVO93DAB** records that
  **Ver 3.07 (2025) "adds an authentication function for current and future software updates"** —
  i.e. signing was introduced on a later platform. The Gerda `.avh` here has none of that, and
  its last firmware (8.24, Feb 2020) was never retrofitted.
- Internally the platform is **KM769**; the model table lists sibling identities
  SPH-DA230DAB / MVH-2300NEX / MVH-Z5050BT (KM769) and SPH-DA130DAB / MVH-1400NEX /
  SPH-DA138TV (KM770), AVH-ZL5150BT (KM775).
- **Downgrade / relabel feasibility:** because there is no signature and no stored checksum,
  the reported version is just two editable ASCII fields. `tools/set_version.py` rewrites both
  (equal-length, so nothing shifts). A test bump of the 8.21 image to `08.25` changed exactly
  **2 bytes** and the image stayed valid — i.e. nothing in the image integrity-checks those
  bytes. In principle this lets an older build pass the unit's downgrade block.
  **Caveat:** this is confirmed only at the image-structure level; the on-device updater's
  exact flash-time behaviour has not yet been disassembled, and flashing a mislabelled image
  to a single unit with no recovery path risks a brick. Do not flash blind — get a UART root
  shell + full flash dump first.

## uITRON app load address (recovered)

The main-app ARM reset vector table is at image offset **0x1A00**, and the app loads such
that **vaddr = file_offset + 0x200FE600** (so the vector table sits at a clean
**0x20100000**). Verified: pointers resolve to real string starts (e.g. the pointer at
0x5A9B60 → `SPH-DA130DAB`, 0x5A9BA4 → `Pioneer / AV Receiver`). Use this base to load the
main-app region (file 0x1A00 onward) into a disassembler.

## Updater internals (A1 — RESOLVED 2026-11-27, from decompiled `funcmng` + `rom_update`)

Both Linux-side updater binaries disassembled (REA/Ghidra, ARM32; `usr/bin/funcmng`
sha256 `7e98cd6b…`, `usr/bin/rom_update` sha256 `45dce6b9…`; J and K copies identical in
size/behaviour). Verdicts:

### (a) Version compare — NOT done on the Linux side

- The token **`GERDAVER` is absent from the entire Linux rootfs** (grep of the J rootfs,
  all binaries). Neither `funcmng` nor `rom_update` reads, parses or compares the ASCII
  `GERDAVER:NN.NN` version. **The Linux flash path is version-agnostic** — it flashes
  whatever image/offset uITRON hands it.
- Therefore the **upgrade/downgrade decision is enforced entirely by the uITRON main app**
  *before* it arms VUP mode (it decides, then has `rom_update` flip the VUP flag and reboots;
  `funcmng` is only the post-reboot flash executor). This matches the image layout: the
  version lives in the uITRON region, as `GERDAVER:08.23` @`0x1F01910` and a build-info copy
  `…ABCDEF08.23` @`0x59AC80`.
- **`NN.NN` semantics** (read from each `.avh`): the **major** is the model/region family and
  must match (`08`=CVJ2392, `18`=CVJ4842); the **minor** is the sequential release
  (F `08.19` → H `08.21` → J `08.23` → K `08.24`). A lower minor is the "downgrade" the unit
  blocks. (CVJ4842-B = `18.24`.)
- **Exact uITRON branch still not pinned** and is a separate heavy-compute task: the version
  bytes are mapped (base `0x200FE600`, so `GERDAVER` → vaddr `0x21FFFF20`) but are reached via
  computed addresses — there is **no literal-pool pointer** to either version copy anywhere in
  the 56 MB image (verified by an aligned 32-bit pointer scan), so locating the comparator
  needs a full disassembly of the ~31 MB stripped uITRON blob, not pointer-chasing.

### (b) Flash-time validation — CONFIRMED: NO hash / CRC / signature, and no readback verify

- **`funcmng` image writer `FUN_00030680`** (the `system_flash_msg` worker thread, entry
  `0x30681`): `open("/dev/mtd6")` → `ioctl MEMGETINFO` → per-erase-block loop
  `{ ioctl MEMERASE → read(usb_file) → lseek → write(mtd) }`. The **only** pre-write checks
  are: `S_ISREG` on the source file, `offset+size ≤ mtd_size` ("flash address over err"),
  erase-block **alignment** of the offset, and `read()==write()` byte counts. **No digest of
  the image is ever computed, and there is no post-write readback/compare** in this function.
- **Dispatcher `FUN_00030bd4`** (handles `system_flash_msg`): just ACKs uITRON and
  `pthread_create`s the writer thread with a 0x6C-byte request struct (filename +
  flash offset at `+0x68`). No validation; a busy-flag (`sem_trywait`) is the only gate.
- **No crc/sha/md5/hash/signature flash strings exist.** The only `verify` strings
  ("Test failed on verify check", "Data verify failed") belong to the **iAP/CarPlay accessory
  authentication** code (adjacent to the Device/Firmware/Authentication-Protocol version
  strings), not the updater. So the "post-write read-back" assumed earlier is **refuted for the
  mtd6 writer — there is no readback at all**; the only readback code, `FUN_00011fa8`, merely
  reads the mtdblock0 **header** 512-byte block and checks magic `0x01234567` for *mode
  detection*, not to verify a flashed image.
- **`rom_update` does not write any firmware image.** `FUN_000085a0`: `open("/dev/mtdblock0")`
  → `lseek(0x700200)` → `read(512)` EMMC info block → set `infoblock[0x40] |= 6` (arm VUP mode)
  → `lseek(0x700200)` → `write(512)` → "System will enter VUP Mode when rebooted." Its
  corruption guard `FUN_00008588` is a **stub that always `return 1`**, so even the info-block
  sanity check is dead code — it arms VUP **unconditionally**, zero validation.

### Brick-relevant caveats

- No pre-write integrity check + no readback means a **corrupt/truncated USB image is written
  to `/dev/mtd6` verbatim**; the only abort path is a short `read()` mid-loop, which leaves the
  partition **partially erased/written** (brick risk). Size/alignment are the sole guards.
- `rom_update` arms VUP mode regardless of info-block state (stubbed validator).
- **Scope boundary:** this proves no integrity check for the `funcmng` staging write to `mtd6`
  (4 MB "image" partition) and the `rom_update` flag path. The actual main-app/kernel reflash
  to `mtdblock0/1` happens in the separate **VUP-mode updater** that runs from the bootloader
  context after reboot (not either of these two Linux binaries) — its behaviour is not covered
  here. Within the analyzable Linux VUP manager, there is categorically no image hashing,
  CRC or signature check.

### (c) EXACT uITRON version-compare branch (A1 follow-up — RESOLVED 2026-11-28)

Found by disassembling the uITRON BS ARM app (`uitron_K_code13.bin`, 13.6 MB code slice of
`bs_arm_app.bin`, loaded in Ghidra at base `0x200FE600`; Ghidra headless). The
version data copies have **no literal-pool pointer** (as A1 noted) because the comparator
uses **fixed absolute VAs** for the *current* firmware and a **shared-RAM staging buffer**
(`0xad60_0000`) for the *incoming* image — neither is a pointer-to-string in a literal pool.

**The comparator is `FUN_202e93bc` (vaddr `0x202e93bc`), its `param_1 == 2` branch.** It is
driven by the VUP state machine `FUN_202e98a4` (state `DAT_a01b886b == 3`): sub-phase
`DAT_a01b77ee == 1` calls `FUN_202e93bc(1)` (header-struct sanity: magics `0x800`/`0x1f01200`,
uITRON load VA `0x20100000`, etc.), **`== 2` calls `FUN_202e93bc(2)` — the model+version
gate**, `== 3` calls `FUN_202e93bc(3)` (per-block CRC-16 via `FUN_20238bf8`).

Inside `FUN_202e93bc(2)`, guarded by `FUN_202e93a4()` (= `FUN_202e2cc8() < 3`, a
destination/service-mode byte `DAT_a0191305`; when the mode is `>= 3` the whole gate is
**skipped** and the flash proceeds — the downgrade/model bypass):

1. **Model family must match** — `FUN_20299fd0(0x21ffff10, 0xad600010, 7)` compares 7 bytes
   `"CVJ2392"`: current running header `@0x21ffff10` (= base + file `0x1F01910`) vs incoming
   image header `@0xad600010`. Non-zero (mismatch) ⇒ **`return false` (reject)**. This is what
   blocks cross-model/major flashes (CVJ2392=`08` vs CVJ4842=`18`); the `-K/-J/-B` suffix byte
   is *not* in the 7-byte compare.
2. **Incoming version string must be ASCII digits** `NN.NN` (loop over `0xad600029`, indices
   0,1,3,4, skipping the `.` at index 2); any non-digit ⇒ **`return false`**.
3. **THE VERSION COMPARE.** Two sign values, both oriented as `sign(incoming − current)`:
   - `cVar5 = FUN_20299fd0(0xad600029, 0x21ffff29, 5)` — incoming version string `@0xad600029`
     vs **current** version string `@0x21ffff29` (= base + file `0x1F01929`, i.e. the `"08.24"`
     digits right after the `"GERDAVER:"` tag). `FUN_20299fd0(a,b,n)` returns `+1` if `a>b`,
     `-1` if `a<b`, `0` if equal → `+1` means incoming newer.
   - `cVar7 = sign(_DAT_a01b7818 − _DAT_a01b89fc)` — the same two versions as **integers**
     `major*100+minor` (e.g. `823`=`08.23`, `824`=`08.24`, `1824`=`18.24`). `_DAT_a01b7818` =
     incoming version int (parsed from the staged image in `FUN_202e93bc(1)`); `_DAT_a01b89fc`
     = current version int (reported over ISC and stored by `FUN_202ea4a8`, which also formats
     it to the `VersionUp(ITRON/LINUX)` service-menu strings).
   - **Decision gate (verified in ARM asm at `0x202e96dc`):**
     `if ((uint8)(cVar7 + cVar5 - 1) > 1) return false;`
     i.e. **proceed only when `cVar7 + cVar5 ∈ {1,2}` ⇒ incoming must be STRICTLY NEWER.**
     `newer+newer = 2` → proceed; `same+same = 0 → 0xFF` → reject; `older+older = -2 → 0xFD`
     → reject. So **same-version re-flash and any downgrade are both rejected**; only a
     strictly higher version is accepted.

**Outcomes** (in caller `FUN_202e98a4`): `FUN_202e93bc(2) == 1` (pass) ⇒ advance to the flash
phase (`DAT_a01b77ee = 3`, write `0x1f00000` bytes), then CRC-verify via `FUN_202e93bc(3)`;
`FUN_202e93bc(2) == 0` (model/version reject) ⇒ `local_11 = 1` ⇒ **update aborted**, an error
message (type `5`, code `1`) is sent and the state machine returns to idle (state 4). The
header-sanity and CRC phases likewise abort with `local_11 = 2` on failure.

**Correction to A1 (b):** the Linux `funcmng`/`rom_update` path does no integrity check, but
the **uITRON BS app DOES** — model-code match, version monotonicity, header-field sanity, and
a per-block **CRC-16** (`FUN_20238bf8`, poly table `@0x200976d8`-ish) over the incoming image
in `FUN_202e93bc(3)`, all *before* it commits the flash. There is still no cryptographic
signature; the check is CRC + version/model policy only, and it is bypassed in mode `>= 3`.

Evidence: Ghidra decompile + ARM disassembly of `FUN_202e93bc`, `FUN_202e98a4`, `FUN_202ea4a8`,
`FUN_202ead58` (ISC update task), `FUN_20299fd0` (signed byte-compare), `FUN_202e93a4`/
`FUN_202e2cc8` (mode gate); `.avh` header layout cross-checked (`CVJ2392-K`@`0x1F01910`,
`GERDAVER:08.24`@`0x1F01920`, digits `@0x1F01929`) against the running-image VAs the code uses.

## Open threads

1. Disassemble the on-device updater (now possible with base 0x200FE600) to confirm exactly
   how it compares versions and that it does no extra flash-time validation.
   **— Linux side RESOLVED, see "Updater internals (A1)" above (version compare is NOT Linux;
   flash path does no validation). uITRON version-comparator branch now RESOLVED too — see
   "(c) EXACT uITRON version-compare branch" (`FUN_202e93bc(2)` @ `0x202e93bc`, strict
   upgrade-only + model match + CRC). Remaining: the bootloader-stage VUP flasher.**
2. Map the uITRON HMI: display-layer compositor (`GD_LYR`, `dsp_layer_*`), the menu asset
   format, and the task structure. **— RESOLVED, see "uITRON HMI map (A2)" below.**
3. Map the ISC inter-core protocol (`isc_send`/`isc_receive` message formats).
   **— RESOLVED, see "ISC inter-core protocol (A3)" below.**
4. Map the full NOR/eMMC partition table (`mtdblock0..2`, `mtd6`, `mmcblk0p4`). **— RESOLVED, see below.**

## NOR / eMMC partition table (open thread #4 — RESOLVED 2026-11-27)

**NOR flash** = `mn_nor@1` (device tree), Macronix **MX66L51235F** (512 Mbit / **64 MB** SPI NOR),
mapped at CPU `0x40000000`, span `0x4000000`. Seven fixed partitions (exact offsets/sizes from the
DTB carved from the J image):

| mtd | /dev/mtdblock | label  | offset     | size                 | use |
|-----|---------------|--------|------------|----------------------|-----|
| mtd0 | mtdblock0 | kernel | 0x00000000 | 0x00B90000 (11.56 MB)| LZO `zImage` + gerda DTB. `rom_update` write target (`/dev/mtdblock0`); funcmng VUP also opens mtdblock0. |
| mtd1 | mtdblock1 | rootfs | 0x00B90000 | 0x01400000 (20 MB)   | SquashFS root (ro) — `root=/dev/mtdblock1 rootfstype=squashfs`. |
| mtd2 | mtdblock2 | data   | 0x02010000 | 0x01AE0000 (26.875 MB)| ext4 `/data` (`data_mounter.sh`: e2fsck/mkfs.ext4 -b 4096). |
| mtd3 | mtdblock3 | log    | 0x03AF0000 | 0x00100000 (1 MB)    | |
| mtd4 | mtdblock4 | RWtest | 0x03BF0000 | 0x00008000 (32 KB)   | |
| mtd5 | mtdblock5 | header | 0x03BF8000 | 0x00008000 (32 KB)   | **BT paired-device DB** (`bt_paired_db`, `bluetooth` -> `/dev/mtd5`: flash_erase + sqlite `paired_devices_table`). |
| mtd6 | mtdblock6 | image  | 0x03C00000 | 0x00400000 (4 MB)    | funcmng updater staging / `system_flash_msg` (`/dev/mtd6`, MEMERASE + write). |

Partitions tile the full 64 MB (`0x3C00000 + 0x400000 = 0x4000000`). Kernel cmdline (chosen/bootargs):
`console=ttyS0,115200n8 rw init=init root=/dev/mtdblock1 rootfstype=squashfs noinitrd debug user_debug=31 rootwait`.
Note mtd5 "header" is NOT the GERDAVER app-version header (that lives inside the `.avh` main-app region
@0x1F01910) — on-device mtd5 is repurposed as the Bluetooth paired-device store.

**eMMC** = `mmcblk0` (NOT in the device tree — partitioned on the eMMC itself). Firmware references:
- `mmcblk0p4` = error/system **log** store (funcmng `error_log_*`; string "log /dev/mmcblk0p4") AND the
  backing store for the **CarPlay/iAP USB mass-storage gadget** (`g_carplay.ko` / `g_zero.ko` bind
  `/dev/mmcblk0p4`). So p4 doubles as the log volume and the exposed projection volume.
- `mmcblk0p1..p3` and total eMMC size are NOT statically determinable (the eMMC MBR/partition map is
  on the device, not in the firmware image) — needs a live/flash dump to confirm.

Tooling present on-device for a dump/flash: `mtd_debug`, `flashcp`, `flash_erase`, `/proc/mtd`.

## ISC inter-core protocol (A3)

Dual-core AMP on one Gerda SoC: a **uITRON** core (the "BS" main app — HMI/audio/BT/radio)
and a **Linux** core (smartphone link). They talk over the on-chip **ISC** channel.
Evidence: Linux driver/lib + decompiled `funcmng`/`bluetooth` (REA/Ghidra 12.1.4).

### Transport / mechanism
- Kernel driver **`iscdrv.ko`** (`/lib/modules/3.14.19/extra/iscdrv.ko`) registers char device
  **`/dev/isc`** and **exports kernel symbols `isc_send` / `isc_receive`** (`__ksymtab_isc_send/receive`).
- Control path = on-chip **hardware FIFO (mailbox) + notify IRQ** between the two A9 cores.
  Driver internals: `isc_fifo_write`, `isc_fifo_read`, `isc_get_one_fifo_message`, `isc_memcpy`,
  `isc_spin_lock_raw`/`trylock`/`unlock`; `request_irq`, `isc-notify`, `isc_notify_handler`,
  `isc_notify_wait`, `isc_notify_wq`, `isc_notify_flag` (receiver woken by the cross-core IRQ).
- Bulk-data path = a **shared SRAM window mmap'd into userspace** (`iscdrv_mmap`, `iscdrv_ioctl`,
  `isc_alloc_mem`/`attach_mem`/`detach_mem`/`free_mem`). Userspace lib **`libisc.so`** exports
  `ISC_read`, `ISC_write`, `ISC_alloc_mem`, `ISC_attach_mem`, `ISC_detach_mem`, `ISC_free_mem`.
  The shared region is capped: bluetooth logs *"The total share mem is up to 44k"*
  (`bluetooth_get_recv/snd_data_shared_mem_addr`, `bluetooth_alloc_shared_mem`, `ISC_detach_mem`).
  The VUP path mmaps `/dev/mem` for its window.
- So: the 8-byte header + small inline data travel over the FIFO (`ISC_write`/`ISC_read`); large
  blobs (file contents, VUP image, phonebook) sit in the 44 KB shared SRAM and are referenced
  from the message.

### Message header — 8 bytes, little-endian (verified by decompile)
Confirmed from `funcmng` dumper `FUN_00011edc`@0x11edc and the start-msg builder
`FUN_0000d77c`@0xd77c:

| off  | size | field          | notes |
|------|------|----------------|-------|
| 0x00 | u16  | **sync_code**  | magic **`0xA55A`** (bytes `5A A5`) |
| 0x02 | u8   | group_id       | destination service/group |
| 0x03 | u8   | command_kind   | |
| 0x04 | u8   | command_id     | BT service reads this as `cmd` |
| 0x05 | u8   | reserved       | BT service reads this as `sub_cmd` |
| 0x06 | u16  | length         | payload byte count |
| 0x08 | …    | payload[length]| |

Linux dump labels (funcmng `FUN_00011edc`): *Sync code / Group id / command kind / command id /
reserved / length / data[]*. Short dumper (`dump_msg`): *Sync(16)/GrpID(8)/CmdKind(8)/CmdID(16)/Len*
with direction tags `U->L` (uITRON→Linux), `L->U` (Linux→uITRON), `EMsg` (error).
Bluetooth dispatch logs `[iTron->Linux]cmd: 0x%x, sub_cmd: 0x%x` with args = byte@4 and byte@5 —
i.e. for the BT group `cmd` = byte@4, `sub_cmd` = byte@5.

**Handshake:** at startup funcmng sends sync=`0xA55A`, group_id=0, command_kind=0,
**command_id=`0x80`** ("Linux ready / connect"), length = payload+9, payload = two u32
version/handshake fields (`linux_info_block[0x3c]`, `linux_vup_info_block[0x3c]`).

### Command / group table
Each Linux daemon owns a service group and dispatches on byte@4 (`cmd`) / byte@5 (`sub_cmd`).

**funcmng** — media / USB host / filesystem proxy / VUP / time:
- `0x80` connection/start.
- USB/media host-info struct payload: `ucMediaType, ucChannel, usStatus, ucMode, usVendorID,
  usProductID, ucMountPoint, ucUsbIF, MediaID, ucAccessoryName, ucSerialNumber`; host kinds
  `HOST_MTP_CONNECTED, HOST_AAP(AndroidAuto)_CONNECTED/REMOVED, HOST_AOA1/AOA2_*, HOST_IAP_READY,
  HOST_CFTEST, HOST_DEFAULT`.
- Setup responses to uITRON: `SetupPriorityUsb, SetupInfoAoa, SetupInfoUsb2, SetCarPlayConfig`.
- **Remote filesystem proxy** (uITRON asks Linux to do USB-media I/O): `OPEN_FILE, CLOSE_FILE,
  READ_FILE, WRITE_FILE, SEEK_FILE, DELETE_FILE, RENAME_FILE, MAKE_FILE, OPEN_DIR, READ_DIR,
  CLOSE_DIR, MAKE_DIR, DELETE_DIR, RENAME_DIR, GET_FILEINFO, SYNC, SET_FILE_ATTR, GET_POS,
  GET_SYSINFO, GET_DEVINFO, GET/SET_PIO_EXT` — each with a `_RESPONSE` and a `_COMPLETE` reply.
- **VUP** (firmware update): progress info, data info, data response, read-complete, Linux VUP
  response; writes `/dev/mtdblock0`.
- Date/time set (settimeofday), ACC-off (`CMD_SYS_ACC_OFF`). Also `ea_dispatcher_proc` = Apple
  iAP2 External-Accessory dispatch.

**bluetooth** (`bluetecDispatchMessage`@0xcfa0) — byte@4 selects the BT subsystem:

| cmd (byte@4) | subsystem        | handler                  | notable sub_cmds (byte@5) |
|--------------|------------------|--------------------------|---------------------------|
| 1 | SHUTDOWN REQ        | —                        | power off BT module |
| 2 | GEN (adapter)       | bluetecParseGenMessage   | 0 PowerOn, 1 PowerOff, 8 set name, 9 set addr, 0xA connectable, 0xB discoverable, 0xC/0xD inquiry, 0x10 cancel search, 0x12 connect/pair, 0x17 SSP passkey res, 0x18/0x19 disconnect/unpair |
| 3 | HFP (hands-free)    | bluetecParseHfpMessage   | 0–0xC: dial / answer / reject / transfer / switch |
| 4 | AV (A2DP/AVRCP)     | FUN_00014718             | play / stop / passthrough / browse |
| 5 | PBAP (phonebook)    | bluetecParsePbapMessage  | 0,3,4,7,0xA,0xB,0xC: sync / list contacts & calls |
| 6 | SPP (serial)        | bluetecParseSppMessage   | 0 data-in, 1 connect, 2 disconnect |
| 7 | TESTMODE            | —                        | chip test, packet TX/RX, continuous TX/RX, SCO loopback, SSP debug |

uITRON→Linux request names in the bluetooth binary follow `Bt<Subsystem><Action>Req` (+`Cfm`/`Ind`):
e.g. `BtGenPowerOnReq, BtCmPairRemoteDevReq, BtHfpDialOutReq, BtAvMediaStartReq, BtVcardSyncPbReq`.

### uITRON side
The uITRON app bridges its internal ITRON mailboxes to ISC. Anchors in the BS app:
`[BS_CarPlay_Snd_Mbx]ID:%d, param1:%d`, `SoC(Linux) number` / `SoC(uITRON) number`,
`SOC(iTRON): / SOC(LINUX):`. HMI/control tasks post to a send mailbox that the ISC bridge drains
into `ISC_write`; inbound FIFO messages are routed to the matching group handler.

Files: Linux `usr/lib/libisc.so`, `lib/modules/3.14.19/extra/iscdrv.ko`, `usr/bin/funcmng`,
`usr/bin/bluetooth` (in the J image's SquashFS rootfs).

## uITRON HMI map (A2)

Recovered from strings/xrefs/decompile of the carved BS main-app region (file 0x1A00 onward;
vaddr = file_offset + 0x200FE600, i.e. carve_offset + 0x20100000).

### 1. Display-layer compositor (GD_LYR / dsp_layer)
- "GD" = Gerda Display. A **hardware multi-layer overlay**: OSD/graphics layers blended with a
  video-input layer, flipped by the display controller.
- Functions/anchors: `dsp_layer_win` (~0x206AC154), `dsp_layer_scaling` (~0x206AC1AC), `layer_init`,
  `video_in_layer_init` (~0x206B2F20, backup-camera/AV video layer); `Blending` present.
- Layer power signals `GD_LYR_DISP_ON_signal` / `GD_LYR_DISP_OFF_signal` (numbered 80/143/174/185)
  toggle each HW layer on/off (e.g. `ui_ws_dispoff.c` blanks the panel).
- Layer op/state tokens: `LAYER_SOURCE, LAYER_CONNECT, LAYER_UPDATE, LAYER_STATUS, LAYER_PLAY,
  LAYER_ACTION` (surfaces are drawn, then the layer is told to update/flip; e.g.
  `MENU_SXI_LIST:OnUser(LIST_LAYER_UPDATE_NOTIFY)`).
- Animation: **`NS_EasingAnimation.c`** easing engine. Transition stepping at **200ms**
  ("source kind changed.200ms next step", "widemode changed.200ms next step",
  "VM msg process.200ms next step") plus a finer "20ms next step" — these are the UI transition
  timers (the 3×200ms step timers already located/patched in a prior session; see "Performance").

### 2. Menu / screen model
- **Screens = `ui_ws_*.c`** ("window/screen" controllers, **72** files): e.g. `ui_ws_homemenu`,
  `ui_ws_menu`, `ui_ws_bt_menu`, `ui_ws_dispoff`, `ui_ws_disc_*` (dvd/music/video),
  `ui_ws_menu_firmwareup`, `ui_ws_menu_autoeq`, `ui_ws_menu_parental`, `ui_ws_menu_spklevel_timealig`.
  Screens are created/destroyed by **window ID** (`ID_WS_DISC_VIDEO`, `ID_WS_DISC_DVD_DIRECT`, …).
- **Controls/widgets = `ui_ctrl_*.c`** (**85** files): `ui_ctrl_menu_list, _tab, _title, _scrollbar`
  (bt/firmware/sxi variants), `_popup_normal/_popup_scroll, _dimmer, _fadbal, _parental, _swc,
  _mixtrax_set, _otherlang, _calib(_confirm), _cutoff_setting, _quality_adjust, _sla, _station_pop`,
  `ui_ctrl_animbgv*` (animated background video).
- **Common draw = `ui_com_*.c`** (**9** files): `ui_com_draw`, `ui_com_menubar`. Model feed =
  `stsmng_*` (`stsmng_mng_disp_data`, `stsmng_com_evt_dispdata_sxi`) pushes status data to views.
- **Event-driven widget tree:** controllers receive `OnUser(<…_NOTIFY>)` messages
  (`LIST_LAYER_UPDATE_NOTIFY`, `LIST_LAYER_ACTION_FAILED_NOTIFY`, …) — message/notify-driven, not
  immediate-mode.
- **Asset format:** menu bitmaps are **Photoshop-authored raster images embedded in the uITRON
  image** — PNG + JPEG carrying Adobe XMP/Exif (`CreatorTool "Adobe Photoshop CS5/CS6/CC"`); dozens
  present (50+ Exif blocks, PNG `IHDR` chunks, JFIF). Screens/controllers reference these bitmaps
  plus localized UI/legal text (the image carries full multilingual strings, e.g. FR/ID); images
  are blitted onto layer surfaces by `ui_com_draw`.

### 3. Task structure (ITRON via the "VM" layer)
- The app runs on a thin VM / system-call manager over the ITRON kernel (`k_task.c`), prefix
  **`vmScm*`** ("VM system-call manager"):
  - Tasks: `vmScmTaskStart/Wait/End/ChgPri/DisDsp/EnaDsp/IdGet/RefTst`
    (ITRON sta_tsk/slp_tsk/ext_tsk/chg_pri/dis_dsp/ena_dsp/get_tid/ref_tsk).
  - Mailboxes (primary IPC): `vmScmMailSend/MailRcv/MailPrcv/MailRef`.
  - Event flags: `vmScmFlagSet/FlagClr/FlagTwai/FlagRef`. Semaphores: `vmScmSemWai/SemSig/SemRef`.
    Memory pools: `vmScmMemblkGet/MemblkRel/MemblkEmptyCheck`.
  - NVRAM/backup manager: `vmScmBackupInit/BackupWrite/BackupWriteTrigger/
    BackupVariableRestoreCheck/BackupSectionRestoreCheck` (persists settings).
- Identified main tasks:
  - **`BS_TSK_ARM_Command`** — central command/control task (routes `BS_ARM_IAP_*` etc.).
  - **`MC_AUDIO_MainTask`** — media/audio controller state machine (most prominent; BT HF/SCO path,
    source/path changes).
  - HMI task(s) drive the `ui_ws_`/`ui_ctrl_` screen tree via mailbox messages (the `OnUser` notifies).
  - **`BSPandoralinkTask`** — Pandora app-link sequence.
  - CarPlay bridge posts to mailbox **`BS_CarPlay_Snd_Mbx`** → ISC → Linux.
- "BS" = the main-app identity (BS_ARM in the image header): the whole HMI + audio/BT/radio control
  stack is this single uITRON app; the Linux core is reached only via ISC.
