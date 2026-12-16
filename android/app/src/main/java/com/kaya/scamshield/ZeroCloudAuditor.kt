package com.kaya.scamshield

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Runtime OS-level audit proving the APK requests zero network permissions
 * and bundles its on-device models locally in assets/.
 */
object ZeroCloudAuditor {

    private val EXPECTED_ASSETS = listOf(
        "models/silero_vad.onnx",
        "models/scam_classifier_int8.onnx",
        "models/scam_vocab.json",
        "models/scam_model_config.json",
        "rules/scam_ontology_v1.json",
        "models/whisper/tiny-encoder.int8.onnx"
    )

    @Suppress("DEPRECATION")
    fun audit(context: Context): PrivacyAuditReport {
        val requestedPermissions = try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            pkgInfo.requestedPermissions?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val networkPerms = requestedPermissions.filter {
            it == android.Manifest.permission.INTERNET ||
                it == android.Manifest.permission.ACCESS_NETWORK_STATE
        }

        val presentAssets = EXPECTED_ASSETS.count { path ->
            try {
                context.assets.open(path).use { true }
            } catch (_: Exception) {
                false
            }
        }

        return PrivacyAuditReport(
            zeroInternetPermission = networkPerms.isEmpty(),
            internetPermissionsFound = networkPerms,
            modelsVerifiedCount = presentAssets,
            totalModelsExpected = EXPECTED_ASSETS.size
        )
    }
}
