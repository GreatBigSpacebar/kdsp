package kdsp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GraphTest {

    @Test
    fun buildsValidGainPlugin() {
        val graph = plugin(id = "com.example.gain", name = "Gain") {
            val gain = param("gain", 0f..2f, default = 1f)
            output(input.gain(gain))
        }

        assertEquals("com.example.gain", graph.id)
        assertEquals("Gain", graph.name)
        assertEquals(1, graph.parameters.size)
        assertEquals("gain", graph.parameters[0].key)
        assertEquals(Signal.Gain(Signal.Input, Signal.Param("gain")), graph.output)
    }

    @Test
    fun parameterIdIsIndependentOfDeclarationOrder() {
        val first = plugin("com.example.a", "A") {
            val gain = param("gain", 0f..2f, default = 1f)
            val tone = param("tone", 200f..12_000f, default = 4_000f)
            output(input.gain(gain) * tone)
        }
        val second = plugin("com.example.a", "A") {
            val tone = param("tone", 200f..12_000f, default = 4_000f)
            val gain = param("gain", 0f..2f, default = 1f)
            output(input.gain(gain) * tone)
        }

        assertEquals(
            first.parameters.first { it.key == "gain" }.id,
            second.parameters.first { it.key == "gain" }.id,
        )
        assertEquals(
            first.parameters.first { it.key == "tone" }.id,
            second.parameters.first { it.key == "tone" }.id,
        )
    }

    @Test
    fun rejectsDuplicateParameterKeys() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin("com.example.dup", "Dup") {
                val a = param("gain", 0f..2f, default = 1f)
                param("gain", 0f..1f, default = 0.5f)
                output(input.gain(a))
            }
        }
        assertTrue(ex.errors.any { it.contains("Duplicate parameter key") })
    }

    @Test
    fun rejectsInvalidParameterRanges() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin("com.example.range", "Range") {
                val badMinMax = param("a", 2f..1f, default = 1.5f)
                param("b", 0f..1f, default = 1.5f)
                param("c", Float.NaN..1f, default = 0.5f)
                output(input.gain(badMinMax))
            }
        }
        assertTrue(ex.errors.any { it.contains("min") && it.contains("max") })
        assertTrue(ex.errors.any { it.contains("default") })
        assertTrue(ex.errors.any { it.contains("finite") })
    }

    @Test
    fun rejectsMissingOutput() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin("com.example.empty", "Empty") {
                param("gain", 0f..2f, default = 1f)
            }
        }
        assertTrue(ex.errors.any { it.contains("output") })
    }

    @Test
    fun rejectsUnknownParameterAndBlankMetadata() {
        val graph = PluginGraph(
            id = " ",
            name = "",
            parameters = emptyList(),
            output = Signal.Gain(Signal.Input, Signal.Param("missing")),
        )
        val errors = graph.collectValidationErrors()
        assertTrue(errors.any { it.contains("id") })
        assertTrue(errors.any { it.contains("name") })
        assertTrue(errors.any { it.contains("Unknown parameter") })
    }

    @Test
    fun rejectsNonFiniteConstant() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin("com.example.nan", "NaN") {
                output(input.gain(Float.POSITIVE_INFINITY))
            }
        }
        assertTrue(ex.errors.any { it.contains("finite") })
    }

    @Test
    fun buildsValidSidechainCompressorAndMathNodes() {
        val graph = plugin(id = "com.example.comp", name = "Comp") {
            val thresh = param("threshold", -40f..0f, default = -18f)
            val ratio = param("ratio", 1f..20f, default = 4f)
            val wet = input.compressor(sidechain = sidechain, thresholdDb = thresh, ratio = ratio, attack = 10.ms, release = 100.ms)
            output(input.mix(wet.abs().dbToLin().linToDb(), amount = 0.5f))
        }

        assertEquals("com.example.comp", graph.id)
        assertEquals(2, graph.parameters.size)
        assertTrue(graph.output is Signal.Mix)
    }

    @Test
    fun buildsValidBiquadAndFractionalDelayNodes() {
        val graph = plugin(id = "com.example.biquad", name = "BiquadDelay") {
            val cutoff = param("cutoff", 20f..20000f, default = 1000f)
            val wet = input.biquad(BiquadType.Lowpass, cutoff = cutoff)
                .fractionalDelay(timeMs = 15.ms, feedback = 0.2f)
            output(wet)
        }

        assertEquals("com.example.biquad", graph.id)
        assertTrue(graph.output is Signal.CustomNode)
    }
}
