# G0 emulator test, run 50803989904

test exit: 1, export comparison ok: 0

## device
```
sdk: 33
release: 13
abi: x86_64
page_size: 4096
cores: 4
MemTotal:        6066152 kB
MemFree:         1024280 kB
MemAvailable:    4393856 kB
```

## start
```
engine dir: /data/user/0/app.dtandroid.g0/files/engine
unpack: fresh, 2280 ms, 1088 files, 117.329878 MB
libraries loaded from app storage: 63 of 63
plugin files that dlopen() accepts: 160 of 160
dtb_init: ok (2924 ms)
engine: darktable f3d0530-dirty, 4 threads
darktable loaded: 97 of 97 processing modules, 13 of 14 formats, 6 of 6 storages
  NOT LOADED: format/heif
```

## results
```
unpack_fresh	true
unpack_ms	2280
unpacked_files	1088
unpacked_bytes	117329878
libs_loaded	63/63
plugin_files_dlopen_ok	160/160
init_ms	2924
engine_version	f3d0530-dirty
threads	4
darktable_plugins_loaded	116/117
iop_loaded	97/97
format_loaded	13/14
storage_loaded	6/6
```

## export vs darktable-cli (Linux)
```
Traceback (most recent call last):
  File "/home/runner/work/darktable-android/darktable-android/engine/tests/compare.py", line 58, in <module>
    sys.exit(main(sys.argv))
             ^^^^^^^^^^^^^^
  File "/home/runner/work/darktable-android/darktable-android/engine/tests/compare.py", line 39, in main
    a, b = load(args[0]), load(args[1])
           ^^^^^^^^^^^^^
  File "/home/runner/work/darktable-android/darktable-android/engine/tests/compare.py", line 19, in load
    return np.asarray(Image.open(path).convert("RGB")).astype(np.int32)
                      ^^^^^^^^^^^^^^^^
  File "/usr/lib/python3/dist-packages/PIL/Image.py", line 3241, in open
    fp = builtins.open(filename, "rb")
         ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
FileNotFoundError: [Errno 2] No such file or directory: '/home/runner/emu/g0-test/export.jpg'
```

## benchmark
```
