package com.example.videocompressor

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnSelectVideo: Button
    private lateinit var startAppAd: StartAppAd

    private val pickVideoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            prepareAndCompressVideo(uri)
        } else {
            tvStatus.text = "No video selected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        progressBar = findViewById(R.id.progressBar)
        btnSelectVideo = findViewById(R.id.btnSelectVideo)

        StartAppSDK.init(this, "YOUR_STARTIO_APP_ID", false)
        startAppAd = StartAppAd(this)
        startAppAd.loadAd()

        btnSelectVideo.setOnClickListener {
            pickVideoLauncher.launch("video/*")
        }
    }

    private fun prepareAndCompressVideo(videoUri: Uri) {
        btnSelectVideo.isEnabled = false
        progressBar.visibility = View.VISIBLE
        tvStatus.text = "Preparing video..."

        Thread {
            try {
                val inputFile = File(cacheDir, "temp_input.mp4")
                contentResolver.openInputStream(videoUri)?.use { input ->
                    FileOutputStream(inputFile).use { output -> input.copyTo(output) }
                }

                val outputFile = File(cacheDir, "compressed_${System.currentTimeMillis()}.mp4")
                val originalSizeMB = inputFile.length() / (1024.0 * 1024.0)

                runOnUiThread {
                    tvStatus.text = String.format("Compressing...\nOriginal: %.2f MB", originalSizeMB)
                }

                val cmd = "-y -i \"${inputFile.absolutePath}\" -vf \"scale='min(1080,iw)':-2\" -c:v libx264 -preset superfast -tune film -crf 27 -pix_fmt yuv420p -c:a aac -b:a 128k \"${outputFile.absolutePath}\""

                FFmpegKit.executeAsync(cmd) { session ->
                    if (ReturnCode.isSuccess(session.returnCode)) {
                        val compressedSizeMB = outputFile.length() / (1024.0 * 1024.0)
                        saveVideoToGallery(outputFile)
                        inputFile.delete()

                        runOnUiThread {
                            progressBar.visibility = View.GONE
                            btnSelectVideo.isEnabled = true
                            tvStatus.text = String.format("Saved to Gallery!\nBefore: %.2f MB -> Now: %.2f MB", originalSizeMB, compressedSizeMB)
                            showStartIoAd()
                        }
                    } else {
                        runOnUiThread {
                            progressBar.visibility = View.GONE
                            btnSelectVideo.isEnabled = true
                            tvStatus.text = "Compression failed!"
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    btnSelectVideo.isEnabled = true
                    tvStatus.text = "Error: ${e.message}"
                }
            }
        }.start()
    }

    private fun saveVideoToGallery(videoFile: File) {
        val fileName = "Compressed_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VideoCompressor")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val itemUri = contentResolver.insert(collection, values)

        itemUri?.let { uri ->
            contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(videoFile).use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
        }
        videoFile.delete()
    }

    private fun showStartIoAd() {
        startAppAd.showAd(object : AdDisplayListener {
            override fun adHidden(ad: Ad) { startAppAd.loadAd() }
            override fun adDisplayed(ad: Ad) {}
            override fun adClicked(ad: Ad) {}
            override fun adNotDisplayed(ad: Ad) {
                Toast.makeText(this@MainActivity, "Video saved to gallery", Toast.LENGTH_SHORT).show()
            }
        })
    }
}
