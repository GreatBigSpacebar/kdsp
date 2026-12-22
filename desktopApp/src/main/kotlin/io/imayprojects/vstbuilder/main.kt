package io.imayprojects.vstbuilder

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "VSTBuilder",
    ) {
        App()
    }
}
