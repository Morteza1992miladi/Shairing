package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.model.FileCategory
import com.example.model.SelectedFileItem
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.text.DecimalFormat
import java.util.UUID
import kotlin.math.roundToLong

data class IncomingFileDestination(
    val uri: Uri,
    val outputStream: OutputStream,
    val finalizeFile: () -> Unit,
    val discardFile: () -> Unit
)

data class SeekableIncomingDestination(
    val uri: Uri,
    val pfd: android.os.ParcelFileDescriptor,
    val fileChannel: java.nio.channels.FileChannel,
    val finalizeFile: () -> Unit,
    val discardFile: () -> Unit
)

object FileStorageHelper {

    private const val APP_FOLDER = "SimpleShare"

    const val SUBFOLDER_APP = "اپلیکیشن"
    const val SUBFOLDER_AUDIO = "موزیک"
    const val SUBFOLDER_IMAGE = "عکس"
    const val SUBFOLDER_VIDEO = "ویدیوها"
    const val SUBFOLDER_FILES = "فایل‌ها"

    val ALL_SUBFOLDERS: List<String> = listOf(
        SUBFOLDER_APP,
        SUBFOLDER_AUDIO,
        SUBFOLDER_IMAGE,
        SUBFOLDER_VIDEO,
        SUBFOLDER_FILES
    )

    fun subfolderForCategory(category: FileCategory): String = when (category) {
        FileCategory.APP -> SUBFOLDER_APP
        FileCategory.AUDIO -> SUBFOLDER_AUDIO
        FileCategory.IMAGE -> SUBFOLDER_IMAGE
        FileCategory.VIDEO -> SUBFOLDER_VIDEO
        FileCategory.DOCUMENT,
        FileCategory.ARCHIVE,
        FileCategory.OTHER -> SUBFOLDER_FILES
    }

    fun ensureCustomSubfolders(context: Context, config: StorageFolderConfig): Boolean {
        if (!config.treeUriString.isNullOrBlank()) {
            val targetDir = resolveTargetDocumentDir(context, config) ?: return false
            ALL_SUBFOLDERS.forEach { sub ->
                findOrCreateDirectory(targetDir, sub) ?: return false
            }
            return true
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val mainFolder = effectiveDefaultFolderName(config.folderName)
            val baseDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), mainFolder)
            if (!baseDir.exists() && !baseDir.mkdirs()) return false
            ALL_SUBFOLDERS.forEach { sub ->
                val subDir = File(baseDir, sub)
                if (!subDir.exists() && !subDir.mkdirs()) return false
            }
        }
        return true
    }

    fun describeStorageLocation(context: Context, config: StorageFolderConfig): String {
        val localizedCtx = AppLanguageHelper.createLocalizedContext(context)
        if (!config.treeUriString.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(config.treeUriString) }.getOrNull()
            val docName = uri?.let { runCatching { DocumentFile.fromTreeUri(context, it)?.name }.getOrNull() }
            val decodedSegment = uri?.lastPathSegment?.let { seg ->
                val decoded = Uri.decode(seg)
                decoded.substringAfter("primary:", decoded).substringAfter(':', decoded)
            }?.takeIf { it.isNotBlank() }

            val baseName = decodedSegment ?: docName ?: localizedCtx.getString(R.string.settings_storage_default_location)
            val customSub = sanitizeFolderName(config.folderName)
            return if (customSub.isNotBlank() && !baseName.endsWith("/$customSub") && baseName != customSub) {
                "$baseName/$customSub"
            } else {
                baseName
            }
        }

        val mainFolder = effectiveDefaultFolderName(config.folderName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Download/$mainFolder"
        } else {
            "${localizedCtx.getString(R.string.settings_storage_default_location)}/$mainFolder"
        }
    }

    private fun effectiveDefaultFolderName(raw: String): String {
        val clean = sanitizeFolderName(raw)
        return clean.ifBlank { APP_FOLDER }
    }

    private fun sanitizeFolderName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    }

    private fun resolveTargetDocumentDir(context: Context, config: StorageFolderConfig): DocumentFile? {
        val uriStr = config.treeUriString?.takeIf { it.isNotBlank() } ?: return null
        val treeUri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        if (!root.exists() || !root.canWrite()) return null

        val cleanSub = sanitizeFolderName(config.folderName)
        if (cleanSub.isBlank() || root.name == cleanSub) {
            return root
        }
        return findOrCreateDirectory(root, cleanSub) ?: root
    }

    private fun findOrCreateDirectory(parent: DocumentFile, name: String): DocumentFile? {
        val existing = runCatching {
            parent.listFiles().firstOrNull { it.isDirectory && it.name == name }
        }.getOrNull()
        if (existing != null) return existing
        return runCatching { parent.createDirectory(name) }.getOrNull()
    }

    private fun uniqueDocumentName(dir: DocumentFile, name: String): String {
        val existingNames = runCatching {
            dir.listFiles().mapNotNull { it.name }.toSet()
        }.getOrDefault(emptySet())
        if (name !in existingNames) return name
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var count = 1
        var candidate = "${base}_$count$ext"
        while (candidate in existingNames) {
            count++
            candidate = "${base}_$count$ext"
        }
        return candidate
    }

    fun extractSharedUris(context: Context, intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val action = intent.action ?: return emptyList()
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            return emptyList()
        }

        val uris = LinkedHashSet<Uri>()

        if (action == Intent.ACTION_SEND) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                uris.add(it)
            }
        } else {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.forEach {
                uris.add(it)
            }
        }

        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        if (uris.isEmpty() && action == Intent.ACTION_SEND) {
            val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if (!sharedText.isNullOrBlank()) {
                val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
                createTempTextFileUri(context, subject, sharedText)?.let { uris.add(it) }
            }
        }

        return uris.toList()
    }

    private fun createTempTextFileUri(context: Context, subject: String?, text: String): Uri? {
        return runCatching {
            val dir = File(context.cacheDir, "shared_text").apply { if (!exists()) mkdirs() }
            val safeBase = sanitizeFileName(subject ?: "shared_note").take(40)
            val file = File(dir, "${safeBase}_${System.currentTimeMillis()}.txt")
            file.writeText(text, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    fun resolveSelectedFile(context: Context, uri: Uri): SelectedFileItem? {
        return runCatching {
            val resolver = context.contentResolver
            var displayName: String? = null
            var sizeBytes = 0L

            if (uri.scheme.equals("file", ignoreCase = true)) {
                val file = uri.path?.let { File(it) }
                if (file != null && file.exists()) {
                    displayName = file.name
                    sizeBytes = file.length()
                }
            } else {
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                                    displayName = cursor.getString(nameIdx)
                                }
                                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                    sizeBytes = cursor.getLong(sizeIdx)
                                }
                            }
                        }
                }

                if (displayName.isNullOrBlank()) {
                    runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                                        displayName = cursor.getString(nameIdx)
                                    }
                                }
                            }
                    }
                }

                if (sizeBytes <= 0L) {
                    runCatching {
                        resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                            if (afd.length > 0L) sizeBytes = afd.length
                        }
                    }
                }

                if (sizeBytes <= 0L) {
                    runCatching {
                        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                            if (pfd.statSize > 0L) sizeBytes = pfd.statSize
                        }
                    }
                }
            }

            val resolvedName = displayName?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: "file_${System.currentTimeMillis()}"

            val mimeType = resolver.getType(uri)
                ?: guessMimeTypeFromName(resolvedName)
                ?: "application/octet-stream"

            val category = categorize(mimeType, resolvedName)

            SelectedFileItem(
                id = UUID.randomUUID().toString(),
                uri = uri,
                name = resolvedName,
                sizeBytes = sizeBytes.coerceAtLeast(0L),
                mimeType = mimeType,
                category = category
            )
        }.getOrNull()
    }

    fun openInputStream(context: Context, uri: Uri): java.io.InputStream? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = uri.path?.let { File(it) } ?: return null
            return runCatching { file.inputStream() }.getOrNull()
        }
        return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }

    fun openReadOnlyParcelFileDescriptor(context: Context, uri: Uri): android.os.ParcelFileDescriptor? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = uri.path?.let { File(it) } ?: return null
            if (!file.exists()) return null
            return runCatching {
                android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull()
        }
        return runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    }

    fun createIncomingSeekableDestination(
        context: Context,
        rawFileName: String,
        mimeType: String,
        category: FileCategory,
        storageConfig: StorageFolderConfig = StorageFolderConfig()
    ): SeekableIncomingDestination? {
        val safeName = sanitizeFileName(rawFileName)
        val resolvedMime = mimeType.ifBlank { guessMimeTypeFromName(safeName) ?: "application/octet-stream" }
        val subFolder = subfolderForCategory(category)

        // 1. Custom SAF folder chosen by user
        if (!storageConfig.treeUriString.isNullOrBlank()) {
            val targetDir = resolveTargetDocumentDir(context, storageConfig)
            val subDir = targetDir?.let { findOrCreateDirectory(it, subFolder) }
            if (subDir != null) {
                val uniqueName = uniqueDocumentName(subDir, safeName)
                val docFile = runCatching { subDir.createFile(resolvedMime, uniqueName) }.getOrNull()
                if (docFile != null) {
                    val resolver = context.contentResolver
                    val directPfd = runCatching { resolver.openFileDescriptor(docFile.uri, "rw") }.getOrNull()
                    if (directPfd != null) {
                        val fos = java.io.FileOutputStream(directPfd.fileDescriptor)
                        val channel = fos.channel
                        if (runCatching { channel.position() }.isSuccess) {
                            return SeekableIncomingDestination(
                                uri = docFile.uri,
                                pfd = directPfd,
                                fileChannel = channel,
                                finalizeFile = {
                                    runCatching { fos.close() }
                                    runCatching { directPfd.close() }
                                },
                                discardFile = {
                                    runCatching { fos.close() }
                                    runCatching { directPfd.close() }
                                    runCatching { docFile.delete() }
                                }
                            )
                        } else {
                            runCatching { fos.close() }
                            runCatching { directPfd.close() }
                        }
                    }

                    // Staging fallback if provider doesn't support random-write PFD directly
                    val stageDir = File(context.cacheDir, "saf_stage").apply { if (!exists()) mkdirs() }
                    val stageFile = uniqueFile(stageDir, uniqueName)
                    val raf = RandomAccessFile(stageFile, "rw")
                    val stagePfd = android.os.ParcelFileDescriptor.open(
                        stageFile,
                        android.os.ParcelFileDescriptor.MODE_READ_WRITE
                    )
                    return SeekableIncomingDestination(
                        uri = docFile.uri,
                        pfd = stagePfd,
                        fileChannel = raf.channel,
                        finalizeFile = {
                            runCatching { raf.close() }
                            runCatching { stagePfd.close() }
                            var copied = false
                            runCatching {
                                resolver.openOutputStream(docFile.uri)?.use { out ->
                                    stageFile.inputStream().use { input -> input.copyTo(out) }
                                    out.flush()
                                    copied = true
                                }
                            }
                            runCatching { stageFile.delete() }
                            if (!copied) {
                                runCatching { docFile.delete() }
                            }
                        },
                        discardFile = {
                            runCatching { raf.close() }
                            runCatching { stagePfd.close() }
                            runCatching { stageFile.delete() }
                            runCatching { docFile.delete() }
                        }
                    )
                }
            }
        }

        // 2. Unified MediaStore Download/<FolderName>/<Subfolder> on Android 10+
        val mainFolder = effectiveDefaultFolderName(storageConfig.folderName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/$mainFolder/$subFolder"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val insertedUri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (insertedUri != null) {
                val pfd = runCatching { resolver.openFileDescriptor(insertedUri, "rw") }.getOrNull()
                if (pfd != null) {
                    val fos = java.io.FileOutputStream(pfd.fileDescriptor)
                    val ch = fos.channel
                    if (runCatching { ch.position() }.isSuccess) {
                        return SeekableIncomingDestination(
                            uri = insertedUri,
                            pfd = pfd,
                            fileChannel = ch,
                            finalizeFile = {
                                runCatching { fos.close() }
                                runCatching { pfd.close() }
                                runCatching {
                                    val doneValues = ContentValues().apply {
                                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                                    }
                                    resolver.update(insertedUri, doneValues, null, null)
                                }
                            },
                            discardFile = {
                                runCatching { fos.close() }
                                runCatching { pfd.close() }
                                runCatching { resolver.delete(insertedUri, null, null) }
                            }
                        )
                    } else {
                        runCatching { fos.close() }
                        runCatching { pfd.close() }
                    }
                }

                // Verify MediaStore provider supports opening write stream before committing to its URI
                val canWriteStream = runCatching {
                    resolver.openFileDescriptor(insertedUri, "w")?.use { true } ?: false
                }.getOrDefault(false)

                if (canWriteStream) {
                    // Staging fallback when MediaStore PFD does not support random-write FileChannel
                    val stageDir = File(context.cacheDir, "ms_stage").apply { if (!exists()) mkdirs() }
                    val stageFile = uniqueFile(stageDir, safeName)
                    val raf = RandomAccessFile(stageFile, "rw")
                    val stagePfd = android.os.ParcelFileDescriptor.open(
                        stageFile,
                        android.os.ParcelFileDescriptor.MODE_READ_WRITE
                    )
                    return SeekableIncomingDestination(
                        uri = insertedUri,
                        pfd = stagePfd,
                        fileChannel = raf.channel,
                        finalizeFile = {
                            runCatching { raf.close() }
                            runCatching { stagePfd.close() }
                            var copied = false
                            runCatching {
                                resolver.openOutputStream(insertedUri)?.use { out ->
                                    stageFile.inputStream().use { input -> input.copyTo(out) }
                                    out.flush()
                                    copied = true
                                }
                            }
                            if (copied) {
                                runCatching {
                                    val doneValues = ContentValues().apply {
                                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                                    }
                                    resolver.update(insertedUri, doneValues, null, null)
                                }
                            } else {
                                runCatching { resolver.delete(insertedUri, null, null) }
                            }
                            runCatching { stageFile.delete() }
                        },
                        discardFile = {
                            runCatching { raf.close() }
                            runCatching { stagePfd.close() }
                            runCatching { stageFile.delete() }
                            runCatching { resolver.delete(insertedUri, null, null) }
                        }
                    )
                } else {
                    runCatching { resolver.delete(insertedUri, null, null) }
                }
            }
        }

        // 3. Fallback for API 24-28 or unwritable MediaStore
        val baseDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "$mainFolder/$subFolder")
        if (!baseDir.exists()) baseDir.mkdirs()
        val targetFile = uniqueFile(baseDir, safeName)
        val raf = RandomAccessFile(targetFile, "rw")
        val pfd = android.os.ParcelFileDescriptor.open(targetFile, android.os.ParcelFileDescriptor.MODE_READ_WRITE)
        val contentUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile
            )
        }.getOrElse { Uri.fromFile(targetFile) }
        return SeekableIncomingDestination(
            uri = contentUri,
            pfd = pfd,
            fileChannel = raf.channel,
            finalizeFile = {
                runCatching { raf.close() }
                runCatching { pfd.close() }
            },
            discardFile = {
                runCatching { raf.close() }
                runCatching { pfd.close() }
                runCatching { targetFile.delete() }
            }
        )
    }

    fun createIncomingDestination(
        context: Context,
        rawFileName: String,
        mimeType: String,
        category: FileCategory,
        storageConfig: StorageFolderConfig = StorageFolderConfig()
    ): IncomingFileDestination {
        val safeName = sanitizeFileName(rawFileName)
        val resolvedMime = mimeType.ifBlank { guessMimeTypeFromName(safeName) ?: "application/octet-stream" }
        val subFolder = subfolderForCategory(category)

        // 1. Custom SAF folder chosen by user
        if (!storageConfig.treeUriString.isNullOrBlank()) {
            val targetDir = resolveTargetDocumentDir(context, storageConfig)
            val subDir = targetDir?.let { findOrCreateDirectory(it, subFolder) }
            if (subDir != null) {
                val uniqueName = uniqueDocumentName(subDir, safeName)
                val docFile = runCatching { subDir.createFile(resolvedMime, uniqueName) }.getOrNull()
                if (docFile != null) {
                    val stream = runCatching { context.contentResolver.openOutputStream(docFile.uri) }.getOrNull()
                    if (stream != null) {
                        return IncomingFileDestination(
                            uri = docFile.uri,
                            outputStream = stream,
                            finalizeFile = { /* SAF stream flushed & closed */ },
                            discardFile = { runCatching { docFile.delete() } }
                        )
                    } else {
                        runCatching { docFile.delete() }
                    }
                }
            }
        }

        // 2. Unified MediaStore Download/<FolderName>/<Subfolder> on Android 10+
        val mainFolder = effectiveDefaultFolderName(storageConfig.folderName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/$mainFolder/$subFolder"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val insertedUri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (insertedUri != null) {
                val stream = runCatching { resolver.openOutputStream(insertedUri) }.getOrNull()
                if (stream != null) {
                    return IncomingFileDestination(
                        uri = insertedUri,
                        outputStream = stream,
                        finalizeFile = {
                            runCatching {
                                val doneValues = ContentValues().apply {
                                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                                }
                                resolver.update(insertedUri, doneValues, null, null)
                            }
                        },
                        discardFile = {
                            runCatching { resolver.delete(insertedUri, null, null) }
                        }
                    )
                } else {
                    runCatching { resolver.delete(insertedUri, null, null) }
                }
            }
        }

        // 3. Fallback for API 24-28 or unwritable MediaStore (Zero storage permissions via app external files dir + FileProvider)
        val baseDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "$mainFolder/$subFolder")
        if (!baseDir.exists()) baseDir.mkdirs()
        val targetFile = uniqueFile(baseDir, safeName)
        val outputStream = targetFile.outputStream()
        val contentUri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile
            )
        }.getOrElse { Uri.fromFile(targetFile) }

        return IncomingFileDestination(
            uri = contentUri,
            outputStream = outputStream,
            finalizeFile = { /* File already written to disk */ },
            discardFile = { runCatching { targetFile.delete() } }
        )
    }

    fun openReceivedFile(
        context: Context,
        uriString: String,
        mimeType: String,
        apkPackageName: String = ""
    ): Boolean {
        val isApk = mimeType.equals("application/vnd.android.package-archive", ignoreCase = true) ||
            uriString.endsWith(".apk", ignoreCase = true)
        if (isApk) {
            val resolvedPkg = apkPackageName.ifBlank { extractApkPackageName(context, uriString).orEmpty() }
            if (resolvedPkg.isNotBlank()) {
                val storeIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$resolvedPkg")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(storeIntent) }.isSuccess) {
                    return true
                }
            }
            return shareFile(context, uriString, mimeType)
        }

        return runCatching {
            val parsed = Uri.parse(uriString)
            val viewUri = if (parsed.scheme.equals("file", ignoreCase = true)) {
                val srcFile = parsed.path?.let { File(it) }
                if (srcFile != null && srcFile.exists()) {
                    runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", srcFile)
                    }.getOrElse {
                        val shareDir = File(context.cacheDir, "shared_apks").apply { if (!exists()) mkdirs() }
                        val cachedCopy = File(shareDir, sanitizeFileName(srcFile.name))
                        if (!cachedCopy.exists() || cachedCopy.length() != srcFile.length()) {
                            srcFile.inputStream().use { input ->
                                cachedCopy.outputStream().use { output -> input.copyTo(output) }
                            }
                        }
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedCopy)
                    }
                } else {
                    parsed
                }
            } else {
                parsed
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(viewUri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun extractApkPackageName(context: Context, uriString: String): String? {
        return runCatching {
            val uri = Uri.parse(uriString)
            val pm = context.packageManager
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val path = uri.path ?: return@runCatching null
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, 0)?.packageName
            } else {
                val tmp = File(context.cacheDir, "inspect_apk_${System.currentTimeMillis()}.apk")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(tmp.absolutePath, 0)?.packageName
                } finally {
                    runCatching { tmp.delete() }
                }
            }
        }.getOrNull()
    }

    fun shareFile(context: Context, uriString: String, mimeType: String): Boolean {
        return runCatching {
            val parsed = Uri.parse(uriString)
            val shareUri = if (parsed.scheme.equals("file", ignoreCase = true)) {
                val srcFile = parsed.path?.let { File(it) }
                if (srcFile != null && srcFile.exists()) {
                    val shareDir = File(context.cacheDir, "shared_apks").apply { if (!exists()) mkdirs() }
                    val cachedCopy = File(shareDir, sanitizeFileName(srcFile.name))
                    if (!cachedCopy.exists() || cachedCopy.length() != srcFile.length()) {
                        srcFile.inputStream().use { input ->
                            cachedCopy.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedCopy)
                } else {
                    parsed
                }
            } else {
                parsed
            }

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, shareUri)
                clipData = android.content.ClipData.newUri(context.contentResolver, "file", shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooserTitle = AppLanguageHelper.createLocalizedContext(context)
                .getString(R.string.share_file_chooser)
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun categorize(mimeType: String, fileName: String): FileCategory {
        val lowerMime = mimeType.lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            lowerMime == "application/vnd.android.package-archive" || ext == "apk" -> FileCategory.APP
            lowerMime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic") -> FileCategory.IMAGE
            lowerMime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp") -> FileCategory.VIDEO
            lowerMime.startsWith("audio/") || ext in setOf("mp3", "wav", "aac", "flac", "ogg", "m4a") -> FileCategory.AUDIO
            ext in setOf("zip", "rar", "7z", "tar", "gz") || lowerMime.contains("zip") || lowerMime.contains("compressed") -> FileCategory.ARCHIVE
            lowerMime.startsWith("text/") || lowerMime.contains("pdf") || lowerMime.contains("document") ||
                ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv") -> FileCategory.DOCUMENT
            else -> FileCategory.OTHER
        }
    }

    fun formatBytes(bytes: Long): String {
        val symbols = java.text.DecimalFormatSymbols(java.util.Locale.US)
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${DecimalFormat("0.#", symbols).format(kb)} KB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return "${DecimalFormat("0.##", symbols).format(mb)} MB"
        val gb = mb / 1024.0
        return "${DecimalFormat("0.##", symbols).format(gb)} GB"
    }

    fun formatSpeed(bytesPerSec: Double): String {
        val symbols = java.text.DecimalFormatSymbols(java.util.Locale.US)
        if (bytesPerSec <= 0.0) return "0 MB/s"
        val mbPerSec = bytesPerSec / (1024.0 * 1024.0)
        return if (mbPerSec >= 1.0) {
            "${DecimalFormat("0.0", symbols).format(mbPerSec)} MB/s"
        } else {
            val kbPerSec = bytesPerSec / 1024.0
            "${DecimalFormat("0", symbols).format(kbPerSec)} KB/s"
        }
    }

    fun formatEta(seconds: Long, context: Context? = null): String {
        val localized = context?.let { AppLanguageHelper.createLocalizedContext(it) }
        if (seconds <= 0L) {
            return localized?.getString(R.string.time_moments) ?: "چند لحظه"
        }
        val mins = seconds / 60L
        val secs = seconds % 60L
        return if (localized != null) {
            when {
                mins >= 60L -> localized.getString(R.string.time_hours_minutes, mins / 60, mins % 60)
                mins > 0L -> localized.getString(R.string.time_minutes_seconds, mins, secs)
                else -> localized.getString(R.string.time_seconds_only, secs)
            }
        } else {
            when {
                mins >= 60L -> "${mins / 60} ساعت و ${mins % 60} دقیقه"
                mins > 0L -> "$mins دقیقه و $secs ثانیه"
                else -> "$secs ثانیه"
            }
        }
    }

    fun formatDuration(seconds: Long, context: Context? = null): String {
        val safe = seconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        val localized = context?.let { AppLanguageHelper.createLocalizedContext(it) }
        return if (localized != null) {
            when {
                hours > 0L -> localized.getString(R.string.time_hours_minutes_seconds, hours, mins, secs)
                mins > 0L -> localized.getString(R.string.time_minutes_seconds, mins, secs)
                else -> localized.getString(R.string.time_seconds_only, secs)
            }
        } else {
            when {
                hours > 0L -> "$hours ساعت و $mins دقیقه و $secs ثانیه"
                mins > 0L -> "$mins دقیقه و $secs ثانیه"
                else -> "$secs ثانیه"
            }
        }
    }

    fun formatRelativeTime(timestampMillis: Long, context: Context? = null): String {
        val diffSec = ((System.currentTimeMillis() - timestampMillis) / 1000L).coerceAtLeast(0L)
        val localized = context?.let { AppLanguageHelper.createLocalizedContext(it) }
        return if (localized != null) {
            when {
                diffSec < 60L -> localized.getString(R.string.time_just_now)
                diffSec < 3600L -> localized.getString(R.string.time_minutes_ago, diffSec / 60)
                diffSec < 86400L -> localized.getString(R.string.time_hours_ago, diffSec / 3600)
                else -> localized.getString(R.string.time_days_ago, (diffSec / 86400.0).roundToLong())
            }
        } else {
            when {
                diffSec < 60L -> "لحظاتی پیش"
                diffSec < 3600L -> "${diffSec / 60} دقیقه پیش"
                diffSec < 86400L -> "${diffSec / 3600} ساعت پیش"
                else -> "${(diffSec / 86400.0).roundToLong()} روز پیش"
            }
        }
    }

    private fun guessMimeTypeFromName(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var count = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$count$ext")
            count++
        }
        return candidate
    }

    fun saveInternalImageCopy(
        context: Context,
        sourceUri: Uri,
        prefix: String,
        maxDimensionPx: Int = 1600,
        previousPath: String? = null
    ): String? {
        return runCatching {
            val dir = File(context.filesDir, "custom_media").apply { if (!exists()) mkdirs() }
            previousPath?.let { old ->
                runCatching { File(old).delete() }
            }
            dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { stale ->
                runCatching { stale.delete() }
            }

            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input, null, bounds)
            }
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxSide / sample > maxDimensionPx) {
                sample *= 2
            }
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input, null, opts)
            } ?: return@runCatching null

            val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            outFile.outputStream().use { out ->
                decoded.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
            }
            decoded.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    fun deleteInternalImageFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    fun encodeAvatarThumbnailBase64(filePath: String?): String? {
        if (filePath.isNullOrBlank()) return null
        val file = File(filePath)
        if (!file.exists()) return null
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxSide / sample > 240) {
                sample *= 2
            }
            val decoded = android.graphics.BitmapFactory.decodeFile(
                file.absolutePath,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return@runCatching null

            val targetMax = 160
            val w = decoded.width
            val h = decoded.height
            val scale = minOf(1f, targetMax.toFloat() / maxOf(w, h).coerceAtLeast(1))
            val scaled = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                    true
                ).also { decoded.recycle() }
            } else {
                decoded
            }
            val baos = java.io.ByteArrayOutputStream()
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, baos)
            scaled.recycle()
            val bytes = baos.toByteArray()
            if (bytes.size > 32 * 1024) return@runCatching null
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        }.getOrNull()
    }

    fun decodeBase64Bytes(base64: String?): ByteArray? {
        if (base64.isNullOrBlank()) return null
        return runCatching {
            android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
        }.getOrNull()
    }

    fun exportProfileImageToDownloads(
        context: Context,
        displayName: String,
        localFilePath: String? = null,
        imageBytes: ByteArray? = null,
        storageConfig: StorageFolderConfig = StorageFolderConfig()
    ): Uri? {
        val safeBase = sanitizeFileName(displayName).take(32)
        val fileName = "${safeBase}_avatar_${System.currentTimeMillis()}.jpg"
        return runCatching {
            val bytes = imageBytes ?: localFilePath?.let { path ->
                val f = File(path)
                if (f.exists()) f.readBytes() else null
            } ?: return@runCatching null

            val dest = createIncomingDestination(
                context = context,
                rawFileName = fileName,
                mimeType = "image/jpeg",
                category = FileCategory.IMAGE,
                storageConfig = storageConfig
            )
            runCatching {
                dest.outputStream.use { out ->
                    out.write(bytes)
                    out.flush()
                }
                dest.finalizeFile()
                dest.uri
            }.onFailure {
                dest.discardFile()
            }.getOrNull()
        }.getOrNull()
    }
}
