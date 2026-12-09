package com.guavacare.ai.research

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.example.BuildConfig
import com.guavacare.ai.ai.featureextractor.ModelFileStorage
import com.guavacare.ai.ai.featureextractor.TFLiteTensorMetadata
import com.guavacare.ai.core.constants.ModelConstants
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Collects authentic Android hardware, OS, memory, LiteRT runtime, model tensor,
 * and offline/network connectivity telemetry directly from the running device.
 */
class DeviceInfoCollector(
    private val context: Context,
    private val modelFileStorage: ModelFileStorage = ModelFileStorage(context)
) {

    fun collect(
        tensorMetadata: TFLiteTensorMetadata? = null,
        classifierStrategy: String = "OVO",
        threadCount: Int = ResearchBenchmarkRunner.BENCHMARK_THREAD_COUNT,
        batchSize: Int = ResearchBenchmarkRunner.BENCHMARK_BATCH_SIZE
    ): DeviceRuntimeInfo {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val airplaneMode = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)

        val netSnapshot = inspectNetworkState()
        val modelSourceAndSize = inspectModelSourceAndSize()

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeUnless { it.isNullOrBlank() || it.equals("unknown", ignoreCase = true) }
                ?: Build.HARDWARE
        } else {
            Build.HARDWARE
        }

        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = supportedAbis.firstOrNull() ?: "unknown"

        return DeviceRuntimeInfo(
            capturedAtIsoUtc = currentIsoUtcTimestamp(),
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            applicationId = context.packageName,
            manufacturer = Build.MANUFACTURER ?: "unknown",
            brand = Build.BRAND ?: "unknown",
            model = Build.MODEL ?: "unknown",
            device = Build.DEVICE ?: "unknown",
            hardware = Build.HARDWARE ?: "unknown",
            socModel = socModel ?: "unknown",
            androidVersion = Build.VERSION.RELEASE ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH ?: "unknown",
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            totalRamBytes = memInfo.totalMem,
            availableRamBytes = memInfo.availMem,
            inferenceRuntime = "Google AI Edge LiteRT 2.3.2",
            executionBackend = "CPU (Default XNNPACK/TFLite CPU, no GPU/NNAPI delegates)",
            threadCount = threadCount,
            batchSize = batchSize,
            modelAssetPath = ModelConstants.TFLITE_MODEL_ASSET_PATH,
            modelSource = modelSourceAndSize.first,
            modelSizeBytes = modelSourceAndSize.second,
            inputTensorShape = tensorMetadata?.inputShape?.contentToString() ?: "[1, 224, 224, 3]",
            featureOutputShape = tensorMetadata?.outputFeatureShape?.contentToString() ?: "[1, 1280]",
            spatialMapOutputShape = tensorMetadata?.spatialMapShape?.contentToString() ?: "[1, 7, 7, 1280]",
            classifierStrategy = classifierStrategy,
            airplaneModeEnabled = airplaneMode,
            networkConnected = netSnapshot.connected,
            wifiConnected = netSnapshot.wifi,
            cellularConnected = netSnapshot.cellular,
            networkDisabledDuringTest = !netSnapshot.connected,
            activeNetworkTransports = netSnapshot.transports
        )
    }

    private data class NetworkSnapshot(
        val connected: Boolean,
        val wifi: Boolean,
        val cellular: Boolean,
        val transports: List<String>
    )

    private fun inspectNetworkState(): NetworkSnapshot {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return NetworkSnapshot(false, false, false, emptyList())
            val activeNetwork = cm.activeNetwork
                ?: return NetworkSnapshot(false, false, false, emptyList())
            val caps = cm.getNetworkCapabilities(activeNetwork)
                ?: return NetworkSnapshot(false, false, false, emptyList())

            val transports = mutableListOf<String>()
            val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            val bluetooth = caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)
            val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

            if (wifi) transports += "WIFI"
            if (cellular) transports += "CELLULAR"
            if (ethernet) transports += "ETHERNET"
            if (bluetooth) transports += "BLUETOOTH"
            if (vpn) transports += "VPN"

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                transports.isNotEmpty()
            NetworkSnapshot(
                connected = hasInternet,
                wifi = wifi,
                cellular = cellular,
                transports = transports
            )
        }.getOrDefault(NetworkSnapshot(false, false, false, emptyList()))
    }

    private fun inspectModelSourceAndSize(): Pair<String, Long> {
        if (modelFileStorage.hasImportedModel()) {
            val imported = modelFileStorage.importedModelFile()
            return "App Storage Imported Model" to imported.length()
        }
        val assetBytes = runCatching {
            context.assets.openFd(ModelConstants.TFLITE_MODEL_ASSET_PATH).use { it.declaredLength }
        }.getOrElse {
            runCatching {
                context.assets.open(ModelConstants.TFLITE_MODEL_ASSET_PATH).use { it.readBytes().size.toLong() }
            }.getOrDefault(0L)
        }
        return "Bundled APK Asset (v4.1 FP16 MobileNetV2 ConvMap)" to assetBytes
    }

    companion object {
        fun currentIsoUtcTimestamp(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date())
        }
    }
}
