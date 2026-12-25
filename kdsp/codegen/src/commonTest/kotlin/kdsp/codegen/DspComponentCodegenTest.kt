package kdsp.codegen

import kdsp.core.DspComponent
import kdsp.core.plugin
import kotlin.test.Test
import kotlin.test.assertTrue

class DspComponentCodegenTest {

    private class SvfComponent : DspComponent {
        override val id: String = "com.example.svf"
        override val cppStructName: String = "KdspSvf"
        override val includes: List<String> = listOf("<cmath>")

        override fun emitCppStruct(): String = """
            struct KdspSvf {
                float ic1eq[2]{0.0f, 0.0f};
                void prepare(double) {}
                void reset() { ic1eq[0] = ic1eq[1] = 0.0f; }
                float process(int ch, float x, float cutoff) { return x * cutoff * 0.0001f; }
            };
        """.trimIndent()
    }

    @Test
    fun emitsCustomComponentStructMembersPrepareResetAndProcess() {
        val svf = SvfComponent()
        val graph = plugin(id = "com.example.svfplugin", name = "SvfPlugin") {
            val cutoff = param("cutoff", 200f..12_000f, default = 1_000f)
            output(input.custom(svf, cutoff))
        }

        val cpp = CppGenerator.generatePluginCpp(graph)
        assertTrue(cpp.contains("#include <cmath>"))
        assertTrue(cpp.contains("struct KdspSvf {"))
        assertTrue(cpp.contains("KdspSvf comp_0;"))
        assertTrue(cpp.contains("comp_0.prepare(sr);"))
        assertTrue(cpp.contains("comp_0.reset();"))
        assertTrue(cpp.contains("comp_0.process(0, in_l_val, smooth_params[0])"))
        assertTrue(cpp.contains("comp_0.process(1, in_r_val, smooth_params[0])"))
    }
}
