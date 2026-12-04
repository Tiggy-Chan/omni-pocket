#include "LlamaChatSession.h"

#include "ggml-backend.h"
#include "llama.h"
#if defined(OMNI_LLAMA_HAS_HEXAGON)
#include "ggml-hexagon.h"
#endif
#if defined(OMNI_LLAMA_HAS_MTMD)
#include "mtmd.h"
#include "mtmd-helper.h"
#endif

#include <android/log.h>
#include <dlfcn.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <filesystem>
#include <fstream>
#include <limits>
#include <mutex>
#include <random>
#include <sstream>
#include <thread>

namespace omni {
namespace {

constexpr char kLogTag[] = "OmniLlamaChat";
constexpr char kReplacement[] = "\xEF\xBF\xBD";
constexpr int32_t kDefaultBatchSize = 512;
constexpr int32_t kCompactBatchSize = 256;
constexpr size_t kMaxHexagonSessions = 4;
constexpr uint64_t kHexagonSafeBytesPerSession = 2200ULL * 1024ULL * 1024ULL;
constexpr uint64_t kHexagonMaxBytesPerSession = 2650ULL * 1024ULL * 1024ULL;

std::mutex gLastErrorMutex;
std::string gLastNativeError;

void ClearLastNativeError() {
    std::lock_guard<std::mutex> lock(gLastErrorMutex);
    gLastNativeError.clear();
}

std::string TakeLastNativeError() {
    std::lock_guard<std::mutex> lock(gLastErrorMutex);
    std::string out = gLastNativeError;
    while (!out.empty() && (out.back() == '\n' || out.back() == '\r' || out.back() == ' ')) {
        out.pop_back();
    }
    if (out.size() > 220) {
        out = out.substr(out.size() - 220);
    }
    return out;
}

void LlamaAndroidLog(ggml_log_level level, const char* text, void*) {
    if (text == nullptr || text[0] == '\0') return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s", text);
        std::string line(text);
        while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) line.pop_back();
        if (!line.empty()) {
            std::lock_guard<std::mutex> lock(gLastErrorMutex);
            gLastNativeError = std::move(line);
        }
    } else if (level == GGML_LOG_LEVEL_WARN) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "%s", text);
    } else if (level == GGML_LOG_LEVEL_INFO &&
               (std::strstr(text, "ggml_opencl") != nullptr ||
                std::strstr(text, "ggml_vulkan") != nullptr ||
                std::strstr(text, "ggml_hexagon") != nullptr ||
                std::strstr(text, "ggml-hex") != nullptr ||
                std::strstr(text, "kleidiai") != nullptr)) {
        __android_log_print(ANDROID_LOG_INFO, kLogTag, "%s", text);
    }
}

bool StartsWithCaseInsensitive(const char* text, const char* prefix) {
    if (text == nullptr || prefix == nullptr) return false;
    while (*prefix != '\0') {
        if (*text == '\0') return false;
        const char a = (*text >= 'A' && *text <= 'Z') ? static_cast<char>(*text - 'A' + 'a') : *text;
        const char b = (*prefix >= 'A' && *prefix <= 'Z') ? static_cast<char>(*prefix - 'A' + 'a') : *prefix;
        if (a != b) return false;
        ++text;
        ++prefix;
    }
    return true;
}

bool ContainsCaseInsensitive(const char* text, const char* needle) {
    if (text == nullptr || needle == nullptr || needle[0] == '\0') return false;
    for (const char* p = text; *p != '\0'; ++p) {
        if (StartsWithCaseInsensitive(p, needle)) return true;
    }
    return false;
}

std::string DeviceDisplayLabel(ggml_backend_dev_t dev, const char* fallback) {
    if (dev == nullptr) return fallback;
    const char* desc = ggml_backend_dev_description(dev);
    const char* name = ggml_backend_dev_name(dev);
    if (desc != nullptr && desc[0] != '\0') return std::string(desc);
    if (name != nullptr && name[0] != '\0') return std::string(name);
    return fallback;
}

int DetectRecommendedPerfThreads() {
    std::vector<long> maxFreqs;
    for (int cpu = 0; cpu < 16; ++cpu) {
        std::ifstream f("/sys/devices/system/cpu/cpu" + std::to_string(cpu) + "/cpufreq/cpuinfo_max_freq");
        long khz = 0;
        if (f >> khz && khz > 0) {
            maxFreqs.push_back(khz);
        }
    }
    if (maxFreqs.size() >= 6) {
        const long minFreq = *std::min_element(maxFreqs.begin(), maxFreqs.end());
        const long maxFreq = *std::max_element(maxFreqs.begin(), maxFreqs.end());
        if (maxFreq > minFreq) {
            int fastCores = 0;
            for (long khz : maxFreqs) {
                if (khz > minFreq) ++fastCores;
            }
            if (fastCores >= 4) {
                return std::clamp(fastCores, 4, 6);
            }
        }
    }
    const unsigned int hw = std::thread::hardware_concurrency();
    if (hw >= 8) return 6;
    if (hw >= 4) return 4;
    return 4;
}

bool ProbeHexagonFastRpcAvailable() {
    static std::once_flag once;
    static bool available = false;
    std::call_once(once, [] {
        const bool devAccessible =
            (access("/dev/adsprpc-smd", R_OK | W_OK) == 0) ||
            (access("/dev/adsprpc-smd-secure", R_OK | W_OK) == 0) ||
            (access("/dev/fastrpc-cdsp", R_OK | W_OK) == 0);
        void* handle = dlopen("libcdsprpc.so", RTLD_LAZY | RTLD_LOCAL);
        if (handle == nullptr) {
            handle = dlopen("/vendor/lib64/libcdsprpc.so", RTLD_LAZY | RTLD_LOCAL);
        }
        if (handle != nullptr) {
            dlclose(handle);
            available = true;
            __android_log_print(ANDROID_LOG_INFO, kLogTag,
                                "Hexagon FastRPC library detected (devAccessible=%d)", devAccessible ? 1 : 0);
        } else {
            available = devAccessible;
        }
    });
    return available;
}

std::vector<ggml_backend_dev_t> CollectBackendDevices(GgufBackendPref pref) {
    std::vector<ggml_backend_dev_t> devices;
    const size_t count = ggml_backend_dev_count();
    for (size_t i = 0; i < count; ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (dev == nullptr) continue;
        const char* name = ggml_backend_dev_name(dev);
        const char* desc = ggml_backend_dev_description(dev);
        const auto type = ggml_backend_dev_type(dev);
        switch (pref) {
            case GgufBackendPref::Vulkan:
                if ((type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) &&
                    (StartsWithCaseInsensitive(name, "Vulkan") || ContainsCaseInsensitive(desc, "Vulkan"))) {
                    devices.push_back(dev);
                }
                break;
            case GgufBackendPref::OpenCl:
                if ((type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) &&
                    (ContainsCaseInsensitive(name, "OpenCL") || ContainsCaseInsensitive(desc, "OpenCL"))) {
                    devices.push_back(dev);
                }
                break;
            case GgufBackendPref::HexagonNpu:
                if (StartsWithCaseInsensitive(name, "HTP") || ContainsCaseInsensitive(name, "Hexagon") ||
                    ContainsCaseInsensitive(desc, "Hexagon")) {
                    devices.push_back(dev);
                }
                break;
            case GgufBackendPref::Auto:
            case GgufBackendPref::Cpu:
                break;
        }
    }
    return devices;
}

ggml_backend_dev_t FindBackendDevice(GgufBackendPref pref) {
    auto devices = CollectBackendDevices(pref);
    return devices.empty() ? nullptr : devices.front();
}

void EnsureLlamaRuntimeInitialized() {
    static std::once_flag backendOnce;
    std::call_once(backendOnce, [] {
        llama_log_set(LlamaAndroidLog, nullptr);
        ggml_backend_load_all();
#if defined(OMNI_LLAMA_HEXAGON_PREBUILT)
        try {
            if (ggml_backend_reg_t hexReg = ggml_backend_hexagon_reg()) {
                ggml_backend_register(hexReg);
                __android_log_print(ANDROID_LOG_INFO, kLogTag, "Registered prebuilt Qualcomm Hexagon HTP backend");
            }
        } catch (const std::exception& e) {
            __android_log_print(ANDROID_LOG_WARN, kLogTag, "Hexagon backend registration failed: %s", e.what());
        } catch (...) {
            __android_log_print(ANDROID_LOG_WARN, kLogTag, "Hexagon backend registration failed (unknown error)");
        }
#endif
    });
}

std::mutex gKvCacheDirMutex;
std::string gKvCacheDir;

std::string GetKvCacheDir() {
    std::lock_guard<std::mutex> lock(gKvCacheDirMutex);
    return gKvCacheDir;
}

std::string Fnv1aHex64(const std::string& input) {
    uint64_t hash = 14695981039346656037ULL;
    for (unsigned char c : input) {
        hash ^= static_cast<uint64_t>(c);
        hash *= 1099511628211ULL;
    }
    char buf[17];
    std::snprintf(buf, sizeof(buf), "%016llx", static_cast<unsigned long long>(hash));
    return std::string(buf);
}

void PruneKvCacheDir(const std::string& dir, size_t maxFiles = 2, uint64_t maxTotalBytes = 128ULL * 1024 * 1024) {
    std::error_code ec;
    if (dir.empty() || !std::filesystem::is_directory(dir, ec)) return;
    struct Entry {
        std::filesystem::path path;
        std::filesystem::file_time_type mtime;
        uint64_t size;
    };
    std::vector<Entry> entries;
    uint64_t total = 0;
    for (const auto& de : std::filesystem::directory_iterator(dir, ec)) {
        if (!de.is_regular_file(ec)) continue;
        if (de.path().extension() != ".kv") continue;
        uint64_t sz = de.file_size(ec);
        auto mt = de.last_write_time(ec);
        entries.push_back({de.path(), mt, sz});
        total += sz;
    }
    std::sort(entries.begin(), entries.end(), [](const Entry& a, const Entry& b) {
        return a.mtime > b.mtime;
    });
    while (entries.size() > maxFiles || (total > maxTotalBytes && entries.size() > 1)) {
        const auto& victim = entries.back();
        total = (total > victim.size) ? (total - victim.size) : 0;
        std::filesystem::remove(victim.path, ec);
        entries.pop_back();
    }
}

struct BatchGuard {
    llama_batch batch;
    explicit BatchGuard(int32_t nTokens) : batch(llama_batch_init(nTokens, 0, 1)) {}
    ~BatchGuard() { llama_batch_free(batch); }
    BatchGuard(const BatchGuard&) = delete;
    BatchGuard& operator=(const BatchGuard&) = delete;
};

struct SamplerGuard {
    llama_sampler* sampler;
    explicit SamplerGuard(llama_sampler* s) : sampler(s) {}
    ~SamplerGuard() {
        if (sampler != nullptr) llama_sampler_free(sampler);
    }
    SamplerGuard(const SamplerGuard&) = delete;
    SamplerGuard& operator=(const SamplerGuard&) = delete;
};

int64_t NowUs() {
    return std::chrono::duration_cast<std::chrono::microseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

int Utf8Length(const std::string& text, size_t offset) {
    const auto first = static_cast<unsigned char>(text[offset]);
    if (first <= 0x7F) return 1;
    if (first >= 0xC2 && first <= 0xDF) return 2;
    if (first >= 0xE0 && first <= 0xEF) return 3;
    if (first >= 0xF0 && first <= 0xF4) return 4;
    return 0;
}

bool ValidUtf8(const std::string& text, size_t offset, int length) {
    if (length == 1) return true;
    if (offset + static_cast<size_t>(length) > text.size()) return false;
    const auto first = static_cast<unsigned char>(text[offset]);
    const auto second = static_cast<unsigned char>(text[offset + 1]);
    if (second < 0x80 || second > 0xBF) return false;
    if (first == 0xE0 && second < 0xA0) return false;
    if (first == 0xED && second > 0x9F) return false;
    if (first == 0xF0 && second < 0x90) return false;
    if (first == 0xF4 && second > 0x8F) return false;
    for (int i = 2; i < length; ++i) {
        const auto next = static_cast<unsigned char>(text[offset + i]);
        if (next < 0x80 || next > 0xBF) return false;
    }
    return true;
}

bool ValidUtf8Prefix(const std::string& text, size_t offset, int length) {
    if (offset + 1 >= text.size()) return true;
    const auto first = static_cast<unsigned char>(text[offset]);
    const auto second = static_cast<unsigned char>(text[offset + 1]);
    if (second < 0x80 || second > 0xBF) return false;
    if (first == 0xE0 && second < 0xA0) return false;
    if (first == 0xED && second > 0x9F) return false;
    if (first == 0xF0 && second < 0x90) return false;
    if (first == 0xF4 && second > 0x8F) return false;
    for (size_t i = offset + 2; i < text.size() && i < offset + static_cast<size_t>(length); ++i) {
        const auto next = static_cast<unsigned char>(text[i]);
        if (next < 0x80 || next > 0xBF) return false;
    }
    return true;
}

class Utf8Emitter {
public:
    explicit Utf8Emitter(std::function<bool(const std::string&)> callback)
        : callback_(std::move(callback)) {}

    bool Feed(const char* data, size_t size) {
        pending_.append(data, size);
        size_t offset = 0;
        while (offset < pending_.size()) {
            const int length = Utf8Length(pending_, offset);
            if (length == 0) {
                if (!Emit(kReplacement)) return false;
                ++offset;
                continue;
            }
            if (offset + static_cast<size_t>(length) > pending_.size()) {
                if (!ValidUtf8Prefix(pending_, offset, length)) {
                    if (!Emit(kReplacement)) return false;
                    ++offset;
                }
                break;
            }
            if (!ValidUtf8(pending_, offset, length)) {
                if (!Emit(kReplacement)) return false;
                ++offset;
                continue;
            }
            if (!Emit(pending_.substr(offset, static_cast<size_t>(length)))) return false;
            offset += static_cast<size_t>(length);
        }
        pending_.erase(0, offset);
        return true;
    }

    bool Finish(bool discardIncomplete) {
        if (!pending_.empty()) {
            pending_.clear();
            return discardIncomplete || Emit(kReplacement);
        }
        return true;
    }

    const std::string& text() const { return text_; }

private:
    bool Emit(const std::string& piece) {
        if (piece.empty()) return true;
        text_ += piece;
        return !callback_ || callback_(piece);
    }

    std::string pending_;
    std::string text_;
    std::function<bool(const std::string&)> callback_;
};

bool IsInklingTemplate(const std::string& tmplHint) {
    return tmplHint.find("<|message_user|>") != std::string::npos &&
           tmplHint.find("<|content_text|>") != std::string::npos;
}

std::string FormatInklingMessages(const LlamaChatMessages& messages, bool enableThinking, const std::string& mediaMarker) {
    std::ostringstream out;
    bool effortEmitted = false;
    auto emitEffort = [&]() {
        out << "<|message_system|><|content_text|>Thinking effort level: "
            << (enableThinking ? "0.9" : "0")
            << "<|end_message|>";
        effortEmitted = true;
    };
    for (const auto& [role, content] : messages) {
        if (!effortEmitted && role != "system") {
            emitEffort();
        }
        if (role == "system") {
            out << "<|message_system|><|content_text|>" << content << "<|end_message|>";
        } else if (role == "assistant") {
            out << "<|message_model|><|content_text|>" << content
                << "<|end_message|><|content_model_end_sampling|>";
        } else {
            const std::string header = (role == "tool") ? "<|message_tool|>" : "<|message_user|>";
            if (!mediaMarker.empty() && content.find(mediaMarker) != std::string::npos) {
                size_t pos = 0;
                while (pos < content.size()) {
                    const size_t hit = content.find(mediaMarker, pos);
                    if (hit == std::string::npos) {
                        std::string tail = content.substr(pos);
                        while (!tail.empty() && (tail.front() == '\n' || tail.front() == '\r')) tail.erase(0, 1);
                        if (!tail.empty()) {
                            out << header << "<|content_text|>" << tail << "<|end_message|>";
                        }
                        break;
                    }
                    if (hit > pos) {
                        std::string seg = content.substr(pos, hit - pos);
                        while (!seg.empty() && (seg.back() == '\n' || seg.back() == '\r')) seg.pop_back();
                        if (!seg.empty()) {
                            out << header << "<|content_text|>" << seg << "<|end_message|>";
                        }
                    }
                    // mtmd expands <__media__> with img_beg = "<|content_image|>" for PROJECTOR_TYPE_INKLING2V.
                    out << header << mediaMarker << "<|end_message|>";
                    pos = hit + mediaMarker.size();
                    while (pos < content.size() && (content[pos] == '\n' || content[pos] == '\r')) ++pos;
                }
            } else {
                out << header << "<|content_text|>" << content << "<|end_message|>";
            }
        }
    }
    if (!effortEmitted) {
        emitEffort();
    }
    out << "<|message_model|>";
    return out.str();
}

bool IsPaddleOcrTemplate(const std::string& tmpl) {
    return tmpl.find("<|begin_of_sentence|>") != std::string::npos &&
           tmpl.find("Assistant: ") != std::string::npos &&
           tmpl.find("<|IMAGE_PLACEHOLDER|>") != std::string::npos;
}

std::string FormatPaddleOcrMessages(const LlamaChatMessages& messages, const std::string& mediaMarker) {
    std::ostringstream out;
    out << "<|begin_of_sentence|>";
    for (const auto& [role, content] : messages) {
        if (role == "system") {
            if (!content.empty()) out << content << "\n";
        } else if (role == "user") {
            std::string body = content;
            if (!mediaMarker.empty()) {
                // Remove the newline injected between <__media__> and prompt text so mtmd emits
                // `<|IMAGE_START|>...<|IMAGE_END|>OCR:\n` exactly as trained.
                const std::string markerNl = mediaMarker + "\n";
                size_t p = 0;
                while ((p = body.find(markerNl, p)) != std::string::npos) {
                    body.replace(p, markerNl.size(), mediaMarker);
                    p += mediaMarker.size();
                }
            }
            out << "User: " << body << "\n";
        } else {
            out << "Assistant: " << content << "</s>";
        }
    }
    out << "Assistant: ";
    return out.str();
}

std::string FallbackFormatMessages(const LlamaChatMessages& messages, const std::string& tmplHint) {
    std::ostringstream out;
    if (tmplHint.find("<start_of_turn>") != std::string::npos) {
        std::string systemPrefix;
        for (const auto& [role, content] : messages) {
            if (role == "system") {
                systemPrefix = content + "\n\n";
            } else if (role == "user") {
                out << "<start_of_turn>user\n" << systemPrefix << content << "<end_of_turn>\n";
                systemPrefix.clear();
            } else {
                out << "<start_of_turn>model\n" << content << "<end_of_turn>\n";
            }
        }
        out << "<start_of_turn>model\n";
        return out.str();
    }
    if (tmplHint.find("<|start_header_id|>") != std::string::npos) {
        out << "<|begin_of_text|>";
        for (const auto& [role, content] : messages) {
            out << "<|start_header_id|>" << role << "<|end_header_id|>\n\n" << content << "<|eot_id|>";
        }
        out << "<|start_header_id|>assistant<|end_header_id|>\n\n";
        return out.str();
    }
    // Default ChatML format (Qwen, Yi, InternLM, SmolLM, etc.)
    for (const auto& [role, content] : messages) {
        out << "<|im_start|>" << role << "\n" << content << "<|im_end|>\n";
    }
    out << "<|im_start|>assistant\n";
    return out.str();
}

} // namespace

struct LlamaChatSession::Impl {
    llama_model* model = nullptr;
    llama_context* context = nullptr;
    const llama_vocab* vocab = nullptr;
#if defined(OMNI_LLAMA_HAS_MTMD)
    mtmd_context* mtmdCtx = nullptr;
#endif
    std::atomic<bool> hasVision{false};
    std::atomic<int> contextTokens{4096};
    std::atomic<int> trainContextTokens{0};
    int threadCount = 4;
    int kvQuantMode = 0;
    int32_t batchSize = kDefaultBatchSize;
    std::string loadedModelPath;
    std::string activeBackendLabel = "CPU";
    std::string conversationId;
    bool thinking = false;
    std::vector<llama_token> kvTokens;
    std::atomic<bool> cancelled{false};
    std::mutex executionMutex;

    ~Impl() noexcept { Clear(); }

    void Clear() noexcept {
#if defined(OMNI_LLAMA_HAS_MTMD)
        if (mtmd_context* mc = mtmdCtx; mc != nullptr) {
            mtmdCtx = nullptr;
            try {
                mtmd_free(mc);
            } catch (const std::exception& e) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "mtmd_free exception suppressed: %s", e.what());
            } catch (...) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "mtmd_free unknown exception suppressed");
            }
        }
#endif
        hasVision.store(false);
        if (llama_context* ctx = context; ctx != nullptr) {
            context = nullptr;
            try {
                llama_free(ctx);
            } catch (const std::exception& e) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "llama_free exception suppressed: %s", e.what());
            } catch (...) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "llama_free unknown exception suppressed");
            }
        }
        if (llama_model* mdl = model; mdl != nullptr) {
            model = nullptr;
            try {
                llama_model_free(mdl);
            } catch (const std::exception& e) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "llama_model_free exception suppressed: %s", e.what());
            } catch (...) {
                __android_log_print(ANDROID_LOG_WARN, kLogTag, "llama_model_free unknown exception suppressed");
            }
        }
        vocab = nullptr;
        conversationId.clear();
        kvTokens.clear();
    }

    bool IsInklingModel() const {
        if (model == nullptr) return false;
        const char* rawTemplate = llama_model_chat_template(model, nullptr);
        return rawTemplate != nullptr && IsInklingTemplate(std::string(rawTemplate));
    }

    std::pair<std::string, bool> RenderPrompt(const LlamaChatMessages& messages, bool enableThinking) const {
        const char* rawTemplate = llama_model_chat_template(model, nullptr);
        std::string tmplHint = rawTemplate ? std::string(rawTemplate) : std::string();

        if (IsInklingTemplate(tmplHint)) {
            std::string mediaMarker;
#if defined(OMNI_LLAMA_HAS_MTMD)
            mediaMarker = mtmd_default_marker();
#endif
            return {FormatInklingMessages(messages, enableThinking, mediaMarker), false};
        }
        if (IsPaddleOcrTemplate(tmplHint)) {
            std::string mediaMarker;
#if defined(OMNI_LLAMA_HAS_MTMD)
            mediaMarker = mtmd_default_marker();
#endif
            return {FormatPaddleOcrMessages(messages, mediaMarker), false};
        }

        std::vector<llama_chat_message> chat;
        chat.reserve(messages.size());
        for (const auto& msg : messages) {
            chat.push_back(llama_chat_message{msg.first.c_str(), msg.second.c_str()});
        }

        size_t totalChars = 256;
        for (const auto& msg : messages) totalChars += msg.second.size() + 32;
        std::vector<char> buffer(totalChars * 2);

        std::string rendered;
        int32_t needed = llama_chat_apply_template(
            rawTemplate, chat.data(), chat.size(), /*add_ass=*/true,
            buffer.data(), static_cast<int32_t>(buffer.size()));
        if (needed > static_cast<int32_t>(buffer.size())) {
            buffer.resize(static_cast<size_t>(needed) + 1);
            needed = llama_chat_apply_template(
                rawTemplate, chat.data(), chat.size(), /*add_ass=*/true,
                buffer.data(), static_cast<int32_t>(buffer.size()));
        }
        if (needed > 0 && needed <= static_cast<int32_t>(buffer.size())) {
            rendered.assign(buffer.data(), static_cast<size_t>(needed));
        } else {
            rendered = FallbackFormatMessages(messages, tmplHint);
        }

        auto endsWith = [&](const std::string& suffix) {
            return rendered.size() >= suffix.size() &&
                   rendered.compare(rendered.size() - suffix.size(), suffix.size(), suffix) == 0;
        };

        const bool templateHasThink = tmplHint.find("<think>") != std::string::npos ||
                                      tmplHint.find("enable_thinking") != std::string::npos;
        const bool endsWithThinkTag = endsWith("<think>") || endsWith("<think>\n");
        bool promptOpenedThink = false;

        if (templateHasThink || endsWithThinkTag) {
            if (!enableThinking) {
                if (endsWith("<think>")) {
                    rendered += "\n</think>\n\n";
                } else if (endsWith("<think>\n")) {
                    rendered += "</think>\n\n";
                } else if (rendered.rfind("<think>") == std::string::npos ||
                           rendered.rfind("</think>") != std::string::npos) {
                    rendered += "<think>\n\n</think>\n\n";
                }
            } else if (endsWithThinkTag) {
                promptOpenedThink = true;
            }
        }
        return {std::move(rendered), promptOpenedThink};
    }

    std::vector<llama_token> Tokenize(const std::string& text) const {
        if (text.empty() || vocab == nullptr) return {};
        bool addBos = llama_vocab_get_add_bos(vocab);
        if (addBos) {
            const llama_token bos = llama_vocab_bos(vocab);
            if (bos >= 0) {
                char bosBuf[64];
                const int bosLen = llama_token_to_piece(vocab, bos, bosBuf, sizeof(bosBuf), 0, true);
                if (bosLen > 0 && text.size() >= static_cast<size_t>(bosLen) &&
                    text.compare(0, static_cast<size_t>(bosLen), bosBuf, static_cast<size_t>(bosLen)) == 0) {
                    addBos = false;
                }
            }
        }
        const int32_t textLen = static_cast<int32_t>(std::min<size_t>(
            text.size(), static_cast<size_t>(std::numeric_limits<int32_t>::max())));
        int32_t count = llama_tokenize(vocab, text.data(), textLen, nullptr, 0, addBos, /*parse_special=*/true);
        if (count >= 0) return {};
        const int32_t required = -count;
        std::vector<llama_token> tokens(static_cast<size_t>(required));
        const int32_t written = llama_tokenize(vocab, text.data(), textLen, tokens.data(), required, addBos, true);
        if (written < 0) return {};
        tokens.resize(static_cast<size_t>(written));
        return tokens;
    }

    std::string TokenToPiece(llama_token token, bool special = false) const {
        char stackBuf[128];
        int32_t n = llama_token_to_piece(vocab, token, stackBuf, sizeof(stackBuf), 0, special);
        if (n >= 0) {
            return std::string(stackBuf, static_cast<size_t>(n));
        }
        const size_t required = static_cast<size_t>(-n);
        std::string heapBuf(required, '\0');
        n = llama_token_to_piece(vocab, token, heapBuf.data(), static_cast<int32_t>(heapBuf.size()), 0, special);
        if (n < 0) return {};
        heapBuf.resize(static_cast<size_t>(n));
        return heapBuf;
    }

    bool DecodeTokens(const llama_token* tokens, size_t count, int32_t startPos, std::string& error) {
        try {
            const int32_t maxChunk = std::max<int32_t>(32, batchSize);
            BatchGuard guard(maxChunk);
            llama_batch& batch = guard.batch;
            size_t offset = 0;
            while (offset < count) {
                if (cancelled.load()) {
                    return false;
                }
                const size_t chunk = std::min<size_t>(static_cast<size_t>(maxChunk), count - offset);
                batch.n_tokens = static_cast<int32_t>(chunk);
                for (size_t i = 0; i < chunk; ++i) {
                    batch.token[i] = tokens[offset + i];
                    batch.pos[i] = startPos + static_cast<int32_t>(offset + i);
                    batch.n_seq_id[i] = 1;
                    batch.seq_id[i][0] = 0;
                    batch.logits[i] = (offset + i == count - 1) ? 1 : 0;
                }
                const int status = llama_decode(context, batch);
                if (cancelled.load()) {
                    return false;
                }
                if (status != 0) {
                    const std::string detail = TakeLastNativeError();
                    error = "GGUF 推理前向计算失败（状态码 " + std::to_string(status) + "）" +
                            (detail.empty() ? "" : ("：" + detail));
                    return false;
                }
                offset += chunk;
            }
            return true;
        } catch (const std::exception& e) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "DecodeTokens exception: %s", e.what());
            error = std::string("GGUF 后端计算异常：") + e.what();
            return false;
        } catch (...) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag, "DecodeTokens unknown native exception");
            error = "GGUF 后端发生未知计算异常";
            return false;
        }
    }
};

void LlamaChatSession::SetKernelCacheDir(const std::string& cacheDir) {
    if (cacheDir.empty()) return;
    std::error_code ec;
    std::filesystem::create_directories(cacheDir, ec);
    setenv("GGML_OPENCL_KERNEL_CACHE_DIR", cacheDir.c_str(), 1);
}

void LlamaChatSession::SetKvCacheDir(const std::string& cacheDir) {
    if (cacheDir.empty()) return;
    std::error_code ec;
    std::filesystem::create_directories(cacheDir, ec);
    std::lock_guard<std::mutex> lock(gKvCacheDirMutex);
    gKvCacheDir = cacheDir;
}

void LlamaChatSession::ConfigureHexagon(const std::string& skelDir, const std::string& powerMode) {
    if (!skelDir.empty()) {
        std::error_code ec;
        std::filesystem::create_directories(skelDir, ec);
        const std::string adspPath = skelDir + ";/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp";
        setenv("ADSP_LIBRARY_PATH", adspPath.c_str(), 1);
        setenv("DSP_LIBRARY_PATH", adspPath.c_str(), 1);
    }
    if (!powerMode.empty()) {
        setenv("GGML_HEXAGON_POWER_MODE", powerMode.c_str(), 1);
    }
    // Enable up to 4 virtual HTP sessions on Snapdragon v75+ (v73/older automatically clamp to 1 in ggml-hexagon).
    // Layer-splitting across 4 virtual sessions expands total cDSP IOVA capacity from ~3.1 GiB to ~12 GiB.
    setenv("GGML_HEXAGON_DEVICES", "4", 0);
}

BackendCapabilities LlamaChatSession::ProbeBackends() {
    BackendCapabilities caps;
#if defined(OMNI_LLAMA_HAS_KLEIDIAI)
    caps.hasKleidiAi = true;
#endif
#if defined(OMNI_LLAMA_HAS_HEXAGON)
    caps.hasHexagonCompiled = true;
#endif
    caps.recommendedThreads = DetectRecommendedPerfThreads();
    caps.hasHexagonFastRpc = ProbeHexagonFastRpcAvailable();
    try {
        EnsureLlamaRuntimeInitialized();
        if (ggml_backend_dev_t vk = FindBackendDevice(GgufBackendPref::Vulkan)) {
            caps.hasVulkan = true;
            caps.vulkanName = DeviceDisplayLabel(vk, "Vulkan GPU");
        }
        if (ggml_backend_dev_t cl = FindBackendDevice(GgufBackendPref::OpenCl)) {
            caps.hasOpenCl = true;
            caps.openClName = DeviceDisplayLabel(cl, "OpenCL GPU");
        }
        if (FindBackendDevice(GgufBackendPref::HexagonNpu) != nullptr) {
            caps.hasHexagonRuntime = true;
        }
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Backend probe exception: %s", e.what());
    } catch (...) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Backend probe unknown exception");
    }
    return caps;
}

std::string LlamaChatSession::RuntimeGpuDeviceName() {
    const auto caps = ProbeBackends();
    if (caps.hasVulkan) return caps.vulkanName;
    if (caps.hasOpenCl) return caps.openClName;
    return {};
}

bool LlamaChatSession::HasRuntimeGpuDevice() {
    const auto caps = ProbeBackends();
    return caps.hasVulkan || caps.hasOpenCl || caps.hasHexagonRuntime;
}

LlamaChatSession::LlamaChatSession() : impl_(std::make_unique<Impl>()) {}
LlamaChatSession::~LlamaChatSession() {
    Cancel();
    std::lock_guard<std::mutex> lock(impl_->executionMutex);
    impl_->Clear();
}

bool LlamaChatSession::Load(const std::string& modelPath, int threadCount, int contextTokens, std::string& error,
                            int kvQuantMode, int backendPrefRaw, const std::string& mmprojPath) {
    std::lock_guard<std::mutex> lock(impl_->executionMutex);
    impl_->cancelled.store(false);
    error.clear();
    if (threadCount < 1 || threadCount > 16 || contextTokens < 512 || contextTokens > 131072) {
        error = "推理线程或上下文预算无效（支持 512–131072 tokens）";
        return false;
    }
    std::error_code ec;
    if (!std::filesystem::is_regular_file(modelPath, ec) || ec) {
        error = "GGUF 模型文件不存在";
        return false;
    }
    try {
        ClearLastNativeError();
        impl_->Clear();
        EnsureLlamaRuntimeInitialized();

        const auto pref = (backendPrefRaw >= 0 && backendPrefRaw <= 4)
            ? static_cast<GgufBackendPref>(backendPrefRaw)
            : GgufBackendPref::Auto;

        const uint64_t modelFileBytes = std::filesystem::file_size(modelPath, ec);
        auto modelParams = llama_model_default_params();
        std::vector<ggml_backend_dev_t> selectedDevs;
        bool offloadActive = false;
        std::string backendLabel =
#if defined(OMNI_LLAMA_HAS_KLEIDIAI)
            "CPU · KleidiAI";
#else
            "CPU";
#endif

        if (pref == GgufBackendPref::Vulkan || pref == GgufBackendPref::OpenCl || pref == GgufBackendPref::HexagonNpu) {
            auto matched = CollectBackendDevices(pref);
            if (matched.empty()) {
                if (pref == GgufBackendPref::HexagonNpu) {
                    error = ProbeHexagonFastRpcAvailable()
                        ? "当前公开版未内嵌高通 Hexagon HTP 算子库（需 Hexagon SDK 实验构建）"
                        : "当前设备未检测到高通 Hexagon HTP NPU";
                } else if (pref == GgufBackendPref::Vulkan) {
                    error = "当前设备未检测到可用的 Vulkan GPU 后端";
                } else {
                    error = "当前设备未检测到可用的 OpenCL GPU 后端";
                }
                return false;
            }
            if (pref == GgufBackendPref::HexagonNpu) {
                const size_t availSessions = std::min(matched.size(), kMaxHexagonSessions);
                const uint64_t maxSafeBytes = static_cast<uint64_t>(availSessions) * kHexagonMaxBytesPerSession;
                if (!ec && modelFileBytes > maxSafeBytes) {
                    error = "模型体积超过当前 Hexagon NPU 虚拟会话容量上限（" +
                            std::to_string(availSessions) + " 会话），将自动回退 CPU 运行";
                    return false;
                }
                size_t neededSessions = 1;
                if (!ec && modelFileBytes > kHexagonSafeBytesPerSession) {
                    neededSessions = static_cast<size_t>(
                        (modelFileBytes + kHexagonSafeBytesPerSession - 1) / kHexagonSafeBytesPerSession);
                    neededSessions = std::clamp<size_t>(neededSessions, 1, availSessions);
                }
                for (size_t i = 0; i < neededSessions; ++i) {
                    selectedDevs.push_back(matched[i]);
                }
                selectedDevs.push_back(nullptr);
                modelParams.devices = selectedDevs.data();
                modelParams.split_mode = neededSessions > 1 ? LLAMA_SPLIT_MODE_LAYER : LLAMA_SPLIT_MODE_NONE;
                modelParams.n_gpu_layers = -1;
                offloadActive = true;
                backendLabel = "Hexagon HTP · " + DeviceDisplayLabel(matched.front(), "Hexagon") +
                               (neededSessions > 1 ? (" (" + std::to_string(neededSessions) + "×会话)") : "");
            } else {
                selectedDevs.push_back(matched.front());
                selectedDevs.push_back(nullptr);
                modelParams.devices = selectedDevs.data();
                modelParams.n_gpu_layers = -1;
                offloadActive = true;
                const char* prefix = (pref == GgufBackendPref::Vulkan) ? "Vulkan" : "OpenCL";
                backendLabel = std::string(prefix) + " · " + DeviceDisplayLabel(matched.front(), prefix);
            }
        } else {
            // Auto & Cpu: run on CPU (KleidiAI + FP16) which delivers the highest decode stability
            // and lowest driver-fault risk across Snapdragon/Dimensity/Exynos quantizations.
            modelParams.n_gpu_layers = 0;
            offloadActive = false;
        }

        modelParams.load_mode = LLAMA_LOAD_MODE_MMAP;
        modelParams.progress_callback = [](float, void* data) -> bool {
            return !static_cast<std::atomic<bool>*>(data)->load();
        };
        modelParams.progress_callback_user_data = &impl_->cancelled;

        impl_->model = llama_model_load_from_file(modelPath.c_str(), modelParams);
        if (impl_->model == nullptr) {
            if (impl_->cancelled.load()) {
                error = "模型加载已取消";
            } else {
                const std::string detail = TakeLastNativeError();
                error = "GGUF 模型加载失败" +
                        (detail.empty() ? "，请检查模型文件完整性和可用内存" : ("：" + detail));
            }
            return false;
        }
        impl_->vocab = llama_model_get_vocab(impl_->model);
        if (impl_->vocab == nullptr) {
            error = "GGUF 词表无效";
            impl_->Clear();
            return false;
        }

        const int trainCtx = llama_model_n_ctx_train(impl_->model);
        impl_->trainContextTokens = trainCtx;
        int effectiveCtx = trainCtx > 0 ? std::min(contextTokens, std::max(512, trainCtx)) : contextTokens;

        const int perfThreads = DetectRecommendedPerfThreads();
        // Use performance core count for batched prompt prefill (pp) even when decode uses fewer threads.
        const int batchThreads = std::clamp(std::max(threadCount, perfThreads), 2, 8);

        auto tryInitContext = [&](int ctxLen, int kvMode, int32_t batchLen) -> llama_context* {
            auto cp = llama_context_default_params();
            cp.n_ctx = static_cast<uint32_t>(ctxLen);
            cp.n_batch = static_cast<uint32_t>(batchLen);
            cp.n_ubatch = static_cast<uint32_t>(batchLen);
            cp.n_threads = threadCount;
            cp.n_threads_batch = batchThreads;
            cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
            if (kvMode == 1) {
                cp.type_k = GGML_TYPE_Q8_0;
                cp.type_v = GGML_TYPE_Q8_0;
            } else if (kvMode == 2) {
                cp.type_k = GGML_TYPE_Q4_0;
                cp.type_v = GGML_TYPE_Q4_0;
            }
            cp.offload_kqv = offloadActive;
            cp.op_offload = offloadActive;
            cp.abort_callback = [](void* data) -> bool {
                return static_cast<std::atomic<bool>*>(data)->load();
            };
            cp.abort_callback_data = &impl_->cancelled;
            return llama_init_from_model(impl_->model, cp);
        };

        int actualKvMode = kvQuantMode;
        int32_t actualBatch = kDefaultBatchSize;
        ClearLastNativeError();
        impl_->context = tryInitContext(effectiveCtx, actualKvMode, actualBatch);

        // Some hybrid/SSM architectures reject quantized KV cache; retry cleanly with F16 first.
        if (impl_->context == nullptr && actualKvMode != 0) {
            actualKvMode = 0;
            impl_->context = tryInitContext(effectiveCtx, 0, actualBatch);
        }
        // On memory-constrained phones or large-vocab models (e.g. 130K vocab MiniCPM5),
        // automatically try Q8_0 KV cache and compact batch size (256) before giving up.
        if (impl_->context == nullptr && kvQuantMode == 0) {
            actualKvMode = 1;
            impl_->context = tryInitContext(effectiveCtx, 1, actualBatch);
        }
        if (impl_->context == nullptr) {
            actualBatch = kCompactBatchSize;
            impl_->context = tryInitContext(effectiveCtx, actualKvMode, actualBatch);
            if (impl_->context == nullptr && actualKvMode != 0) {
                actualKvMode = 0;
                impl_->context = tryInitContext(effectiveCtx, 0, actualBatch);
            }
        }
        // Progressive context step-down so large default context budgets never falsely block small models.
        if (impl_->context == nullptr && effectiveCtx > 512) {
            const int stepCandidates[] = {
                std::min(effectiveCtx / 2, 8192),
                4096,
                2048,
                1024,
                512
            };
            for (int candidate : stepCandidates) {
                if (candidate >= effectiveCtx || candidate < 512) continue;
                int tryKv = (kvQuantMode == 0) ? 1 : kvQuantMode;
                impl_->context = tryInitContext(candidate, tryKv, kCompactBatchSize);
                if (impl_->context == nullptr && tryKv != 0) {
                    tryKv = 0;
                    impl_->context = tryInitContext(candidate, 0, kCompactBatchSize);
                }
                if (impl_->context != nullptr) {
                    __android_log_print(ANDROID_LOG_WARN, kLogTag,
                                        "Auto-adjusted context %d -> %d (kv=%d, batch=%d) to fit available RAM",
                                        effectiveCtx, candidate, tryKv, kCompactBatchSize);
                    effectiveCtx = candidate;
                    actualKvMode = tryKv;
                    actualBatch = kCompactBatchSize;
                    break;
                }
            }
        }
        if (impl_->context == nullptr) {
            const std::string detail = TakeLastNativeError();
            error = "无法创建 " + std::to_string(effectiveCtx) + " token 推理上下文" +
                    (detail.empty() ? "（可用内存不足或架构不兼容）" : ("：" + detail));
            impl_->Clear();
            return false;
        }
        llama_set_causal_attn(impl_->context, true);
        impl_->contextTokens = effectiveCtx;
        impl_->threadCount = threadCount;
        impl_->kvQuantMode = actualKvMode;
        impl_->batchSize = actualBatch;
        impl_->loadedModelPath = modelPath;
        impl_->activeBackendLabel = backendLabel;
#if defined(OMNI_LLAMA_HAS_MTMD)
        if (!mmprojPath.empty()) {
            std::error_code mmEc;
            if (std::filesystem::is_regular_file(mmprojPath, mmEc) && !mmEc) {
                mtmd_helper_log_set(LlamaAndroidLog, nullptr);
                auto mparams = mtmd_context_params_default();
                mparams.use_gpu = offloadActive;
                mparams.device = (offloadActive && !selectedDevs.empty()) ? selectedDevs.front() : nullptr;
                mparams.n_threads = batchThreads;
                mparams.print_timings = false;
                mparams.warmup = false;
                mparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
                impl_->mtmdCtx = mtmd_init_from_file(mmprojPath.c_str(), impl_->model, mparams);
                if (impl_->mtmdCtx == nullptr && offloadActive) {
                    __android_log_print(ANDROID_LOG_WARN, kLogTag,
                                        "mtmd GPU init failed for %s; retrying on CPU", mmprojPath.c_str());
                    mparams.use_gpu = false;
                    mparams.device = nullptr;
                    impl_->mtmdCtx = mtmd_init_from_file(mmprojPath.c_str(), impl_->model, mparams);
                }
                if (impl_->mtmdCtx != nullptr) {
                    const bool supportsVision = mtmd_support_vision(impl_->mtmdCtx);
                    impl_->hasVision.store(supportsVision);
                    __android_log_print(ANDROID_LOG_INFO, kLogTag,
                                        "Loaded mtmd projector (%s) supportsVision=%d",
                                        mmprojPath.c_str(), supportsVision ? 1 : 0);
                } else {
                    __android_log_print(ANDROID_LOG_WARN, kLogTag,
                                        "Failed to initialize mtmd projector: %s", mmprojPath.c_str());
                }
            }
        }
#endif
        __android_log_print(ANDROID_LOG_INFO, kLogTag,
                            "Loaded GGUF model on [%s] n_ctx=%d kv=%d batch=%d threads=%d batch_threads=%d vision=%d",
                            backendLabel.c_str(), effectiveCtx, actualKvMode, actualBatch, threadCount, batchThreads,
                            impl_->hasVision.load() ? 1 : 0);
        return true;
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Load exception: %s", e.what());
        impl_->Clear();
        error = std::string("GGUF 模型加载异常：") + e.what();
        return false;
    } catch (...) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Load unknown native exception");
        impl_->Clear();
        error = "GGUF 模型加载发生未知异常";
        return false;
    }
}

int LlamaChatSession::EffectiveContextTokens() const {
    return impl_->contextTokens.load(std::memory_order_relaxed);
}

int LlamaChatSession::ModelTrainContextTokens() const {
    return impl_->trainContextTokens.load(std::memory_order_relaxed);
}

bool LlamaChatSession::HasVisionLoaded() const {
    return impl_->hasVision.load(std::memory_order_relaxed);
}

std::string LlamaChatSession::ActiveBackendLabel() const {
    std::lock_guard<std::mutex> lock(impl_->executionMutex);
    return impl_->activeBackendLabel;
}

LlamaChatResult LlamaChatSession::Generate(
    const LlamaChatRequest& request,
    const std::function<bool(const std::string&)>& onToken) {
    std::lock_guard<std::mutex> lock(impl_->executionMutex);
    impl_->cancelled.store(false);
    ClearLastNativeError();
    LlamaChatResult result;
    if (impl_->model == nullptr || impl_->context == nullptr || impl_->vocab == nullptr) {
        result.error = "GGUF 模型尚未加载";
        return result;
    }
    if (request.messages.size() < 2 || request.messages.size() > 1002 ||
        request.conversationId.empty() || request.messages.front().first != "system" ||
        request.messages.back().first != "user") {
        result.error = "对话必须以 system 开始，并以 user 消息结束";
        return result;
    }
    if (request.maxNewTokens < 1 || request.maxNewTokens >= impl_->contextTokens) {
        result.error = "输出长度必须小于上下文预算";
        return result;
    }

    auto* memory = llama_get_memory(impl_->context);
    bool promptOpenedThink = false;
    bool isVisionTurn = !request.imagePaths.empty();
    int32_t currentPos = 0;

    if (isVisionTurn) {
#if defined(OMNI_LLAMA_HAS_MTMD)
        if (impl_->mtmdCtx == nullptr || !impl_->hasVision.load()) {
            result.error = "当前模型未绑定视觉投影文件（mmproj），请先在模型页导入或绑定配套的 mmproj*.gguf";
            return result;
        }
        mtmd::bitmaps bitmaps;
        auto initOpt = mtmd_helper_init_opt_default();
        for (const auto& imgPath : request.imagePaths) {
            auto wrapped = mtmd_helper_bitmap_init_from_file(impl_->mtmdCtx, imgPath.c_str(), false, initOpt);
            if (wrapped.bitmap == nullptr) {
                result.error = "无法读取所选图片（支持 JPG / PNG / BMP 格式）";
                return result;
            }
            bitmaps.entries.emplace_back(wrapped.bitmap);
        }
        const std::string marker = mtmd_default_marker();
        LlamaChatMessages history = request.messages;
        {
            // Ensure the final user message contains one <__media__> marker per attached image.
            std::string& lastUser = history.back().second;
            size_t found = 0;
            size_t pos = 0;
            while ((pos = lastUser.find(marker, pos)) != std::string::npos) {
                ++found;
                pos += marker.size();
            }
            if (found < bitmaps.entries.size()) {
                std::string prefix;
                for (size_t i = found; i < bitmaps.entries.size(); ++i) {
                    prefix += marker;
                    prefix += '\n';
                }
                lastUser = prefix + lastUser;
            }
        }
        auto bitmapPtrs = bitmaps.c_ptr();
        auto tokenizeVision = [&](const LlamaChatMessages& msgs, mtmd::input_chunks& outChunks,
                                  bool& outOpenedThink) -> int32_t {
            auto rendered = impl_->RenderPrompt(msgs, request.thinking);
            outOpenedThink = rendered.second;
            bool addBos = llama_vocab_get_add_bos(impl_->vocab);
            if (addBos) {
                const llama_token bos = llama_vocab_bos(impl_->vocab);
                if (bos >= 0) {
                    char bosBuf[64];
                    const int bosLen = llama_token_to_piece(impl_->vocab, bos, bosBuf, sizeof(bosBuf), 0, true);
                    if (bosLen > 0 && rendered.first.size() >= static_cast<size_t>(bosLen) &&
                        rendered.first.compare(0, static_cast<size_t>(bosLen), bosBuf, static_cast<size_t>(bosLen)) == 0) {
                        addBos = false;
                    }
                }
            }
            mtmd_input_text inpText;
            inpText.text = rendered.first.c_str();
            inpText.text_len = rendered.first.size();
            inpText.add_special = addBos;
            inpText.parse_special = true;
            outChunks.ptr.reset(mtmd_input_chunks_init());
            return mtmd_tokenize(impl_->mtmdCtx, outChunks.ptr.get(), &inpText,
                                 bitmapPtrs.data(), bitmapPtrs.size());
        };

        mtmd::input_chunks chunks;
        int32_t tokRc = tokenizeVision(history, chunks, promptOpenedThink);
        while (tokRc == 0 &&
               static_cast<int>(mtmd_helper_get_n_tokens(chunks.ptr.get())) + request.maxNewTokens > impl_->contextTokens &&
               history.size() > 2) {
            size_t count = 1;
            if (history.size() > 3 && history[1].first == "user" && history[2].first == "assistant") count = 2;
            history.erase(history.begin() + 1, history.begin() + 1 + count);
            result.droppedMessages += static_cast<int>(count);
            tokRc = tokenizeVision(history, chunks, promptOpenedThink);
        }
        if (tokRc != 0 || chunks.ptr == nullptr) {
            result.error = "多模态图文输入编码失败（错误码 " + std::to_string(tokRc) + "）";
            return result;
        }
        const size_t totalVisionTokens = mtmd_helper_get_n_tokens(chunks.ptr.get());
        if (static_cast<int>(totalVisionTokens) + request.maxNewTokens > impl_->contextTokens) {
            result.error = "图文输入超过当前上下文预算，请在设置中调大上下文窗口或缩短历史对话";
            return result;
        }
        result.promptTokens = static_cast<int>(totalVisionTokens);

        llama_memory_clear(memory, true);
        impl_->kvTokens.clear();
        impl_->conversationId = request.conversationId;
        impl_->thinking = request.thinking;

        const int64_t prefillStart = NowUs();
        llama_pos newNPast = 0;
        int32_t evalRc = -1;
        try {
            evalRc = mtmd_helper_eval_chunks(
                impl_->mtmdCtx, impl_->context, chunks.ptr.get(),
                /*n_past=*/0, /*seq_id=*/0, /*n_batch=*/impl_->batchSize,
                /*logits_last=*/true, &newNPast);
        } catch (const std::exception& e) {
            result.finish = LlamaChatFinish::Error;
            result.error = std::string("视觉编码计算异常：") + e.what();
            return result;
        } catch (...) {
            result.finish = LlamaChatFinish::Error;
            result.error = "视觉编码发生未知计算异常";
            return result;
        }
        if (impl_->cancelled.load()) {
            result.finish = LlamaChatFinish::Cancelled;
            return result;
        }
        if (evalRc != 0) {
            result.finish = LlamaChatFinish::Error;
            result.error = "多模态视觉前向计算失败（状态码 " + std::to_string(evalRc) + "）";
            return result;
        }
        llama_set_causal_attn(impl_->context, true);
        result.prefillUs = std::max<int64_t>(0, NowUs() - prefillStart);
        currentPos = static_cast<int32_t>(newNPast);
#else
        result.error = "当前构建未启用多模态视觉支持（mtmd）";
        return result;
#endif
    } else {
        LlamaChatMessages history = request.messages;
        auto [prompt, openedThink] = impl_->RenderPrompt(history, request.thinking);
        promptOpenedThink = openedThink;
        std::vector<llama_token> promptTokens = impl_->Tokenize(prompt);
        while (static_cast<int>(promptTokens.size()) + request.maxNewTokens > impl_->contextTokens && history.size() > 2) {
            size_t count = 1;
            if (history.size() > 3 && history[1].first == "user" && history[2].first == "assistant") count = 2;
            history.erase(history.begin() + 1, history.begin() + 1 + count);
            result.droppedMessages += static_cast<int>(count);
            auto rerendered = impl_->RenderPrompt(history, request.thinking);
            prompt = std::move(rerendered.first);
            promptOpenedThink = rerendered.second;
            promptTokens = impl_->Tokenize(prompt);
        }
        if (promptTokens.empty()) {
            result.error = "对话输入分词失败";
            return result;
        }
        if (static_cast<int>(promptTokens.size()) + request.maxNewTokens > impl_->contextTokens) {
            result.error = "当前输入超过上下文预算，请缩短输入或新建会话";
            return result;
        }
        result.promptTokens = static_cast<int>(promptTokens.size());

        size_t common = 0;
        const std::string kvDir = GetKvCacheDir();
        const std::string kvKey = Fnv1aHex64(
            impl_->loadedModelPath + "|" + std::to_string(impl_->contextTokens.load()) + "|" +
            std::to_string(impl_->kvQuantMode) + "|" + request.conversationId + "|" + (request.thinking ? "1" : "0"));
        const std::string kvFilePath = kvDir.empty() ? std::string() : (kvDir + "/" + kvKey + ".kv");

        if (impl_->conversationId == request.conversationId && impl_->thinking == request.thinking) {
            while (common < impl_->kvTokens.size() &&
                   common + 1 < promptTokens.size() &&
                   impl_->kvTokens[common] == promptTokens[common]) {
                ++common;
            }
        } else {
            impl_->conversationId = request.conversationId;
            impl_->thinking = request.thinking;
            impl_->kvTokens.clear();
            // Try restoring persisted session KV cache snapshot on cold restart or conversation switch.
            if (!kvFilePath.empty()) {
                std::error_code fEc;
                if (std::filesystem::is_regular_file(kvFilePath, fEc) && !fEc &&
                    std::filesystem::file_size(kvFilePath, fEc) <= 96ULL * 1024 * 1024) {
                    llama_memory_clear(memory, true);
                    std::vector<llama_token> restored(static_cast<size_t>(impl_->contextTokens.load()));
                    size_t nRestored = 0;
                    const size_t readBytes = llama_state_seq_load_file(
                        impl_->context, kvFilePath.c_str(), 0, restored.data(), restored.size(), &nRestored);
                    if (readBytes > 0 && nRestored > 0 && nRestored <= restored.size()) {
                        restored.resize(nRestored);
                        impl_->kvTokens = std::move(restored);
                        while (common < impl_->kvTokens.size() &&
                               common + 1 < promptTokens.size() &&
                               impl_->kvTokens[common] == promptTokens[common]) {
                            ++common;
                        }
                        if (common > 0) {
                            __android_log_print(ANDROID_LOG_INFO, kLogTag,
                                                "Restored disk KV cache: reused %zu/%zu prompt tokens",
                                                common, promptTokens.size());
                        }
                    }
                }
            }
        }

        if (common == 0) {
            llama_memory_clear(memory, true);
            impl_->kvTokens.clear();
        } else if (common < impl_->kvTokens.size()) {
            if (!llama_memory_seq_rm(memory, 0, static_cast<llama_pos>(common), -1)) {
                // Recurrent / hybrid SSM models may reject partial KV eviction; clear cleanly.
                llama_memory_clear(memory, true);
                impl_->kvTokens.clear();
                common = 0;
            } else {
                impl_->kvTokens.resize(common);
            }
        }

        const int64_t prefillStart = NowUs();
        std::string decodeError;
        if (!impl_->DecodeTokens(promptTokens.data() + common, promptTokens.size() - common,
                                 static_cast<int32_t>(common), decodeError)) {
            if (impl_->cancelled.load()) {
                result.finish = LlamaChatFinish::Cancelled;
            } else {
                result.finish = LlamaChatFinish::Error;
                result.error = decodeError;
            }
            impl_->kvTokens.clear();
            return result;
        }
        result.prefillUs = std::max<int64_t>(0, NowUs() - prefillStart);
        impl_->kvTokens = promptTokens;
        currentPos = static_cast<int32_t>(promptTokens.size());
    }

    auto chainParams = llama_sampler_chain_default_params();
    SamplerGuard samplerGuard(llama_sampler_chain_init(chainParams));
    llama_sampler* sampler = samplerGuard.sampler;
    const float clampedTemp = std::clamp(request.temperature, 0.0f, 2.0f);
    const float clampedTopP = std::clamp(request.topP, 0.05f, 1.0f);
    const int clampedTopK = std::clamp(request.topK, 1, 200);
    const float clampedPenalty = std::clamp(request.repeatPenalty, 1.0f, 2.0f);
    if (clampedTemp <= 0.01f) {
        if (clampedPenalty > 1.001f) {
            llama_sampler_chain_add(sampler, llama_sampler_init_penalties(
                llama_vocab_n_tokens(impl_->vocab), 64, clampedPenalty, 0.0f, 0.0f));
        }
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_top_k(clampedTopK));
        llama_sampler_chain_add(sampler, llama_sampler_init_top_p(clampedTopP, 1));
        llama_sampler_chain_add(sampler, llama_sampler_init_min_p(0.05f, 1));
        if (clampedPenalty > 1.001f) {
            llama_sampler_chain_add(sampler, llama_sampler_init_penalties(
                llama_vocab_n_tokens(impl_->vocab), 64, clampedPenalty, 0.0f, 0.0f));
        }
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(clampedTemp));
        const uint32_t seed = static_cast<uint32_t>(
            std::chrono::high_resolution_clock::now().time_since_epoch().count() & 0xFFFFFFFFu);
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(seed));
    }

    Utf8Emitter emitter(onToken);
    if (promptOpenedThink) {
        constexpr char kOpenThink[] = "<think>\n";
        emitter.Feed(kOpenThink, sizeof(kOpenThink) - 1);
    }
    bool stoppedByCallback = false;
    bool hitEog = false;
    int generated = 0;
    const int64_t decodeStart = NowUs();
    std::string decodeError;

    constexpr const char* kStopMarkers[] = {
        "<|im_end|>", "<|eot_id|>", "<end_of_turn>", "<|endoftext|>", "<|end|>", "</s>",
        "<|content_model_end_sampling|>"
    };
    const bool isInklingModel = impl_->IsInklingModel();
    bool inInklingThink = false;

    try {
        while (!impl_->cancelled.load() && generated < request.maxNewTokens && currentPos < impl_->contextTokens) {
            const llama_token nextToken = llama_sampler_sample(sampler, impl_->context, -1);
            if (llama_vocab_is_eog(impl_->vocab, nextToken)) {
                hitEog = true;
                break;
            }
            const std::string specialPiece = impl_->TokenToPiece(nextToken, /*special=*/true);
            bool hitStopText = false;
            for (const char* marker : kStopMarkers) {
                if (specialPiece == marker) {
                    hitStopText = true;
                    break;
                }
            }
            if (hitStopText) {
                hitEog = true;
                break;
            }
            std::string piece;
            if (isInklingModel) {
                if (specialPiece == "<|content_thinking|>") {
                    if (!inInklingThink) {
                        inInklingThink = true;
                        piece = "<think>\n";
                    }
                } else if (specialPiece == "<|end_message|>") {
                    if (inInklingThink) {
                        inInklingThink = false;
                        piece = "\n</think>\n\n";
                    }
                } else if (specialPiece == "<|message_model|>" || specialPiece == "<|content_text|>") {
                    // Structural Inkling block header; suppress from visible output.
                } else {
                    piece = impl_->TokenToPiece(nextToken, /*special=*/false);
                }
            } else {
                piece = (specialPiece == "<think>" || specialPiece == "</think>")
                    ? specialPiece
                    : impl_->TokenToPiece(nextToken, /*special=*/false);
            }
            if (!piece.empty()) {
                if (!emitter.Feed(piece.data(), piece.size())) {
                    stoppedByCallback = true;
                    impl_->cancelled.store(true);
                    break;
                }
            }
            ++generated;
            // Stop BEFORE pushing to kvTokens if we won't decode this final token into KV memory,
            // keeping impl_->kvTokens strictly identical to the tokens actually stored in the KV cache.
            if (generated >= request.maxNewTokens || currentPos + 1 >= impl_->contextTokens) break;

            if (!impl_->DecodeTokens(&nextToken, 1, currentPos, decodeError)) {
                if (!impl_->cancelled.load()) {
                    result.error = decodeError;
                }
                break;
            }
            if (!isVisionTurn) {
                impl_->kvTokens.push_back(nextToken);
            }
            ++currentPos;
        }
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Generate exception: %s", e.what());
        result.error = std::string("GGUF 生成异常：") + e.what();
    } catch (...) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Generate unknown native exception");
        result.error = "GGUF 生成发生未知异常";
    }

    result.decodeUs = std::max<int64_t>(0, NowUs() - decodeStart);

    emitter.Finish(impl_->cancelled.load() || stoppedByCallback);
    result.text = emitter.text();
    result.generatedTokens = generated;

    if (!result.error.empty()) {
        result.finish = LlamaChatFinish::Error;
        impl_->kvTokens.clear();
    } else if (impl_->cancelled.load() || stoppedByCallback) {
        result.finish = LlamaChatFinish::Cancelled;
        impl_->kvTokens.clear();
    } else if (hitEog) {
        result.finish = LlamaChatFinish::Finished;
    } else {
        result.finish = LlamaChatFinish::MaxTokens;
    }

    // Persist bounded session KV snapshot after clean non-vision turns so switching chats or restarting
    // skips re-prefilling the system prompt and prior turns.
    if (!isVisionTurn &&
        (result.finish == LlamaChatFinish::Finished || result.finish == LlamaChatFinish::MaxTokens) &&
        impl_->kvTokens.size() >= 64 && impl_->kvTokens.size() <= static_cast<size_t>(impl_->contextTokens.load())) {
        const std::string kvDir = GetKvCacheDir();
        if (!kvDir.empty()) {
            const std::string kvKey = Fnv1aHex64(
                impl_->loadedModelPath + "|" + std::to_string(impl_->contextTokens.load()) + "|" +
                std::to_string(impl_->kvQuantMode) + "|" + request.conversationId + "|" + (request.thinking ? "1" : "0"));
            const std::string kvPath = kvDir + "/" + kvKey + ".kv";
            const std::string tmpPath = kvPath + ".tmp";
            const size_t written = llama_state_seq_save_file(
                impl_->context, tmpPath.c_str(), 0, impl_->kvTokens.data(), impl_->kvTokens.size());
            std::error_code ec;
            if (written > 0 && written <= 96ULL * 1024 * 1024) {
                std::filesystem::rename(tmpPath, kvPath, ec);
                if (ec) std::filesystem::remove(tmpPath, ec);
                PruneKvCacheDir(kvDir);
            } else {
                std::filesystem::remove(tmpPath, ec);
            }
        }
    }
    return result;
}

void LlamaChatSession::Cancel() {
    impl_->cancelled.store(true);
}

void LlamaChatSession::Reset() {
    std::lock_guard<std::mutex> lock(impl_->executionMutex);
    if (impl_->context != nullptr) {
        llama_memory_clear(llama_get_memory(impl_->context), true);
    }
    impl_->kvTokens.clear();
    impl_->conversationId.clear();
}

} // namespace omni
