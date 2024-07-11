package com.example.myapplication

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var scanButton: Button
    private lateinit var webButton: Button
    private lateinit var resultTextView: TextView
    private lateinit var webView: WebView
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var imageAnalysis: ImageAnalysis
    private var isAnalyzing = false

    companion object {
        private const val TAG = "MainActivity"
        private const val REQUEST_CODE_PERMISSIONS = 102
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }

    @SuppressLint("MissingInflatedId", "SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.viewFinder)
        scanButton = findViewById(R.id.button_scan)
        webButton = findViewById(R.id.button_web)
        resultTextView = findViewById(R.id.resultTextView)
        webView = findViewById(R.id.webView)

        webView.settings.javaScriptEnabled = true
        webView.webViewClient = WebViewClient()
        webView.loadUrl("http://172.16.12.12/lab_isp_cl/itsd_barcode_utilites_mk.LoginPageStep")
        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun goBackToCamera() {
                runOnUiThread {
                    showCameraView()
                }
            }
        }, "Android")

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)
        }

        scanButton.setOnClickListener {
            Log.d(TAG, "Scan button clicked!")
            if (!isAnalyzing) {
                startBarcodeScanning()
            }
        }

        webButton.setOnClickListener {
            showWebView()
        }

        cameraExecutor = Executors.newSingleThreadExecutor()
        showWebView()
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder()
                .build()
                .also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
            imageAnalysis = ImageAnalysis.Builder()
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor, BarcodeAnalyzer())
                }
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis)
            } catch (exc: Exception) {
                Log.e(TAG, "Use case binding failed", exc)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun allPermissionsGranted(): Boolean {
        return REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera()
            } else {
                finish()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    private fun startBarcodeScanning() {
        isAnalyzing = true
        imageAnalysis.setAnalyzer(cameraExecutor, BarcodeAnalyzer())
    }

    private fun showWebView() {
        previewView.visibility = View.GONE
        scanButton.visibility = View.GONE
        resultTextView.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webButton.visibility = View.GONE
    }

    private fun showCameraView() {
        previewView.visibility = View.VISIBLE
        scanButton.visibility = View.VISIBLE
        resultTextView.visibility = View.VISIBLE
        webView.visibility = View.GONE
        webButton.visibility = View.VISIBLE
    }

    private inner class BarcodeAnalyzer : ImageAnalysis.Analyzer {
        private val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_AZTEC, Barcode.FORMAT_EAN_13)
            .build()
        private val scanner = BarcodeScanning.getClient(options)

        @SuppressLint("UnsafeOptInUsageError", "SetTextI18n")
        override fun analyze(imageProxy: ImageProxy) {
            val mediaImage = imageProxy.image
            if (mediaImage != null && isAnalyzing) {
                val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        for (barcode in barcodes) {
                            val rawValue = barcode.displayValue
                            Log.d(TAG, "Barcode detected: $rawValue")
                            runOnUiThread {

                                var valueWithoutChecksum=barcode.rawValue
                                val rawValue = barcode.rawValue
                                if (barcode.format === Barcode.FORMAT_EAN_13 && rawValue != null) {
                                // Удаление последнего символа из строки, который является контрольной суммой
                                     valueWithoutChecksum = rawValue.substring(0, rawValue.length - 1)
                                // Теперь 'valueWithoutChecksum' содержит значение EAN-13 без контрольной суммы
                                }

                                resultTextView.text = valueWithoutChecksum //"Barcode detected: $rawValue"
                                webView.loadUrl("javascript:showResult('$valueWithoutChecksum')")
                                webView.loadUrl("javascript:PassSKU('$valueWithoutChecksum')")
                                showWebView()
                            }
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Barcode scanning failed", e)
                    }
                    .addOnCompleteListener {
                        imageProxy.close()
                        isAnalyzing = false
                    }
            } else {
                imageProxy.close()
                isAnalyzing = false
            }
        }
    }
}