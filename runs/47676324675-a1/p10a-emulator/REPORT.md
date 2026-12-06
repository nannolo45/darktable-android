# p10a-ai emulator run 47676324675, engine engine-04477d32-7ef1590ae4c7-ai

## device (emulator: x86_64, not a phone)
```
sdk: 33
abi: x86_64
cores: 4
MemTotal:        6066160 kB
MemFree:          989064 kB
MemAvailable:    4376336 kB
seconds 548
```

## emulator benchmark
```
darktable AI benchmark (dt-android, brief P10a)
engine: darktable 04477d3-dirty, ONNX Runtime 1.24.3
cpu: x86_64, 4 cores; memory 5.8 GB
mask (synthetic): 1536x1024, load 1226 ms, encode 12064 ms, decode 224 ms, decode again 290 ms, peak 1070 MB, provider auto
denoise (synthetic): 1224x816 -> 1224x816, load 533 ms, run 41406 ms, = 41456 ms per input MP, peak 1942 MB, provider auto
upscale (synthetic): 612x408 -> 1224x816, load 405 ms, run 118507 ms, = 474604 ms per input MP, peak 1822 MB, provider auto
ONNX Runtime alone, one model input (load / first run / next run, peak):
  mask-object-sam21-small/encoder.onnx CPU: image[1x3x1024x1024], load 705 ms, first 5300 ms, next 5075 ms, peak 1171 MB
  mask-object-sam21-small/encoder.onnx XNNPACK: image[1x3x1024x1024], load 548 ms, first 9710 ms, next 10052 ms, peak 2076 MB
  mask-object-sam21-small/encoder.onnx NNAPI: does not work: the process running it died with signal 8 (Floating point exception)
  denoise-nind/model.onnx CPU: input[1x3x768x768], load 391 ms, first 6448 ms, next 6340 ms, peak 1845 MB
  denoise-nind/model.onnx XNNPACK: input[1x3x768x768], load 250 ms, first 6547 ms, next 6141 ms, peak 1709 MB
  denoise-nind/model.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_1273576485049873735_9 node. Name:'NnapiExecutionProvider_Nnapi_1273576485049873735_9_4' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED
  rawdenoise-nind/model_bayer.onnx CPU: input[1x4x512x512], load 205 ms, first 1140 ms, next 1111 ms, peak 505 MB
  rawdenoise-nind/model_bayer.onnx XNNPACK: input[1x4x512x512], load 138 ms, first 1337 ms, next 1269 ms, peak 490 MB
  rawdenoise-nind/model_bayer.onnx NNAPI: input[1x4x512x512], load 273 ms, first 9670 ms, next 9693 ms, peak 740 MB
  upscale-realplksr/model_x2.onnx CPU: input[1x3x512x512], load 250 ms, first 49507 ms, next 50589 ms, peak 1736 MB
  upscale-realplksr/model_x2.onnx XNNPACK: skipped (it ran a 6 GB emulator out of memory)
  upscale-realplksr/model_x2.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_2553403052410306438_58 node. Name:'NnapiExecutionProvider_Nnapi_2553403052410306438_58_1' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED

```

## outputs, Linux vs emulator
linux outputs: /home/runner/linux/linux-out
| file | linux vs emulator |
|---|---|
| bench_denoise_synthetic.ppm | PSNR 97.21 dB, max abs difference 1 of 255 |
| bench_mask_synthetic.pgm | IoU 1.0000, mean abs difference 0.0000, coverage 0.1253 / 0.1253 |
| bench_upscale_synthetic.ppm | PSNR 94.97 dB, max abs difference 1 of 255 |
| session_denoise.ppm | PSNR 47.48 dB, max abs difference 53 of 255 |
| session_mask.pgm | IoU 1.0000, mean abs difference 0.0000, coverage 0.0016 / 0.0016 |
| session_rawdenoise.pgm | PSNR 136.28 dB, max abs difference 1 of 65535 |
| session_upscale.ppm | PSNR 80.10 dB, max abs difference 2 of 255 |

## failures
```
RESULT exit 0
```
