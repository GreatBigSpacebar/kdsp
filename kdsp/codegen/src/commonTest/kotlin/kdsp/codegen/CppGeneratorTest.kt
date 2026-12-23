package kdsp.codegen

import kdsp.core.ms
import kdsp.core.plugin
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
        assertTrue(cpp.contains("out_l[i] = (in_l[i] * smooth_params[0]);"))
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
        assertTrue(cpp.contains("dl_0.prepare(sr);"))
        assertTrue(cpp.contains("dl_0.process(0, lp_0.process(0, in_l[i], smooth_params[0], sample_rate), smooth_params[1])"))
        assertTrue(cpp.contains("CLAP_EXT_TAIL"))
        assertTrue(cpp.contains("CLAP_EXT_GUI"))
        assertTrue(cpp.contains("kdsp_wnd_proc"))

        val cmake = CppGenerator.generateCMakeLists(echoPlugin)
        assertTrue(cmake.contains("target_add_standalone_wrapper"))
        assertTrue(cmake.contains("HOSTED_CLAP_NAME=\"Echo\""))
    }
}
