package com.kyu.widgetstudio.packages

import com.kyu.widgetstudio.core.model.WidgetDocument
import com.kyu.widgetstudio.core.model.WidgetManifest
import java.io.File

/** Lightweight, UI-facing summary of an installed package. */
data class WidgetPackage(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val installDirectory: String
)

/** A fully parsed installed package, ready to render. */
data class LoadedPackage(
    val manifest: WidgetManifest,
    val document: WidgetDocument,
    val directory: File
)
