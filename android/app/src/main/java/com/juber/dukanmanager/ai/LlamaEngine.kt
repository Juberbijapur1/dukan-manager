package com.juber.dukanmanager.ai

import java.io.File

/**
 * llama.cpp engine ka boundary — is file ke neeche native (JNI) duniya hai,
 * upar saaf Kotlin. Model app ke saath **bundled** aata hai (assets/ai/),
 * koi alag download nahi hai — dekho [ModelBundle] aur README ka "AI model bundling".
 *
 * STHITI (v1): JNI wiring ka structure taiyaar hai, par native llama.cpp library
 * (.so) abhi project me compile karke nahi jodi gayi hai — isiliye abhi
 * [BundledLlamaEngine.isReady] false rehta hai aur AiAssistant apne
 * data-seedha jawab (DataAnswers) deta hai. Native lib jodne ke steps README me hain.
 * Jhoothi "AI ready" sthiti kahin nahi dikhayi jati.
 */
interface LlamaEngine {
    /** Model load hua hai aur jawab dene ke liye taiyaar hai? */
    val isReady: Boolean

    /** Prompt do, jawab lo. Taiyaar na ho to exception — caller fallback sambhalta hai. */
    suspend fun generate(prompt: String, maxTokens: Int = 256): String
}

class AiNotReadyException(message: String) : Exception(message)

/** Jab model bundled/load nahi hai — generate hamesha fail, isReady hamesha false. */
object UnavailableLlamaEngine : LlamaEngine {
    override val isReady: Boolean = false
    override suspend fun generate(prompt: String, maxTokens: Int): String =
        throw AiNotReadyException("AI model taiyaar nahi hai")
}

/**
 * Bundled GGUF model par chalne wala engine (llama.cpp, JNI).
 *
 * TODO(llama.cpp): native library jodo —
 *  1. llama.cpp ko Android NDK se compile karo (libdukan_llama.so, arm64-v8a + armeabi-v7a)
 *  2. .so files app/src/main/jniLibs/<abi>/ me rakho
 *  3. Neeche ke external functions ke JNI bridges llama.cpp ke C API par banao
 *     (llama_load_model_from_file → llama_new_context_with_model → llama_decode loop)
 * Tab tak nativeAvailable false rehta hai aur ye engine Unavailable jaisa vyavhaar karta hai.
 */
class BundledLlamaEngine(private val modelFile: File) : LlamaEngine {

    private var nativeHandle: Long = 0L

    override val isReady: Boolean
        get() = nativeAvailable && nativeHandle != 0L

    /** Model load karne ki koshish. Native lib na ho to false (crash nahi). */
    fun load(): Boolean {
        if (!nativeAvailable) return false
        if (nativeHandle == 0L) {
            nativeHandle = try {
                nativeInit(modelFile.absolutePath)
            } catch (e: UnsatisfiedLinkError) {
                0L
            }
        }
        return nativeHandle != 0L
    }

    override suspend fun generate(prompt: String, maxTokens: Int): String {
        if (!isReady) throw AiNotReadyException("AI model load nahi hua")
        return nativeGenerate(nativeHandle, prompt, maxTokens)
    }

    fun close() {
        if (nativeHandle != 0L) {
            nativeFree(nativeHandle)
            nativeHandle = 0L
        }
    }

    // ---- JNI bridges (TODO: native implementation baaki hai) ----
    private external fun nativeInit(modelPath: String): Long
    private external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int): String
    private external fun nativeFree(handle: Long)

    companion object {
        /** System.loadLibrary try karke batata hai ki .so maujood hai ya nahi. */
        val nativeAvailable: Boolean = try {
            System.loadLibrary("dukan_llama")
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }
}
