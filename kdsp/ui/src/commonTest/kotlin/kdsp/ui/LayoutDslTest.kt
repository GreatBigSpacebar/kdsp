package kdsp.ui

import kdsp.core.GraphValidationException
import kdsp.ui.plugin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LayoutDslTest {

    @Test
    fun buildsValidLayoutPluginWithModifiersAndComponents() {
        val graph = plugin(id = "com.example.layout", name = "LayoutPlugin") {
            val gain = param("gain", 0f..2f, default = 1f)
            val tone = param("tone", 200f..12000f, default = 1000f)

            layout(width = 500, height = 300) {
                column(modifier = Modifier.padding(12).background("#1E1E1E")) {
                    row {
                        knob(gain, "Gain", modifier = Modifier.size(64, 64))
                        slider(tone, "Tone", modifier = Modifier.width(120))
                    }
                    box {
                        meter("output_peak", "Peak Meter")
                        canvas(modifier = Modifier.fillMaxSize())
                    }
                }
            }

            output(input.gain(gain))
        }

        assertEquals("com.example.layout", graph.id)
        assertEquals("LayoutPlugin", graph.name)
    }

    @Test
    fun rejectsUnknownParameterInLayout() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin(id = "com.example.badlayout", name = "BadLayout") {
                val gain = param("gain", 0f..2f, default = 1f)
                layout {
                    slider("unknown_param", "Unknown")
                }
                output(input.gain(gain))
            }
        }
        assertTrue(ex.errors.any { it.contains("Layout slider references unknown parameter") })
    }

    @Test
    fun rejectsInvalidLayoutDimensions() {
        val ex = assertFailsWith<GraphValidationException> {
            plugin(id = "com.example.dimlayout", name = "DimLayout") {
                val gain = param("gain", 0f..2f, default = 1f)
                layout(width = -100, height = 0) {
                    knob(gain, "Gain")
                }
                output(input.gain(gain))
            }
        }
        assertTrue(ex.errors.any { it.contains("Layout dimensions must be positive") })
    }
}
