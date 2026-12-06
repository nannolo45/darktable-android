# p10a-ai emulator run 47698516590, engine engine-04477d32-4b2d9358e74a

## device (emulator: x86_64, not a phone)
```
sdk: 33
abi: x86_64
cores: 4
MemTotal:        6066148 kB
MemFree:          846056 kB
MemAvailable:    4283336 kB
seconds 239
```

## emulator benchmark
```
darktable AI benchmark (dt-android, brief P10a)
engine: darktable 04477d3-dirty, ONNX Runtime 1.24.3
cpu: x86_64, 4 cores; memory 5.8 GB
mask (synthetic): 1536x1024, load 445 ms, encode 4248 ms, decode 165 ms, decode again 147 ms, peak 1070 MB, provider auto
denoise (synthetic): 1224x816 -> 1224x816, load 290 ms, run 16928 ms, = 16948 ms per input MP, peak 1945 MB, provider auto
upscale (synthetic): 612x408 -> 1224x816, load 220 ms, run 52499 ms, = 210253 ms per input MP, peak 1825 MB, provider auto
ONNX Runtime alone, one model input (load / first run / next run, peak):
  mask-object-sam21-small/encoder.onnx CPU: image[1x3x1024x1024], load 292 ms, first 2323 ms, next 2328 ms, peak 1171 MB
  mask-object-sam21-small/encoder.onnx XNNPACK: image[1x3x1024x1024], load 238 ms, first 4053 ms, next 4080 ms, peak 2076 MB
  mask-object-sam21-small/encoder.onnx NNAPI: does not work: the process running it died with signal 8 (Floating point exception)
  denoise-nind/model.onnx CPU: input[1x3x768x768], load 151 ms, first 2726 ms, next 2632 ms, peak 1845 MB
  denoise-nind/model.onnx XNNPACK: input[1x3x768x768], load 119 ms, first 2729 ms, next 2548 ms, peak 1709 MB
  denoise-nind/model.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_1273576485049873735_9 node. Name:'NnapiExecutionProvider_Nnapi_1273576485049873735_9_4' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED
  rawdenoise-nind/model_bayer.onnx CPU: input[1x4x512x512], load 86 ms, first 490 ms, next 476 ms, peak 505 MB
  rawdenoise-nind/model_bayer.onnx XNNPACK: input[1x4x512x512], load 70 ms, first 522 ms, next 479 ms, peak 490 MB
  rawdenoise-nind/model_bayer.onnx NNAPI: input[1x4x512x512], load 122 ms, first 4670 ms, next 4534 ms, peak 740 MB
  upscale-realplksr/model_x2.onnx CPU: input[1x3x512x512], load 124 ms, first 22217 ms, next 21847 ms, peak 1737 MB
  upscale-realplksr/model_x2.onnx XNNPACK: skipped (it ran a 6 GB emulator out of memory)
  upscale-realplksr/model_x2.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_2553403052410306438_58 node. Name:'NnapiExecutionProvider_Nnapi_2553403052410306438_58_1' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED

```

## outputs, Linux vs emulator
linux outputs: /home/runner/linux/linux-out
| file | linux vs emulator |
|---|---|
| bench_denoise_synthetic.ppm | PSNR 97.10 dB, max abs difference 1 of 255 |
| bench_mask_synthetic.pgm | IoU 1.0000, mean abs difference 0.0000, coverage 0.1253 / 0.1253 |
| bench_upscale_synthetic.ppm | PSNR 95.19 dB, max abs difference 1 of 255 |
| session_denoise.ppm | PSNR 47.48 dB, max abs difference 53 of 255 |
| session_mask.pgm | IoU 1.0000, mean abs difference 0.0000, coverage 0.0016 / 0.0016 |
| session_rawdenoise.pgm | PSNR 134.72 dB, max abs difference 1 of 65535 |
| session_upscale.ppm | PSNR 80.11 dB, max abs difference 2 of 255 |

## failures
```
RESULT exit 0
```
