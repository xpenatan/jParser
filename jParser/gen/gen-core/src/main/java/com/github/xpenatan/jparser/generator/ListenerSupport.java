package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import java.util.List;

public final class ListenerSupport {
    public static List<String> symbols(Recipe r) {
        return List.of("create","current","release").stream().map(s -> r.listenerPrefix()+s).toList();
    }

    static String header(Recipe r,String api) {
        String p = r.listenerPrefix();
        return "typedef int32_t (*"+p+"fn)(uint64_t context, int32_t value);\n"
                +api+" uint64_t "+p+"create("+p+"fn callback, uint64_t context);\n"
                +api+" int32_t "+p+"current(uint64_t handle);\n"+api+" uint64_t "+p+"release(uint64_t handle);\n";
    }

    static String cpp(Recipe r) {
        return """
                #include <memory>
                #include <mutex>
                #include <condition_variable>
                #include <functional>

                namespace {
                struct jp_subscription {
                    @fn callback;
                    uint64_t context;
                    std::mutex mutex;
                    std::condition_variable idle;
                    std::shared_ptr<void> implementation;
                    unsigned running = 0;
                    bool enabled = true;
                };
                using jp_shared = std::shared_ptr<jp_subscription>;
                struct jp_dispatch_frame {
                    const jp_subscription* subscription;
                    const jp_dispatch_frame* parent;
                };
                thread_local const jp_dispatch_frame* jp_dispatching = nullptr;
                jp_shared& jp_get(uint64_t handle) { return *reinterpret_cast<jp_shared*>(static_cast<uintptr_t>(handle)); }
                std::function<int32_t(int32_t)> jp_listener(uint64_t handle) {
                    if (!handle) return {};
                    return [state = jp_get(handle)](int32_t value) {
                        {
                            std::lock_guard<std::mutex> lock(state->mutex);
                            if (!state->enabled) return int32_t(0);
                            ++state->running;
                        }
                        const jp_dispatch_frame frame{state.get(), jp_dispatching};
                        jp_dispatching = &frame;
                        int32_t result = -1;
                        try { result = state->callback(state->context, value); } catch (...) {}
                        jp_dispatching = frame.parent;
                        std::lock_guard<std::mutex> lock(state->mutex);
                        if (--state->running == 0) state->idle.notify_all();
                        return result;
                    };
                }
                }
                extern "C" uint64_t @create(@fn callback, uint64_t context) {
                    try {
                        auto state = std::make_shared<jp_subscription>();
                        state->callback = callback;
                        state->context = context;
                        return reinterpret_cast<uintptr_t>(new jp_shared(std::move(state)));
                    } catch (...) { return 0; }
                }
                extern "C" int32_t @current(uint64_t handle) {
                    if (!handle) return 0;
                    const auto* subscription = jp_get(handle).get();
                    for (auto frame = jp_dispatching; frame; frame = frame->parent) {
                        if (frame->subscription == subscription) return 1;
                    }
                    return 0;
                }
                extern "C" uint64_t @release(uint64_t handle) {
                    auto state = jp_get(handle);
                    std::unique_lock<std::mutex> lock(state->mutex);
                    state->enabled = false;
                    state->idle.wait(lock, [&] { return state->running == 0; });
                    // Virtual adapters hold the dispatch closure. Drop it after the last upcall.
                    state->implementation.reset();
                    uint64_t context = state->context;
                    delete reinterpret_cast<jp_shared*>(static_cast<uintptr_t>(handle));
                    return context;
                }

                """.replace("@",r.listenerPrefix());
    }

    static String setter(Recipe r, Recipe.Operation op) {
        String slot = "__jp"+op.hook();
        String param = op.parameters().get(0).name();
        String dispatch = dispatch(op.parameters().get(0));
        return "if ("+slot+" != 0 && "+r.bindingClass()+".listenerCurrent("+slot+") != 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Cannot unregister the active callback\");\n"
                +"long next = "+param+" == null ? 0 : "+r.bindingClass()+".retainListener("+dispatch+");\n"
                +"if ("+param+" != null && next == 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Native listener allocation failed\");\n"
                +"try { "+r.bindingClass()+"."+op.hook()+"(self, next); } catch (RuntimeException | Error e) {\n"
                +"    if (next != 0) "+r.bindingClass()+".releaseListener(next);\n    throw e;\n}\n"
                +"long previous = "+slot+";\n"+slot+" = next;\nif (previous != 0) "+r.bindingClass()+".releaseListener(previous);\n";
    }
    static String dispatch(Recipe.Param param) {
        return param.callback() == null ? param.name() : "new " + param.callback().frame() + "(" + param.name() + ")";
    }

    private ListenerSupport() {}
}
