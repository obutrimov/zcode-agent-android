package ru.obutrimov.zcodeagent.web

import android.content.Context
import ru.obutrimov.zcodeagent.R
import ru.obutrimov.zcodeagent.bridge.ArtifactReceiver
import java.io.File

/** Файлы артефактов в кэше: каталог один на сессию, перед новой записью очищается. */
object ArtifactStore {

    private const val DIRECTORY = "artifacts"

    fun directory(context: Context): File = File(context.cacheDir, DIRECTORY)

    /** Убирает прежние файлы: перенос начался заново, старый артефакт больше не нужен. */
    fun clear(context: Context) {
        directory(context).deleteRecursively()
    }

    /** Пишет собранный артефакт в очищенный каталог и возвращает файл. */
    fun write(context: Context, artifact: ArtifactReceiver.Assembled): File {
        val dir = directory(context)
        dir.deleteRecursively()
        if (!dir.mkdirs() && !dir.isDirectory) error(context.getString(R.string.artifact_store_error))
        val file = File(dir, ArtifactFiles.cleanName(artifact.name))
        file.writeBytes(artifact.bytes)
        return file
    }
}