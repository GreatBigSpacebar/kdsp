package kdsp.codegen

import kdsp.core.PluginGraph
import kdsp.core.Signal

/**
 * Generates C++17 CLAP plugin source code and CMakeLists.txt from a validated [PluginGraph].
 */
object CppGenerator {

    fun sanitizeIdentifier(name: String): String {
        val cleaned = name.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        return if (cleaned.isEmpty() || cleaned[0].isDigit()) "kdsp_$cleaned" else cleaned
    }

    fun generatePluginCpp(graph: PluginGraph): String {
        val validated = graph.validate()
        val className = "${sanitizeIdentifier(validated.name)}Plugin"
        val paramIndexByKey = validated.parameters.withIndex().associate { (i, p) -> p.key to i }

        var lowpassCount = 0
        var delayCount = 0
        val lowpassIndex = mutableMapOf<Signal.Lowpass, Int>()
        val delayIndex = mutableMapOf<Signal.Delay, Int>()
        val delayTimesMs = mutableListOf<Float>()

        fun scan(node: Signal) {
            when (node) {
                Signal.Input, is Signal.Const, is Signal.Param -> Unit
                is Signal.Add -> {
                    scan(node.left)
                    scan(node.right)
                }
                is Signal.Multiply -> {
                    scan(node.left)
                    scan(node.right)
                }
                is Signal.Gain -> {
                    scan(node.input)
                    scan(node.amount)
                }
                is Signal.Mix -> {
                    scan(node.dry)
                    scan(node.wet)
                    scan(node.amount)
                }
                is Signal.Clip -> scan(node.input)
                is Signal.Lowpass -> {
                    scan(node.input)
                    scan(node.cutoff)
                    if (node !in lowpassIndex) lowpassIndex[node] = lowpassCount++
                }
                is Signal.Delay -> {
                    scan(node.input)
                    scan(node.feedback)
                    if (node !in delayIndex) {
                        delayIndex[node] = delayCount++
                        delayTimesMs += node.timeMs
                    }
                }
            }
        }
        scan(validated.output)

        val usesLowpass = lowpassCount > 0
        val usesDelay = delayCount > 0

        fun emitExpr(signal: Signal, sampleVar: String, ch: Int): String = when (signal) {
            Signal.Input -> sampleVar
            is Signal.Const -> "${signal.value}f"
            is Signal.Param -> "smooth_params[${paramIndexByKey.getValue(signal.key)}]"
            is Signal.Add -> "(${emitExpr(signal.left, sampleVar, ch)} + ${emitExpr(signal.right, sampleVar, ch)})"
            is Signal.Multiply -> "(${emitExpr(signal.left, sampleVar, ch)} * ${emitExpr(signal.right, sampleVar, ch)})"
            is Signal.Gain -> "(${emitExpr(signal.input, sampleVar, ch)} * ${emitExpr(signal.amount, sampleVar, ch)})"
            is Signal.Mix -> {
                val d = emitExpr(signal.dry, sampleVar, ch)
                val w = emitExpr(signal.wet, sampleVar, ch)
                val m = emitExpr(signal.amount, sampleVar, ch)
                "($d + ($w - $d) * $m)"
            }
            is Signal.Clip -> "std::clamp(${emitExpr(signal.input, sampleVar, ch)}, ${signal.min}f, ${signal.max}f)"
            is Signal.Lowpass -> {
                val idx = lowpassIndex.getValue(signal)
                "lp_$idx.process($ch, ${emitExpr(signal.input, sampleVar, ch)}, ${emitExpr(signal.cutoff, sampleVar, ch)}, sample_rate)"
            }
            is Signal.Delay -> {
                val idx = delayIndex.getValue(signal)
                "dl_$idx.process($ch, ${emitExpr(signal.input, sampleVar, ch)}, ${emitExpr(signal.feedback, sampleVar, ch)})"
            }
        }

        val primitivesBlock = buildString {
            if (usesLowpass) {
                appendLine(
                    """
                    |struct KdspLowpass {
                    |    float z[2]{0.0f, 0.0f};
                    |    void reset() { z[0] = 0.0f; z[1] = 0.0f; }
                    |    float process(int ch, float x, float cutoff_hz, double sr) {
                    |        float fc = std::clamp(cutoff_hz, 20.0f, static_cast<float>(sr * 0.45));
                    |        float a = 1.0f - std::exp(-6.28318530718f * fc / static_cast<float>(sr));
                    |        float y = z[ch] + a * (x - z[ch]);
                    |        if (std::fabs(y) < 1e-20f) y = 0.0f;
                    |        z[ch] = y;
                    |        return y;
                    |    }
                    |};
                    """.trimMargin()
                )
            }
            if (usesDelay) {
                appendLine(
                    """
                    |struct KdspDelay {
                    |    std::vector<float> buf[2];
                    |    size_t write_pos[2]{0, 0};
                    |    float time_ms = 350.0f;
                    |    void prepare(double sr) {
                    |        size_t len = static_cast<size_t>(std::max(1.0, sr * (time_ms * 0.001)));
                    |        buf[0].assign(len, 0.0f);
                    |        buf[1].assign(len, 0.0f);
                    |        write_pos[0] = 0;
                    |        write_pos[1] = 0;
                    |    }
                    |    void reset() {
                    |        std::fill(buf[0].begin(), buf[0].end(), 0.0f);
                    |        std::fill(buf[1].begin(), buf[1].end(), 0.0f);
                    |        write_pos[0] = 0;
                    |        write_pos[1] = 0;
                    |    }
                    |    float process(int ch, float x, float feedback) {
                    |        if (buf[ch].empty()) return x;
                    |        size_t p = write_pos[ch];
                    |        float delayed = buf[ch][p];
                    |        float fb = std::clamp(feedback, 0.0f, 0.99f);
                    |        float next = x + delayed * fb;
                    |        if (std::fabs(next) < 1e-20f) next = 0.0f;
                    |        buf[ch][p] = next;
                    |        write_pos[ch] = (p + 1) % buf[ch].size();
                    |        return delayed;
                    |    }
                    |};
                    """.trimMargin()
                )
            }
        }

        val stateMembers = buildString {
            for (i in 0 until lowpassCount) appendLine("    KdspLowpass lp_$i;")
            for (i in 0 until delayCount) appendLine("    KdspDelay dl_$i{ {}, {0, 0}, ${delayTimesMs[i]}f };")
        }

        val prepareCalls = buildString {
            for (i in 0 until delayCount) appendLine("        dl_$i.prepare(sr);")
        }

        val resetCalls = buildString {
            for (i in 0 until lowpassCount) appendLine("        lp_$i.reset();")
            for (i in 0 until delayCount) appendLine("        dl_$i.reset();")
        }

        val paramDefs = validated.parameters.joinToString("\n") { p ->
            """    { 0x${p.id.toString(16).uppercase().padStart(8, '0')}u, "${p.key}", ${p.min}f, ${p.max}f, ${p.default}f },"""
        }

        val paramCount = validated.parameters.size
        val exprL = emitExpr(validated.output, "in_l[i]", 0)
        val exprR = emitExpr(validated.output, "in_r[i]", 1)
        val vectorInclude = if (usesDelay) "#include <vector>\n" else ""

        return """
            |// Generated by kdsp codegen for ${validated.name} (${validated.id})
            |#include <clap/clap.h>
            |#include <algorithm>
            |#include <cmath>
            |#include <cstdio>
            |#include <cstdlib>
            |#include <cstring>
            |$vectorInclude
            |namespace {
            |
            |struct KdspParamSpec {
            |    clap_id id;
            |    const char* key;
            |    float min_value;
            |    float max_value;
            |    float default_value;
            |};
            |
            |static constexpr int kParamCount = $paramCount;
            |static constexpr KdspParamSpec kParams[kParamCount > 0 ? kParamCount : 1] = {
            |$paramDefs
            |};
            |
            |static int find_param_index(clap_id id) {
            |    for (int i = 0; i < kParamCount; ++i) {
            |        if (kParams[i].id == id) return i;
            |    }
            |    return -1;
            |}
            |
            |$primitivesBlock
            |class $className {
            |public:
            |    clap_plugin_t plugin{};
            |    const clap_host_t* host = nullptr;
            |    double sample_rate = 48000.0;
            |    float coeff = 0.01f;
            |    float params[kParamCount > 0 ? kParamCount : 1]{};
            |    float smooth_params[kParamCount > 0 ? kParamCount : 1]{};
            |$stateMembers
            |    $className() {
            |        for (int i = 0; i < kParamCount; ++i) {
            |            params[i] = kParams[i].default_value;
            |            smooth_params[i] = kParams[i].default_value;
            |        }
            |    }
            |
            |    void prepare(double sr) {
            |        sample_rate = sr;
            |        coeff = static_cast<float>(1.0 - std::exp(-1.0 / (0.005 * sample_rate)));
            |$prepareCalls        reset();
            |    }
            |
            |    void reset() {
            |        for (int i = 0; i < kParamCount; ++i) {
            |            smooth_params[i] = params[i];
            |        }
            |$resetCalls    }
            |
            |    void handle_event(const clap_event_header_t* hdr) {
            |        if (!hdr || hdr->space_id != CLAP_CORE_EVENT_SPACE_ID) return;
            |        if (hdr->type == CLAP_EVENT_PARAM_VALUE) {
            |            auto* ev = reinterpret_cast<const clap_event_param_value_t*>(hdr);
            |            int idx = find_param_index(ev->param_id);
            |            if (idx >= 0) {
            |                params[idx] = std::clamp(
            |                    static_cast<float>(ev->value),
            |                    kParams[idx].min_value,
            |                    kParams[idx].max_value
            |                );
            |            }
            |        }
            |    }
            |
            |    clap_process_status process(const clap_process_t* proc) {
            |        const uint32_t nframes = proc->frames_count;
            |        const uint32_t nev = proc->in_events ? proc->in_events->size(proc->in_events) : 0;
            |        uint32_t ev_index = 0;
            |
            |        float* in_l = proc->audio_inputs[0].data32[0];
            |        float* in_r = proc->audio_inputs[0].data32[1];
            |        float* out_l = proc->audio_outputs[0].data32[0];
            |        float* out_r = proc->audio_outputs[0].data32[1];
            |
            |        for (uint32_t i = 0; i < nframes; ++i) {
            |            while (ev_index < nev) {
            |                const clap_event_header_t* hdr = proc->in_events->get(proc->in_events, ev_index);
            |                if (hdr->time > i) break;
            |                handle_event(hdr);
            |                ++ev_index;
            |            }
            |            for (int p = 0; p < kParamCount; ++p) {
            |                smooth_params[p] += coeff * (params[p] - smooth_params[p]);
            |                if (std::fabs(smooth_params[p]) < 1e-20f) smooth_params[p] = 0.0f;
            |            }
            |            out_l[i] = $exprL;
            |            out_r[i] = $exprR;
            |        }
            |        return CLAP_PROCESS_CONTINUE;
            |    }
            |};
            |
            |static uint32_t params_count(const clap_plugin_t*) { return kParamCount; }
            |
            |static bool params_get_info(const clap_plugin_t*, uint32_t index, clap_param_info_t* info) {
            |    if (index >= static_cast<uint32_t>(kParamCount)) return false;
            |    std::memset(info, 0, sizeof(*info));
            |    info->id = kParams[index].id;
            |    info->flags = CLAP_PARAM_IS_AUTOMATABLE;
            |    std::strncpy(info->name, kParams[index].key, CLAP_NAME_SIZE - 1);
            |    info->min_value = kParams[index].min_value;
            |    info->max_value = kParams[index].max_value;
            |    info->default_value = kParams[index].default_value;
            |    return true;
            |}
            |
            |static bool params_get_value(const clap_plugin_t* p, clap_id id, double* value) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    int idx = find_param_index(id);
            |    if (idx < 0) return false;
            |    *value = plug->params[idx];
            |    return true;
            |}
            |
            |static bool params_value_to_text(const clap_plugin_t*, clap_id id, double value, char* display, uint32_t size) {
            |    if (find_param_index(id) < 0) return false;
            |    std::snprintf(display, size, "%.2f", value);
            |    return true;
            |}
            |
            |static bool params_text_to_value(const clap_plugin_t*, clap_id id, const char* text, double* value) {
            |    int idx = find_param_index(id);
            |    if (idx < 0) return false;
            |    *value = std::clamp(std::atof(text), static_cast<double>(kParams[idx].min_value), static_cast<double>(kParams[idx].max_value));
            |    return true;
            |}
            |
            |static void params_flush(const clap_plugin_t* p, const clap_input_events_t* in, const clap_output_events_t*) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    const uint32_t n = in->size(in);
            |    for (uint32_t i = 0; i < n; ++i) plug->handle_event(in->get(in, i));
            |}
            |
            |static const clap_plugin_params_t s_params = {
            |    params_count, params_get_info, params_get_value, params_value_to_text, params_text_to_value, params_flush
            |};
            |
            |static bool state_save(const clap_plugin_t* p, const clap_ostream_t* stream) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    for (int i = 0; i < kParamCount; ++i) {
            |        if (stream->write(stream, &plug->params[i], sizeof(float)) != sizeof(float)) return false;
            |    }
            |    return true;
            |}
            |
            |static bool state_load(const clap_plugin_t* p, const clap_istream_t* stream) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    for (int i = 0; i < kParamCount; ++i) {
            |        float val = kParams[i].default_value;
            |        if (stream->read(stream, &val, sizeof(float)) != sizeof(float)) return false;
            |        plug->params[i] = std::clamp(val, kParams[i].min_value, kParams[i].max_value);
            |        plug->smooth_params[i] = plug->params[i];
            |    }
            |    return true;
            |}
            |
            |static const clap_plugin_state_t s_state = { state_save, state_load };
            |
            |static uint32_t audio_ports_count(const clap_plugin_t*, bool) { return 1; }
            |static bool audio_ports_get(const clap_plugin_t*, uint32_t index, bool, clap_audio_port_info_t* info) {
            |    if (index != 0) return false;
            |    std::memset(info, 0, sizeof(*info));
            |    info->id = 0;
            |    std::strncpy(info->name, "Stereo", CLAP_NAME_SIZE - 1);
            |    info->flags = CLAP_AUDIO_PORT_IS_MAIN;
            |    info->channel_count = 2;
            |    info->port_type = CLAP_PORT_STEREO;
            |    info->in_place_pair = 0;
            |    return true;
            |}
            |static const clap_plugin_audio_ports_t s_audio_ports = { audio_ports_count, audio_ports_get };
            |
            |static const char* s_features[] = { CLAP_PLUGIN_FEATURE_AUDIO_EFFECT, CLAP_PLUGIN_FEATURE_STEREO, nullptr };
            |
            |static const clap_plugin_descriptor_t s_desc = {
            |    CLAP_VERSION,
            |    "${validated.id}",
            |    "${validated.name}",
            |    "kdsp",
            |    "",
            |    "",
            |    "",
            |    "0.1.0",
            |    "Generated by kdsp",
            |    s_features,
            |};
            |
            |static bool plugin_init(const clap_plugin_t*) { return true; }
            |static void plugin_destroy(const clap_plugin_t* p) { delete static_cast<$className*>(p->plugin_data); }
            |static bool plugin_activate(const clap_plugin_t* p, double sr, uint32_t, uint32_t) {
            |    static_cast<$className*>(p->plugin_data)->prepare(sr);
            |    return true;
            |}
            |static void plugin_deactivate(const clap_plugin_t*) {}
            |static bool plugin_start_processing(const clap_plugin_t*) { return true; }
            |static void plugin_stop_processing(const clap_plugin_t*) {}
            |static void plugin_reset(const clap_plugin_t* p) { static_cast<$className*>(p->plugin_data)->reset(); }
            |static clap_process_status plugin_process(const clap_plugin_t* p, const clap_process_t* proc) {
            |    return static_cast<$className*>(p->plugin_data)->process(proc);
            |}
            |static const void* plugin_get_extension(const clap_plugin_t*, const char* id) {
            |    if (std::strcmp(id, CLAP_EXT_PARAMS) == 0) return &s_params;
            |    if (std::strcmp(id, CLAP_EXT_STATE) == 0) return &s_state;
            |    if (std::strcmp(id, CLAP_EXT_AUDIO_PORTS) == 0) return &s_audio_ports;
            |    return nullptr;
            |}
            |static void plugin_on_main_thread(const clap_plugin_t*) {}
            |
            |static uint32_t factory_get_plugin_count(const clap_plugin_factory_t*) { return 1; }
            |static const clap_plugin_descriptor_t* factory_get_plugin_descriptor(const clap_plugin_factory_t*, uint32_t idx) {
            |    return idx == 0 ? &s_desc : nullptr;
            |}
            |static const clap_plugin_t* factory_create_plugin(const clap_plugin_factory_t*, const clap_host_t* host, const char* id) {
            |    if (std::strcmp(id, s_desc.id) != 0) return nullptr;
            |    auto* plug = new $className();
            |    plug->host = host;
            |    plug->plugin.desc = &s_desc;
            |    plug->plugin.plugin_data = plug;
            |    plug->plugin.init = plugin_init;
            |    plug->plugin.destroy = plugin_destroy;
            |    plug->plugin.activate = plugin_activate;
            |    plug->plugin.deactivate = plugin_deactivate;
            |    plug->plugin.start_processing = plugin_start_processing;
            |    plug->plugin.stop_processing = plugin_stop_processing;
            |    plug->plugin.reset = plugin_reset;
            |    plug->plugin.process = plugin_process;
            |    plug->plugin.get_extension = plugin_get_extension;
            |    plug->plugin.on_main_thread = plugin_on_main_thread;
            |    return &plug->plugin;
            |}
            |static const clap_plugin_factory_t s_factory = {
            |    factory_get_plugin_count, factory_get_plugin_descriptor, factory_create_plugin
            |};
            |
            |static bool entry_init(const char*) { return true; }
            |static void entry_deinit() {}
            |static const void* entry_get_factory(const char* factory_id) {
            |    return std::strcmp(factory_id, CLAP_PLUGIN_FACTORY_ID) == 0 ? &s_factory : nullptr;
            |}
            |
            |} // namespace
            |
            |extern "C" {
            |CLAP_EXPORT const clap_plugin_entry_t clap_entry = {
            |    CLAP_VERSION, entry_init, entry_deinit, entry_get_factory
            |};
            |}
        """.trimMargin() + "\n"
    }

    fun generateCMakeLists(
        graph: PluginGraph,
        clapVersion: String = "1.2.11",
        clapWrapperVersion: String = "v0.18.0",
    ): String {
        val validated = graph.validate()
        val target = sanitizeIdentifier(validated.name).lowercase()
        return """
            |cmake_minimum_required(VERSION 3.21)
            |project($target VERSION 0.1.0 LANGUAGES C CXX)
            |
            |set(CMAKE_CXX_STANDARD 17)
            |set(CMAKE_CXX_STANDARD_REQUIRED ON)
            |set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded${'$'}<${'$'}<CONFIG:Debug>:Debug>")
            |
            |include(FetchContent)
            |FetchContent_Declare(clap GIT_REPOSITORY https://github.com/free-audio/clap.git GIT_TAG $clapVersion)
            |FetchContent_MakeAvailable(clap)
            |FetchContent_Declare(clap_wrapper GIT_REPOSITORY https://github.com/free-audio/clap-wrapper.git GIT_TAG $clapWrapperVersion)
            |FetchContent_MakeAvailable(clap_wrapper)
            |
            |# CLAP
            |add_library(${target}_clap MODULE plugin.cpp)
            |target_link_libraries(${target}_clap PRIVATE clap)
            |set_target_properties(${target}_clap PROPERTIES PREFIX "" SUFFIX ".clap" OUTPUT_NAME "${validated.name}")
            |
            |# VST3 (plugin.cpp compiled directly so clap_entry is exported)
            |if (COMMAND target_add_vst3_wrapper)
            |    add_library(${target}_vst3 MODULE plugin.cpp)
            |    target_link_libraries(${target}_vst3 PRIVATE clap)
            |    target_add_vst3_wrapper(
            |        TARGET ${target}_vst3
            |        OUTPUT_NAME "${validated.name}"
            |        SUPPORTS_ALL_NOTE_EXPRESSIONS FALSE
            |        BUNDLE_IDENTIFIER "${validated.id}"
            |        BUNDLE_VERSION "${'$'}{PROJECT_VERSION}"
            |        MANUFACTURER_NAME "kdsp"
            |        MANUFACTURER_URL "https://example.com"
            |        MANUFACTURER_DOMAIN "com.example"
            |        MANUFACTURER_EMAIL "dev@example.com"
            |        SINGLE_FB_ENTRY TRUE
            |    )
            |endif()
        """.trimMargin() + "\n"
    }
}
