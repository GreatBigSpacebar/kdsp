package kdsp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class KdspFeatureTest {

    private fun SignalScope.softClip(input: Signal, drive: Signal): Signal =
        (input * drive).clip(-1f, 1f)

    private fun ModuleBuilder.echoChain(input: Signal): Signal {
        val tone = param("tone", 200f..12_000f, default = 4_000f)
        val feedback = param("feedback", 0f..0.9f, default = 0.35f)
        return input.lowpass(tone).delay(350.ms, feedback)
    }

    @Test
    fun installBuiltInFeaturesAndWin32Ui() {
        val graph = plugin(id = "com.example.echo", name = "Echo") {
            val ports = install(AudioPorts.Stereo)
            assertEquals(2, ports.channels)

            install(StatePersistence)
            val smoothing = install(ParameterSmoothing) { timeMs = 10f }
            assertEquals(10f, smoothing.timeMs)

            val tail = install(TailReporting) { seconds = 1.5 }
            assertEquals(1.5, tail.seconds)

            val wet = echoChain(input)
            output(input.mix(wet, 0.5f))

            install(Win32Ui) {
                size(320, 190)
                knob("tone", label = "Tone")
                knob("feedback", label = "Feedback")
            }
        }

        val ui = assertNotNull(graph.ui)
        assertEquals(320, ui.width)
        assertEquals(190, ui.height)
        assertEquals(
            listOf(
                UiControl("tone", "Tone"),
                UiControl("feedback", "Feedback"),
            ),
            ui.controls,
        )
    }

    @Test
    fun signalScopeAndModuleBuilderComposeCleanly() {
        val graph = plugin(id = "com.example.drive", name = "Drive") {
            val drive = param("drive", 1f..10f, default = 2f)
            output(softClip(input, drive))
        }

        assertEquals(
            Signal.Clip(Signal.Multiply(Signal.Input, Signal.Param("drive")), -1f, 1f),
            graph.output,
        )
    }

    @Test
    fun moduleAndDspBlocksComposeCleanly() {
        val graph = plugin(id = "com.example.multimodule", name = "MultiModule") {
            install(AudioPorts.Stereo)
            val dry = input
            val echoed = module { echoChain(dry) }
            val driven = module {
                val drive = param("drive", 1f..5f, default = 1.5f)
                softClip(echoed, drive)
            }
            output(dry.mix(driven, 0.5f))
        }

        assertEquals(3, graph.parameters.size)
        assertEquals(listOf("tone", "feedback", "drive"), graph.parameters.map { it.key })
    }
}
