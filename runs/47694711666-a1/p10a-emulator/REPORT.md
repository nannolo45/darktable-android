# p10a-ai emulator run 47694711666, engine engine-04477d32-481c10233315

## device (emulator: x86_64, not a phone)
```
sdk: 33
abi: x86_64
cores: 4
MemTotal:        6066148 kB
MemFree:         1057636 kB
MemAvailable:    4436432 kB
seconds 387
```

## emulator benchmark
```
darktable AI benchmark (dt-android, brief P10a)
engine: darktable 04477d3-dirty, ONNX Runtime 1.24.3
cpu: x86_64, 4 cores; memory 5.8 GB
mask (synthetic): 1536x1024, load 706 ms, encode 6302 ms, decode 210 ms, decode again 256 ms, peak 1070 MB, provider auto
denoise (synthetic): 1224x816 -> 1224x816, load 283 ms, run 29420 ms, = 29456 ms per input MP, peak 1941 MB, provider auto
upscale (synthetic): 612x408 -> 1224x816, load 331 ms, run 87384 ms, = 349964 ms per input MP, peak 1821 MB, provider auto
ONNX Runtime alone, one model input (load / first run / next run, peak):
  mask-object-sam21-small/encoder.onnx CPU: image[1x3x1024x1024], load 483 ms, first 4655 ms, next 3388 ms, peak 1171 MB
  mask-object-sam21-small/encoder.onnx XNNPACK: image[1x3x1024x1024], load 319 ms, first 6183 ms, next 6234 ms, peak 2076 MB
  mask-object-sam21-small/encoder.onnx NNAPI: does not work: the process running it died with signal 8 (Floating point exception)
  denoise-nind/model.onnx CPU: input[1x3x768x768], load 221 ms, first 4130 ms, next 4101 ms, peak 1845 MB
  denoise-nind/model.onnx XNNPACK: input[1x3x768x768], load 164 ms, first 4276 ms, next 3993 ms, peak 1709 MB
  denoise-nind/model.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_1273576485049873735_9 node. Name:'NnapiExecutionProvider_Nnapi_1273576485049873735_9_4' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED
  rawdenoise-nind/model_bayer.onnx CPU: input[1x4x512x512], load 115 ms, first 726 ms, next 723 ms, peak 505 MB
  rawdenoise-nind/model_bayer.onnx XNNPACK: input[1x4x512x512], load 92 ms, first 816 ms, next 725 ms, peak 489 MB
  rawdenoise-nind/model_bayer.onnx NNAPI: input[1x4x512x512], load 187 ms, first 7610 ms, next 7552 ms, peak 739 MB
  upscale-realplksr/model_x2.onnx CPU: input[1x3x512x512], load 151 ms, first 35134 ms, next 35381 ms, peak 1736 MB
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
