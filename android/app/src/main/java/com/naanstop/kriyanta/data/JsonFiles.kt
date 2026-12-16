package com.naanstop.kriyanta.data

import android.util.Log
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** One JSON configuration for everything the app stores on disk. */
val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    prettyPrint = false
}

/** Small JSON-file helper: atomic writes (temp file + rename), tolerant reads. */
internal class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>) {
    private val lock = Any()

    fun read(): T? = synchronized(lock) {
        if (!file.exists()) return null
        runCatching { AppJson.decodeFromString(serializer, file.readText()) }
            .onFailure { Log.w("Kriyanta", "Could not read ${file.name}; starting fresh", it) }
            .getOrNull()
    }

    fun write(value: T) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(AppJson.encodeToString(serializer, value))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }.onFailure { Log.e("Kriyanta", "Could not write ${file.name}", it) }
    }

    fun delete() = synchronized(lock) { file.delete() }
}
