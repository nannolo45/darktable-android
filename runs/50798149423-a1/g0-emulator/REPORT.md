# G0 emulator test, run 50798149423

test exit: 0, export comparison ok: 1

## device
```
sdk: 33
release: 13
abi: x86_64
page_size: 4096
cores: 4
MemTotal:        6066148 kB
MemFree:         1017508 kB
MemAvailable:    4448516 kB
```

## start
```
engine dir: /data/user/0/app.dtandroid.g0/files/engine
unpack: fresh, 4888 ms, 1061 files, 98.554745 MB
libraries loaded from app storage: 42 of 42
plugin files that dlopen() accepts: 154 of 154
dtb_init: ok (2523 ms)
engine: darktable f3d0530-dirty, 4 threads
darktable loaded: 97 of 97 processing modules, 8 of 8 formats, 6 of 6 storages
```

## results
```
unpack_fresh	true
unpack_ms	4888
unpacked_files	1061
unpacked_bytes	98554745
libs_loaded	42/42
plugin_files_dlopen_ok	154/154
init_ms	2523
engine_version	f3d0530-dirty
threads	4
darktable_plugins_loaded	111/111
iop_loaded	97/97
format_loaded	8/8
storage_loaded	6/6
open_ms	220.925928
full_size	3908x2602
preview_first_ms	250.829718
preview_size	1024x681
export_ms	2636.368297
exposure_before	1.0
preview_after_change_ms	90.289779
region_first_ms	240.661866
region	1080x2400+1414+101
region_after_change_ms	133.768414
cancel_result	DTB_E_CANCELLED
cancel_return_ms_after_start	240.528343
history_modules	rawprepare.0=on temperature.0=on highlights.0=on demosaic.0=on colorin.0=on colorout.0=on gamma.0=on flip.0=on exposure.0=on
saved_xmp_guard_ok	true
raw_unchanged	true
```

## export vs darktable-cli (Linux)
```
size 3908x2602 max 26 mean 0.00077 psnr 76.29 differing_values_pct 0.0525
```

## benchmark
```
dt-android G0 benchmark (diagnostic test app, unofficial darktable port)
app g0-app-3abcf72f86e0, engine darktable f3d0530-dirty
device: Google sdk_gphone64_x86_64 (AOSP ranchu)
android: 13 (API 33), ABI x86_64
cores: 4
memory: 6.2 GB total, 4.2 GB available
image: cr2 file, 3908x2602 after the edit (10.2 MP)
screen region: 1080x2400 at 100 %, +16 px margin
engine start: unpack 4888 ms, dtb_init 2523 ms, 111 of 111 plugins loaded

milliseconds
                                            1 thread   4 threads
open (import, XMP, history)                      172         168
preview 1024 px, first                           406         360
preview after exposure change                     81          40
screen region, first                             750         284
screen region after exposure change              736         198
full size render after exposure change          1734         752
export JPEG full size                           2601        1134

Each thread setting starts from the RAW file (image closed, caches dropped).
```

## timings
```
install_s 4.6
instrumentation_s 28.7
```
