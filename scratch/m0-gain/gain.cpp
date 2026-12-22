#include <clap/clap.h>
#include <cmath>
#include <cstring>
#include <cstdlib>
#include <algorithm>

struct GainPlugin {
    clap_plugin_t plugin{};
    const clap_host_t* host = nullptr;
    double sample_rate = 48000.0;
    float gain = 1.0f;
    float smooth_gain = 1.0f;
    float coeff = 0.01f;
};

static constexpr clap_id PARAM_GAIN_ID = 0x4741494E; // "GAIN"

static uint32_t params_count(const clap_plugin_t*) { return 1; }

static bool params_get_info(const clap_plugin_t*, uint32_t index, clap_param_info_t* info) {
    if (index != 0) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = PARAM_GAIN_ID;
    info->flags = CLAP_PARAM_IS_AUTOMATABLE;
    std::strncpy(info->name, "Gain", CLAP_NAME_SIZE - 1);
    std::strncpy(info->module, "", CLAP_PATH_SIZE - 1);
    info->min_value = 0.0;
    info->max_value = 2.0;
    info->default_value = 1.0;
    return true;
}

static bool params_get_value(const clap_plugin_t* p, clap_id id, double* value) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    if (id != PARAM_GAIN_ID) return false;
    *value = plug->gain;
    return true;
}

static bool params_value_to_text(const clap_plugin_t*, clap_id id, double value, char* display, uint32_t size) {
    if (id != PARAM_GAIN_ID) return false;
    std::snprintf(display, size, "%.2f", value);
    return true;
}

static bool params_text_to_value(const clap_plugin_t*, clap_id id, const char* text, double* value) {
    if (id != PARAM_GAIN_ID) return false;
    *value = std::clamp(std::atof(text), 0.0, 2.0);
    return true;
}

static void handle_event(GainPlugin* plug, const clap_event_header_t* hdr) {
    if (hdr->space_id != CLAP_CORE_EVENT_SPACE_ID) return;
    if (hdr->type == CLAP_EVENT_PARAM_VALUE) {
        auto* ev = reinterpret_cast<const clap_event_param_value_t*>(hdr);
        if (ev->param_id == PARAM_GAIN_ID) {
            plug->gain = static_cast<float>(std::clamp(ev->value, 0.0, 2.0));
        }
    }
}

static void params_flush(const clap_plugin_t* p, const clap_input_events_t* in, const clap_output_events_t*) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    const uint32_t n = in->size(in);
    for (uint32_t i = 0; i < n; ++i) {
        handle_event(plug, in->get(in, i));
    }
}

static const clap_plugin_params_t s_params = {
    params_count,
    params_get_info,
    params_get_value,
    params_value_to_text,
    params_text_to_value,
    params_flush,
};

static bool state_save(const clap_plugin_t* p, const clap_ostream_t* stream) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    const int64_t written = stream->write(stream, &plug->gain, sizeof(float));
    return written == sizeof(float);
}

static bool state_load(const clap_plugin_t* p, const clap_istream_t* stream) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    float val = 1.0f;
    const int64_t rd = stream->read(stream, &val, sizeof(float));
    if (rd != sizeof(float)) return false;
    plug->gain = std::clamp(val, 0.0f, 2.0f);
    plug->smooth_gain = plug->gain;
    return true;
}

static const clap_plugin_state_t s_state = {
    state_save,
    state_load,
};

static uint32_t audio_ports_count(const clap_plugin_t*, bool) { return 1; }

static bool audio_ports_get(const clap_plugin_t*, uint32_t index, bool, clap_audio_port_info_t* info) {
    if (index != 0) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = 0;
    std::strncpy(info->name, "Stereo", CLAP_NAME_SIZE - 1);
    info->flags = CLAP_AUDIO_PORT_IS_MAIN;
    info->channel_count = 2;
    info->port_type = CLAP_PORT_STEREO;
    info->in_place_pair = 0;
    return true;
}

static const clap_plugin_audio_ports_t s_audio_ports = {
    audio_ports_count,
    audio_ports_get,
};

static const char* s_features[] = { CLAP_PLUGIN_FEATURE_AUDIO_EFFECT, CLAP_PLUGIN_FEATURE_STEREO, nullptr };

static const clap_plugin_descriptor_t s_desc = {
    CLAP_VERSION,
    "com.example.kdsp.m0.gain",
    "KDSP Gain M0",
    "kdsp",
    "https://example.com",
    "",
    "",
    "0.1.0",
    "Milestone 0 handwritten CLAP gain plugin",
    s_features,
};

static bool plugin_init(const clap_plugin_t*) { return true; }
static void plugin_destroy(const clap_plugin_t* p) { delete static_cast<GainPlugin*>(p->plugin_data); }

static bool plugin_activate(const clap_plugin_t* p, double sample_rate, uint32_t, uint32_t) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    plug->sample_rate = sample_rate;
    plug->coeff = static_cast<float>(1.0 - std::exp(-1.0 / (0.005 * sample_rate)));
    plug->smooth_gain = plug->gain;
    return true;
}

static void plugin_deactivate(const clap_plugin_t*) {}
static bool plugin_start_processing(const clap_plugin_t*) { return true; }
static void plugin_stop_processing(const clap_plugin_t*) {}
static void plugin_reset(const clap_plugin_t* p) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    plug->smooth_gain = plug->gain;
}

static clap_process_status plugin_process(const clap_plugin_t* p, const clap_process_t* process) {
    auto* plug = static_cast<GainPlugin*>(p->plugin_data);
    const uint32_t nframes = process->frames_count;
    const uint32_t nev = process->in_events ? process->in_events->size(process->in_events) : 0;
    uint32_t ev_index = 0;

    float* in_l = process->audio_inputs[0].data32[0];
    float* in_r = process->audio_inputs[0].data32[1];
    float* out_l = process->audio_outputs[0].data32[0];
    float* out_r = process->audio_outputs[0].data32[1];

    for (uint32_t i = 0; i < nframes; ++i) {
        while (ev_index < nev) {
            const clap_event_header_t* hdr = process->in_events->get(process->in_events, ev_index);
            if (hdr->time > i) break;
            handle_event(plug, hdr);
            ++ev_index;
        }
        plug->smooth_gain += plug->coeff * (plug->gain - plug->smooth_gain);
        if (std::fabs(plug->smooth_gain) < 1e-20f) plug->smooth_gain = 0.0f;
        out_l[i] = in_l[i] * plug->smooth_gain;
        out_r[i] = in_r[i] * plug->smooth_gain;
    }
    return CLAP_PROCESS_CONTINUE;
}

static const void* plugin_get_extension(const clap_plugin_t*, const char* id) {
    if (std::strcmp(id, CLAP_EXT_PARAMS) == 0) return &s_params;
    if (std::strcmp(id, CLAP_EXT_STATE) == 0) return &s_state;
    if (std::strcmp(id, CLAP_EXT_AUDIO_PORTS) == 0) return &s_audio_ports;
    return nullptr;
}

static void plugin_on_main_thread(const clap_plugin_t*) {}

static uint32_t factory_get_plugin_count(const clap_plugin_factory_t*) { return 1; }
static const clap_plugin_descriptor_t* factory_get_plugin_descriptor(const clap_plugin_factory_t*, uint32_t idx) {
    return idx == 0 ? &s_desc : nullptr;
}

static const clap_plugin_t* factory_create_plugin(const clap_plugin_factory_t*, const clap_host_t* host, const char* id) {
    if (std::strcmp(id, s_desc.id) != 0) return nullptr;
    auto* plug = new GainPlugin();
    plug->host = host;
    plug->plugin.desc = &s_desc;
    plug->plugin.plugin_data = plug;
    plug->plugin.init = plugin_init;
    plug->plugin.destroy = plugin_destroy;
    plug->plugin.activate = plugin_activate;
    plug->plugin.deactivate = plugin_deactivate;
    plug->plugin.start_processing = plugin_start_processing;
    plug->plugin.stop_processing = plugin_stop_processing;
    plug->plugin.reset = plugin_reset;
    plug->plugin.process = plugin_process;
    plug->plugin.get_extension = plugin_get_extension;
    plug->plugin.on_main_thread = plugin_on_main_thread;
    return &plug->plugin;
}

static const clap_plugin_factory_t s_factory = {
    factory_get_plugin_count,
    factory_get_plugin_descriptor,
    factory_create_plugin,
};

static bool entry_init(const char*) { return true; }
static void entry_deinit() {}
static const void* entry_get_factory(const char* factory_id) {
    return std::strcmp(factory_id, CLAP_PLUGIN_FACTORY_ID) == 0 ? &s_factory : nullptr;
}

extern "C" {
CLAP_EXPORT const clap_plugin_entry_t clap_entry = {
    CLAP_VERSION,
    entry_init,
    entry_deinit,
    entry_get_factory,
};
}
