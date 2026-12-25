package examples.compressor

import kdsp.codegen.CppGenerator
import kdsp.core.ms
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.compressor",
        name = "SidechainCompressor",
    ) {
        val threshold = param("threshold", -40f..0f, default = -18f)
        val ratio = param("ratio", 1f..20f, default = 4f)
        val mixParam = param("mix", 0f..1f, default = 1f)

        // Compressor returns 100% wet gain-reduced signal
        val wet = input.compressor(
            sidechain = sidechain,
            thresholdDb = threshold,
            ratio = ratio,
            attack = 10.ms,
            release = 100.ms,
        )

        // Dry/wet mixing is explicitly handled in the algorithm
        output(input.mix(wet, amount = mixParam))

        ui(width = 360, height = 200) {
            knob(threshold, "Threshold")
            knob(ratio, "Ratio")
            knob(mixParam, "Mix")
        }
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(
        CppGenerator.generateCMakeLists(graph)
    )
    println("Exported ${graph.name} (${graph.id}) to ${outDir.absolutePath}")
}
