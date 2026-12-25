package kdsp.preview

import kdsp.ui.*
import kotlin.test.Test
import kotlin.test.assertNotNull

class LayoutPreviewTest {

    @Test
    fun pluginMetadataContainsLayoutSpec() {
        val graph = plugin(id = "com.example.preview", name = "PreviewPlugin") {
            val gain = param("gain", 0f..2f, default = 1f)
            layout(width = 400, height = 200) {
                column {
                    knob(gain, "Gain")
                }
            }
            output(input.gain(gain))
        }

        val layoutSpec = graph.metadata["kdsp.layout"] as? LayoutSpec
        assertNotNull(layoutSpec)
    }
}
