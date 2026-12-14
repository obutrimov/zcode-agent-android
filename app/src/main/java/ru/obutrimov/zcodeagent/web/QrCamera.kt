package ru.obutrimov.zcodeagent.web

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Камера сканера QR-кода: предпросмотр и анализ кадров задней камерой. Создаётся на одно открытие сканера,
 * [release] освобождает камеру и исполнителя. Использование привязано к владельцу жизненного цикла: вне экрана
 * приложения камера освобождается сама.
 */
class QrCamera(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onTexts: (List<String>) -> Unit,
    private val onUnavailable: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null

    @Volatile
    private var released = false

    fun start(previewView: PreviewView) {
        // Activity спрашивает разрешение раньше; без него камера не открывается и здесь.
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onUnavailable()
            return
        }
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener(
            {
                // Сканер закрыли, пока готовился провайдер: камеру не занимать.
                if (released) return@addListener
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor, ::analyze)
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                } catch (_: Exception) {
                    // Камеры нет, она занята или запрещена: сканер сообщает об этом и закрывается.
                    onUnavailable()
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun release() {
        released = true
        provider?.unbindAll()
        provider = null
        executor.shutdown()
        scanner.close()
    }

    // Медиа-изображение кадра — API с обязательным согласием. Кадр закрывается всегда: после обработки или сразу.
    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyze(frame: ImageProxy) {
        val image = if (released) null else frame.image
        if (image == null) {
            frame.close()
            return
        }
        val input = InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees)
        try {
            scanner.process(input)
                .addOnSuccessListener { barcodes ->
                    if (!released) onTexts(barcodes.mapNotNull { it.rawValue })
                }
                .addOnCompleteListener { frame.close() }
        } catch (_: Exception) {
            // Сканер закрыли, пока кадр был в работе: исключение в исполнителе не должно ронять приложение.
            frame.close()
        }
    }
}
