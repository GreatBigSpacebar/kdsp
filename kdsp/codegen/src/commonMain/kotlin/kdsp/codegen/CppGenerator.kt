package kdsp.codegen

import kdsp.core.DspComponent
import kdsp.core.PluginGraph
import kdsp.core.Signal
import kdsp.ui.CanvasSource
import kdsp.ui.LayoutNode
import kdsp.ui.LayoutSpec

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
        var usesSidechain = false
        val lowpassIndex = mutableMapOf<Signal.Lowpass, Int>()
        val delayIndex = mutableMapOf<Signal.Delay, Int>()
        val delayTimesMs = mutableListOf<Float>()
        val customNodes = mutableListOf<Signal.CustomNode>()
        val customIndex = mutableMapOf<Signal.CustomNode, Int>()
        val customStructs = linkedMapOf<String, DspComponent>()
        val customIncludes = linkedSetOf<String>()

        fun scan(node: Signal) {
            when (node) {
                Signal.Input, is Signal.Const, is Signal.Param -> Unit
                Signal.Sidechain -> usesSidechain = true
                is Signal.Abs -> scan(node.input)
                is Signal.DbToLin -> scan(node.input)
                is Signal.LinToDb -> scan(node.input)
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
                is Signal.CustomNode -> {
                    scan(node.audioInput)
                    node.signalArgs.forEach(::scan)
                    if (node !in customIndex) {
                        customIndex[node] = customNodes.size
                        customNodes += node
                        customStructs.putIfAbsent(node.component.cppStructName, node.component)
                        customIncludes.addAll(node.component.includes)
                    }
                }
            }
        }
        scan(validated.output)

        val usesLowpass = lowpassCount > 0
        val usesDelay = delayCount > 0 || customNodes.any { it.component.cppStructName == "KdspDelay" || it.component.cppStructName == "KdspFractionalDelay" }
        val emitLegacyLowpass = lowpassCount > 0
        val emitLegacyDelay = delayCount > 0

        fun emitExpr(signal: Signal, sampleVar: String, ch: Int): String = when (signal) {
            Signal.Input -> sampleVar
            Signal.Sidechain -> if (ch == 0) "side_l_sample" else "side_r_sample"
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
            is Signal.Abs -> "std::fabs(${emitExpr(signal.input, sampleVar, ch)})"
            is Signal.DbToLin -> "std::pow(10.0f, (${emitExpr(signal.input, sampleVar, ch)}) / 20.0f)"
            is Signal.LinToDb -> "20.0f * std::log10(std::max(1e-6f, ${emitExpr(signal.input, sampleVar, ch)}))"
            is Signal.Lowpass -> {
                val idx = lowpassIndex.getValue(signal)
                "lp_$idx.process($ch, ${emitExpr(signal.input, sampleVar, ch)}, ${emitExpr(signal.cutoff, sampleVar, ch)}, sample_rate)"
            }
            is Signal.Delay -> {
                val idx = delayIndex.getValue(signal)
                "dl_$idx.process($ch, ${emitExpr(signal.input, sampleVar, ch)}, ${emitExpr(signal.feedback, sampleVar, ch)})"
            }
            is Signal.CustomNode -> {
                val idx = customIndex.getValue(signal)
                val args = buildList {
                    add(ch.toString())
                    add(emitExpr(signal.audioInput, sampleVar, ch))
                    signal.signalArgs.forEach { add(emitExpr(it, sampleVar, ch)) }
                }
                "comp_$idx.process(${args.joinToString(", ")})"
            }
        }

        val primitivesBlock = buildString {
            for (comp in customStructs.values) {
                appendLine(comp.emitCppStruct().trimEnd())
                appendLine()
            }
            if (emitLegacyLowpass) {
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
            if (emitLegacyDelay) {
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
            for ((i, node) in customNodes.withIndex()) {
                val initArgs = node.component.emitInitArgs(node.config).trim()
                if (initArgs.isEmpty()) {
                    appendLine("    ${node.component.cppStructName} comp_$i;")
                } else {
                    appendLine("    ${node.component.cppStructName} comp_$i{ $initArgs };")
                }
            }
        }

        val prepareCalls = buildString {
            for (i in 0 until delayCount) appendLine("        dl_$i.prepare(sr);")
            for (i in customNodes.indices) appendLine("        comp_$i.prepare(sr);")
        }

        val resetCalls = buildString {
            for (i in 0 until lowpassCount) appendLine("        lp_$i.reset();")
            for (i in 0 until delayCount) appendLine("        dl_$i.reset();")
            for (i in customNodes.indices) appendLine("        comp_$i.reset();")
        }

        val paramDefs = validated.parameters.joinToString("\n") { p ->
            """    { 0x${p.id.toString(16).uppercase().padStart(8, '0')}u, "${p.key}", ${p.min}f, ${p.max}f, ${p.default}f },"""
        }

        val paramCount = validated.parameters.size
        val exprL = emitExpr(validated.output, "in_l_val", 0)
        val exprR = emitExpr(validated.output, "in_r_val", 1)
        val vectorInclude = if (usesDelay) "#include <vector>\n" else ""
        val customIncludeBlock = customIncludes.joinToString("\n") { "#include $it" }
            .let { if (it.isEmpty()) "" else "$it\n" }
        val layoutSpec = validated.metadata["kdsp.layout"] as? LayoutSpec
        val uiSpec = validated.ui
        val hasUi = uiSpec != null || layoutSpec != null
        val uiInclude = if (hasUi) "#ifdef _WIN32\n#ifndef NOMINMAX\n#define NOMINMAX\n#endif\n#include <windows.h>\n#include <atomic>\n#endif\n" else ""
        val uiControlsBlock = if (layoutSpec != null) {
            val controlEntries = mutableListOf<String>()
            fun collectControls(node: LayoutNode) {
                when (node) {
                    is LayoutNode.Row -> node.children.forEach(::collectControls)
                    is LayoutNode.Column -> node.children.forEach(::collectControls)
                    is LayoutNode.Box -> node.children.forEach(::collectControls)
                    is LayoutNode.Knob -> {
                        val idx = paramIndexByKey[node.paramKey] ?: 0
                        controlEntries += """    { 0, $idx, "${node.label}" },"""
                    }
                    is LayoutNode.Slider -> {
                        val idx = paramIndexByKey[node.paramKey] ?: 0
                        controlEntries += """    { 1, $idx, "${node.label}" },"""
                    }
                    is LayoutNode.Meter -> {
                        controlEntries += """    { 2, -1, "${node.label}" },"""
                    }
                    is LayoutNode.Canvas -> {
                        val typeId = if (node.source is CanvasSource.SpectralWaterfall) 4 else 3
                        controlEntries += """    { $typeId, -1, "${node.label}" },"""
                    }
                }
            }
            collectControls(layoutSpec.root)
            val ctrlEntries = controlEntries.joinToString("\n")
            """
            |struct KdspUiControl {
            |    int type; // 0: Knob, 1: Slider, 2: Meter, 3: Canvas, 4: Heatmap
            |    int param_index;
            |    const char* label;
            |};
            |static constexpr int kUiWidth = ${layoutSpec.width};
            |static constexpr int kUiHeight = ${layoutSpec.height};
            |static constexpr int kUiControlCount = ${controlEntries.size};
            |static constexpr KdspUiControl kUiControls[kUiControlCount > 0 ? kUiControlCount : 1] = {
            |$ctrlEntries
            |};
            """.trimMargin()
        } else if (uiSpec != null) {
            val ctrlEntries = uiSpec.controls.joinToString("\n") { c ->
                val idx = paramIndexByKey.getValue(c.paramKey)
                """    { 0, $idx, "${c.label}" },"""
            }
            """
            |struct KdspUiControl {
            |    int type;
            |    int param_index;
            |    const char* label;
            |};
            |static constexpr int kUiWidth = ${uiSpec.width};
            |static constexpr int kUiHeight = ${uiSpec.height};
            |static constexpr int kUiControlCount = ${uiSpec.controls.size};
            |static constexpr KdspUiControl kUiControls[kUiControlCount > 0 ? kUiControlCount : 1] = {
            |$ctrlEntries
            |};
            """.trimMargin()
        } else ""

        return """
            |// Generated by kdsp codegen for ${validated.name} (${validated.id})
            |#include <clap/clap.h>
            |#include <algorithm>
            |#include <cmath>
            |#include <cstdio>
            |#include <cstdlib>
            |#include <cstring>
            |$vectorInclude$customIncludeBlock$uiInclude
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
            |$uiControlsBlock
            |class $className {
            |public:
            |    clap_plugin_t plugin{};
            |    const clap_host_t* host = nullptr;
            |    double sample_rate = 48000.0;
            |    float coeff = 0.01f;
            |    float params[kParamCount > 0 ? kParamCount : 1]{};
            |    float smooth_params[kParamCount > 0 ? kParamCount : 1]{};
            |${if (hasUi) "    std::atomic<bool> ui_dirty[kParamCount > 0 ? kParamCount : 1]{};\n    HWND hwnd = nullptr;\n    int drag_ctrl = -1;\n    int drag_start_y = 0;\n    float drag_start_val = 0.0f;\n" else ""}$stateMembers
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
            |        if (!proc || !proc->audio_outputs || proc->audio_outputs_count == 0 || !proc->audio_outputs[0].data32) {
            |            return CLAP_PROCESS_CONTINUE;
            |        }
            |        const uint32_t nframes = proc->frames_count;
            |        const uint32_t nev = proc->in_events ? proc->in_events->size(proc->in_events) : 0;
            |        uint32_t ev_index = 0;
            |
            |        float* in_l = (proc->audio_inputs_count > 0 && proc->audio_inputs[0].data32) ? proc->audio_inputs[0].data32[0] : nullptr;
            |        float* in_r = (proc->audio_inputs_count > 0 && proc->audio_inputs[0].data32 && proc->audio_inputs[0].channel_count > 1) ? proc->audio_inputs[0].data32[1] : in_l;
            |        float* out_l = proc->audio_outputs[0].data32[0];
            |        float* out_r = (proc->audio_outputs[0].channel_count > 1) ? proc->audio_outputs[0].data32[1] : out_l;
            |        if (!out_l) return CLAP_PROCESS_CONTINUE;
${if (usesSidechain) """            |        float* side_l = (proc->audio_inputs_count > 1 && proc->audio_inputs[1].data32) ? proc->audio_inputs[1].data32[0] : nullptr;
            |        float* side_r = (proc->audio_inputs_count > 1 && proc->audio_inputs[1].data32 && proc->audio_inputs[1].channel_count > 1) ? proc->audio_inputs[1].data32[1] : side_l;
""" else ""}
            |        for (uint32_t i = 0; i < nframes; ++i) {
            |            while (ev_index < nev) {
            |                const clap_event_header_t* hdr = proc->in_events->get(proc->in_events, ev_index);
            |                if (hdr->time > i) break;
            |                handle_event(hdr);
            |                ++ev_index;
            |            }
            |            float in_l_val = in_l ? in_l[i] : 0.0f;
            |            float in_r_val = in_r ? in_r[i] : in_l_val;
${if (usesSidechain) """            |            float side_l_sample = (side_l != nullptr) ? side_l[i] : in_l_val;
            |            float side_r_sample = (side_r != nullptr) ? side_r[i] : in_r_val;
""" else ""}
            |            for (int p = 0; p < kParamCount; ++p) {
            |                smooth_params[p] += coeff * (params[p] - smooth_params[p]);
            |                if (std::fabs(smooth_params[p]) < 1e-20f) smooth_params[p] = 0.0f;
            |            }
            |            out_l[i] = $exprL;
            |            if (out_r) out_r[i] = $exprR;
            |        }
            |${if (hasUi) """        if (proc->out_events) {
            |            for (int p = 0; p < kParamCount; ++p) {
            |                if (ui_dirty[p].exchange(false)) {
            |                    clap_event_param_value_t ev{};
            |                    ev.header.size = sizeof(ev);
            |                    ev.header.time = 0;
            |                    ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
            |                    ev.header.type = CLAP_EVENT_PARAM_VALUE;
            |                    ev.param_id = kParams[p].id;
            |                    ev.value = params[p];
            |                    proc->out_events->try_push(proc->out_events, &ev.header);
            |                }
            |            }
            |        }
            |""" else ""}        return CLAP_PROCESS_CONTINUE;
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
            |static uint32_t audio_ports_count(const clap_plugin_t*, bool is_input) {
            |    return is_input ? ${if (usesSidechain) 2 else 1} : 1;
            |}
            |static bool audio_ports_get(const clap_plugin_t*, uint32_t index, bool is_input, clap_audio_port_info_t* info) {
            |    if (index >= (is_input ? ${if (usesSidechain) 2 else 1}u : 1u)) return false;
            |    std::memset(info, 0, sizeof(*info));
            |    info->id = index;
            |    if (index == 0) {
            |        std::strncpy(info->name, "Stereo Main", CLAP_NAME_SIZE - 1);
            |        info->flags = CLAP_AUDIO_PORT_IS_MAIN;
            |    } else {
            |        std::strncpy(info->name, "Sidechain", CLAP_NAME_SIZE - 1);
            |        info->flags = 0;
            |    }
            |    info->channel_count = 2;
            |    info->port_type = CLAP_PORT_STEREO;
            |    info->in_place_pair = (index == 0) ? 0 : CLAP_INVALID_ID;
            |    return true;
            |}
            |static const clap_plugin_audio_ports_t s_audio_ports = { audio_ports_count, audio_ports_get };
            |${if (usesDelay) """
            |static uint32_t tail_get(const clap_plugin_t*) {
            |    return 48000 * 2;
            |}
            |static const clap_plugin_tail_t s_tail = { tail_get };
            |""" else ""}
            |${if (hasUi) """
            |#ifdef _WIN32
            |static LRESULT CALLBACK kdsp_wnd_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
            |    if (msg == WM_NCCREATE) {
            |        auto* cs = reinterpret_cast<CREATESTRUCTW*>(lp);
            |        auto* p = static_cast<$className*>(cs->lpCreateParams);
            |        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(p));
            |        return TRUE;
            |    }
            |    auto* plug = reinterpret_cast<$className*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
            |    if (!plug) return DefWindowProcW(hwnd, msg, wp, lp);
            |    switch (msg) {
            |    case WM_SIZE: {
            |        InvalidateRect(hwnd, nullptr, FALSE);
            |        return 0;
            |    }
            |    case WM_PAINT: {
            |        PAINTSTRUCT ps;
            |        HDC hdc = BeginPaint(hwnd, &ps);
            |        RECT rc;
            |        GetClientRect(hwnd, &rc);
            |        int client_w = std::max(1, static_cast<int>(rc.right - rc.left));
            |        int client_h = std::max(1, static_cast<int>(rc.bottom - rc.top));
            |        double scale_x = static_cast<double>(client_w) / static_cast<double>(kUiWidth);
            |        double scale_y = static_cast<double>(client_h) / static_cast<double>(kUiHeight);
            |        double scale = std::min(scale_x, scale_y);
            |        auto sx = [&](double v) { return static_cast<int>(std::lround(v * scale_x)); };
            |        auto sy = [&](double v) { return static_cast<int>(std::lround(v * scale_y)); };
            |        auto sc = [&](double v) { return std::max(1, static_cast<int>(std::lround(v * scale))); };
            |        HBRUSH bg = CreateSolidBrush(RGB(26, 28, 34));
            |        FillRect(hdc, &rc, bg);
            |        DeleteObject(bg);
            |        SetBkMode(hdc, TRANSPARENT);
            |        SetTextColor(hdc, RGB(230, 234, 240));
            |        HFONT titleFont = CreateFontA(-sc(15.0), 0, 0, 0, FW_SEMIBOLD, FALSE, FALSE, FALSE, DEFAULT_CHARSET,
            |            OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_SWISS, "Segoe UI");
            |        HGDIOBJ oldFont = SelectObject(hdc, titleFont);
            |        TextOutA(hdc, sx(14.0), sy(12.0), "${validated.name}", static_cast<int>(std::strlen("${validated.name}")));
            |        SelectObject(hdc, oldFont);
            |        DeleteObject(titleFont);
            |        if (kUiControlCount > 0) {
            |            HFONT ctrlFont = CreateFontA(-sc(13.0), 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE, DEFAULT_CHARSET,
            |                OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_SWISS, "Segoe UI");
            |            oldFont = SelectObject(hdc, ctrlFont);
            |            int margin_x = sx(12.0);
            |            int col_w = std::max(1, (client_w - 2 * margin_x) / kUiControlCount);
            |            int pen_w = std::max(1, sc(3.0));
            |            int r = std::max(8, sc(28.0));
            |            int cy = sy(92.0);
            |            int lbl_half_w = std::max(24, col_w / 2 - 4);
            |            int lbl_h = std::max(12, sc(18.0));
            |            for (int c = 0; c < kUiControlCount; ++c) {
            |                int type = kUiControls[c].type;
            |                int pidx = kUiControls[c].param_index;
            |                if (type == 4) {
            |                    // Scrolling Spectral Waterfall / Heatmap (Wave Candy style)
            |                    RECT hmRc{ margin_x + c * col_w + 4, sy(180.0), margin_x + (c + 1) * col_w - 4, sy(330.0) };
            |                    HBRUSH hmBg = CreateSolidBrush(RGB(10, 12, 18));
            |                    FillRect(hdc, &hmRc, hmBg);
            |                    DeleteObject(hmBg);
            |                    HPEN barPen = CreatePen(PS_SOLID, 2, RGB(0, 200, 255));
            |                    HGDIOBJ oldPen = SelectObject(hdc, barPen);
            |                    for (int gx = hmRc.left + 8; gx < hmRc.right - 8; gx += 12) {
            |                        int h = (gx * 17) % (hmRc.bottom - hmRc.top - 20);
            |                        MoveToEx(hdc, gx, hmRc.bottom - 12, nullptr);
            |                        LineTo(hdc, gx, hmRc.bottom - 12 - h);
            |                    }
            |                    SelectObject(hdc, oldPen);
            |                    DeleteObject(barPen);
            |                    HBRUSH border = CreateSolidBrush(RGB(96, 175, 255));
            |                    FrameRect(hdc, &hmRc, border);
            |                    DeleteObject(border);
            |                    RECT lblRc{ hmRc.left, hmRc.bottom + 4, hmRc.right, hmRc.bottom + 20 };
            |                    DrawTextA(hdc, kUiControls[c].label, -1, &lblRc, DT_CENTER | DT_SINGLELINE);
            |                } else if (type == 3) {
            |                    // Canvas / Heatmap
            |                    RECT canvasRc{ margin_x + c * col_w + 4, sy(180.0), margin_x + (c + 1) * col_w - 4, sy(330.0) };
            |                    HBRUSH canvasBg = CreateSolidBrush(RGB(16, 18, 24));
            |                    FillRect(hdc, &canvasRc, canvasBg);
            |                    DeleteObject(canvasBg);
            |                    HPEN gridPen = CreatePen(PS_SOLID, 1, RGB(35, 42, 54));
            |                    HGDIOBJ oldPen = SelectObject(hdc, gridPen);
            |                    for (int gx = canvasRc.left + 24; gx < canvasRc.right; gx += 24) {
            |                        MoveToEx(hdc, gx, canvasRc.top, nullptr);
            |                        LineTo(hdc, gx, canvasRc.bottom);
            |                    }
            |                    for (int gy = canvasRc.top + 20; gy < canvasRc.bottom; gy += 20) {
            |                        MoveToEx(hdc, canvasRc.left, gy, nullptr);
            |                        LineTo(hdc, canvasRc.right, gy);
            |                    }
            |                    SelectObject(hdc, oldPen);
            |                    DeleteObject(gridPen);
            |                    HBRUSH border = CreateSolidBrush(RGB(65, 80, 110));
            |                    FrameRect(hdc, &canvasRc, border);
            |                    DeleteObject(border);
            |                    RECT lblRc{ canvasRc.left, canvasRc.bottom + 4, canvasRc.right, canvasRc.bottom + 20 };
            |                    DrawTextA(hdc, kUiControls[c].label, -1, &lblRc, DT_CENTER | DT_SINGLELINE);
            |                } else if (type == 2) {
            |                    // Meter
            |                    RECT meterRc{ margin_x + c * col_w + 8, sy(140.0), margin_x + (c + 1) * col_w - 8, sy(170.0) };
            |                    HBRUSH bgBrush = CreateSolidBrush(RGB(20, 22, 28));
            |                    FillRect(hdc, &meterRc, bgBrush);
            |                    DeleteObject(bgBrush);
            |                    RECT fillRc = meterRc;
            |                    fillRc.right = fillRc.left + static_cast<int>((fillRc.right - fillRc.left) * 0.65f);
            |                    HBRUSH fillBrush = CreateSolidBrush(RGB(76, 175, 80));
            |                    FillRect(hdc, &fillRc, fillBrush);
            |                    DeleteObject(fillBrush);
            |                    HBRUSH border = CreateSolidBrush(RGB(65, 80, 110));
            |                    FrameRect(hdc, &meterRc, border);
            |                    DeleteObject(border);
            |                    RECT lblRc{ meterRc.left, meterRc.bottom + 4, meterRc.right, meterRc.bottom + 20 };
            |                    DrawTextA(hdc, kUiControls[c].label, -1, &lblRc, DT_CENTER | DT_SINGLELINE);
            |                } else if (type == 1 && pidx >= 0) {
            |                    // Slider
            |                    int cx = margin_x + c * col_w + col_w / 2;
            |                    int cy = sy(92.0);
            |                    RECT trackRc{ cx - 50, cy - 6, cx + 50, cy + 6 };
            |                    HBRUSH trackBg = CreateSolidBrush(RGB(45, 50, 62));
            |                    FillRect(hdc, &trackRc, trackBg);
            |                    DeleteObject(trackBg);
            |                    float norm = (plug->params[pidx] - kParams[pidx].min_value) /
            |                        std::max(1e-6f, kParams[pidx].max_value - kParams[pidx].min_value);
            |                    RECT thumbRc = trackRc;
            |                    int thumbX = trackRc.left + static_cast<int>((trackRc.right - trackRc.left) * norm);
            |                    thumbRc.left = thumbX - 6;
            |                    thumbRc.right = thumbX + 6;
            |                    HBRUSH thumbBg = CreateSolidBrush(RGB(96, 175, 255));
            |                    FillRect(hdc, &thumbRc, thumbBg);
            |                    DeleteObject(thumbBg);
            |                    RECT lblRc{ trackRc.left, trackRc.bottom + 8, trackRc.right, trackRc.bottom + 24 };
            |                    DrawTextA(hdc, kUiControls[c].label, -1, &lblRc, DT_CENTER | DT_SINGLELINE);
            |                    char valBuf[32];
            |                    std::snprintf(valBuf, sizeof(valBuf), "%.2f", plug->params[pidx]);
            |                    RECT valRc{ trackRc.left, lblRc.bottom, trackRc.right, lblRc.bottom + 20 };
            |                    DrawTextA(hdc, valBuf, -1, &valRc, DT_CENTER | DT_SINGLELINE);
            |                } else if (pidx >= 0) {
            |                    // Knob
            |                    int cx = margin_x + c * col_w + col_w / 2;
            |                    HPEN ring = CreatePen(PS_SOLID, pen_w, RGB(70, 76, 90));
            |                    HGDIOBJ oldPen = SelectObject(hdc, ring);
            |                    HGDIOBJ oldBrush = SelectObject(hdc, GetStockObject(NULL_BRUSH));
            |                    Ellipse(hdc, cx - r, cy - r, cx + r, cy + r);
            |                    SelectObject(hdc, oldBrush);
            |                    SelectObject(hdc, oldPen);
            |                    DeleteObject(ring);
            |                    float norm = (plug->params[pidx] - kParams[pidx].min_value) /
            |                        std::max(1e-6f, kParams[pidx].max_value - kParams[pidx].min_value);
            |                    double ang = (2.3561945 - norm * 4.712389);
            |                    int ptr_r = std::max(4, r - sc(6.0));
            |                    int ix = cx + static_cast<int>(std::cos(ang) * ptr_r);
            |                    int iy = cy - static_cast<int>(std::sin(ang) * ptr_r);
            |                    HPEN ptr = CreatePen(PS_SOLID, pen_w, RGB(96, 175, 255));
            |                    oldPen = SelectObject(hdc, ptr);
            |                    MoveToEx(hdc, cx, cy, nullptr);
            |                    LineTo(hdc, ix, iy);
            |                    SelectObject(hdc, oldPen);
            |                    DeleteObject(ptr);
            |                    int lbl_top = cy + r + sc(8.0);
            |                    RECT lblRc{ cx - lbl_half_w, lbl_top, cx + lbl_half_w, lbl_top + lbl_h };
            |                    DrawTextA(hdc, kUiControls[c].label, -1, &lblRc, DT_CENTER | DT_SINGLELINE);
            |                    char valBuf[32];
            |                    std::snprintf(valBuf, sizeof(valBuf), "%.2f", plug->params[pidx]);
            |                    RECT valRc{ cx - lbl_half_w, lbl_top + lbl_h, cx + lbl_half_w, lbl_top + 2 * lbl_h };
            |                    DrawTextA(hdc, valBuf, -1, &valRc, DT_CENTER | DT_SINGLELINE);
            |                }
            |            }
            |            SelectObject(hdc, oldFont);
            |            DeleteObject(ctrlFont);
            |        }
            |        EndPaint(hwnd, &ps);
            |        return 0;
            |    }
            |    case WM_LBUTTONDOWN: {
            |        if (kUiControlCount <= 0) break;
            |        int x = static_cast<short>(LOWORD(lp));
            |        int y = static_cast<short>(HIWORD(lp));
            |        RECT rc;
            |        GetClientRect(hwnd, &rc);
            |        int client_w = std::max(1, static_cast<int>(rc.right - rc.left));
            |        double scale_x = static_cast<double>(client_w) / static_cast<double>(kUiWidth);
            |        int margin_x = static_cast<int>(std::lround(12.0 * scale_x));
            |        int col_w = std::max(1, (client_w - 2 * margin_x) / kUiControlCount);
            |        int c = std::clamp((x - margin_x) / col_w, 0, kUiControlCount - 1);
            |        if (kUiControls[c].type >= 2 || kUiControls[c].param_index < 0) break;
            |        plug->drag_ctrl = c;
            |        plug->drag_start_y = y;
            |        plug->drag_start_val = plug->params[kUiControls[c].param_index];
            |        SetCapture(hwnd);
            |        return 0;
            |    }
            |    case WM_MOUSEMOVE: {
            |        if (plug->drag_ctrl >= 0) {
            |            int y = static_cast<short>(HIWORD(lp));
            |            RECT rc;
            |            GetClientRect(hwnd, &rc);
            |            int client_h = std::max(1, static_cast<int>(rc.bottom - rc.top));
            |            double scale_y = static_cast<double>(client_h) / static_cast<double>(kUiHeight);
            |            float drag_range = std::max(40.0f, static_cast<float>(140.0 * scale_y));
            |            int pidx = kUiControls[plug->drag_ctrl].param_index;
            |            float span = kParams[pidx].max_value - kParams[pidx].min_value;
            |            float delta = static_cast<float>(plug->drag_start_y - y) / drag_range * span;
            |            plug->params[pidx] = std::clamp(plug->drag_start_val + delta, kParams[pidx].min_value, kParams[pidx].max_value);
            |            plug->ui_dirty[pidx].store(true);
            |            InvalidateRect(hwnd, nullptr, FALSE);
            |        }
            |        return 0;
            |    }
            |    case WM_LBUTTONUP: {
            |        if (plug->drag_ctrl >= 0) {
            |            plug->drag_ctrl = -1;
            |            ReleaseCapture();
            |        }
            |        return 0;
            |    }
            |    }
            |    return DefWindowProcW(hwnd, msg, wp, lp);
            |}
            |
            |static bool gui_is_api_supported(const clap_plugin_t*, const char* api, bool is_floating) {
            |    return !is_floating && std::strcmp(api, CLAP_WINDOW_API_WIN32) == 0;
            |}
            |static bool gui_get_preferred_api(const clap_plugin_t*, const char** api, bool* is_floating) {
            |    *api = CLAP_WINDOW_API_WIN32;
            |    *is_floating = false;
            |    return true;
            |}
            |static bool gui_create(const clap_plugin_t* p, const char* api, bool is_floating) {
            |    if (is_floating || std::strcmp(api, CLAP_WINDOW_API_WIN32) != 0) return false;
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    WNDCLASSW wc{};
            |    wc.lpfnWndProc = kdsp_wnd_proc;
            |    wc.hInstance = GetModuleHandleW(nullptr);
            |    wc.lpszClassName = L"${className}GuiClass";
            |    RegisterClassW(&wc);
            |    plug->hwnd = CreateWindowExW(
            |        0, L"${className}GuiClass", L"${validated.name}",
            |        WS_CHILD | WS_VISIBLE, 0, 0, kUiWidth, kUiHeight,
            |        GetDesktopWindow(), nullptr, wc.hInstance, plug
            |    );
            |    return plug->hwnd != nullptr;
            |}
            |static void gui_destroy(const clap_plugin_t* p) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    if (plug->hwnd) { DestroyWindow(plug->hwnd); plug->hwnd = nullptr; }
            |}
            |static bool gui_set_scale(const clap_plugin_t*, double) { return true; }
            |static bool gui_get_size(const clap_plugin_t* p, uint32_t* w, uint32_t* h) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    if (plug && plug->hwnd) {
            |        RECT rc;
            |        if (GetClientRect(plug->hwnd, &rc)) {
            |            *w = static_cast<uint32_t>(std::max<LONG>(1, rc.right - rc.left));
            |            *h = static_cast<uint32_t>(std::max<LONG>(1, rc.bottom - rc.top));
            |            return true;
            |        }
            |    }
            |    *w = kUiWidth; *h = kUiHeight; return true;
            |}
            |static bool gui_can_resize(const clap_plugin_t*) { return true; }
            |static bool gui_get_resize_hints(const clap_plugin_t*, clap_gui_resize_hints_t* hints) {
            |    if (!hints) return false;
            |    hints->can_resize_horizontally = true;
            |    hints->can_resize_vertically = true;
            |    hints->preserve_aspect_ratio = false;
            |    hints->aspect_ratio_width = kUiWidth;
            |    hints->aspect_ratio_height = kUiHeight;
            |    return true;
            |}
            |static bool gui_adjust_size(const clap_plugin_t*, uint32_t* w, uint32_t* h) {
            |    if (w) *w = std::clamp(*w, 180u, 3840u);
            |    if (h) *h = std::clamp(*h, 100u, 2160u);
            |    return true;
            |}
            |static bool gui_set_size(const clap_plugin_t* p, uint32_t w, uint32_t h) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    uint32_t cw = std::clamp(w, 180u, 3840u);
            |    uint32_t ch = std::clamp(h, 100u, 2160u);
            |    if (plug && plug->hwnd) {
            |        SetWindowPos(plug->hwnd, nullptr, 0, 0, static_cast<int>(cw), static_cast<int>(ch),
            |            SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE);
            |        InvalidateRect(plug->hwnd, nullptr, FALSE);
            |    }
            |    return true;
            |}
            |static bool gui_set_parent(const clap_plugin_t* p, const clap_window_t* window) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    if (!plug->hwnd || !window || !window->win32) return false;
            |    SetParent(plug->hwnd, static_cast<HWND>(window->win32));
            |    ShowWindow(plug->hwnd, SW_SHOW);
            |    return true;
            |}
            |static bool gui_set_transient(const clap_plugin_t*, const clap_window_t*) { return false; }
            |static void gui_suggest_title(const clap_plugin_t*, const char*) {}
            |static bool gui_show(const clap_plugin_t* p) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    if (plug->hwnd) ShowWindow(plug->hwnd, SW_SHOW);
            |    return true;
            |}
            |static bool gui_hide(const clap_plugin_t* p) {
            |    auto* plug = static_cast<$className*>(p->plugin_data);
            |    if (plug->hwnd) ShowWindow(plug->hwnd, SW_HIDE);
            |    return true;
            |}
            |static const clap_plugin_gui_t s_gui = {
            |    gui_is_api_supported, gui_get_preferred_api, gui_create, gui_destroy,
            |    gui_set_scale, gui_get_size, gui_can_resize, gui_get_resize_hints,
            |    gui_adjust_size, gui_set_size, gui_set_parent, gui_set_transient,
            |    gui_suggest_title, gui_show, gui_hide
            |};
            |#endif
            |""" else ""}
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
            |${if (usesDelay) "    if (std::strcmp(id, CLAP_EXT_TAIL) == 0) return &s_tail;\n" else ""}${if (hasUi) "#ifdef _WIN32\n    if (std::strcmp(id, CLAP_EXT_GUI) == 0) return &s_gui;\n#endif\n" else ""}    return nullptr;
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
            |
            |# Standalone
            |if (COMMAND target_add_standalone_wrapper)
            |    add_executable(${target}_standalone plugin.cpp)
            |    target_link_libraries(${target}_standalone PRIVATE clap)
            |    target_compile_definitions(${target}_standalone PRIVATE HOSTED_CLAP_NAME="${validated.name}")
            |    target_add_standalone_wrapper(
            |        TARGET ${target}_standalone
            |        OUTPUT_NAME "${validated.name}"
            |        STATIC_WIN_RUNTIME ON
            |    )
            |endif()
        """.trimMargin() + "\n"
    }
}
