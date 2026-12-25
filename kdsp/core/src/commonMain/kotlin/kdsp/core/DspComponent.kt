package kdsp.core

/**
 * SPI contract for custom stateful DSP components that lower to C++17 structs in `kdsp:codegen`.
 */
interface DspComponent {
    val id: String
    val cppStructName: String
    val includes: List<String> get() = emptyList()

    fun emitCppStruct(): String
    fun emitInitArgs(config: Map<String, Any>): String = ""
}
