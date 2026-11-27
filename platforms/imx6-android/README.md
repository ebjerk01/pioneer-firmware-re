# Platform: Freescale/NXP i.MX6 + Android (Pioneer AVIC navigation)

A third Pioneer platform, distinct from [Gerda](../gerda/) (Panasonic/uITRON) and the
[encrypted 20MD generation](../km951/). The **AVIC** navigation units run **Android on a
Freescale/NXP i.MX6** — plaintext and openable like any Android head unit.

## Identity (from AVIC-Zx30BT, product `PJ200BOT`)
- **SoC:** Freescale/NXP **i.MX6Q/D/S** (ARM Cortex-A9), board **"Jupiter"**, reference
  `MX6Q SABER_LITE`, `imx6_volans`. `ro.board.platform=imx6`.
- **OS:** **Android 4.2.2 (SDK 17, Jelly Bean)** — frozen old Android; the Ver106 build is dated
  2024-04-26 yet still 4.2.2. Pioneer-branded (`ro.product.manufacturer/brand=Pioneer`).
- **Boot:** standard Android — kernel cmdline `console=ttymxc0,115200 init=/init
  video=mxcfb0:dev=ldb,bpp=32 … androidboot.hardware=freescale`.

## Container format "a55a5aa5" (Pioneer flash image)
```
0x000  magic A5 5A 5A A5, size/checksum fields, product code (e.g. "PJ200BOT")
0x200  Android boot image  (ANDROID! magic; kernel + gzip-cpio ramdisk)
 ...   Android sparse (0x3aff26ed) ext4 partitions (system, etc.), squashfs, recovery images
```
Plaintext throughout (entropy ~3.8 for the nav units with maps; ~0.07 for the older/sparse ones).
Images are large: AVIC-Zx ≈ 1.5 GB uncompressed. Unsparse with `simg2img`, then mount ext4.

## Security posture
- `default.prop`: `ro.secure=1`, `ro.debuggable=0`, `persist.sys.usb.config=mtp` — production,
  `release-keys`. Hardened, NOT the typical rootable Chinese unit.
- **CORRECTION (verified in Ver106, see thread B below): there is NO `su` binary** anywhere —
  not in `/system/bin`, `/system/xbin`, nor the boot/recovery/recoveryeasy ramdisks, and no
  setuid files. The earlier "su present" note was wrong (likely a stray path string, not a file).
- Old Android 4.2.2 = a large known-CVE surface, but this build ships locked down (see thread B).

## Members (in the archive)
- Rich (full Android + maps, ~1.5 GB): **AVIC-Zx10BT / Zx20BT / Zx30BT** (DAB + DAB-C, EU5).
- Older/sparse (512 MB, mostly padding): **AVIC-Fx7x / Fx8x**, **SPH-DA120** (AppRadio 4),
  **AVH-X8600BT / AVH-X8800BT**.

## Next
- ~~`simg2img` the system partition → build.prop, app list, su behaviour~~ DONE (thread B).
- ~~Parse the `a55a5aa5` partition table fully~~ DONE (thread B).
- ~~Compare to the common Chinese i.MX6 Android head units~~ DONE (thread B).
- Open: decode the Pioneer snapshot (`W5BF`), hibernate-dir (`W5HD`), userapi (`W2UA`) and the
  DTV (`0xdeadface`) / WWR sub-containers. Analyse `TestMode*`/engineering entry that could invoke
  `ADBonNet.sh` (ADB-over-Ethernet enabler). Diff the 7 per-SKU `build*.prop` region builds.

## AVIC-Zx30BT detailed intel (Ver106)
- `ro.build.id=AVIC_W8300`, `ro.build.display.id=KM696` (platform code — adjacent to Gerda's
  KM697+), `ro.product.name/device=AVIC_W8300`, `ro.product.model/board=Jupiter`.
- Android **4.2.2** `user` build, `release-keys`, built 2024-04-26, `ro.product.cpu.abi=armeabi-v7a`.
- `ro.product.version=WL_v1.060100` → **WebLink**-based smartphone link. `characteristics=tablet`.
- Apps: iGO nav (`com.navngo.igo.navistate`), MapMyIndia, ADAS, Pioneer keycode handlers,
  DIOReConnect (AppRadio/WebLink), MixTrax, JupiterHome launcher, IvonaTTS; standard AOSP set.
- **Root:** ~~su present~~ — **corrected in thread B: NO su binary exists** in Ver106 (system or
  any ramdisk). The system partition is **sparse-ext4** (`0x3aff26ed`), NOT yaffs2 — `simg2img`
  unsparses it to a 1 GB ext4 directly. Full extraction + verdict below.

---

## Thread B — full extraction & analysis of AVIC-Zx30BT Ver106 (2026-11-27)

Source: `AVIC-Zx30BT_DAB_EU5_FW_VER106.ZIP` (750 MB, see the archive manifest). Extracted, parsed and
analysed offline (isolated working directory, `python3 -I`, no binary executed).

### Package structure (NOT one monolith)
The ZIP unpacks to `AVIC20/<REGION>/<CODE>.PRG` payloads plus 188-byte `<CODE>.VER` descriptors.
Each `.PRG` is its **own** `a55a5aa5` container (not a single big one). `.VER` descriptor layout:
`a55a5aa5 | u32 size=0xBC | u32 ver | … | region-name (ASCII) | payload-filename (ASCII)`.
`a55a5aa5` payload-container header = **0x200 bytes**:
`A5 5A 5A A5 | u32 payload_size (= filesize−0x200, verified every region) | u32 checksum |
u32 version (LE `01 06 01 00`) | … | 8-char product code (e.g. `PJ200BOT`)`.

### Full a55a5aa5 region/partition table (Ver106)
| Region (VER name) | File | File size | hdr | Payload @0x200 | Notes |
|---|---|--:|--|---|---|
| BOOT | BOOT/PJ200BOT.PRG | 4,758,016 | 0x200 | `ANDROID!` boot | kernel 4,564,388 + gzip ramdisk 188,884, page 2048 |
| PLATFORM (system) | PLATFORM/PJ200PLT.PRG | 451,379,032 | 0x200 | **sparse-ext4** `0x3aff26ed` | → simg2img → 1,073,737,728 ext4 (/system) |
| RECOVERY | RECOVERY/PJ200REC.PRG | 10,924,544 | 0x200 | `ANDROID!` boot | kernel + gzip ramdisk 6,356,541 |
| RECOVERYEASY | RECOVERYEASY/PJ200ERY.PRG | 4,129,280 | 0x200 | `ANDROID!` boot | ver field `01 00 00 00`; kernel 2,850,816 |
| SNAPSHOT_0/1/4/5 | SNAPSHOT/SNAPSHOT_n.PRG | 268,304,896 ea | 0x200 | magic `W5BF` | Pioneer snapshot blob (per-region 0/1/4/5) |
| USERDATA_0/1/4/5 | USERDATA/PJ200DAT_n.PRG | ~4.7 M ea | 0x200 | sparse-ext4 | small per-region /data seeds |
| GPS | GPS/PJ200GPS.PRG | 392,344 | 0x200 | raw (ver `00 02 12 02`) | GPS chip firmware |
| HIBENDIR | HIBENDIR/HIBENDIR.PRG | 75,360 | 0x200 | magic `W5HD` | hibernate-dir table |
| USERAPI | USERAPI/PJ200UPI.PRG | 4,608 | 0x200 | magic `W2UA` | user API blob |
| DTV | DTV/PJ200DTV.PRG | 1,582,355 | — | magic `0xdeadface` | **not** a55a5aa5 — DTV module FW |
| WWR | WWR/PJ200WWR.PRG | 1,114,704 | — | zero-lead | **not** a55a5aa5 — raw region |
| BOOTLOADER | (PJ200BTL.VER only) | — | — | — | manifest entry, **no .PRG shipped** (bootloader not updated) |

### build.prop (default, /system) + per-SKU variants
`ro.build.id=AVIC_W8300`, `display.id=KM696`, `version.incremental=2887`, Android **4.2.2** (SDK 17),
`type=user`, `tags=release-keys`, built 2024-04-26 CST (`ro.build.user=jupiter`,
`host=jupiter-build-4`). `ro.product.model/board=Jupiter`, `ro.board.platform=imx6`,
`cpu.abi=armeabi-v7a`, `ro.product.version=WL_v1.060100` (Abalta **WebLink**),
`characteristics=tablet`, `fingerprint=Pioneer/AVIC_W8300/…:4.2.2/…/2887:user/release-keys`.
The image also carries **7 sibling `build*.prop` region builds**, all board=Jupiter / WL_v1.060100:
`AVH_W4500NEX` (KM777), `AVIC_W8500NEX` (NX637), `AVIC_W6500NEX` (NX639), `AVIC_Z920DAB` (NX637),
`AVIC_Z720DAB` (NX639), `AVIC_Z820DAB_C` (NX643), `AVIC_Z720DAB_C` (NX644) — one firmware serves the
whole NEX (US) + DAB (EU) "Jupiter" family.

### App / bin inventory (/system, 1525 files)
- `/system/app` (AOSP + Pioneer, odex'd): `iGO` (`com.navngo.igo` nav), `DIOReConnect` (AppRadio/
  WebLink link), `DataLinkInfoCollector`, `JupiterHome`, `Launcher`, `MixtraxProvider`, `IvonaTTS`,
  `SystemView`, `UIService`, `Mode`, `TestMode`, `TestMiracast`, `SettingsDevelopment`, plus the
  standard JB providers (Media/Telephony/Contacts/Calendar/Download/Drm).
- `/system/bin` (~210): media *Players* (DAB/DTV/DVD/HDRadio/SXI/AUX/RGBTV/SMARTPHONE/DataLink),
  `Miracast`, `MirrorLink`, `connectmanager`, `CanBusServer`, `GpsChipsService`, `SysCtrlManager`,
  `TestModeService`/`TestModeR`, Atheros wifi tools (`ath6kl-*`, `wl`, `wmiconfig`, `hostapd`,
  `wpa_supplicant`), and shell helpers **`ADBonNet.sh`, `role_to_adb.sh`, `role_to_dio.sh`**,
  `copy_norflash*.sh`. `/system/xbin`: only `dexdump procrank sqlite3`.
- Kernel modules (`/system/lib/modules`): Wi-Fi/BT **`bcmdhd.ko`** (Broadcom) + `cfg80211/compat`;
  touch `atmel_mxt_ts`, `cyttsp4`, `rohm_bu21023`; video `ml86v7674`, `mn864707/779_hdmi`,
  `it68013_hdmi`; crypto/HDCP **`caam_keyblob`, `caamctrl`, `caamhdcp2_drv`** (NXP CAAM); `texfat`
  (Tuxera exFAT); USB gadget `g_android`/`arcotg_udc`, iPod `uipodcomp`, `ti_usb_3410`.

### `su` verdict — NO su binary (not a backdoor, not a restricted su: it does not exist)
Exhaustive search of the fully-extracted system partition (`debugfs rdump`, 1525 files) and of the
unpacked **boot**, **recovery** and **recoveryeasy** gzip-cpio ramdisks found **no file or symlink
named `su`**, no SuperSU/Magisk/Superuser app, and no setuid binaries. The only `su` string hits
were substrings (`libsysutils.so`, `supplicant`, `surfaceflinger`). So the Task-4 "disassemble su"
has no target: **there is no root-granting su in Ver106.** `default.prop` is `ro.secure=1`,
`ro.debuggable=0`, `persist.sys.usb.config=mtp`; `adbd` is `disabled` (with `ro.secure=1` adb runs as
`shell`, not root); the `console` service is `/system/bin/sh user root` but also `disabled`.
Residual (factory/engineering) root surface, if any, is operational rather than a dropped binary:
`ADBonNet.sh` (`ifconfig eth0 192.168.0.100; setprop service.adb.tcp.port 5555; restart adbd` =
ADB-over-Ethernet), `role_to_adb.sh` (USB gadget → `mtp,adb`), and the `TestMode*` apps/services —
all needing an authenticated/engineering trigger to invoke, not a public setuid path.

### BSP comparison
This is the **Freescale/NXP i.MX6 Android 4.2.2 (jb4.2.2) BSP** — `fstab.freescale`,
`init.freescale.rc`, `ueventd.freescale.rc`, `androidboot.hardware=freescale`,
`video=mxcfb0:dev=ldb`, i.MX6 `SABRE`/`SABER_LITE` lineage, CAAM crypto + HDCP — with Pioneer's own
**"Jupiter"** board layer (`init.jupiter.rc`, `ro.build.user=jupiter`). WebLink `WL_v1.060100`
(Abalta) provides the smartphone link (`DIOReConnect`). Common Chinese i.MX6 head units share this
exact Freescale JB BSP family (same init/fstab names, CAAM, often ath6kl/bcmdhd Wi-Fi), but typically
ship `ro.secure=0` / `ro.debuggable=1` with a preinstalled `su`. **Pioneer shipped the opposite: a
`release-keys`, `ro.secure=1`, su-less production build** — the hardened end of the shared-BSP
spectrum, not a rebadged rootable generic unit.
