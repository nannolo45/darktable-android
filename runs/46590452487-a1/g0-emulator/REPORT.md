# G0 emulator test, run 46590452487

test exit: 0, export comparison ok: 1

## device
```
sdk: 33
release: 13
abi: x86_64
page_size: 4096
cores: 4
MemTotal:        6066148 kB
MemFree:          963236 kB
MemAvailable:    4349028 kB
```

## start
```
engine dir: /data/user/0/app.dtandroid.g0/files/engine
unpack: fresh, 4061 ms, 1057 files, 66.441055 MB
libraries loaded from app storage: 42 of 42
plugin files that dlopen() accepts: 152 of 152
dtb_init: ok (2401 ms)
engine: darktable 04477d3-dirty, 4 threads
darktable loaded: 97 of 97 processing modules, 8 of 8 formats, 6 of 6 storages
```

## results
```
unpack_fresh	true
unpack_ms	4061
unpacked_files	1057
unpacked_bytes	66441055
libs_loaded	42/42
plugin_files_dlopen_ok	152/152
init_ms	2401
engine_version	04477d3-dirty
threads	4
darktable_plugins_loaded	111/111
iop_loaded	97/97
format_loaded	8/8
storage_loaded	6/6
open_ms	158.834996
full_size	3908x2602
preview_first_ms	250.737122
preview_size	1024x681
export_ms	1392.713431
exposure_before	1.0
preview_after_change_ms	51.585644
region_first_ms	267.124253
region	1080x2400+1414+101
region_after_change_ms	171.334267
cancel_result	DTB_E_CANCELLED
cancel_return_ms_after_start	219.918677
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
app g0-app-addb4897a0e9, engine darktable 04477d3-dirty
device: Google sdk_gphone64_x86_64 (AOSP ranchu)
android: 13 (API 33), ABI x86_64
cores: 4
memory: 6.2 GB total, 4.1 GB available
image: cr2 file, 3908x2602 after the edit (10.2 MP)
screen region: 1080x2400 at 100 %, +16 px margin
engine start: unpack 4061 ms, dtb_init 2401 ms, 111 of 111 plugins loaded

milliseconds
                                            1 thread   4 threads
open (import, XMP, history)                      212         431
preview 1024 px, first                           332         528
preview after exposure change                     56          47
screen region, first                             370         319
screen region after exposure change              246         159
full size render after exposure change          1274         670
export JPEG full size                           1425        1585

Each thread setting starts from the RAW file (image closed, caches dropped).
```

## timings
```
install_s 3.9
instrumentation_s 23.1
```
