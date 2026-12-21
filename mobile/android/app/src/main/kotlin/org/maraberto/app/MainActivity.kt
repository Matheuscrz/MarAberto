package org.maraberto.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.WindowManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MainActivity : FlutterActivity() {

    private val alarmChannelName = "org.maraberto.app/sos_alarm"
    private val sessionChannelName = "org.maraberto.app/session_storage"
    private val biometricChannelName = "org.maraberto.app/biometric_access"
    private val shiftLeaseChannelName = "org.maraberto.app/shift_lease"
    private val windowSecurityChannelName = "org.maraberto.app/window_security"
    private val mediaPickerChannelName = "org.maraberto.app/media_picker"

    private var pendingMediaResult: MethodChannel.Result? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        SosAlarmManager.ensureChannel(applicationContext)

        val messenger = flutterEngine.dartExecutor.binaryMessenger
        registerAlarmChannel(messenger)
        registerSessionChannel(messenger)
        registerBiometricChannel(messenger)
        registerShiftLeaseChannel(messenger)
        registerWindowSecurityChannel(messenger)
        registerMediaPickerChannel(messenger)
    }

    private fun registerAlarmChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, alarmChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "ensurePermission" -> {
                        ensureNotificationPermission()
                        result.success(true)
                    }
                    "alert" -> {
                        setLockScreenAlarmVisibility(true)
                        SosAlarmManager.alert(
                            applicationContext,
                            call.argument<String>("callId"),
                            call.argument<String>("distance"),
                        )
                        result.success(true)
                    }
                    "stop" -> {
                        SosAlarmManager.stop(applicationContext)
                        setLockScreenAlarmVisibility(false)
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun registerSessionChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, sessionChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "read" -> result.success(SecureSessionStore.read(applicationContext))
                    "write" -> {
                        val payload = call.argument<String>("payload")
                        if (payload.isNullOrEmpty()) {
                            SecureSessionStore.clear(applicationContext)
                        } else {
                            SecureSessionStore.write(applicationContext, payload)
                        }
                        result.success(true)
                    }
                    "clear" -> {
                        SecureSessionStore.clear(applicationContext)
                        result.success(true)
                    }
                    "readEncrypted" -> {
                        val key = call.argument<String>("key").orEmpty()
                        result.success(
                            if (key.isBlank()) null
                            else SecureSessionStore.readBlob(applicationContext, key),
                        )
                    }
                    "writeEncrypted" -> {
                        val key = call.argument<String>("key").orEmpty()
                        val payload = call.argument<String>("payload")
                        if (key.isNotBlank()) {
                            if (payload.isNullOrEmpty()) {
                                SecureSessionStore.deleteBlob(applicationContext, key)
                            } else {
                                SecureSessionStore.writeBlob(applicationContext, key, payload)
                            }
                        }
                        result.success(true)
                    }
                    "deleteEncrypted" -> {
                        val key = call.argument<String>("key").orEmpty()
                        if (key.isNotBlank()) {
                            SecureSessionStore.deleteBlob(applicationContext, key)
                        }
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun registerBiometricChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, biometricChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "isAvailable" -> result.success(isBiometricAvailable())
                    "isEnabled" -> result.success(
                        getSharedPreferences(BIOMETRIC_PREFS, Context.MODE_PRIVATE)
                            .getBoolean(BIOMETRIC_ENABLED, false),
                    )
                    "setEnabled" -> {
                        val enabled = call.argument<Boolean>("enabled") ?: false
                        getSharedPreferences(BIOMETRIC_PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .putBoolean(BIOMETRIC_ENABLED, enabled)
                            .apply()
                        result.success(true)
                    }
                    "authenticate" -> authenticateBiometric(
                        call.argument<String>("reason").orEmpty(),
                        result,
                    )
                    else -> result.notImplemented()
                }
            }
    }

    private fun isBiometricAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = getSystemService(android.hardware.biometrics.BiometricManager::class.java)
            if (manager != null) {
                val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    manager.canAuthenticate(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    manager.canAuthenticate()
                }
                return status == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
            }
        }
        return packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    }

    private fun authenticateBiometric(reason: String, result: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            result.error(
                "UNSUPPORTED",
                "O desbloqueio biométrico exige Android 9 ou superior.",
                null,
            )
            return
        }

        val completed = AtomicBoolean(false)
        fun finish(success: Boolean) {
            if (completed.compareAndSet(false, true)) result.success(success)
        }
        fun fail(message: String) {
            if (completed.compareAndSet(false, true)) {
                result.error("BIOMETRIC_ERROR", message, null)
            }
        }

        try {
            val executor = mainExecutor
            val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("MarAberto")
                .setSubtitle(reason)
                .setNegativeButton("Cancelar", executor) { _, _ -> finish(false) }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                executor,
                object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        authenticationResult: android.hardware.biometrics.BiometricPrompt.AuthenticationResult,
                    ) {
                        finish(true)
                    }

                    override fun onAuthenticationError(
                        errorCode: Int,
                        errString: CharSequence,
                    ) {
                        if (errorCode == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            errorCode == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        ) {
                            finish(false)
                        } else {
                            fail(errString.toString())
                        }
                    }
                },
            )
        } catch (error: Exception) {
            fail(error.message ?: "Não foi possível iniciar a biometria.")
        }
    }

    private fun registerShiftLeaseChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, shiftLeaseChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "start" -> {
                        val baseUrl = call.argument<String>("baseUrl").orEmpty()
                        val accessToken = call.argument<String>("accessToken").orEmpty()
                        if (baseUrl.isNotBlank() && accessToken.isNotBlank()) {
                            ShiftLeaseService.start(applicationContext, baseUrl, accessToken)
                        }
                        result.success(true)
                    }
                    "updateToken" -> {
                        ShiftLeaseService.updateToken(call.argument<String>("accessToken"))
                        result.success(true)
                    }
                    "stop" -> {
                        ShiftLeaseService.stop(applicationContext)
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun registerWindowSecurityChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, windowSecurityChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "setSecure" -> {
                        val enabled = call.argument<Boolean>("enabled") ?: false
                        runOnUiThread {
                            if (enabled) {
                                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            } else {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            }
                        }
                        result.success(true)
                    }
                    "copySensitive" -> {
                        val text = call.argument<String>("text").orEmpty()
                        val label = call.argument<String>("label").orEmpty().ifBlank { "Segredo" }
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (clipboard == null) {
                            result.success(false)
                            return@setMethodCallHandler
                        }
                        val clip = ClipData.newPlainText(label, text)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                            }
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean("android.content.extra.IS_SENSITIVE", true)
                            }
                        }
                        clipboard.setPrimaryClip(clip)
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                            {
                                try {
                                    val current = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (current == text) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                            clipboard.clearPrimaryClip()
                                        } else {
                                            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                                        }
                                    }
                                } catch (_: Exception) {}
                            },
                            120_000L,
                        )
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun registerMediaPickerChannel(messenger: BinaryMessenger) {
        MethodChannel(messenger, mediaPickerChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "pickImage" -> launchImagePicker(result)
                    "capturePhoto" -> launchCameraCapture(result)
                    else -> result.notImplemented()
                }
            }
    }

    private fun launchImagePicker(result: MethodChannel.Result) {
        pendingMediaResult?.success(null)
        pendingMediaResult = result
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PICK_IMAGE)
    }

    private fun launchCameraCapture(result: MethodChannel.Result) {
        pendingMediaResult?.success(null)
        pendingMediaResult = result
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        if (intent.resolveActivity(packageManager) != null) {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_CAPTURE_PHOTO)
        } else {
            pendingMediaResult = null
            result.success(null)
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_IMAGE && requestCode != REQUEST_CAPTURE_PHOTO) {
            return
        }
        val callback = pendingMediaResult ?: return
        pendingMediaResult = null
        if (resultCode != Activity.RESULT_OK || data == null) {
            callback.success(null)
            return
        }
        try {
            if (requestCode == REQUEST_PICK_IMAGE) {
                handlePickedImage(data, callback)
            } else {
                handleCapturedPhoto(data, callback)
            }
        } catch (_: Exception) {
            callback.success(null)
        }
    }

    private fun handlePickedImage(data: Intent, callback: MethodChannel.Result) {
        val uri = data.data
        if (uri == null) {
            callback.success(null)
            return
        }
        val bytes = contentResolver.openInputStream(uri)?.use { stream ->
            readLimitedBytes(stream, callback) ?: return
        }
        callback.success(bytes)
    }

    private fun readLimitedBytes(
        stream: java.io.InputStream,
        callback: MethodChannel.Result,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > MAX_MEDIA_BYTES) {
                callback.error("TOO_LARGE", "A imagem excede o limite de 6 MB.", null)
                return null
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun handleCapturedPhoto(data: Intent, callback: MethodChannel.Result) {
        @Suppress("DEPRECATION")
        val bitmap = data.extras?.get("data") as? Bitmap
        if (bitmap == null) {
            callback.success(null)
            return
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        callback.success(out.toByteArray())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun setLockScreenAlarmVisibility(enabled: Boolean) {
        runOnUiThread {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(enabled)
                setTurnScreenOn(enabled)
            } else {
                @Suppress("DEPRECATION")
                val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                if (enabled) {
                    window.addFlags(flags)
                } else {
                    window.clearFlags(flags)
                }
            }
        }
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        requestPermissions(
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_NOTIFICATIONS,
        )
    }

    private companion object {
        const val BIOMETRIC_PREFS = "maraberto_biometric_access"
        const val BIOMETRIC_ENABLED = "enabled"
        const val REQUEST_NOTIFICATIONS = 1001
        const val REQUEST_PICK_IMAGE = 1002
        const val REQUEST_CAPTURE_PHOTO = 1003
        const val MAX_MEDIA_BYTES = 6 * 1024 * 1024
    }
}

private object SecureSessionStore {
    private const val PREFS_NAME = "maraberto_secure_session"
    private const val KEY_PAYLOAD = "session_payload"
    private const val KEY_ALIAS = "maraberto_session_aes_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun write(context: Context, payload: String) {
        writeBlob(context, KEY_PAYLOAD, payload)
    }

    fun read(context: Context): String? {
        return readBlob(context, KEY_PAYLOAD)
    }

    fun writeBlob(context: Context, key: String, payload: String) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
            val combined = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
                ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(key, combined)
                .apply()
        } catch (_: Exception) {
            deleteBlob(context, key)
        }
    }

    fun readBlob(context: Context, key: String): String? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        val parts = raw.split(':', limit = 2)
        if (parts.size != 2) {
            deleteBlob(context, key)
            return null
        }
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            deleteBlob(context, key)
            null
        }
    }

    fun deleteBlob(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key)
            .apply()
    }

    fun clear(context: Context) {
        deleteBlob(context, KEY_PAYLOAD)
    }
}
