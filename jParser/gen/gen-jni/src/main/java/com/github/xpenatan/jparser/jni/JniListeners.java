package com.github.xpenatan.jparser.jni;

import static com.github.xpenatan.jparser.generator.Sources.*;
import com.github.xpenatan.jparser.model.Recipe;

final class JniListeners {
    static void append(Recipe r,StringBuilder java,StringBuilder cpp,String clazz) {
        String p = r.listenerPrefix();
        cpp.append("""
                #include <new>
                namespace {
                struct Callback { JavaVM* vm; jobject object; jmethodID accept; };
                int32_t jp_notify(uint64_t token, int32_t value) {
                    auto* cb = reinterpret_cast<Callback*>(static_cast<uintptr_t>(token));
                    JNIEnv* env = nullptr;
                    jint state = cb->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
                    bool attach = state == JNI_EDETACHED;
                    #ifdef __ANDROID__
                    if (attach) state = cb->vm->AttachCurrentThread(&env, nullptr);
                    #else
                    if (attach) state = cb->vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr);
                    #endif
                    if (state != JNI_OK) return -1;
                    env->CallVoidMethod(cb->object, cb->accept, static_cast<jint>(value));
                    bool failed = env->ExceptionCheck();
                    if (failed) env->ExceptionClear();
                    if (attach) cb->vm->DetachCurrentThread();
                    return failed ? -1 : 0;
                }
                }

                """);
        JniBytes.method(java,cpp,clazz,"long","jlong","retainListener","IntListener callback","jobject callback","""
                JavaVM* vm = nullptr;
                if (env->GetJavaVM(&vm) != JNI_OK) return 0;
                jclass type = env->GetObjectClass(callback);
                jmethodID accept = env->GetMethodID(type, "accept", "(I)V");
                if (!accept) return 0;
                jobject object = env->NewGlobalRef(callback);
                if (!object) return 0;
                auto* cb = new (std::nothrow) Callback{vm,object,accept};
                uint64_t handle = cb ? @create(jp_notify,reinterpret_cast<uintptr_t>(cb)) : 0;
                if (!handle) { env->DeleteGlobalRef(object); delete cb; }
                return static_cast<jlong>(handle);""".replace("@",p));
        JniBytes.method(java,cpp,clazz,"int","jint","listenerCurrent","long handle","jlong handle","return "+p+"current(handle);");
        JniBytes.method(java,cpp,clazz,"void","void","releaseListener","long handle","jlong handle","""
                auto* cb = reinterpret_cast<Callback*>(static_cast<uintptr_t>(@release(handle)));
                env->DeleteGlobalRef(cb->object);
                delete cb;""".replace("@",p));
    }
    private JniListeners() {}
}
