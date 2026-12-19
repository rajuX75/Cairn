package com.cairn.core.common

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import javax.inject.Qualifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MainDispatcher

@Module
@InstallIn(SingletonComponent::class)
object DispatchersModule {
    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @MainDispatcher
    fun provideMainDispatcher(): CoroutineDispatcher = Dispatchers.Main
}

/**
 * Wrapper type for sensitive values (such as Hugging Face tokens) that prevents accidental
 * leakage in logs, string templates, or crash reports.
 */
class Redacted<T>(private val secret: T) {
    fun expose(): T = secret

    override fun toString(): String = "<redacted>"

    override fun equals(other: Any?): Boolean = other is Redacted<*> && other.secret == secret

    override fun hashCode(): Int = secret.hashCode()
}

object ByteFormatter {
    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        return when {
            bytes >= GB -> String.format(Locale.US, "%.1f GB", bytes / GB)
            bytes >= MB -> String.format(Locale.US, "%.0f MB", bytes / MB)
            bytes >= KB -> String.format(Locale.US, "%.0f KB", bytes / KB)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "—"
        return when {
            bytesPerSec >= GB -> String.format(Locale.US, "%.1f GB/s", bytesPerSec / GB)
            bytesPerSec >= MB -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / MB)
            bytesPerSec >= KB -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / KB)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "—"
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m ${secs}s"
            else -> "${secs}s"
        }
    }
}
