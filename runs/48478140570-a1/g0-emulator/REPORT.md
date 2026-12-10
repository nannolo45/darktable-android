# G0 emulator test, run 48478140570

test exit: 0, export comparison ok: 1

## device
```
sdk: 33
release: 13
abi: x86_64
page_size: 4096
cores: 4
MemTotal:        6066152 kB
MemFree:          975708 kB
MemAvailable:    4361484 kB
```

## start
```
engine dir: /data/user/0/app.dtandroid.g0/files/engine
unpack: fresh, 6266 ms, 1061 files, 98.348263 MB
libraries loaded from app storage: 42 of 42
plugin files that dlopen() accepts: 154 of 154
dtb_init: ok (3485 ms)
engine: darktable 04477d3-dirty, 4 threads
darktable loaded: 97 of 97 processing modules, 8 of 8 formats, 6 of 6 storages
```

## results
```
unpack_fresh	true
unpack_ms	6266
unpacked_files	1061
unpacked_bytes	98348263
libs_loaded	42/42
plugin_files_dlopen_ok	154/154
init_ms	3485
engine_version	04477d3-dirty
threads	4
darktable_plugins_loaded	111/111
iop_loaded	97/97
format_loaded	8/8
storage_loaded	6/6
open_ms	182.298027
full_size	3908x2602
preview_first_ms	396.863783
preview_size	1024x681
export_ms	1416.190073
exposure_before	1.0
preview_after_change_ms	26.638301
region_first_ms	150.15965
region	1080x2400+1414+101
region_after_change_ms	119.413782
cancel_result	DTB_E_CANCELLED
cancel_return_ms_after_start	233.829758
history_modules	rawprepare.0=on temperature.0=on highlights.0=on demosaic.0=on colorin.0=on colorout.0=on gamma.0=on flip.0=on exposure.0=on
saved_xmp_guard_ok	true
raw_unchanged	true
```

## export vs darktable-cli (Linux)
```
size 3908x2602 max 26 mean 0.00092 psnr 75.73 differing_values_pct 0.0642
```

## benchmark
```
dt-android G0 benchmark (diagnostic test app, unofficial darktable port)
app g0-app-da6e08d31347, engine darktable 04477d3-dirty
device: Google sdk_gphone64_x86_64 (AOSP ranchu)
android: 13 (API 33), ABI x86_64
cores: 4
memory: 6.2 GB total, 4.1 GB available
image: cr2 file, 3908x2602 after the edit (10.2 MP)
screen region: 1080x2400 at 100 %, +16 px margin
engine start: unpack 6266 ms, dtb_init 3485 ms, 111 of 111 plugins loaded

milliseconds
                                            1 thread   4 threads
open (import, XMP, history)                      131         128
preview 1024 px, first                           347         254
preview after exposure change                     78          21
screen region, first                             619         158
screen region after exposure change              303         106
full size render after exposure change          1364         485
export JPEG full size                           2014         867

Each thread setting starts from the RAW file (image closed, caches dropped).
```

## timings
```
install_s 4.5
instrumentation_s 24.4
```
