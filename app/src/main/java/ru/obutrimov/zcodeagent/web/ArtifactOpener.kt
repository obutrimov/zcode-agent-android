package ru.obutrimov.zcodeagent.web

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.obutrimov.zcodeagent.bridge.ArtifactReceiver
import ru.obutrimov.zcodeagent.diag.Diag
import java.util.concurrent.Executors

/**
 * Открытие собранного артефакта: изображение уходит системному просмотрщику через FileProvider, HTML читается
 * в наложение [ArtifactViewerState]. В diag — только вид и причина отказа, без имени и содержимого.
 */
object ArtifactOpener {

    // Переносы не идут параллельно: каталог артефактов один, прежний файл не должен исчезнуть под чтением.
    private val scope = CoroutineScope(SupervisorJob() + Executors.newSingleThreadExecutor().asCoroutineDispatcher())

    /** Поколение открытия: очистка отменяет ещё не начавшийся показ артефакта. */
    private val epoch = java.util.concurrent.atomic.AtomicInteger()

    fun open(context: Context, artifact: ArtifactReceiver.Assembled) {
        val app = context.applicationContext
        val ticket = epoch.incrementAndGet()
        scope.launch {
            if (ticket != epoch.get()) return@launch
            try {
                when {
                    artifact.mime.startsWith("image/") -> openImage(app, artifact)
                    artifact.mime == "text/html" -> openHtml(app, artifact)
                    else -> {
                        ArtifactStore.clear(app)
                        fail("no_app")
                    }
                }
            } catch (_: Exception) {
                ArtifactStore.clear(app)
                fail("read")
            }
        }
    }

    /** Очистка каталога в той же очереди, что и запись: не обгоняет и не подрезает идущий перенос. */
    fun clear(context: Context) {
        val app = context.applicationContext
        epoch.incrementAndGet()
        scope.launch {
            ArtifactStore.clear(app)
        }
    }

    private suspend fun openImage(context: Context, artifact: ArtifactReceiver.Assembled) {
        val file = ArtifactStore.write(context, artifact)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, artifact.mime)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            ArtifactStore.clear(context)
            fail("no_app")
            return
        }
        val opened = withContext(Dispatchers.Main) {
            try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
        if (opened) {
            Diag.event("artifact_opened", mapOf("kind" to "image"))
        } else {
            ArtifactStore.clear(context)
            fail("no_app")
        }
    }

    private suspend fun openHtml(context: Context, artifact: ArtifactReceiver.Assembled) {
        // Байты уже в памяти: файл в кэше нужен только изображению для системного просмотрщика. Прежний файл
        // убираем, как это делала запись, но без круга «запись — чтение» и лишней копии текста у потолка 50 МБ.
        ArtifactStore.clear(context)
        val html = artifact.bytes.toString(Charsets.UTF_8)
        withContext(Dispatchers.Main) {
            ArtifactViewerState.show(HtmlArtifact(artifact.name, html))
        }
        Diag.event("artifact_opened", mapOf("kind" to "html"))
    }

    private fun fail(reason: String) {
        Diag.event("artifact_open_failed", mapOf("reason" to reason))
    }
}