package com.juber.dukanmanager.ai

import android.content.Context
import java.io.File

/**
 * Bundled AI model ki khoj — model app ke saath assets/ai folder me aata hai
 * (pre-installed, koi download flow nahi). Pehli baar zaroorat padne par
 * assets se filesDir me copy hota hai kyunki llama.cpp ko asli file path chahiye.
 *
 * Is repo me asli ~400 MB GGUF nahi hai — sirf ek chhota sa placeholder hai
 * (`qwen2.5-0.5b-instruct-q4_k_m.gguf.placeholder`). Asli model drop karne ke
 * exact steps README me hain. [findBundledModel] GGUF magic bytes ("GGUF")
 * check karta hai, isiliye placeholder kabhi asli model nahi mana jata.
 */
object ModelBundle {

    const val MODEL_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
    const val MODEL_ASSET = "ai/$MODEL_NAME"

    /** Assets me asli GGUF hai? (magic bytes check — placeholder fail hoga) */
    fun hasRealModelInAssets(context: Context): Boolean =
        try {
            context.assets.open(MODEL_ASSET).use { input ->
                val magic = ByteArray(4)
                input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
            }
        } catch (e: Exception) {
            false
        }

    /**
     * Model ki asli file do — assets se copy karke. Bundled na ho to null
     * (app ke baaki features isse bilkul prabhavit nahi hote).
     */
    fun prepareModelFile(context: Context): File? {
        if (!hasRealModelInAssets(context)) return null
        val dir = File(context.filesDir, "ai").apply { mkdirs() }
        val out = File(dir, MODEL_NAME)
        if (!out.exists() || out.length() == 0L) {
            context.assets.open(MODEL_ASSET).use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return out
    }
}
