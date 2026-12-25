package examples.echo

import kdsp.codegen.CppGenerator
import kdsp.core.ms
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.echo",
        name = "Echo",
    ) {
        val tone = param("tone", 200f..12_000f, default = 4_000f)
        val feedback = param("feedback", 0f..0.9f, default = 0.35f)
        val wet = input.lowpass(cutoff = tone)
            .delay(time = 350.ms, feedback = feedback)
        output(
            wet
        )
        ui(width = 320, height = 190) {
            knob(tone, "Tone")
            knob(feedback, "Feedback")
        }
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(
        CppGenerator.generateCMakeLists(
            graph
        )
    )
    println("Exported ${graph.name} (${graph.id}) to ${outDir.absolutePath}")
}
