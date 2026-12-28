#include <jni.h>
#include <atomic>
#include <string>
#include "whisper.h"
struct Cb { JNIEnv* env; jobject obj; jmethodID id; std::atomic<bool>* stop; };
#define FN(r, n) extern "C" JNIEXPORT r JNICALL Java_app_legendai_Whisper_##n

#define FLAG(t) reinterpret_cast<std::atomic<bool>*>(t)
FN(jlong, newToken)(JNIEnv*, jobject) { return reinterpret_cast<jlong>(new std::atomic<bool>(false)); }
FN(void, cancelToken)(JNIEnv*, jobject, jlong t) { *FLAG(t) = true; }
FN(void, freeToken)(JNIEnv*, jobject, jlong t) { delete FLAG(t); }
FN(jlong, open)(JNIEnv* e, jobject, jstring path) {
    const char* p = e->GetStringUTFChars(path, nullptr);
    auto* c = whisper_init_from_file_with_params(p, whisper_context_default_params());
    e->ReleaseStringUTFChars(path, p);
    if (c && !whisper_is_multilingual(c)) { whisper_free(c); return -1; }
    return reinterpret_cast<jlong>(c);
}
FN(void, close)(JNIEnv*, jobject, jlong c) { whisper_free(reinterpret_cast<whisper_context*>(c)); }

// Retorna UTF-8: idioma na 1ª linha, depois "inicio\tfim\ttexto" em ms
FN(jbyteArray, run)(JNIEnv* e, jobject, jlong handle, jfloatArray audio, jstring lang, jobject progress, jlong token, jint threads) {
    auto* c = reinterpret_cast<whisper_context*>(handle);
    const char* l = e->GetStringUTFChars(lang, nullptr);
    Cb cb{e, progress, e->GetMethodID(e->GetObjectClass(progress), "on", "(I)V"), FLAG(token)};
    auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.language = l;
    p.translate = false;
    p.no_context = true;
    p.n_threads = threads;
    p.print_progress = false;
    p.progress_callback = [](whisper_context*, whisper_state*, int v, void* d) {
        auto* x = static_cast<Cb*>(d);
        x->env->CallVoidMethod(x->obj, x->id, v);
    };
    p.progress_callback_user_data = &cb;
    p.abort_callback = [](void* d) { return static_cast<std::atomic<bool>*>(d)->load(); };
    p.abort_callback_user_data = FLAG(token);
    // entre janelas de 30 s: -1 pede ao Kotlin que espere o aparelho esfriar
    p.encoder_begin_callback = [](whisper_context*, whisper_state*, void* d) {
        auto* x = static_cast<Cb*>(d);
        if (!x->stop->load()) x->env->CallVoidMethod(x->obj, x->id, -1);
        return !x->stop->load();
    };
    p.encoder_begin_callback_user_data = &cb;
    jsize n = e->GetArrayLength(audio);
    jfloat* a = e->GetFloatArrayElements(audio, nullptr);
    int rc = whisper_full(c, p, a, n);
    e->ReleaseFloatArrayElements(audio, a, JNI_ABORT);
    e->ReleaseStringUTFChars(lang, l);
    if (rc != 0) return nullptr;
    std::string out = std::string(whisper_lang_str(whisper_full_lang_id(c))) + "\n";
    for (int i = 0; i < whisper_full_n_segments(c); i++) {
        std::string t = whisper_full_get_segment_text(c, i);
        for (auto& ch : t) if (ch == '\n' || ch == '\t') ch = ' ';
        out += std::to_string(whisper_full_get_segment_t0(c, i) * 10) + "\t" +
               std::to_string(whisper_full_get_segment_t1(c, i) * 10) + "\t" + t + "\n";
    }
    jbyteArray r = e->NewByteArray(out.size());
    e->SetByteArrayRegion(r, 0, out.size(), reinterpret_cast<const jbyte*>(out.data()));
    return r;
}
