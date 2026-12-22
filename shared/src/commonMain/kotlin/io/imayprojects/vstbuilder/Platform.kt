package io.imayprojects.vstbuilder

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
