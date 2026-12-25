package kdsp.codegen

import kdsp.core.BiquadType
import kdsp.core.ms
import kdsp.core.plugin
import kdsp.ui.*
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CppGeneratorTest {

    @Test
    fun generatesGainPluginCppWithoutUnusedPrimitives() {
        val gainPlugin = plugin(id = "com.example.gain", name = "Gain") {
            val gain = param("gain", 0f..2f, default = 1f)
            output(input.gain(gain))
        }

        val cpp = CppGenerator.generatePluginCpp(gainPlugin)
        assertTrue(cpp.contains("class GainPlugin"))
        assertTrue(cpp.contains("out_l[i] = (in_l_val * smooth_params[0]);"))
        assertTrue(cpp.contains("CLAP_EXPORT const clap_plugin_entry_t clap_entry"))
        assertFalse(cpp.contains("struct KdspLowpass"))
        assertFalse(cpp.contains("struct KdspDelay"))
    }

    @Test
    fun generatesEchoPluginWithLowpassAndDelay() {
        val echoPlugin = plugin(id = "com.example.echo", name = "Echo") {
            val tone = param("tone", 200f..12_000f, default = 4_000f)
            val feedback = param("feedback", 0f..0.9f, default = 0.35f)
            output(
                input.lowpass(cutoff = tone)
                    .delay(time = 350.ms, feedback = feedback)
            )
            ui(width = 320, height = 190) {
                knob(tone, "Tone")
                knob(feedback, "Feedback")
            }
        }

        val cpp = CppGenerator.generatePluginCpp(echoPlugin)
        assertTrue(cpp.contains("class EchoPlugin"))
        assertTrue(cpp.contains("struct KdspLowpass"))
        assertTrue(cpp.contains("struct KdspDelay"))
        assertTrue(cpp.contains("#include <vector>"))
        assertTrue(cpp.contains("comp_1.prepare(sr);"))
        assertTrue(cpp.contains("comp_1.process(0, comp_0.process(0, in_l_val, smooth_params[0]), smooth_params[1])"))
        assertTrue(cpp.contains("CLAP_EXT_TAIL"))
        assertTrue(cpp.contains("CLAP_EXT_GUI"))
        assertTrue(cpp.contains("kdsp_wnd_proc"))
        assertTrue(cpp.contains("gui_can_resize(const clap_plugin_t*) { return true; }"))
        assertTrue(cpp.contains("hints->can_resize_horizontally = true;"))
        assertTrue(cpp.contains("case WM_SIZE:"))

        val cmake = CppGenerator.generateCMakeLists(echoPlugin)
        assertTrue(cmake.contains("target_add_standalone_wrapper"))
        assertTrue(cmake.contains("HOSTED_CLAP_NAME=\"Echo\""))
    }

    @Test
    fun generatesSidechainCompressorWithDualAudioPorts() {
        val compPlugin = plugin(id = "com.example.compressor", name = "Compressor") {
            val thresh = param("threshold", -40f..0f, default = -18f)
            val ratio = param("ratio", 1f..20f, default = 4f)
            val wet = input.compressor(sidechain = sidechain, thresholdDb = thresh, ratio = ratio, attack = 10.ms, release = 100.ms)
            output(input.mix(wet, amount = 1f))
        }

        val cpp = CppGenerator.generatePluginCpp(compPlugin)
        assertTrue(cpp.contains("class CompressorPlugin"))
        assertTrue(cpp.contains("struct KdspCompressor"))
        assertTrue(cpp.contains("side_l_sample"))
        assertTrue(cpp.contains("side_r_sample"))
        assertTrue(cpp.contains("return is_input ? 2 : 1;"))
        assertTrue(cpp.contains("Sidechain"))
    }

    @Test
    fun generatesBiquadAndFractionalDelayCode() {
        val biquadPlugin = plugin(id = "com.example.biquad", name = "BiquadDelay") {
            val cutoff = param("cutoff", 20f..20000f, default = 1000f)
            val wet = input.biquad(BiquadType.Lowpass, cutoff = cutoff)
                .fractionalDelay(timeMs = 15.ms, feedback = 0.2f)
            output(wet)
        }

        val cpp = CppGenerator.generatePluginCpp(biquadPlugin)
        assertTrue(cpp.contains("struct KdspBiquad"))
        assertTrue(cpp.contains("struct KdspFractionalDelay"))
        assertTrue(cpp.contains("comp_0.process"))
        assertTrue(cpp.contains("comp_1.process"))
    }

    @Test
    fun generatesPluginCppWithKdspUiLayout() {
        val layoutPlugin = kdsp.ui.plugin(id = "com.example.layoutplugin", name = "LayoutPlugin") {
            val gain = param("gain", 0f..2f, default = 1f)
            layout(width = 400, height = 250) {
                column {
                    row {
                        knob(gain, "Gain")
                    }
                }
            }
            output(input.gain(gain))
        }

        val cpp = CppGenerator.generatePluginCpp(layoutPlugin)
        assertTrue(cpp.contains("class LayoutPluginPlugin"))
        assertTrue(cpp.contains("CLAP_EXT_GUI"))
        assertTrue(cpp.contains("static constexpr int kUiWidth = 400;"))
        assertTrue(cpp.contains("static constexpr int kUiHeight = 250;"))
    }
}
