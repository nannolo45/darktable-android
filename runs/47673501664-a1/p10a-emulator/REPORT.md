# p10a-ai emulator run 47673501664, engine engine-04477d32-7ef1590ae4c7-ai

## device (emulator: x86_64, not a phone)
```
sdk: 33
abi: x86_64
cores: 4
MemTotal:        6066152 kB
MemFree:         1005764 kB
MemAvailable:    4401212 kB
seconds 336
```

## emulator benchmark
```
darktable AI benchmark (dt-android, brief P10a)
engine: darktable 04477d3-dirty, ONNX Runtime 1.24.3
cpu: x86_64, 4 cores; memory 5.8 GB
mask (synthetic): 1536x1024, load 1098 ms, encode 6004 ms, decode 166 ms, decode again 233 ms, peak 1070 MB, provider auto
denoise (synthetic): 1224x816 -> 1224x816, load 426 ms, run 22471 ms, = 22499 ms per input MP, peak 1942 MB, provider auto
upscale (synthetic): 612x408 -> 1224x816, load 213 ms, run 69801 ms, = 279545 ms per input MP, peak 1822 MB, provider auto
ONNX Runtime alone, one model input (load / first run / next run, peak):
  mask-object-sam21-small/encoder.onnx CPU: image[1x3x1024x1024], load 543 ms, first 3453 ms, next 3313 ms, peak 1171 MB
  mask-object-sam21-small/encoder.onnx XNNPACK: image[1x3x1024x1024], load 432 ms, first 6439 ms, next 6267 ms, peak 2076 MB
  mask-object-sam21-small/encoder.onnx NNAPI: does not work: the process running it died with signal 8 (Floating point exception)
  denoise-nind/model.onnx CPU: input[1x3x768x768], load 329 ms, first 3919 ms, next 4157 ms, peak 1845 MB
  denoise-nind/model.onnx XNNPACK: input[1x3x768x768], load 293 ms, first 4434 ms, next 3985 ms, peak 1709 MB
  denoise-nind/model.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_1273576485049873735_9 node. Name:'NnapiExecutionProvider_Nnapi_1273576485049873735_9_4' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED
  rawdenoise-nind/model_bayer.onnx CPU: input[1x4x512x512], load 159 ms, first 683 ms, next 667 ms, peak 506 MB
  rawdenoise-nind/model_bayer.onnx XNNPACK: input[1x4x512x512], load 104 ms, first 819 ms, next 748 ms, peak 490 MB
  rawdenoise-nind/model_bayer.onnx NNAPI: input[1x4x512x512], load 182 ms, first 6963 ms, next 6952 ms, peak 740 MB
  upscale-realplksr/model_x2.onnx CPU: input[1x3x512x512], load 156 ms, first 30166 ms, next 30164 ms, peak 1737 MB
  upscale-realplksr/model_x2.onnx XNNPACK: skipped (it ran a 6 GB emulator out of memory)
  upscale-realplksr/model_x2.onnx NNAPI: does not work: Non-zero status code returned while running Nnapi_2553403052410306438_58 node. Name:'NnapiExecutionProvider_Nnapi_2553403052410306438_58_1' Status Message: model.cc:195 Predict ResultCode: ANEURALNETWORKS_OP_FAILED

```

## outputs, Linux vs emulator

## failures
```
RESULT exit 0
```
