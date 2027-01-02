## IndicTrans2 English-to-Hindi model assets

The optional offline English-to-Hindi translation model pack is derived from AI4Bharat IndicTrans2 distilled-200M and its ONNX conversion. The model and ONNX conversion are distributed under the MIT License by their respective upstream projects.

Model artifact URLs, expected byte sizes, and SHA-256 digests are pinned in `IndicTrans2HindiModelStore.kt`. The app downloads these files only when the user chooses offline translation setup; they are not bundled into the APK.

Upstream attribution:
- AI4Bharat IndicTrans2: https://huggingface.co/ai4bharat
- ONNX conversion and Android model-pack manifest: https://github.com/raunaksahahere/iTantra
- Model pack: https://huggingface.co/RaunakSaha/echobharat-models

The optional KV-cache decoder is not part of this initial pack. The base decoder is sufficient for cacheless inference; the cache can be offered later as an optional speed-up after memory/performance testing.

This commit adds verified model acquisition only. It does not yet enable translation inference; the ONNX runtime adapter and golden Hindi translation tests are a separate integration step.
