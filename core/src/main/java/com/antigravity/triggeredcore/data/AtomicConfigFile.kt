package com.antigravity.triggeredcore.data

import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.IOException

/**
 * Replaces an internal configuration file after the complete UTF-8 payload has reached disk.
 *
 * @param fileConfig Existing or new configuration file in an app-private directory.
 * @param stringJson Serialized configuration contents.
 * @return Unit after replacing the file.
 * @throws IOException If the replacement could not be written, synced or installed.
 */
fun writeAtomicConfig(fileConfig: File, stringJson: String) {
	val filePending = File.createTempFile(fileConfig.name, ".pending", fileConfig.parentFile)
	try {
		filePending.outputStream().use { objStream ->
			objStream.write(stringJson.toByteArray(Charsets.UTF_8))
			objStream.fd.sync()
		}
		try {
			Os.rename(filePending.absolutePath, fileConfig.absolutePath)
		} catch (objException: ErrnoException) {
			throw IOException("Could not replace ${fileConfig.name}", objException)
		}
	} finally {
		filePending.delete()
	}
}
