AI MODEL — BUNDLING KE STEPS (Android)
=====================================

Model app ke saath bundled aata hai (pre-installed) — user ko kuch download nahi karna.
Is folder (android/app/src/main/assets/ai/) me asli GGUF file rakho:

    qwen2.5-0.5b-instruct-q4_k_m.gguf   (~400 MB, Qwen2.5-0.5B-Instruct Q4_K_M)

Kahan se milega: HuggingFace par Qwen/Qwen2.5-0.5B-Instruct-GGUF repo se
qwen2.5-0.5b-instruct-q4_k_m.gguf file.

Dhyaan do:
- .gguf.placeholder wali file hata do; asli file ka naam bilkul upar wala ho.
- app/build.gradle.kts me "gguf" ke liye noCompress pehle se set hai,
  taaki APK ke andar model compress na ho (llama.cpp seedha padh sakta hai /
  pehli launch par filesDir me copy hota hai — ModelBundle.kt dekho).
- Bundling se APK/install size lagbhag 400 MB badh jayega — ye jaan-boojh ka faisla hai.
- llama.cpp ki native library (.so) jodne ke steps root README.md me hain;
  jab tak wo nahi judti, AI screen data se seedha jawab deti hai.
