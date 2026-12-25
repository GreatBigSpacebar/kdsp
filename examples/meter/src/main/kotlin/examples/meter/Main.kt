package examples.meter

import kdsp.codegen.CppGenerator
import kdsp.ui.*
import java.io.File
import javax.sound.midi.MidiEvent

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.spectralmeter",
        name = "SpectralMeter",
    ) {
        val mode = param("mode", 0f..2f, default = 0f) // 0: Peak, 1: RMS, 2: LUFS
        val threshold = param("threshold", -60f..0f, default = -18f)
        val gain = param("gain", 0f..2f, default = 1f)
        val speed = param("speed", 1f..4f, default = 1f)
        val inSignal = input

        layout(width = 520, height = 360) {
            column(modifier = Modifier.padding(16).background("#121212")) {
                row {
                    knob(gain, "Output Gain", modifier = Modifier.size(72, 72))
                    knob(speed, "Speed", modifier = Modifier.size(72, 72))
                    slider(threshold, "Threshold dB", modifier = Modifier.width(180))
                    slider(mode, "Meter Mode", modifier = Modifier.width(140))
                }
                meter("output_peak", "Peak Meter", modifier = Modifier.fillMaxSize())
                spectralWaterfall(inSignal, "Spectral Waterfall", modifier = Modifier.size(480, 160))
            }
        }

        output(input.gain(gain))
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(CppGenerator.generateCMakeLists(graph))
    println("Exported ${graph.name} (${graph.id}) to ${outDir.absolutePath}")
}
