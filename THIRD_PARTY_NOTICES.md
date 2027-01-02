## IndicTrans2 English-to-Hindi model assets

The optional offline English-to-Hindi translation model pack is derived from AI4Bharat IndicTrans2 distilled-200M and its ONNX conversion. The model and ONNX conversion are distributed under the MIT License by their respective upstream projects.

Model artifact URLs, expected byte sizes, and SHA-256 digests are pinned in `IndicTrans2HindiModelStore.kt`. The app downloads these files only when the user chooses offline translation setup; they are not bundled into the APK.

Upstream attribution:
- AI4Bharat IndicTrans2: https://huggingface.co/ai4bharat
- ONNX conversion and Android model-pack manifest: https://github.com/raunaksahahere/iTantra
- Model pack: https://huggingface.co/RaunakSaha/echobharat-models

The optional KV-cache decoder is not part of this initial pack. The base decoder is sufficient for cacheless inference; the cache can be offered later as an optional speed-up after memory/performance testing.

Offline inference now uses the verified English-to-Hindi encoder and base decoder with greedy decoding. The optional KV-cache decoder is not required. The Android Java API and JNI bridge are extracted from the same ONNX Runtime 1.28.2 archive used by Sherpa-ONNX v2.0.4; its SHA-256 is pinned in app/build.gradle.kts. Only the JNI bridge is added because Sherpa's AAR already supplies the matching libonnxruntime.so.


## IndicTrans2 Kotlin preprocessing and BPE tokenizer

The Kotlin text-preprocessing and SentencePiece BPE tokenizer implementations are adapted from iTantra:
https://github.com/raunaksahahere/iTantra

The upstream model-export licence identifies the iTantra export/packaging code and IndicTrans2 ONNX conversion as MIT-licensed. The model weights are derived from AI4Bharat IndicTrans2 and are MIT-licensed. See:
https://github.com/raunaksahahere/iTantra/blob/main/model-export/hf-card/LICENSE

MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
