# Third-party licenses

## PaddleOCR PP-OCRv3 English slim models

The following optimized Paddle Lite `.nb` models are distributed under the PaddleOCR repository's Apache License 2.0. PaddleOCR's official model list identifies these as the PP-OCRv3 English slim models and links directly to the downloadable artifacts. The upstream model list does not publish checksums; the SHA-256 values below were computed locally from the downloaded official artifacts.

| File | Upstream source | Size (bytes) | SHA-256 | License |
| --- | --- | ---: | --- | --- |
| `en_PP-OCRv3_det_slim_infer.nb` | https://paddleocr.bj.bcebos.com/PP-OCRv3/english/en_PP-OCRv3_det_slim_infer.nb | 925070 | `9d3c629313d47d203385216a756610eb00ee2496a06ff724cc34904deda70f22` | Apache-2.0 (PaddleOCR) |
| `en_PP-OCRv3_rec_slim_infer.nb` | https://paddleocr.bj.bcebos.com/PP-OCRv3/english/en_PP-OCRv3_rec_slim_infer.nb | 3313574 | `053b3a99fc88233c5ea5fda10141cf2f9c81e93ca2b74ce3dcf8208d3e80185d` | Apache-2.0 (PaddleOCR) |
| `en_dict.txt` | https://github.com/PaddlePaddle/PaddleOCR/blob/release/2.6/ppocr/utils/en_dict.txt | 190 | `5662df9d2d03f0e8ca0d3b0649d6acbab904b6a14b3d3521463c71c37c668ce3` | Apache-2.0 (PaddleOCR) |

Sources: [PaddleOCR English model list](https://github.com/PaddlePaddle/PaddleOCR/blob/release/2.6/doc/doc_en/models_list_en.md), [PaddleOCR license](https://github.com/PaddlePaddle/PaddleOCR/blob/release/2.6/LICENSE).

## Paddle Lite Android inference runtime

Paddle Lite Android Java API and JNI runtime are from the official Paddle-Lite `v2.10` release, built for Android armv7 and armv8. Paddle-Lite is Apache-2.0 licensed.

- Release: https://github.com/PaddlePaddle/Paddle-Lite/releases/tag/v2.10
- Release archive (armv8, clang, shared C++ runtime, extra ops, CV ops): https://github.com/PaddlePaddle/Paddle-Lite/releases/download/v2.10/inference_lite_lib.android.armv8.clang.c%2B%2B_shared.with_extra.with_cv.tar.gz
- SHA-256 of the downloaded armv8 release archive: `e9164aaa9ca6b66d4b947d34f53594dc880d307a2faa70644796b3a9f43c45eb`.
- Release archive (armv7, clang, shared C++ runtime, extra ops, CV ops): https://github.com/PaddlePaddle/Paddle-Lite/releases/download/v2.10/inference_lite_lib.android.armv7.clang.c%2B%2B_shared.with_extra.with_cv.tar.gz
- SHA-256 of the downloaded armv7 release archive: `2eb169314756d1ca689898509517e5cb6fc7edf60eb29892a276970cc34e3742`.
- License: Apache-2.0 (Paddle-Lite).

Staged runtime files and locally computed SHA-256 values:

| File | ABI | Size (bytes) | SHA-256 | License |
| --- | --- | ---: | --- | --- |
| `PaddlePredictor.jar` | Java | 9173 | `813a12e0cb4f3c9b03728a5893f89836ef216e106af9652f3bbd0474416f05e2` | Apache-2.0 (Paddle-Lite) |
| `libpaddle_lite_jni.so` | arm64-v8a | 3929888 | `4d1e33664e42f8604534f6bfa9f1298cbb56fe67231687419d1b7130ebfa5f3e` | Apache-2.0 (Paddle-Lite) |
| `libpaddle_lite_jni.so` | armeabi-v7a | 2414440 | `f68a8e268465bc8afeb4e036054dce728e12c038f88e0ee224a86e809fffa263` | Apache-2.0 (Paddle-Lite) |
| `libc++_shared.so` | arm64-v8a | 1794776 | `e69496a4aeb51ebe61d0775ae9fefc76eee640f12317aa5174da67e5d4ec8fd6` | Apache-2.0/NDK license |
| `libc++_shared.so` | armeabi-v7a | 872872 | `84e7d99b7b6df960b37c28e43808cc5c2c62d1bb9449e27683fc53309dea5b6c` | Apache-2.0/NDK license |

The JNI libraries also require the Android `libc++_shared.so` runtime for each packaged ABI. Confirm that this runtime is present in the final APK before release.
